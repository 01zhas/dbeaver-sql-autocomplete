package dev.sqlghost;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jkiss.dbeaver.model.exec.DBCCachedContextDefaults;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionContextDefaults;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSInstance;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.model.impl.DBObjectNameCaseTransformer;

final class MetadataSuggestions implements AutoCloseable {
   /** #152: one profile per datasource, fed by its metadata and join lookups; it limits background requests only. */
   private final Map<String, DatasourceProfile> profiles = new java.util.concurrent.ConcurrentHashMap<>();

   final CompletionCache<MetadataSuggestions.Lookup> cache = new CompletionCache<>(128, 6, System::nanoTime,
      key -> String.valueOf(key.connection()), this::profile);

   private final CompletionCache<JoinLookup> joins = new CompletionCache<>(128, 6, System::nanoTime,
      key -> String.valueOf(key.connection()), this::profile);

   /** Where answers are saved between sessions, or null (tests, no state folder). */
   volatile LookupStore store;
   /** A line for DBeaver's log (cache hit or miss and its key), or null. */
   static volatile java.util.function.Consumer<String> trace;
   private record TraceEvent(String outcome, Lookup key, int names) {}
   private final java.util.Set<TraceEvent> traced = java.util.concurrent.ConcurrentHashMap.newKeySet();
   private final java.util.Set<Scope> seeded = java.util.concurrent.ConcurrentHashMap.newKeySet();

   MetadataSuggestions() {
      cache.operation = key -> key.relation() != null ? "columns" : key.bucket().startsWith(JdbcNames.SCHEMAS)
         ? "schemas" : key.bucket().startsWith(JdbcNames.CONTAINS) ? "fragments" : "tables";
      joins.operation = key -> "joins";
      cache.publish = (key, names) -> {
         var saved = store;
         if (saved == null || !key.persistable()) return;
         saved.put(key.connection(), new LookupStore.Entry(key.catalog(), key.schema(),
            key.explicitSchema() == null ? null : key.explicitSchema().text(), key.explicitSchema() != null && key.explicitSchema().quoted(),
            key.savedBucket(), names));
      };
      cache.limit = key -> key.relation() == null && !key.quoted() && key.bucket().isEmpty() ? JdbcNames.LISTING : CompletionCache.MAX_NAMES;
      cache.loadedListener = (key, names, millis) -> {
         trace("loaded in " + millis + " ms", key, names.size());
         if (store != null && key.persistable()) trace("put", key, names.size());
      };
   }

   /** A line from another cache of the plug-in (function catalog), same sink and limit. */
   static void say(String line) {
      var sink = trace;
      if (sink != null) sink.accept(line);
   }

   /** One line per distinct key and outcome and session: enough to see in the log why a list started empty. */
   private void trace(String outcome, Lookup key, int names) {
      var sink = trace;
      if (sink == null || traced.size() >= 400 || !traced.add(new TraceEvent(outcome, key, names))) return;
      String line = "SQL Ghost cache " + outcome + " db=" + Integer.toHexString(key.connection().hashCode())
         + " key=" + Integer.toHexString(key.hashCode()) + " names=" + names;
      sink.accept(line);
   }

   /** Start reading as soon as an editor or connection opens, before the first completion request. */
   private static final java.util.concurrent.ScheduledExecutorService WARM = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(task -> {
      Thread thread = new Thread(task, "SQL Ghost warm-up");
      thread.setDaemon(true);
      return thread;
   });

   /**
    * The table list of the connection's current schema is loaded in the background as soon as a context opens, before any
    * script is typed in. The defaults of a context arrive a moment after it opens, and they are part of the key, so it
    * waits for them (up to five seconds), then asks once; a list that is already fresh costs nothing.
    */
   void warmListing(String connection, DBCExecutionContext context) {
      warmListing(connection, context, 0);
   }

   private void warmListing(String connection, DBCExecutionContext context, int attempt) {
      if (connection == null || context == null) return;
      try {
         WARM.schedule(() -> {
            try {
               var scope = scope(connection, context);
               if (scope == null || scope.catalog() == null && scope.schema() == null && attempt < 5) {
                  if (attempt < 5) warmListing(connection, context, attempt + 1);
                  return;
               }
               var key = new Lookup(scope.connection(), scope.context(), scope.catalog(), scope.schema(), null, null, "", false);
               var held = snapshot(key, () -> { });
               if (held.refresh() && listingAllowed(connection, held.names() != null && !held.names().isEmpty())) {
                  var request = new Request(key, context, new SqlCompletionContext.Target(null, null, "", null));
                  cache.requestResult(key, () -> load(request), () -> { }, true);
               }
            } catch (RuntimeException ignored) {
               // Optional: the first lookup asks for the list itself.
            }
         }, 1 + attempt, java.util.concurrent.TimeUnit.SECONDS);
      } catch (java.util.concurrent.RejectedExecutionException closing) {
         // Shutting down.
      }
   }

   /** A table list is one cheap request per soft expiry: asked also on a slow datasource, never on a dead one. */
   private boolean listingAllowed(String connection, boolean refresh) {
      var profile = profile(connection);
      return !refresh || profile.level() != DatasourceProfile.Level.CRITICAL || profile.permits(true);
   }

   void preload(String connection) {
      var saved = store;
      if (saved != null && connection != null) saved.preload(connection);
   }

   /** Saved answers of an earlier session fill an empty cache once per scope: stale, so they are asked for again. */
   void seed(Scope scope) { seed(scope, null); }

   private void seed(Scope scope, Runnable ready) {
      var saved = store;
      if (saved == null || seeded.contains(scope)) return;
      int count = 0;
      synchronized (cache) {
         var entries = saved.readLoaded(scope.connection(), ready);
         if (entries == null || !seeded.add(scope)) return;
         for (var entry : entries) {
            if (entry.bucket().startsWith("\u0003")) continue; // function catalog, see DatabaseCapabilities
            if (entry.bucket().startsWith("\u0004")) continue; // columns of a relation: read on demand, see snapshot()
            if (!java.util.Objects.equals(entry.catalog(), scope.catalog()) || !java.util.Objects.equals(entry.schema(), scope.schema())) continue;
            var explicit = entry.explicitText() == null ? null : new SqlCompletionContext.Name(entry.explicitText(), entry.explicitQuoted());
            var key = new Lookup(scope.connection(), scope.context(), scope.catalog(), scope.schema(), null, explicit, entry.bucket(), false);
            if (cache.seed(key, entry.names())) count++;
         }
      }
      var sink = trace;
      if (sink != null) sink.accept("SQL Ghost cache seeded db=" + Integer.toHexString(scope.connection().hashCode())
         + " scope=" + Integer.toHexString(scope.hashCode()) + " entries=" + count);
   }

