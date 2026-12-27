package dev.sqlghost;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jgrapht.Graph;
import org.jgrapht.Graphs;
import org.jgrapht.graph.AsUnmodifiableGraph;
import org.jgrapht.graph.DefaultWeightedEdge;
import org.jgrapht.graph.SimpleWeightedGraph;

import static dev.sqlghost.RankingConfig.*;

final class SchemaGraph {
   enum RelationType { FOREIGN_KEY, OWNERSHIP, OBSERVED_JOIN, DEPENDENCY, COOCCURRENCE }
   record Edge(String target, RelationType relation, double observations, double weight) {
      static Edge observed(String target, RelationType relation, double together, double source, double targetProbability) {
         double association = PredictionMath.association(together, source, targetProbability);
         double weight = switch (relation) {
            case FOREIGN_KEY -> FOREIGN_KEY_WEIGHT;
            case OWNERSHIP -> OWNERSHIP_WEIGHT;
            case OBSERVED_JOIN -> OBSERVED_JOIN_WEIGHT * association;
            case DEPENDENCY -> DEPENDENCY_WEIGHT;
            case COOCCURRENCE -> COOCCURRENCE_WEIGHT * association;
         };
         return new Edge(target, relation, together, weight);
      }
   }

   record Node(String objectId, PredictionEngine.TokenType objectType) {}
   private record Pair(String source, String target) {}
   private static final String SCOPE = "\u0002";
   private static final int MAX_CATALOGS = 64;
   private static final int MAX_NODES = 512;
   private static final int MAX_PAIRS = 2048;
   private final LinkedHashMap<String, Catalog> catalogs = new LinkedHashMap<>(16, .75f, true);

   private Catalog catalog(String connection, boolean create) {
      return connection == null ? null : entry(connection + Principals.suffix(datasource(connection)), create);
   }

   private synchronized Catalog entry(String connection, boolean create) {
      // An unknown principal has no namespace: two unknown roles must not share evidence.
      if (Principals.unknown(connection)) return null;
      var catalog = create ? catalogs.computeIfAbsent(connection, ignored -> new Catalog()) : catalogs.get(connection);
      if (catalogs.size() > MAX_CATALOGS) catalogs.pollFirstEntry();
      return catalog;
   }

   private static final class Catalog {
      final LinkedHashMap<String,Node> nodes = new LinkedHashMap<>();
      final Map<String,List<Edge>> verified = new LinkedHashMap<>();
      final Map<String,Double> sourceCounts = new LinkedHashMap<>();
      final LinkedHashMap<Pair,Double> cooccurrences = new LinkedHashMap<>();
      final LinkedHashMap<Pair,Double> joins = new LinkedHashMap<>();
      volatile Map<String,List<Edge>> published = Map.of();
      final java.util.concurrent.atomic.AtomicReference<Graph<String,DefaultWeightedEdge>> graph =
         new java.util.concurrent.atomic.AtomicReference<>(asGraph(Map.of()));
      double completed;
   }

   /**
    * #169: the graph of one catalog and dialect of a datasource, accepted wherever a connection is: the same schema.table
    * elsewhere is another table. A null catalog (an old journal row) is its own graph, which no editor reads.
    */
   static String scope(String connection, String catalog, String dialect) {
      dialect = ServerFlavor.stored(connection, dialect);
      return connection == null ? null : connection + SCOPE + dialect + (catalog == null ? "" : SCOPE + catalog);
   }

   private static String datasource(String scope) {
      int at = scope.indexOf(SCOPE);
      return at < 0 ? scope : scope.substring(0, at);
   }

   static String canonical(String schema, String name) {
      if (name.contains(".") || schema == null || schema.isBlank() || schema.equals("null")) return name;
      return schema + "." + name;
   }

   void verifyTables(String connection, String schema, List<String> names) {
      if (connection == null) return;
      var catalog = catalog(connection, true);
      if (catalog == null) return;
      synchronized (catalog) {
         boolean added = false;
         for (String name : names) {
            String id = canonical(schema, name.toLowerCase(java.util.Locale.ROOT));
            added |= catalog.nodes.put(id, new Node(id, PredictionEngine.TokenType.TABLE)) == null;
         }
         if (pruneNodes(catalog) || added && !catalog.cooccurrences.isEmpty()) publish(catalog);
      }
   }

