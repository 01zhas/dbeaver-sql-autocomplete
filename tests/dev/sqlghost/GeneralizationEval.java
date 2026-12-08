package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;

/**
 * #158: what one learned statement is worth, measured apart for memorization, generalization, composition, persistence
 * and adaptation. Synthetic schema, headless sequence sources only (no list, no editor). A greedy writer accepts every
 * ghost that matches the statement it means to write and types otherwise; every other ghost is a wrong offer. Run with
 * {@code ./test.sh fast GeneralizationEval}; {@code -Dsqlghost.show=true} prints every miss.
 */
public class GeneralizationEval {
   private static final Map<String, List<String>> TABLES = new TreeMap<>(Map.of(
      "orders", List.of("id", "customer_id", "amount", "status", "created_at", "region"),
      "refunds", List.of("id", "customer_id", "amount", "status", "created_at"),
      "shipments", List.of("id", "carrier_id", "weight", "state", "shipped_at"),
      "customers", List.of("id", "name", "segment"),
      "sessions", List.of("id", "customer_id", "created_at", "channel"),
      "visits", List.of("id", "customer_id", "created_at", "page")));

   private static final String REPORT = "SELECT o.customer_id, sum(o.amount) AS total FROM sales.orders o "
      + "WHERE o.status = 'paid' AND o.created_at >= '2026-01-01' GROUP BY o.customer_id ORDER BY total DESC LIMIT 100";
   private static final String JOIN = "SELECT c.name, count(*) AS n FROM sales.customers c "
      + "JOIN sales.orders o ON o.customer_id = c.id GROUP BY c.name ORDER BY n DESC";
   private static final String WINDOW = "SELECT s.id, row_number() OVER (PARTITION BY s.customer_id ORDER BY s.created_at DESC) AS rn "
      + "FROM sales.sessions s";

   /** Same structure, other alias, table or columns. */
   private static final Map<String, List<String>> TARGETS = new java.util.LinkedHashMap<>();
   static {
      TARGETS.put("memorization", List.of(REPORT, JOIN, WINDOW));
      TARGETS.put("other alias", List.of(REPORT.replace("o.", "ord.").replace("orders o ", "orders ord "),
         WINDOW.replaceAll("\\bs\\.", "se.").replace("sessions s", "sessions se")));
      TARGETS.put("other table, same columns", List.of(REPORT.replace("o.", "r.").replace("orders o ", "refunds r "),
         WINDOW.replaceAll("\\bs\\.", "v.").replace("sessions s", "visits v")));
      TARGETS.put("other table, other columns", List.of("SELECT h.carrier_id, sum(h.weight) AS total FROM sales.shipments h "
         + "WHERE h.state = 'sent' AND h.shipped_at >= '2026-01-01' GROUP BY h.carrier_id ORDER BY total DESC LIMIT 100"));
      TARGETS.put("composition", List.of("SELECT o.customer_id, sum(o.amount) AS total FROM sales.orders o "
         + "JOIN sales.customers c ON o.customer_id = c.id GROUP BY o.customer_id ORDER BY total DESC LIMIT 100",
         "SELECT c.name, count(*) AS n FROM sales.customers c WHERE c.segment = 'a' GROUP BY c.name ORDER BY n DESC"));
   }

   private static final class Stores implements AutoCloseable {
      final HistoryIndex index = new HistoryIndex();
      final FeedbackCollector feedback = new FeedbackCollector(index, new SchemaGraph());
      final KnowledgeEngine knowledge = new KnowledgeEngine(new SqlHistory(), index, new SchemaGraph(), feedback);
      final PredictionEngine engine = new PredictionEngine(index);

      Stores(Path journal) {
         feedback.open(journal, error -> { throw new AssertionError(error); });
         feedback.published().join();
      }

      void execute(String sql) { knowledge.executed("db", sql, BasicSQLDialect.INSTANCE, "", "sales"); }