   /** A different editor may have warmed a bucket since this scope was seeded, or the LRU evicted it. */
   private CompletionCache.Snapshot snapshot(Lookup key, Runnable ready) {
      synchronized (cache) {
         var result = cache.snapshot(key);
         var saved = store;
         if (result.names() != null || saved == null || !key.persistable()) return result;
         var schema = key.explicitSchema();
         var entry = saved.find(key.connection(), new LookupStore.Key(key.catalog(), key.schema(),
            schema == null ? null : schema.text(), schema != null && schema.quoted(), key.savedBucket()), ready);
         if (entry != null && cache.seed(key, entry.names())) return cache.snapshot(key);
         return result;
      }
   }

   DatasourceProfile profile(String connection) {
      return profiles.computeIfAbsent(String.valueOf(connection), ignored -> new DatasourceProfile(System::nanoTime));
   }

   Result findJoin(String connection, DBCExecutionContext context, List<JoinSuggestions.Site> sites, Runnable ready) {
      if (!(context instanceof JDBCExecutionContext) || !context.isConnected())
         return new Result(List.of(), List.of(), null);
      var cachedDefaults = cachedDefault(context);
      String catalog = cachedDefaults == null ? null : cachedDefaults.catalogName();
      String schema = cachedDefaults == null ? null : cachedDefaults.schemaName();
      JoinLookup lookup = new JoinLookup(connection, sourceId(context), catalog, schema, sites);
      var snapshot = joins.snapshot(lookup);
      List<String> names = snapshot.names();
      Runnable refresh = snapshot.refresh() && profile(connection).permits(names != null && !names.isEmpty()) ? () -> joins.request(lookup, () -> loadJoin(context, lookup), ready) : null;
      return new Result(names == null ? List.of() : names, names == null ? List.of() : names, refresh);
   }

   private static List<String> loadJoin(DBCExecutionContext context, JoinLookup lookup) throws Exception {
      return recovering(context, () -> loadJoinOnce(context, lookup));
   }

   private static List<String> loadJoinOnce(DBCExecutionContext context, JoinLookup lookup) throws Exception {
      if (!context.isConnected()) return List.of();
      var monitor = new VoidProgressMonitor();
      var owner = context.getOwnerInstance();
      var metadataContext = owner == null ? null : owner.getDefaultContext(monitor, true);
      if (metadataContext == null || !metadataContext.isConnected()) metadataContext = context;
      try (var session = metadataContext.openSession(monitor, DBCExecutionPurpose.META, "SQL Ghost metadata")) {
         if (!(session instanceof JDBCSession jdbc)) return List.of();
         var metadata = jdbc.getMetaData();
         String catalog = lookup.catalog();
         String schema = lookup.schema();
         if (catalog == null && metadata.supportsCatalogsInTableDefinitions()) catalog = jdbc.getCatalog();
         if (schema == null && metadata.supportsSchemasInTableDefinitions()) schema = jdbc.getSchema();
         List<String> result = new java.util.ArrayList<>();
         var container = context.getDataSource() == null ? null : context.getDataSource().getContainer();
         var virtualModel = container == null ? null : container.getVirtualModel();
         for (JoinSuggestions.Site site : lookup.sites()) {
            List<JoinSuggestions.ForeignKey> foreignKeys = JoinSuggestions.readNamed(metadata, catalog, schema, site,
               virtualModel, container == null ? null : container.getId());
            List<String> keys = foreignKeys.stream().map(JoinSuggestions.ForeignKey::condition).toList();
            for (JoinSuggestions.ForeignKey key : foreignKeys) {
               result.add("F:" + key.condition() + "\t" + key.name() + "\t" + key.cardinality() + "\t" + key.parent() + "\t" + key.child()
                  + "\t" + JoinSuggestions.indexNote(key.childIndexed(), key.parentIndexed(), key.child(), key.parent())
                  + (key.virtual() ? "\tvirtual" : ""));
               String left = SchemaGraph.canonical(site.leftSchema() == null ? schema : site.leftSchema(), site.leftTable().toLowerCase(Locale.ROOT));
               String right = SchemaGraph.canonical(site.rightSchema() == null ? schema : site.rightSchema(), site.rightTable().toLowerCase(Locale.ROOT));
               boolean leftIsForeign = key.condition().startsWith(site.leftAlias() + ".");
               // #170: for the principal of the editor's session, not of whichever editor asked last.
               Principals.as(context, () -> HistoryCapture.GRAPH.foreignKey(graphScope(lookup.connection(), context), leftIsForeign ? left : right, leftIsForeign ? right : left));
            }
            for (String candidate : JoinSuggestions.similar(metadata, catalog, schema, site))
               if (!keys.contains(candidate) && !keys.contains(reverseCondition(candidate))) result.add("M:" + candidate);
         }
         result.sort(java.util.Comparator.comparing(value -> value.startsWith("F:") ? 0 : 1));
         return result.stream().distinct().toList();
      }
   }

   /** The join graph of the editor's session, keyed as its executed statements are (#169). */
   private static String graphScope(String connection, DBCExecutionContext context) {
      var dialect = context.getDataSource() == null ? null : context.getDataSource().getSQLDialect();
      return SchemaGraph.scope(connection, HistoryCapture.catalogOf(context),
         (dialect == null ? org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect.INSTANCE : dialect).getDialectId());
   }

   private static String reverseCondition(String value) {
      String[] parts = value.split(" = ", 2);
      return parts.length == 2 ? parts[1] + " = " + parts[0] : value;
   }

   private record JoinLookup(String connection, long context, String catalog, String schema, List<JoinSuggestions.Site> sites) {}

   record Scope(String connection, long context, String catalog, String schema) {}

   /**
    * The id metadata is cached under. Lookups read through the datasource's default metadata context (see loadOnce),
    * not the editor's own connection, so every script of a datasource shares it: a new script starts warm instead of
    * repeating the first, slow lookups. A context without such an owner keeps its own id.
    */
   static long sourceId(DBCExecutionContext context) { return shared(context).getContextId(); }

   /** The datasource's default metadata context when it is connected, else {@code context} itself. */
   static DBCExecutionContext shared(DBCExecutionContext context) {
      try {
         var owner = context.getOwnerInstance();
         var shared = owner == null ? null : owner.getDefaultContext(new VoidProgressMonitor(), false);
         if (shared != null) return shared;
      } catch (RuntimeException | LinkageError ignored) {
         // fall back to the editor's own context
      }
      return context;
   }

   /**
    * The context's catalog and schema; a new editor's own are read lazily, and until then it is the datasource's main
    * context that says (one key for every editor, never a miss only because an editor is young).
    */
   static org.jkiss.dbeaver.model.exec.DBCCachedContextDefaults cachedDefault(DBCExecutionContext context) {
      if (context == null) return null;
      var defaults = context.getContextDefaults();
      var own = defaults == null ? null : defaults.getCachedDefault();
      if (own != null) return own;
      var source = shared(context);
      if (source == context) return null;
      var sourceDefaults = source.getContextDefaults();
      return sourceDefaults == null ? null : sourceDefaults.getCachedDefault();
   }

