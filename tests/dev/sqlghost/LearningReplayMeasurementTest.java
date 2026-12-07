package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;

/**
 * 4.0 measurement: how much of a repeated multiline analytical statement replays inline after 0, 1, 2 and 5 successful
 * executions, before and after a restart of both history stores. A scripted user accepts every correct ghost and types
 * one token otherwise; metadata is warm and complete. {@code -Dsqlghost.stops=true} prints where nothing was accepted.
 * Floors are asserted so that a learning regression fails; the printed numbers are the measurement.
 */
public class LearningReplayMeasurementTest {
   private static final Map<String, List<String>> TABLES = Map.of(
      "orders", List.of("customer_id", "amount", "status", "created_at", "order_id", "region"),
      "credit_report", List.of("report_id", "update_date", "payload_body", "payload_status", "response_body"));

   private static final Map<String, String> STATEMENTS = new java.util.LinkedHashMap<>();
   static {
      STATEMENTS.put("aggregate", """
         SELECT o.customer_id,
                sum(o.amount) AS total
         FROM sales.orders o
         WHERE o.status = 'paid'
           AND o.created_at >= '2026-01-01'
         GROUP BY o.customer_id
         ORDER BY total DESC
         LIMIT 100""");
      STATEMENTS.put("json-report", """
         SELECT r.report_id,
                get_json_string(r.payload_body, '$.status') AS parsed_status,
                r.update_date
         FROM appgwx.credit_report r
         WHERE r.update_date >= curdate() - INTERVAL 1 DAY
           AND lower(r.payload_status) LIKE '%ok%'
         ORDER BY r.update_date DESC""");
      STATEMENTS.put("cte-window", """
         WITH ranked AS (
           SELECT o.order_id, o.customer_id,
                  row_number() OVER (PARTITION BY o.customer_id ORDER BY o.created_at DESC) AS rn
           FROM sales.orders o
         )
         SELECT ranked.order_id, ranked.customer_id
         FROM ranked
         WHERE ranked.rn = 1""");
   }

   /** The two production stores, opened and closed as HistoryCapture does. */
   private static final class Stores implements AutoCloseable {
      final HistoryIndex index = new HistoryIndex();
      final FeedbackCollector feedback = new FeedbackCollector(index, new SchemaGraph());
      final SqlHistory lines = new SqlHistory();
      final PredictionEngine engine = new PredictionEngine(index);
      private final HistoryFile file;

      Stores(Path directory) throws Exception {
         file = new HistoryFile(directory.resolve("learned-sql.tsv"));
         engine.replayValues = () -> true;
         feedback.open(directory.resolve("prediction-history.tsv"), error -> { throw new AssertionError(error); });
         lines.restore(file.read());
         feedback.barrier().get();
      }

      void execute(String sql) throws Exception {
         lines.remember("db", sql, "mysql", "", "sales");
         check(feedback.confirmed(null, "db", "mysql", "", "sales", sql, HistoryIndex.ObservationType.EXECUTION), "rejected");
         feedback.barrier().get();
      }

      @Override public void close() throws Exception {
         feedback.close();
         check(feedback.awaitClosed(10, TimeUnit.SECONDS), "feedback did not stop");
         file.write(lines.snapshot());
      }
   }