      @Override public void close() throws Exception {
         feedback.close();
         if (!feedback.awaitClosed(30, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("feedback did not stop");
      }
   }

   public static void main(String[] args) throws Exception {
      Path directory = Files.createTempDirectory("sqlghost-generalization");
      try {
         System.out.println("condition                      executions  saved/typed      offers  wrong  misses by mechanism");
         for (int executions : new int[]{1, 2}) {
            Path journal = directory.resolve("journal-" + executions + ".tsv");
            try (var stores = new Stores(journal)) {
               for (int i = 0; i < executions; i++) for (String sql : List.of(REPORT, JOIN, WINDOW)) stores.execute(sql);
               for (var target : TARGETS.entrySet()) report(stores, target.getKey(), executions, target.getValue());
            }
            try (var restarted = new Stores(journal)) {
               report(restarted, "restart, memorization", executions, TARGETS.get("memorization"));
               report(restarted, "restart, other alias", executions, TARGETS.get("other alias"));
            }
         }
         // Adaptation: after one execution of the old filter, how soon the changed one is offered after WHERE.
         String changed = REPORT.replace("o.status = 'paid'", "o.region = 'north'");
         try (var stores = new Stores(directory.resolve("adapt.tsv"))) {
            stores.execute(REPORT);
            for (int executions = 0; executions <= 3; executions++) {
               if (executions > 0) { Thread.sleep(5); stores.execute(changed); }
               String typed = REPORT.substring(0, REPORT.indexOf("o.status"));
               System.out.println("adaptation after " + executions + " changed executions: [" + ghost(stores, typed) + "]");
            }
         }
      } finally {
         try (var files = Files.list(directory)) {
            for (Path path : files.toList()) Files.delete(path);
         }
         Files.delete(directory);
      }
   }

   private static void report(Stores stores, String condition, int executions, List<String> statements) {
      int saved = 0, length = 0, offers = 0, wrong = 0;
      var misses = new TreeMap<String, Integer>();
      for (String sql : statements) {
         int position = 3;
         length += sql.length() - position;
         while (position < sql.length()) {
            String typed = sql.substring(0, position), ghost = ghost(stores, typed);
            if (!ghost.isEmpty() && sql.startsWith(ghost, position)) {
               offers++;
               saved += ghost.length() - 1;
               position += ghost.length();
               continue;
            }
            String why = !ghost.isEmpty() ? "wrong" : mechanism(stores, typed);
            if (!ghost.isEmpty()) wrong++;
            // A miss is counted once per word, at the position before it.
            if (typed.endsWith(" ") || typed.endsWith(".")) {
               misses.merge(why, 1, Integer::sum);
               if (Boolean.getBoolean("sqlghost.show"))
                  System.out.println("  " + condition + " | " + why + " | " + typed + " [" + ghost + "]");
            } else if (!ghost.isEmpty() && Boolean.getBoolean("sqlghost.show")) {
               System.out.println("  " + condition + " | wrong | " + typed + " [" + ghost + "]");
            }
            position++;
         }
      }
      System.out.printf(Locale.ROOT, "%-30s %10d  %4d/%-4d (%2d%%)  %6d  %5d  %s%n", condition, executions, saved, length,
         100 * saved / length, offers, wrong, misses);
   }

   /** Why history stayed silent: no remembered statement starts like this, or one does and was not replayed. */
   private static String mechanism(Stores stores, String typed) {
      var context = PredictionEngine.scopedContext("db", dialect(), "", "sales", typed, typed.length(), "0");
      if (context == null) return "no context";
      var scope = new KnowledgeEngine.Scope("db", dialect(), "", "sales");
      if (!stores.knowledge.statements(scope, context.tokens(), context.partialToken(), Long.MAX_VALUE).isEmpty())
         return "exact prefix known, not replayed";
      var templates = stores.knowledge.templates(scope, context.normalizedTokens(), context.partialToken(), Long.MAX_VALUE);
      if (templates.isEmpty()) return "prefix never executed";
      return templates.getFirst().observations() < 2 ? "template seen once" : "template not bound";
   }

   private static String dialect() { return BasicSQLDialect.INSTANCE.getDialectId(); }

   private static String ghost(Stores stores, String typed) {
      var statement = PredictionPipeline.statement(typed, typed.length(), true, 0, BasicSQLDialect.INSTANCE);
      if (statement == null) return "";
      var analysis = SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), false);
      if (analysis == null) return "";
      var target = analysis.target();
      return PredictionPipeline.predict(new PredictionPipeline.Request("db", dialect(), "", "sales", statement.sql(),
         statement.cursor(), statement.completeStart(), "0", analysis, names(target), target != null, null, List.of(),
         new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "", List.of(), List.of(), true),
         other -> new MetadataSuggestions.Result(List.of(), names(other), null, true),
         SchemaGraph.asGraph(Map.of()), stores.engine, null, System.nanoTime() + 5_000_000_000L, false,
         System.currentTimeMillis(), 0, 0, 0)).result().insertionText();
   }

   private static List<String> names(SqlCompletionContext.Target target) {
      if (target == null) return List.of();
      if (target.tableSearch()) return List.copyOf(TABLES.keySet());
      if (target.relation() == null) return List.of();
      return TABLES.getOrDefault(target.relation().table().key().toLowerCase(Locale.ROOT), List.of());
   }
}