   static Scope scope(String connection, DBCExecutionContext context) {
      if (!(context instanceof JDBCExecutionContext) || !context.isConnected()) return null;
      var cached = cachedDefault(context);
      var source = shared(context);
      return new Scope(connection, source.getContextId(), cached == null ? null : cached.catalogName(),
         cached == null ? null : cached.schemaName());
   }

   MetadataSuggestions.Result find(String var1, DBCExecutionContext var2, SqlCompletionContext.Target var3, String var4, Runnable var5) {
      if (var3.parts() != null) return findParts(var1, var2, var3, var4, var5);
      var scope = scope(var1, var2);
      if (scope != null) seed(scope, var5);
      if (scope != null && var3.tableSearch() && var3.localColumns() == null) fillNativeCache(scope, var2, var3.schema());
      return withTemporary(HistoryCapture.TEMP, var2, var3, var4, find(scope, var2, var3, var4, var5),
         scope == null ? null : scope.schema(), System.currentTimeMillis());
   }

   /** A derived table or CTE built from `*` and explicit columns: the columns of every part, each looked up as usual. */
   private MetadataSuggestions.Result findParts(String connection, DBCExecutionContext context, SqlCompletionContext.Target target, String learned, Runnable ready) {
      var names = new java.util.LinkedHashSet<String>();
      var suffixes = new java.util.LinkedHashSet<String>();
      var saved = new java.util.LinkedHashSet<String>();
      var loads = new java.util.ArrayList<Runnable>();
      boolean complete = true;
      for (var part : target.parts()) {
         var result = find(connection, context, new SqlCompletionContext.Target(part.relation(), null, target.prefix(), part.localColumns()), learned, ready);
         names.addAll(result.names());
         suffixes.addAll(result.suffixes());
         saved.addAll(result.saved());
         complete &= result.complete() || part.localColumns() != null;
         if (result.loadIfNeeded() != null) loads.add(result.loadIfNeeded());
      }
      return new Result(List.copyOf(suffixes), List.copyOf(names), loads.isEmpty() ? null : () -> loads.forEach(Runnable::run), complete, List.copyOf(saved));
   }

   private final java.util.Map<Warmed, Long> warmed = new java.util.concurrent.ConcurrentHashMap<>();
   /** #177: a navigator Refresh empties DBeaver's cache unseen; asking again costs no request while it is filled. */
   long warmAgainNanos = java.util.concurrent.TimeUnit.MINUTES.toNanos(1);

   private record Warmed(String connection, long context, String catalog, String schema, SqlCompletionContext.Name named) {}

   /**
    * #175: native automatic completion, which Ghost mode turns off, is what filled DBeaver's table cache of a schema;
    * with it empty DBeaver's background parser queries the server for every partial name typed. Fill it once per
    * session and schema through DBeaver's own API, on its own thread so no suggestion waits for it. Asked again at most
    * once a minute, or after the datasource is cleared; a cache DBeaver already holds costs no request.
    */
   void fillNativeCache(Scope scope, DBCExecutionContext context, SqlCompletionContext.Name schema) {
      var key = new Warmed(scope.connection(), scope.context(), scope.catalog(), scope.schema(), schema);
      long now = System.nanoTime();
      Long last = warmed.get(key);
      if (last != null && now - last < warmAgainNanos || !profile(scope.connection()).permits(true)) return;
      if (last == null ? warmed.putIfAbsent(key, now) != null : !warmed.replace(key, last, now)) return;
      Thread thread = new Thread(() -> {
         try {
            if (!context.isConnected() || !(context.getDataSource() instanceof DBSObjectContainer root)) return;
            var monitor = new VoidProgressMonitor();
            var defaults = context.getContextDefaults();
            Object catalog = defaults == null ? null : defaults.getDefaultCatalog();
            Object target;
            if (schema == null) {
               target = defaults == null ? null : defaults.getDefaultSchema();
               if (target == null) target = catalog;
            } else {
               target = child(monitor, root, schema, context);
               if (target == null && catalog instanceof DBSObjectContainer current) target = child(monitor, current, schema, context);
            }
            if (target instanceof DBSObjectContainer container) container.getChildren(monitor);
         } catch (Exception | LinkageError ignored) {
            // Optional: completion does not depend on it.
         }
      }, "SQL Ghost table cache");
      thread.setDaemon(true);
      thread.start();
   }

   private static Object child(VoidProgressMonitor monitor, DBSObjectContainer container, SqlCompletionContext.Name name,
         DBCExecutionContext context) throws org.jkiss.dbeaver.DBException {
      Object found = container.getChild(monitor, name.text());
      return found != null || name.quoted() ? found
         : container.getChild(monitor, DBObjectNameCaseTransformer.transformName(context.getDataSource(), name.text()));
   }

   /**
    * #38: temporary relations of the requesting session. Their names join relation lists (unqualified or in the
    * temporary schema). Their known columns replace a catalog lookup, since the temporary relation shadows a permanent
    * one of the same name.
    */
   static Result withTemporary(TempRelations temp, Object context, SqlCompletionContext.Target target, String exact, Result catalog) {
      return withTemporary(temp, context, target, exact, catalog, null, System.currentTimeMillis());
   }

   /** As above, and (#112) tables and views this session created, shown at once, before the live metadata lists them. */
   static Result withTemporary(TempRelations temp, Object context, SqlCompletionContext.Target target, String exact, Result catalog,
         String activeSchema, long now) {
      if (context == null || target.localColumns() != null || SqlCompletionContext.openQuote(target.prefix()) != 0) return catalog;
      if (target.tableSearch()) {
         boolean tempSchema = target.schema() == null || temporarySchema(target.schema().text());
         List<String> names = new java.util.ArrayList<>(tempSchema ? temp.names(context, target.prefix()) : List.of());
         String schema = target.schema() == null ? null : target.schema().text();
         for (String created : temp.createdNames(context, target.prefix(), schema, activeSchema, now))
            if (names.stream().noneMatch(created::equalsIgnoreCase)) names.add(created);
         if (names.isEmpty()) return catalog;
         List<String> merged = new java.util.ArrayList<>(names);
         for (String name : catalog.names()) if (merged.stream().noneMatch(name::equalsIgnoreCase)) merged.add(name);
         return new Result(JdbcNames.suffixes(merged, target.prefix(), exact), merged, catalog.loadIfNeeded(), catalog.complete(), catalog.saved());
      }
      var relation = target.relation();
      if (relation.catalog() != null) return catalog;
      List<String> columns = relation.schema() != null && !temporarySchema(relation.schema().text()) ? null
         : temp.columns(context, relation.table().text());
      if (columns == null)
         columns = temp.createdColumns(context, relation.table().text(), relation.schema() == null ? null : relation.schema().text(), activeSchema, now);
      if (columns == null) return catalog;
      return new Result(JdbcNames.suffixes(columns, target.prefix(), exact), columns, null, true);
   }