   private static PredictionPipeline.Response predict(Stores stores, String typed) {
      var statement = PredictionPipeline.statement(typed, typed.length(), true, 0, BasicSQLDialect.INSTANCE);
      if (statement == null) return null;
      var analysis = SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), false);
      if (analysis == null) return null;
      var target = analysis.target();
      return PredictionPipeline.predict(new PredictionPipeline.Request("db", "mysql", "", "sales", statement.sql(),
         statement.cursor(), statement.completeStart(), "0", analysis, names(target), target != null, null, List.of(),
         new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "", List.of(), List.of(), true),
         other -> new MetadataSuggestions.Result(List.of(), names(other), null, true),
         SchemaGraph.asGraph(Map.of()), stores.engine, null, System.nanoTime() + 5_000_000_000L, false,
         System.currentTimeMillis(), 0, 0, 0));
   }

   private static List<String> names(SqlCompletionContext.Target target) {
      if (target == null) return List.of();
      if (target.tableSearch()) return List.copyOf(TABLES.keySet());
      if (target.relation() == null) return List.of();
      return TABLES.getOrDefault(target.relation().table().text().toLowerCase(Locale.ROOT), List.of());
   }

   record Walk(int accepted, int acceptedChars, int wrong, int respelled, int multiline, String first, List<String> stops) {}

   private static Walk walk(Stores stores, String sql) {
      int position = 3, accepted = 0, characters = 0, wrong = 0, respelled = 0, multiline = 0;
      var stops = new ArrayList<String>();
      var first = predict(stores, sql.substring(0, position));
      while (position < sql.length()) {
         var response = predict(stores, sql.substring(0, position));
         String ghost = response == null ? "" : response.result().insertionText();
         if (!ghost.isEmpty() && sql.startsWith(ghost, position)) {
            accepted++;
            characters += ghost.length();
            if (ghost.contains("\n")) multiline++;
            position += ghost.length();
            continue;
         }
         // A ghost differing only in letter case or spacing is a spelling difference, anything else is wrong.
         boolean spelling = !ghost.isEmpty() && squeezed(sql.substring(position)).startsWith(squeezed(ghost));
         if (!ghost.isEmpty() && !spelling) wrong++;
         else if (spelling) respelled++;
         // Otherwise the user types: first the gap before the next token (a new refresh), then the token.
         int next = sql.length();
         for (var token : HistoryIndex.tokenize(sql)) if (token.end() > position) {
            next = token.start() > position ? token.start() : token.end();
            break;
         }
         stops.add((sql.substring(Math.max(0, position - 24), position) + "|" + sql.substring(position, next)
            + (ghost.isEmpty() ? "" : (spelling ? "  [respelled: " : "  [wrong: ") + ghost + "]")).replace("\n", "\\n"));
         position = next;
      }
      return new Walk(accepted, characters, wrong, respelled, multiline,
         first == null ? "" : (first.source() + " " + first.result().insertionText()).replace("\n", "\\n"), stops);
   }

   private static String squeezed(String text) {
      return text.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
   }

   private static Walk report(String name, String phase, String sql, Stores stores) {
      var walk = walk(stores, sql);
      System.out.printf(Locale.ROOT, "%s | %s | accepted=%d (multiline %d) chars=%d/%d wrong=%d respelled=%d lineStore=%d | after 3 chars: %s%n",
         name, phase, walk.accepted(), walk.multiline(), walk.acceptedChars(), sql.length() - 3, walk.wrong(), walk.respelled(),
         stores.lines.snapshot().size(), walk.first());
      if (Boolean.getBoolean("sqlghost.stops")) walk.stops().forEach(stop -> System.out.println("    stop: " + stop));
      return walk;
   }

   public static void main(String[] args) throws Exception {
      PredictionEngine.multiline = () -> true;
      for (var statement : STATEMENTS.entrySet()) {
         String name = statement.getKey(), sql = statement.getValue();
         Path directory = Files.createTempDirectory("sqlghost-learning");
         try {
            int executed = 0;
            Walk warm, cold = null;
            for (int count : new int[]{0, 1, 2, 5}) {
               try (var stores = new Stores(directory)) {
                  while (executed < count) { stores.execute(sql); executed++; }
                  warm = report(name, "runs=" + count, sql, stores);
               }
               try (var stores = new Stores(directory)) {
                  var restarted = report(name, "runs=" + count + " restarted", sql, stores);
                  check(restarted.acceptedChars() == warm.acceptedChars(), name + ": restart changed replay at " + count);
               }
               if (count == 0) cold = warm;
               else check(warm.acceptedChars() >= (name.equals("json-report") ? 235 : name.equals("aggregate") ? 179 : 236)
                  && warm.wrong() == 0, name + ": replay lost reach after " + count);
            }
         } finally {
            try (var files = Files.list(directory)) {
               for (Path file : files.toList()) Files.delete(file);
            }
            Files.delete(directory);
         }
      }
      // A statement over twice the editor window is not learned at all (FeedbackCollector.confirmed).
      Path directory = Files.createTempDirectory("sqlghost-learning");
      try (var stores = new Stores(directory)) {
         String huge = "SELECT " + "o.amount, ".repeat(900) + "o.status FROM sales.orders o";
         check(!stores.feedback.confirmed(null, "db", "mysql", "", "sales", huge, HistoryIndex.ObservationType.EXECUTION),
            huge.length() + " characters are now learned: update the 4.0 measurement notes");
         System.out.println("statement of " + huge.length() + " characters: rejected");
      }
      safety();
      System.out.println("Learning replay measurement passed");
   }

   /** #155 spelling; #156 reach never adds a literal without opt-in, an unverified function or an unknown table. */
   private static void safety() throws Exception {
      Path directory = Files.createTempDirectory("sqlghost-learning");
      try (var stores = new Stores(directory)) {
         stores.execute("SELECT o.amount, Sum(o.amount) As total FROM sales.orders o");
         String spelled = ghost(stores, "SELECT o.amount, ");
         check(spelled.startsWith("Sum(o.amount) As total"), "spelling: " + spelled);
         stores.execute("SELECT udf_secret(o.amount) FROM sales.orders o");
         check(!ghost(stores, "SELECT udf").contains("udf_secret"), "unverified function replayed");
         stores.execute("SELECT o.region FROM sales.dropped_table o");
         check(!ghost(stores, "SELECT o.region FROM ").contains("dropped_table"), "unknown table replayed");
         stores.engine.replayValues = () -> false;
         stores.execute("SELECT o.status FROM sales.orders o WHERE lower(o.status) LIKE '%private%' LIMIT 4321");
         String ghost = ghost(stores, "SELECT o.status FROM sales.orders o WHERE ");
         check(ghost.contains("LIKE") && !ghost.contains("private") && !ghost.contains("4321"), "literal replayed: " + ghost);
         check(!ghost(stores, "SELECT o.status FROM sales.orders o WHERE lower(o.status) LIKE 'x' LIMIT ").contains("4321"),
            "row count replayed without opt-in");
      } finally {
         try (var files = Files.list(directory)) {
            for (Path file : files.toList()) Files.delete(file);
         }
         Files.delete(directory);
      }
   }

   private static String ghost(Stores stores, String typed) {
      var response = predict(stores, typed);
      return response == null ? "" : response.result().insertionText();
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }
}
