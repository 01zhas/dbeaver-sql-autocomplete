package dev.sqlghost;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.sql.SQLDialect;

/**
 * #158: one successful execution teaches the multiline continuation, per dialect. Recording goes through the production
 * execution handler (HistoryCapture.remember, so the "record history" preference applies); restart reloads both files.
 */
public class LearningMatrixTest {
   private static final List<String> DIALECTS = List.of("postgresql", "starrocks", "mysql", "sqlite", "acme_generic");
   private static final String SQL = """
      SELECT o.customer_id,
             sum(o.amount) AS total
      FROM sales.orders o
      WHERE o.status = 'paid'
        AND o.created_at >= '2026-01-01'
      GROUP BY o.customer_id
      ORDER BY total DESC
      LIMIT 100""";
   /** The next related prediction: typed prefix of the executed statement, and what the ghost must then reach. */
   private static final Map<String, String> CASES = Map.of(
      "SEL", "o.customer_id",
      SQL.substring(0, SQL.indexOf("WHERE")), "WHERE o.status");

   public static void main(String[] args) throws Exception {
      PredictionEngine.multiline = () -> true;
      Path directory = Files.createTempDirectory("sqlghost-matrix");
      try {
         var file = new HistoryFile(directory.resolve("learned-sql.tsv"));
         HistoryCapture.ENGINE.replayValues = () -> true;
         HistoryCapture.FEEDBACK.open(directory.resolve("prediction-history.tsv"), error -> { throw new AssertionError(error); });
         for (String dialect : DIALECTS) {
            String db = "db-" + dialect;
            GhostPreferences.STORE.setValue(GhostPreferences.RECORD, false);
            execute(db, dialect);
            nothing(HistoryCapture.ENGINE, db, dialect, "recording off");
            check(HistoryCapture.HISTORY.usedWords(SqlHistory.scope(db, dialect, "", "")).isEmpty(), dialect + ": line history written with recording off");

            GhostPreferences.STORE.setValue(GhostPreferences.RECORD, true);
            execute(db, dialect);
            learned(HistoryCapture.ENGINE, db, dialect, "one execution");
            nothing(HistoryCapture.ENGINE, "other-" + dialect, dialect, "other connection");

            execute("cleared-" + dialect, dialect);
            check(HistoryCapture.clearHistory("cleared-" + dialect), "clear rejected");
            HistoryCapture.FEEDBACK.barrier().get();
            nothing(HistoryCapture.ENGINE, "cleared-" + dialect, dialect, "cleared");
            check(HistoryCapture.HISTORY.usedWords(SqlHistory.scope("cleared-" + dialect, dialect, "", "")).isEmpty(), dialect + ": line history kept");
            learned(HistoryCapture.ENGINE, db, dialect, "after clearing another connection");
         }
         HistoryCapture.FEEDBACK.close();
         check(HistoryCapture.FEEDBACK.awaitClosed(10, java.util.concurrent.TimeUnit.SECONDS), "feedback did not stop");
         file.write(HistoryCapture.HISTORY.snapshot());

         try (var restarted = new Restarted(directory)) {
            for (String dialect : DIALECTS) {
               String db = "db-" + dialect;
               learned(restarted.engine, db, dialect, "restart");
               check(!restarted.lines.usedWords(SqlHistory.scope(db, dialect, "", "")).isEmpty(), dialect + ": line history lost");
               nothing(restarted.engine, "other-" + dialect, dialect, "other connection after restart");
               nothing(restarted.engine, "cleared-" + dialect, dialect, "cleared after restart");
               check(restarted.feedback.clear(db), "clear rejected");
               restarted.lines.clear(db);
               restarted.feedback.barrier().get();
               nothing(restarted.engine, db, dialect, "cleared the learned connection");
            }
         }
         try (var restarted = new Restarted(directory)) {
            for (String dialect : DIALECTS) nothing(restarted.engine, "db-" + dialect, dialect, "cleared, then restart");
         }
         System.out.println("Learning matrix passed: " + DIALECTS);
      } finally {
         try (var files = Files.list(directory)) {
            for (Path path : files.toList()) Files.delete(path);
         }
         Files.delete(directory);
      }
   }