   private static boolean temporarySchema(String schema) {
      return schema.equalsIgnoreCase("pg_temp") || schema.equalsIgnoreCase("temp");
   }

   /**
    * #54: tables and views in the target's scope whose name contains the typed fragment (unquoted, at least three
    * characters), bounded like a prefix lookup. Only for the list: these names replace the fragment on selection.
    */
   Result fragments(String connection, DBCExecutionContext context, SqlCompletionContext.Target target, Runnable ready) {
      var scope = scope(connection, context);
      String prefix = target.prefix();
      if (scope == null || !target.tableSearch() || prefix.length() < 3 || SqlCompletionContext.openQuote(prefix) != 0)
         return new Result(List.of(), List.of(), null);
      String typed = prefix.toLowerCase(java.util.Locale.ROOT);
      var listing = listing(scope, null, target.schema());
      if (listing.complete()) return new Result(List.of(), listing.names().stream().filter(name -> plain(name).contains(typed)).limit(CompletionCache.MAX_NAMES).toList(), null, true);
      // Like prefix lookups: a short bucket filtered in memory while it is complete, so typing on needs no new request;
      // a truncated short bucket falls back to the typed fragment (at most 32 characters).
      for (String fragment : new String[] {typed.substring(0, 3), typed.substring(0, Math.min(typed.length(), 32))}) {
         var lookup = new Lookup(scope.connection(), scope.context(), scope.catalog(), scope.schema(), null, target.schema(),
            JdbcNames.CONTAINS + fragment, false);
         var snapshot = cache.snapshot(lookup);
         // A complete answer to this very fragment stands alone.
         List<String> known = snapshot.complete() ? List.of() : known(scope, null, target.schema(), typed, true, null);
         Runnable refresh = snapshot.refresh() && profile(connection).permits(!known.isEmpty() || snapshot.names() != null && !snapshot.names().isEmpty())
            ? () -> cache.requestResult(lookup, () -> fromListing(new Request(lookup, context, target)), ready, true) : null;
         if (snapshot.names() == null || snapshot.saved()) return new Result(List.of(), known, refresh);
         if (snapshot.complete() || fragment.length() == Math.min(typed.length(), 32))
            return new Result(List.of(), java.util.stream.Stream.concat(
                  snapshot.names().stream().filter(name -> name.toLowerCase(java.util.Locale.ROOT).contains(typed)), known.stream())
               .distinct().toList(), refresh, snapshot.complete());
      }
      return new Result(List.of(), List.of(), null);
   }

   /** The whole-scope lookup: every table of a schema, or every column of a relation. */
   private CompletionCache.Snapshot listing(Scope scope, SqlCompletionContext.Relation relation, SqlCompletionContext.Name schema) {
      return cache.snapshot(new Lookup(scope.connection(), scope.context(), scope.catalog(), scope.schema(), relation, schema, "", false));
   }

   private static String plain(String name) {
      String lower = name.toLowerCase(Locale.ROOT);
      return lower.startsWith("\"") || lower.startsWith("`") || lower.startsWith("[") ? lower.substring(1) : lower;
   }

   /**
    * #154, #152: the verified working set of one scope (the tables of a schema, or the columns of a relation): every
    * name any earlier lookup returned, whatever was typed then. Not being in it proves nothing unless a listing is
    * complete.
    */
   private List<String> known(Scope scope, SqlCompletionContext.Relation relation, SqlCompletionContext.Name schema,
         String typed, boolean fragment, Lookup alreadyIncluded) {
      java.util.function.Predicate<String> lower = fragment ? name -> plain(name).contains(typed) : name -> plain(name).startsWith(typed);
      // A current complete listing is the truth: older partial results must not bring a name back.
      var all = listing(scope, relation, schema);
      if (all.complete()) return all.names().stream().filter(lower).toList();
      // Prefix pages with disjoint prefixes cannot match. Do not fold every name of every page per keypress.
      return cache.known(key -> (fragment || key.bucket().startsWith(JdbcNames.CONTAINS)
            || typed.startsWith(key.bucket()) || key.bucket().startsWith(typed))
         && !key.equals(alreadyIncluded) && java.util.Objects.equals(key.relation(), relation) && !key.quoted() && !key.bucket().startsWith(JdbcNames.SCHEMAS)
         && key.context() == scope.context() && java.util.Objects.equals(key.connection(), scope.connection())
         && java.util.Objects.equals(key.catalog(), scope.catalog()) && java.util.Objects.equals(key.schema(), scope.schema())
         && java.util.Objects.equals(key.explicitSchema(), schema), lower);
   }

   /** Browse cached schemas, refining an incomplete PostgreSQL page at three or more typed characters. */
   Result schemas(String connection, DBCExecutionContext context, SqlCompletionContext.Target target, String dialect, Runnable ready, boolean discover) {
      var scope = scope(connection, context);
      if (scope != null) seed(scope, ready);
      if (scope == null || !target.tableSearch() || target.schema() != null) return new Result(List.of(), List.of(), null);
      String typed = SqlCompletionContext.unquoted(target.prefix());
      var lookup = new Lookup(scope.connection(), scope.context(), scope.catalog(), scope.schema(), null, null, JdbcNames.SCHEMAS, false);
      var snapshot = snapshot(lookup, ready);
      List<String> names = snapshot.names();
      trace((names == null ? "miss" : snapshot.refresh() ? "stale" : "hit") + " (schemas)", lookup, names == null ? 0 : names.size());
      Runnable refresh = discover && snapshot.refresh() && profile(connection).permits(names != null && !names.isEmpty()) ? () -> cache.requestResult(lookup, () -> load(new Request(lookup, context, target)), ready, true) : null;
      if (names == null || snapshot.saved()) return new Result(List.of(), List.of(), refresh);
      boolean complete = snapshot.complete();
      if (!complete && typed.length() >= 3) {
         String fragment = typed.substring(0, Math.min(typed.length(), 32)).toLowerCase(Locale.ROOT);
         for (String bucket : new String[]{fragment.substring(0, 3), fragment}) {
            var refined = new Lookup(scope.connection(), scope.context(), scope.catalog(), scope.schema(),
               null, null, JdbcNames.SCHEMAS + bucket, false);
            var page = snapshot(refined, ready);
            if (!page.saved() && page.names() != null) {
               var merged = new java.util.LinkedHashSet<>(page.names());
               merged.addAll(snapshot.names());
               names = List.copyOf(merged);
            }
            complete = page.complete();
            refresh = discover && page.refresh() && profile(connection).permits(page.names() != null && !page.names().isEmpty()) ? () -> cache.requestResult(refined, () -> load(new Request(refined, context, target)), ready, true) : null;
            if (complete || page.names() == null || bucket.equals(fragment)) break;
         }
      }
      return new Result(List.of(), names.stream()
         .filter(name -> {
            int rank = CompletionChoices.searchRank(typed, name.replace("\"", ""), null);
            return rank >= 0 && rank <= 3;
         }).toList(), refresh, complete);
   }