   void foreignKey(String connection, String foreign, String primary) {
      if (connection == null || foreign.equals(primary)) return;
      var catalog = catalog(connection, true);
      if (catalog == null) return;
      synchronized (catalog) {
         catalog.nodes.put(foreign, new Node(foreign, PredictionEngine.TokenType.TABLE));
         catalog.nodes.put(primary, new Node(primary, PredictionEngine.TokenType.TABLE));
         boolean pruned = pruneNodes(catalog);
         var edges = new java.util.ArrayList<>(catalog.verified.getOrDefault(foreign, List.of()));
         var edge = Edge.observed(primary, RelationType.FOREIGN_KEY, 0, 0, 0);
         if (!edges.contains(edge)) {
            if (edges.size() >= MAX_CANDIDATES) edges.removeFirst();
            edges.add(edge);
            catalog.verified.put(foreign, List.copyOf(edges));
            pruned = true;
         }
         if (pruned) publish(catalog);
      }
   }

   private static boolean pruneNodes(Catalog catalog) {
      if (catalog.nodes.size() <= MAX_NODES) return false;
      while (catalog.nodes.size() > MAX_NODES) catalog.nodes.pollFirstEntry();
      catalog.verified.keySet().retainAll(catalog.nodes.keySet());
      catalog.verified.replaceAll((source, edges) -> edges.stream().filter(edge -> catalog.nodes.containsKey(edge.target())).toList());
      return true;
   }

   void completed(String connection, String schema, String sql) {
      completed(connection, Principals.suffix(datasource(connection)), schema, sql);
   }

   /** As above, for the principal that ran the statement (see {@link Principals}). */
   void completed(String connection, String principal, String schema, String sql) {
      var parsed = SqlCompletionContext.sourceSignature(sql, sql.length());
      var catalog = connection == null ? null : entry(connection + principal, !parsed.isEmpty());
      if (catalog == null) return;
      synchronized (catalog) {
         var sources = parsed.stream().map(name -> canonical(schema, name)).distinct().limit(MAX_CANDIDATES).toList();
         catalog.completed++;
         boolean twoSourceJoin = sources.size() == 2 && SqlCompletionContext.twoSourceEqualityJoin(sql);
         for (String source : sources) {
            catalog.sourceCounts.merge(source, 1.0, Double::sum);
            if (catalog.sourceCounts.size() > MAX_PAIRS) catalog.sourceCounts.remove(catalog.sourceCounts.keySet().iterator().next());
            for (String target : sources) {
               if (source.equals(target)) continue;
               var pair = new Pair(source, target);
               catalog.cooccurrences.merge(pair, 1.0, Double::sum);
               if (catalog.cooccurrences.size() > MAX_PAIRS) catalog.joins.remove(catalog.cooccurrences.pollFirstEntry().getKey());
               if (twoSourceJoin) catalog.joins.merge(pair, 1.0, Double::sum);
            }
         }
         // Without verified tables there is no edge to show; verification publishes.
         if (!catalog.nodes.isEmpty()) publish(catalog);
      }
   }

   private static void publish(Catalog catalog) {
      Map<String,List<Edge>> edges = new LinkedHashMap<>();
      catalog.verified.forEach((source, values) -> edges.put(source, new java.util.ArrayList<>(values)));
      addObserved(catalog, edges, catalog.cooccurrences, RelationType.COOCCURRENCE);
      addObserved(catalog, edges, catalog.joins, RelationType.OBSERVED_JOIN);
      edges.replaceAll((source, values) -> values.stream().sorted(java.util.Comparator.comparingDouble(Edge::weight).reversed()
         .thenComparing(Edge::target)).limit(MAX_CANDIDATES).toList());
      catalog.graph.set(asGraph(edges));
      catalog.published = Map.copyOf(edges);
   }