   /** Fresh stores loaded from disk, saved on close. */
   private static final class Restarted implements AutoCloseable {
      final HistoryIndex index = new HistoryIndex();
      final FeedbackCollector feedback = new FeedbackCollector(index, new SchemaGraph());
      final SqlHistory lines = new SqlHistory();
      final PredictionEngine engine = new PredictionEngine(index);
      private final HistoryFile file;

      Restarted(Path directory) throws Exception {
         file = new HistoryFile(directory.resolve("learned-sql.tsv"));
         engine.replayValues = () -> true;
         feedback.open(directory.resolve("prediction-history.tsv"), error -> { throw new AssertionError(error); });
         lines.restore(file.read());
         feedback.barrier().get();
      }

      @Override public void close() throws Exception {
         feedback.close();
         check(feedback.awaitClosed(10, java.util.concurrent.TimeUnit.SECONDS), "feedback did not stop");
         file.write(lines.snapshot());
      }
   }

   private static <T> T stub(Class<T> type, Map<String, Object> answers, Object delegate) {
      return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class[]{type}, (proxy, method, args) ->
         answers.containsKey(method.getName()) ? answers.get(method.getName())
            : delegate != null ? method.invoke(delegate, args) : null));
   }

   private static void execute(String connection, String dialect) throws Exception {
      var source = stub(DBPDataSource.class, Map.of(
         "getContainer", stub(DBPDataSourceContainer.class, Map.of("getId", connection), null),
         "getSQLDialect", stub(SQLDialect.class, Map.of("getDialectId", dialect), BasicSQLDialect.INSTANCE)), null);
      var session = stub(DBCSession.class, Map.of("getPurpose", DBCExecutionPurpose.USER, "getDataSource", source), null);
      var statement = stub(DBCStatement.class, Map.of("getSession", session, "getQueryString", SQL), null);
      var remember = HistoryCapture.class.getDeclaredMethod("remember", DBCStatement.class);
      remember.setAccessible(true);
      remember.invoke(null, statement);
      HistoryCapture.FEEDBACK.barrier().get();
   }

   private static String ghost(PredictionEngine engine, String connection, String dialect, String typed) {
      var statement = PredictionPipeline.statement(typed, typed.length(), true, 0, BasicSQLDialect.INSTANCE);
      var analysis = SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), false);
      var target = analysis.target();
      var response = PredictionPipeline.predict(new PredictionPipeline.Request(connection, dialect, "", "", statement.sql(),
         statement.cursor(), statement.completeStart(), "0", analysis, names(target), target != null, null, List.of(),
         new DatabaseCapabilities.Snapshot(dialect, dialect.equals("starrocks") ? "3.5.8" : "", "", List.of(), List.of(), true),
         other -> new MetadataSuggestions.Result(List.of(), names(other), null, true),
         SchemaGraph.asGraph(Map.of()), engine, null, System.nanoTime() + 5_000_000_000L, false,
         System.currentTimeMillis(), 0, 0, 0));
      return response.result().insertionText();
   }

   private static List<String> names(SqlCompletionContext.Target target) {
      if (target == null) return List.of();
      if (target.tableSearch()) return List.of("orders");
      return List.of("customer_id", "amount", "status", "created_at");
   }

   private static void learned(PredictionEngine engine, String connection, String dialect, String phase) {
      CASES.forEach((typed, expected) -> {
         String ghost = ghost(engine, connection, dialect, typed);
         String seen = dialect + " | " + phase + " | typed=" + typed.replace("\n", "\\n") + " | ghost=" + ghost.replace("\n", "\\n");
         if (Boolean.getBoolean("sqlghost.show")) System.out.println(seen);
         check(SQL.startsWith(ghost, typed.length()) && ghost.contains(expected), seen);
      });
   }

   /** None of the statement's own names or values may be offered. */
   private static void nothing(PredictionEngine engine, String connection, String dialect, String phase) {
      CASES.forEach((typed, expected) -> {
         String ghost = ghost(engine, connection, dialect, typed);
         check(!ghost.contains(expected) && !ghost.contains("paid") && !ghost.contains("total"),
            dialect + " | " + phase + " | typed=" + typed.replace("\n", "\\n") + " | leaked=" + ghost.replace("\n", "\\n"));
      });
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }
}