   // JdbcNames.spelling wraps non-plain identifiers. The saved-name verifier expects the original JDBC name.
   static String rawLookupName(String name) {
      return name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")
         ? name.substring(1, name.length() - 1).replace("\"\"", "\"") : name;
   }

   Result cached(Scope scope, SqlCompletionContext.Target target) {
      if (scope != null) seed(scope);
      return find(scope, null, target, null, null);
   }

   /** As above, with the tables this session created, which hide permanent ones of the same name. */
   Result cached(Scope scope, Object session, SqlCompletionContext.Target target) {
      var plain = new SqlCompletionContext.Target(target.relation(), target.schema(), SqlCompletionContext.unquoted(target.prefix()), null);
      return withTemporary(HistoryCapture.TEMP, session, plain, null, cached(scope, target), scope == null ? null : scope.schema(),
         System.currentTimeMillis());
   }

   private Result find(Scope scope, DBCExecutionContext var2, SqlCompletionContext.Target var3, String var4, Runnable var5) {
      if (var3.localColumns() != null) {
         List<String> local = quoted(var3.localColumns(), SqlCompletionContext.openQuote(var3.prefix()));
         return new MetadataSuggestions.Result(JdbcNames.suffixes(local, var3.prefix(), var4), local, null);
      } else if (scope != null) {
         String requestedPrefix = var3.prefix();
         char quote = SqlCompletionContext.openQuote(requestedPrefix);
         boolean quoted = quote != 0;
         char end = SqlCompletionContext.closing(quote);
         String var10 = quoted ? requestedPrefix.substring(1).replace("" + end + end, "" + end) : requestedPrefix;
         int var11 = var3.tableSearch() ? Math.min(2, var10.length()) : 0;
         int var12 = Math.min(var10.length(), 32);
         String typed = var10.toLowerCase(Locale.ROOT);
         // The whole table list of the scope is asked for once, in the background after the lookups the caret waits for;
         // from then on (and from the saved copy after a restart) every prefix is answered in memory.
         if (var3.tableSearch() && var3.relation() == null && !quoted && var2 != null && !var10.isEmpty()) {
            var wanted = new Lookup(scope.connection(), scope.context(), scope.catalog(), scope.schema(), null, var3.schema(), "", false);
            var held = snapshot(wanted, var5);
            if (held.refresh() && listingAllowed(scope.connection(), held.names() != null && !held.names().isEmpty())) {
               var request = new Request(wanted, var2, var3);
               cache.requestResult(wanted, () -> load(request), var5, true);
            }
         }
         // #152: a complete listing answers every search of its scope without another request.
         if (var3.tableSearch() && !quoted && !var10.isEmpty()) {
            var all = listing(scope, var3.relation(), var3.schema());
            var listed = all.complete() ? all.names() : cache.wholeList(new Lookup(scope.connection(), scope.context(), scope.catalog(),
               scope.schema(), var3.relation(), var3.schema(), "", false));
            if (listed != null) {
               var all96 = listed.stream().filter(name -> plain(name).startsWith(typed)).collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
               // The exact name first: a long run of longer names must not hide it behind the cut.
               for (int i = 1; i < all96.size(); i++)
                  if (plain(all96.get(i)).equals(typed)) { all96.add(0, all96.remove(i)); break; }
               boolean whole = all96.size() <= CompletionCache.MAX_NAMES;
               List<String> matching = whole ? all96 : List.copyOf(all96.subList(0, CompletionCache.MAX_NAMES));
               // A name the list does not know may be new (made by another tool since the list was read): ask the page lookups.
               if (!matching.isEmpty())
                  return new MetadataSuggestions.Result(var2 == null ? List.of() : JdbcNames.suffixes(matching, var10, var4), matching, null, whole);
            }
         }

         for (int var16 : new int[]{var11, var12}) {
            String var17 = quoted ? var10.substring(0, var16) : var10.substring(0, var16).toLowerCase(Locale.ROOT);
            MetadataSuggestions.Lookup var18 = new MetadataSuggestions.Lookup(scope.connection(), scope.context(), scope.catalog(),
               scope.schema(), var3.relation(), var3.schema(), var17, quoted);
            var snapshot = snapshot(var18, var5);
            List<String> var19 = snapshot.names();
            if (var3.tableSearch()) trace(var19 == null ? "miss" : snapshot.refresh() ? "stale" : "hit", var18, var19 == null ? 0 : var19.size());
            MetadataSuggestions.Request request = new MetadataSuggestions.Request(var18, var2, var3);
            // Saved names are not data yet: on a slow datasource they are still verified, once.
            Runnable refresh = var2 != null && snapshot.refresh() && profile(scope.connection()).permits(!snapshot.saved() && var19 != null && !var19.isEmpty()) ? () -> this.cache.requestResult(var18, () -> fromListing(request), var5) : null;
            if (snapshot.saved()) {
               var live = quoted ? List.<String>of() : known(scope, var3.relation(), var3.schema(), typed, false, var18);
               // Table hints are re-spelled by the caller; a column keeps the spelling it was stored with (quoted when it must be).
               boolean columns = var3.relation() != null;
               var hints = !quoted ? var19.stream()
                  .filter(name -> rawLookupName(name).toLowerCase(Locale.ROOT).startsWith(typed))
                  .map(name -> columns ? name : rawLookupName(name)).toList() : List.<String>of();
               return new Result(var2 == null ? List.of() : JdbcNames.suffixes(live, var10, var4), live, refresh, false, hints);
            }
            if (var19 == null) {
               // A shorter prefix can miss other case patterns on case-sensitive drivers. Keep the live refresh.
               List<String> known = quoted ? List.of()
                  : known(scope, var3.relation(), var3.schema(), typed, false, null);
               // After a restart the saved table list of the scope is shown at once, as hints, until the live answer arrives.
               var saved = !quoted && var3.tableSearch() && var3.relation() == null ? listing(scope, null, var3.schema()) : null;
               List<String> listHints = saved == null || saved.names() == null || !saved.saved() ? List.of() : saved.names().stream()
                  .map(MetadataSuggestions::rawLookupName).filter(name -> name.toLowerCase(Locale.ROOT).startsWith(typed))
                  .limit(CompletionCache.MAX_NAMES).toList();
               return new MetadataSuggestions.Result(var2 == null ? List.of() : JdbcNames.suffixes(known, var10, var4), known, refresh, false, listHints);
            }

            if (quoted) {
               var19 = quoted(var19, quote);
            }
            // Unknown is not absent: an incomplete page does not hide names other lookups verified.
            if (!snapshot.complete() && !quoted && var16 == var12) {
               var additional = known(scope, var3.relation(), var3.schema(), typed, false, var18);
               if (!additional.isEmpty()) {
                  var merged = new java.util.LinkedHashSet<>(var19);
                  merged.addAll(additional);
                  var19 = List.copyOf(merged);
               }
            }
            List var20 = var2 == null ? List.of() : JdbcNames.suffixes(var19, quoted ? requestedPrefix : var10, var4);
            if (snapshot.complete() || var16 == var12 || var19.size() < CompletionCache.MAX_NAMES && var10.isEmpty()) {
               return new MetadataSuggestions.Result(var20, var19, refresh, snapshot.complete());
            }
         }

         return new MetadataSuggestions.Result(List.of(), List.of(), null);
      } else {
         return new MetadataSuggestions.Result(List.of(), List.of(), null);
      }
   }