   private static void addObserved(Catalog catalog, Map<String,List<Edge>> edges, Map<Pair,Double> observations, RelationType relation) {
      for (var observation : observations.entrySet()) {
         var pair = observation.getKey();
         if (!catalog.nodes.containsKey(pair.source()) || !catalog.nodes.containsKey(pair.target())) continue;
         double probability = (catalog.sourceCounts.getOrDefault(pair.target(), 0.0) + 1) / (catalog.completed + 2);
         Edge edge = Edge.observed(pair.target(), relation, observation.getValue(),
            catalog.sourceCounts.getOrDefault(pair.source(), 0.0), probability);
         if (edge.weight() > 0) edges.computeIfAbsent(pair.source(), ignored -> new java.util.ArrayList<>()).add(edge);
      }
   }

   Map<String,List<Edge>> snapshot(String connection) {
      var catalog = catalog(connection, false);
      return catalog == null ? Map.of() : catalog.published;
   }

   /** Forgets what the closed session verified; observations stay and apply again once their tables are verified. */
   void invalidate(String connection) {
      List<Catalog> all;
      synchronized (this) {
         all = catalogs.entrySet().stream().filter(entry -> owns(connection, entry.getKey())).map(Map.Entry::getValue).toList();
      }
      for (var catalog : all) synchronized (catalog) {
         catalog.nodes.clear();
         catalog.verified.clear();
         publish(catalog);
      }
   }

   synchronized void clear(String connection) { catalogs.keySet().removeIf(key -> owns(connection, key)); }

   /** Whether a graph key is this connection's, in any catalog, dialect or principal. */
   private static boolean owns(String connection, String key) {
      return key.equals(connection) || key.startsWith(connection + "\u0001") || key.startsWith(connection + SCOPE);
   }

   Graph<String,DefaultWeightedEdge> snapshotGraph(String connection) {
      var catalog = catalog(connection, false);
      return catalog == null ? EMPTY_GRAPH : catalog.graph.get();
   }

   private static final Graph<String,DefaultWeightedEdge> EMPTY_GRAPH = asGraph(Map.of());

   static Graph<String,DefaultWeightedEdge> asGraph(Map<String,List<Edge>> relations) {
      Graph<String,DefaultWeightedEdge> graph = new SimpleWeightedGraph<>(DefaultWeightedEdge.class);
      for (var source : relations.entrySet()) for (Edge relation : source.getValue()) {
         if (source.getKey().equals(relation.target()) || relation.weight() <= 0) continue;
         graph.addVertex(source.getKey());
         graph.addVertex(relation.target());
         var edge = graph.getEdge(source.getKey(), relation.target());
         if (edge == null) edge = graph.addEdge(source.getKey(), relation.target());
         else if (graph.getEdgeWeight(edge) >= relation.weight()) continue;
         graph.setEdgeWeight(edge, relation.weight());
      }
      return new AsUnmodifiableGraph<>(graph);
   }

   static double score(Map<String,List<Edge>> graph, List<String> sources, String candidate) {
      return scores(asGraph(graph), EMPTY_GRAPH, sources).getOrDefault(candidate, 0.0);
   }

   static Map<String,Double> scores(Graph<String,DefaultWeightedEdge> graph, Graph<String,DefaultWeightedEdge> local, List<String> sources) {
      var result = new java.util.HashMap<String,Double>();
      for (String source : sources) {
         neighbors(graph, local, source).forEach((neighbor, first) -> {
            result.merge(neighbor, first, Math::max);
            if (MAX_GRAPH_DEPTH >= 2) neighbors(graph, local, neighbor).forEach((target, second) -> {
               if (!target.equals(source)) result.merge(target, GRAPH_DISTANCE_DECAY * first * second, Math::max);
            });
         });
      }
      return result;
   }

   private static Map<String,Double> neighbors(Graph<String,DefaultWeightedEdge> stored,
         Graph<String,DefaultWeightedEdge> local, String vertex) {
      var result = new java.util.HashMap<String,Double>();
      for (var graph : List.of(stored, local)) {
         if (!graph.containsVertex(vertex)) continue;
         for (var edge : graph.edgesOf(vertex)) {
            result.merge(Graphs.getOppositeVertex(graph, edge, vertex), graph.getEdgeWeight(edge), Math::max);
         }
      }
      return result;
   }
}