   /** Names spelled in the identifier quote being typed; unchanged when none is. */
   private static List<String> quoted(List<String> names, char quote) {
      return quote == 0 ? names : names.stream().map(name -> SqlCompletionContext.quote(name, quote)).toList();
   }

   /**
    * #162: a lookup waiting in the queue is answered by a complete listing of its schema or relation that arrived
    * meanwhile, so a slow server is not asked again and the lookups behind it do not wait.
    */
   private CompletionCache.Loaded fromListing(MetadataSuggestions.Request request) throws Exception {
      var key = request.lookup();
      if (!key.quoted() && !key.bucket().isEmpty()) {
         var all = cache.snapshot(new Lookup(key.connection(), key.context(), key.catalog(), key.schema(), key.relation(),
            key.explicitSchema(), "", false));
         boolean contains = key.bucket().startsWith(JdbcNames.CONTAINS);
         if (all.complete()) {
            String typed = contains ? key.bucket().substring(JdbcNames.CONTAINS.length()) : key.bucket();
            return new CompletionCache.Loaded(all.names().stream()
               .filter(name -> contains ? plain(name).contains(typed) : plain(name).startsWith(typed)).toList(), true, false, false);
         }
      }
      return load(request);
   }

   /**
    * One live lookup through DBeaver's own recovery (DBExecUtils.tryExecuteRecover): after a lost connection (network
    * blip, server restart, failover) DBeaver reconnects the context and the lookup runs once more, as DBeaver's own
    * metadata reads do, instead of failing on the closed JDBC connection until the user runs a statement.
    */
   private CompletionCache.Loaded load(MetadataSuggestions.Request request) throws Exception {
      return recovering(request.context(), () -> loadOnce(request));
   }

   static <T> T recovering(DBCExecutionContext context, java.util.concurrent.Callable<T> work) throws Exception {
      var dataSource = context == null ? null : context.getDataSource();
      if (dataSource == null) return work.call();
      var result = new java.util.concurrent.atomic.AtomicReference<T>();
      var attempts = new java.util.concurrent.atomic.AtomicInteger();
      org.jkiss.dbeaver.model.exec.DBExecUtils.tryExecuteRecover(work, dataSource, task -> {
         if (attempts.getAndIncrement() > 0) JdbcNames.count("retry");
         try {
            result.set(task.call());
         } catch (Exception failed) {
            throw new java.lang.reflect.InvocationTargetException(failed);
         }
      });
      return result.get();
   }

   private CompletionCache.Loaded loadOnce(MetadataSuggestions.Request var0) throws Exception {
      DBCExecutionContext var1 = var0.context();
      if (!var1.isConnected()) {
         throw new java.sql.SQLException("not connected"); // unknown, not an empty answer: retried, profiled
      } else {
         long opening = System.nanoTime();
         VoidProgressMonitor var2 = new VoidProgressMonitor();
         DBSInstance var3 = var1.getOwnerInstance();
         DBCExecutionContext var4 = var3 == null ? null : var3.getDefaultContext(var2, true);
         if (var4 == null || !var4.isConnected()) {
            var4 = var1;
         }

         DBCSession var5 = var4.openSession(var2, DBCExecutionPurpose.META, "SQL Ghost metadata");

         CompletionCache.Loaded var11;
         label74: {
            CompletionCache.Loaded var7;
            try {
               if (var5 instanceof JDBCSession var6) {
                  MetadataSuggestions.Lookup var14 = var0.lookup();
                  JDBCDatabaseMetaData var8 = var6.getMetaData();
                  String var9 = var14.catalog();
                  String var10 = var14.schema();
                  if (var9 == null && var8.supportsCatalogsInTableDefinitions()) {
                     var9 = var6.getCatalog();
                  }

                  if (var10 == null && var8.supportsSchemasInTableDefinitions()) {
                     var10 = var6.getSchema();
                  }

                  var epoch = indexEpoch(var1); // before the load: an invalidation during it voids the proof
                  var timing = CompletionCache.timing();
                  long querying = System.nanoTime();
                  if (timing != null) timing.sessionNanos += querying - opening;
                  try {
                     var11 = JdbcNames.load(var8, var9, var10, var0.target(), var14.bucket());
                  } finally {
                     if (timing != null) timing.queryNanos += System.nanoTime() - querying;
                  }
                  if (var0.target().tableSearch()) {
                     String schema = var0.target().schema() == null ? var10 : var0.target().schema().key();
                     var names = var11.names().size() > CompletionCache.MAX_NAMES ? var11.names().subList(0, CompletionCache.MAX_NAMES) : var11.names();
                     Principals.as(var1, () -> HistoryCapture.GRAPH.verifyTables(graphScope(var14.connection(), var1), schema, names));
                     indexLoaded(var14.connection(), var1, var4, var6, var8, var9, schema, names, epoch);
                  }
                  break label74;
               }

               var7 = new CompletionCache.Loaded(List.of(), false);
            } catch (Throwable var13) {
               if (var5 != null) {
                  try {
                     var5.close();
                  } catch (Throwable var12) {
                     var13.addSuppressed(var12);
                  }
               }

               throw var13;
            }

            if (var5 != null) {
               var5.close();
            }

            return var7;
         }

         if (var5 != null) {
            var5.close();
         }

         return var11;
      }
   }

   /**
    * #85: names a live table lookup returned become admission proof for the persistent index, in the identity of the
    * same metadata session (confirmed once per epoch, through the request budget). Off unless the datasource is opted
    * in; runs on the metadata worker; never fails the lookup.
    */
   private static MetadataIndexControl.Ticket indexEpoch(DBCExecutionContext context) {
      MetadataIndex index = HistoryCapture.METADATA_INDEX;
      return index == null || context.getDataSource() == null ? null : index.epoch(context.getDataSource().getContainer().getId());
   }

   /** Quiet time before the optional identity check may use the datasource's metadata connection. */
   private static final long IDENTITY_QUIET_MILLIS = 10_000;

   private void indexLoaded(String lane, DBCExecutionContext context, DBCExecutionContext metadataContext, JDBCSession session,
         JDBCDatabaseMetaData metadata, String catalog, String schema, List<String> names, MetadataIndexControl.Ticket epoch) {
      MetadataIndex index = HistoryCapture.METADATA_INDEX;
      if (index == null || context.getDataSource() == null) return;
      try {
         String datasource = context.getDataSource().getContainer().getId();
         if (!index.enabled(datasource)) return;
         String dialect = MetadataScope.dialect(metadata.getDatabaseProductName());
         // 4.0 beta: names are not saved for StarRocks and MySQL until the installed isolation check of #157 passes.
         if (MetadataScope.STARROCKS.equals(dialect)) return;
         java.sql.Connection connection = session.getOriginal();
         if (index.checked(datasource, connection)) { // no request
            admit(index, datasource, dialect, connection, catalog, schema, names, epoch);
            return;
         }
         // #162: the identity check costs several round trips (seven on StarRocks); the names just loaded and the
         // lookups behind them must not wait for it.
         cache.whenIdle(String.valueOf(lane), IDENTITY_QUIET_MILLIS, () -> {
            if (!metadataContext.isConnected()) return;
            try (DBCSession later = metadataContext.openSession(new VoidProgressMonitor(), DBCExecutionPurpose.META, "SQL Ghost metadata index identity")) {
               if (later instanceof JDBCSession jdbc)
                  admit(index, datasource, dialect, jdbc.getOriginal(), catalog, schema, names, epoch);
            } catch (Exception | LinkageError ignored) {
               // The index is optional.
            }
         });
      } catch (Exception | LinkageError ignored) {
         // The index is optional: completion continues from live metadata.
      }
   }

   private static void admit(MetadataIndex index, String datasource, String dialect, java.sql.Connection connection,
         String catalog, String schema, List<String> names, MetadataIndexControl.Ticket epoch) {
      // Identify even when nothing matched: saved names are read only for an identified scope.
      if (index.identify(datasource, dialect, connection, true) == null || names.isEmpty() || epoch == null) return;
      index.loaded(epoch, connection, names.stream().map(name -> new MetadataStore.Name(catalog, schema, null, MetadataStore.Kind.TABLE, name)).toList());
   }

   /** {@code scope}: the identity the editor's session was verified to, so another role never reads these results. */
   private record SavedKey(String datasource, MetadataScope scope, long deletions, String catalog, String schema, String query) {}

   /** Saved-name results per scope and typed text, filled off the UI thread; small and in memory only. */
   private final Map<SavedKey, List<String>> savedNames = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<>(16, 0.75F, true) {
      @Override
      protected boolean removeEldestEntry(Map.Entry<SavedKey, List<String>> eldest) {
         return size() > 64;
      }
   });

   /**
    * #86: names the persistent index saved for this table slot, or an empty list while they load (then {@code ready}
    * runs). Never touches SQLite on the calling thread. Empty when the datasource is not opted in or not identified.
    */
   List<String> saved(String datasource, DBCExecutionContext context, SqlCompletionContext.Target target, Runnable ready) {
      MetadataIndex index = HistoryCapture.METADATA_INDEX;
      if (index == null || datasource == null || target == null || !target.tableSearch() || !index.enabled(datasource)) return List.of();
      String query = SqlCompletionContext.unquoted(target.prefix());
      if (query.length() > 32) return List.of();
      String catalog = HistoryCapture.activeCatalog(context);
      String schema = target.schema() != null ? target.schema().key() : HistoryCapture.activeSchema(context);
      // The editor's own session must have the identity: a separate metadata connection or SET ROLE can differ.
      Object session = context instanceof org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext jdbc ? jdbc.getConnectionOrNull() : null;
      MetadataScope scope = index.scope(datasource, session);
      if (scope == null) {
         // #87: after a restart, verify the identity at once (one short non-catalog statement) instead of waiting for a
         // live table load, which on a slow server is exactly what the saved names should not wait for.
         if (!index.checked(datasource, session)) identifyFor(index, datasource, context, ready);
         return List.of();
      }
      var key = new SavedKey(datasource, scope, index.deletions(), catalog, schema, query.toLowerCase(Locale.ROOT));
      List<String> names = savedNames.get(key);
      if (names != null) return names;
      savedNames.put(key, List.of());
      index.saved(datasource, scope, catalog, schema, null, MetadataStore.Kind.TABLE, key.query()).whenComplete((result, error) -> {
         if (result == null || result.names().isEmpty()) {
            savedNames.remove(key); // nothing saved yet: ask again next time, no refresh loop
            return;
         }
         savedNames.put(key, result.names());
         ready.run();
      });
      return List.of();
   }

   private final java.util.Set<String> identifying = java.util.concurrent.ConcurrentHashMap.newKeySet();

   /** One budgeted identity check per datasource at a time, on the saved-name worker; {@code ready} runs when done. */
   private void identifyFor(MetadataIndex index, String datasource, DBCExecutionContext context, Runnable ready) {
      if (context == null || !context.isConnected() || !identifying.add(datasource)) return;
      try {
         CONFIRM.execute(() -> {
            try (DBCSession session = context.openSession(new VoidProgressMonitor(), DBCExecutionPurpose.META, "SQL Ghost metadata index identity")) {
               if (session instanceof JDBCSession jdbc
                     && index.identify(datasource, MetadataScope.dialect(jdbc.getMetaData().getDatabaseProductName()), jdbc.getOriginal(), true) != null)
                  ready.run();
            } catch (Exception | LinkageError ignored) {
               // optional: the live lookup identifies later
            } finally {
               identifying.remove(datasource);
            }
         });
      } catch (java.util.concurrent.RejectedExecutionException busy) {
         identifying.remove(datasource);
      }
   }

   enum Confirmation { EXISTS, MISSING, UNKNOWN }

   private static final java.util.concurrent.ExecutorService CONFIRM = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0,
      java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(4), runnable -> {
         Thread thread = new Thread(runnable, "SQL Ghost saved-name check");
         thread.setDaemon(true);
         return thread;
      }, new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());

   /** PostgreSQL: the relation exists in that schema and the current user holds any privilege on it. One row at most. */
   private static final String CONFIRM_POSTGRESQL = "SELECT 1 FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace"
      + " WHERE n.nspname = ? AND c.relname = ? AND c.relkind IN ('r', 'v', 'm', 'p', 'f')"
      + " AND pg_catalog.has_table_privilege(c.oid, 'SELECT, INSERT, UPDATE, DELETE, REFERENCES, TRIGGER')";

   /**
    * #86: checks a saved name live before it is inserted, through the request budget (a manual retry allowance) with
    * the 2 s statement bound. UNKNOWN (denied, timed out, failed, not PostgreSQL) never asserts absence.
    */
   static java.util.concurrent.CompletableFuture<Confirmation> confirm(String datasource, DBCExecutionContext context, String schema, String name) {
      var result = new java.util.concurrent.CompletableFuture<Confirmation>();
      MetadataIndex index = HistoryCapture.METADATA_INDEX;
      if (index == null || context == null || !context.isConnected() || schema == null || name == null) {
         result.complete(Confirmation.UNKNOWN);
         return result;
      }
      try {
         CONFIRM.execute(() -> check(index, datasource, context, schema, name, result));
      } catch (java.util.concurrent.RejectedExecutionException busy) {
         result.complete(Confirmation.UNKNOWN);
      }
      return result;
   }

   /** The bounded live check on a PostgreSQL connection. */
   static Confirmation confirmPostgres(java.sql.Connection connection, String schema, String name) throws java.sql.SQLException {
      try (var statement = connection.prepareStatement(CONFIRM_POSTGRESQL)) {
         MetadataBudget.bound(statement);
         statement.setString(1, schema);
         statement.setString(2, name);
         try (var rows = statement.executeQuery()) {
            return rows.next() ? Confirmation.EXISTS : Confirmation.MISSING;
         }
      }
   }

   /**
    * StarRocks: the table is listed for the session's active roles in that database of the current catalog. SHOW TABLES
    * honours SET ROLE; information_schema.tables (3.3) also lists tables only an inactive role may read, so it is not
    * used. LIKE wildcards are escaped and the exact, case-sensitive name is matched here. An unqualified name (no
    * schema: StarRocks databases are JDBC catalogs) is checked in the session's current database.
    */
   static Confirmation confirmStarRocks(java.sql.Connection connection, String database, String name) throws java.sql.SQLException {
      try (var statement = connection.createStatement()) {
         MetadataBudget.bound(statement);
         if (database == null || database.isBlank()) {
            try (var current = statement.executeQuery("SELECT database()")) {
               database = current.next() ? current.getString(1) : null;
            }
            if (database == null || database.isBlank()) return Confirmation.UNKNOWN;
         }
         statement.setMaxRows(16);
         String like = name.replace("\\", "\\\\").replace("'", "''").replace("_", "\\_").replace("%", "\\%");
         try (var rows = statement.executeQuery("SHOW TABLES FROM `" + database.replace("`", "``") + "` LIKE '" + like + "'")) {
            while (rows.next()) if (name.equals(rows.getString(1))) return Confirmation.EXISTS;
            return Confirmation.MISSING;
         }
      }
   }

   private static void check(MetadataIndex index, String datasource, DBCExecutionContext context, String schema, String name,
         java.util.concurrent.CompletableFuture<Confirmation> result) {
      {
         var epoch = index.epoch(datasource);
         var permit = index.budget().acquire(datasource, false, true);
         if (permit == null) {
            result.complete(Confirmation.UNKNOWN);
            return;
         }
         boolean success = false;
         try (DBCSession session = context.openSession(new VoidProgressMonitor(), DBCExecutionPurpose.META, "SQL Ghost saved-name check")) {
            String dialect = session instanceof JDBCSession jdbc ? MetadataScope.dialect(jdbc.getMetaData().getDatabaseProductName()) : null;
            if (dialect == null) {
               result.complete(Confirmation.UNKNOWN);
               return;
            }
            java.sql.Connection connection = ((JDBCSession) session).getOriginal();
            Confirmation state = MetadataScope.STARROCKS.equals(dialect) ? confirmStarRocks(connection, schema, name)
               : confirmPostgres(connection, schema, name);
            // A confirmed saved name is live proof for the session that checked it, if verified to the same identity.
            if (state == Confirmation.EXISTS) index.loaded(epoch, connection,
               List.of(new MetadataStore.Name(HistoryCapture.catalogOf(context), schema, null, MetadataStore.Kind.TABLE, name)));
            success = true;
            result.complete(state);
         } catch (Exception | LinkageError failed) {
            result.complete(Confirmation.UNKNOWN);
         } finally {
            index.budget().finish(permit, success);
            result.complete(Confirmation.UNKNOWN);
         }
      }
   }

   @Override
   public void close() {
      this.cache.close();
      this.joins.close();
   }

   record Lookup(
      String connection,
      long context,
      String catalog,
      String schema,
      SqlCompletionContext.Relation relation,
      SqlCompletionContext.Name explicitSchema,
      String bucket,
      boolean quoted
   ) {
      /** Table lists of any bucket and the whole column list of a relation of plain names; never a fragment or a quoted name. */
      boolean persistable() {
         if (quoted || bucket.startsWith(JdbcNames.CONTAINS)) return false;
         return relation == null || bucket.isEmpty() && relation.table() != null && !relation.table().quoted()
            && (relation.schema() == null || !relation.schema().quoted()) && (relation.catalog() == null || !relation.catalog().quoted());
      }

      /** The saved form of the bucket: the relation of a column list is part of it ({@code \u0004cat\u0005schema\u0005table\u0004}). */
      String savedBucket() {
         if (relation == null) return bucket;
         return "\u0004" + (relation.catalog() == null ? "" : relation.catalog().text()) + "\u0005"
            + (relation.schema() == null ? "" : relation.schema().text()) + "\u0005" + relation.table().text() + "\u0004" + bucket;
      }
   }

   private record Request(MetadataSuggestions.Lookup lookup, DBCExecutionContext context, SqlCompletionContext.Target target) {
   }

   /** Saved-name results of one datasource are stale (an admission, opt-in change or reset). */
   void clearSaved(String datasource) {
      savedNames.keySet().removeIf(key -> key.datasource().equals(datasource));
   }

   void contextClosed(String connection, long context) {
      // Closing a script or shutting down is not a catalog change. Keep the shared source and disk hints.
      warmed.keySet().removeIf(key -> key.context() == context && java.util.Objects.equals(key.connection(), connection));
      cache.invalidate(key -> key.context() == context && java.util.Objects.equals(key.connection(), connection));
      seeded.removeIf(key -> key.context() == context && java.util.Objects.equals(key.connection(), connection));
      joins.invalidate(key -> key.context() == context && java.util.Objects.equals(key.connection(), connection));
   }

   void clear(String connection) { clear(connection, false); }

   /** With {@code keepSaved} the lists saved on disk stay: they seed again as stale hints, asked for again at the next lookup. */
   void clear(String connection, boolean keepSaved) {
      clearSaved(connection);
      warmed.keySet().removeIf(key -> java.util.Objects.equals(key.connection(), connection));
      synchronized (cache) {
         cache.invalidate(key -> java.util.Objects.equals(key.connection(), connection));
         var saved = store;
         if (saved != null && !keepSaved) saved.forget(connection);
         seeded.removeIf(scope -> java.util.Objects.equals(scope.connection(), connection));
      }
      joins.invalidate(key -> java.util.Objects.equals(key.connection(), connection));
   }

   record Result(List<String> suffixes, List<String> names, Runnable loadIfNeeded, boolean complete, List<String> saved) {
      Result(List<String> suffixes, List<String> names, Runnable loadIfNeeded, boolean complete) {
         this(suffixes, names, loadIfNeeded, complete, List.of());
      }
      Result(List<String> suffixes, List<String> names, Runnable loadIfNeeded) {
         this(suffixes, names, loadIfNeeded, false);
      }
   }
}
