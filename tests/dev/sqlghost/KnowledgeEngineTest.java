package dev.sqlghost;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.qm.QMExecutionHandler;

/** #158: the knowledge read contract and its publish barrier. No barrier() call and no sleep after an execution. */
public class KnowledgeEngineTest {
   private static final long NEVER = Long.MAX_VALUE;
   private static final String SQL_ID = org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect.INSTANCE.getDialectId();

   public static void main(String[] args) throws Exception {
      Path directory = Files.createTempDirectory("sqlghost-knowledge");
      try {
         Path journal = directory.resolve("prediction-history.tsv");
         var knowledge = open(journal);

         // Immediate: readable when executed() returns; no dialect still learns structure.
         knowledge.executed("a", "SELECT secret_col FROM t WHERE name = 'zed'", null, "c", "s");
         var scope = new KnowledgeEngine.Scope("a", SQL_ID, "c", "s");
         check(knowledge.published().isDone(), "not published on return");
         check(count(knowledge, scope) == 1, "not immediately learned");
         check(!knowledge.recentContinuations(scope, "SELECT").isEmpty(), "line history missing");
         check(knowledge.familiarity(scope, null, 0).executed().contains("secret_col"), "familiarity missing");
         check(count(knowledge, new KnowledgeEngine.Scope("b", SQL_ID, "c", "s")) == 0, "other connection");
         // Owner decision 2026-12-25: another schema of the same connection is a weak fallback for statements, only while
         // it has none of its own; lines, statement starts and words stay scoped (below).
         check(count(knowledge, new KnowledgeEngine.Scope("a", SQL_ID, "c", "other")) == 1, "other schema falls back");
         check(count(knowledge, new KnowledgeEngine.Scope("a", "other", "c", "other")) == 0, "other dialect");

         // #166: line history never crosses dialect, catalog or schema.
         for (var elsewhere : List.of(new KnowledgeEngine.Scope("a", SQL_ID, "c", "other"),
               new KnowledgeEngine.Scope("a", SQL_ID, "other", "s"), new KnowledgeEngine.Scope("a", "other", "c", "s"))) {
            check(knowledge.recentContinuations(elsewhere, "SELECT").isEmpty(), "continuation leaked to " + elsewhere);
            check(knowledge.lineMatches(elsewhere, "SELECT", true).isEmpty(), "line leaked to " + elsewhere);
            check(knowledge.statementStarts(elsewhere).isEmpty(), "statement start leaked to " + elsewhere);
            check(knowledge.familiarity(elsewhere, null, 0).executed().isEmpty(), "word leaked to " + elsewhere);
         }

         // #166: an unscoped row of an old file is kept in the file but offered in no scope; clearing removes all.
         var old = new HistoryFile(directory.resolve("learned-sql.tsv"));
         var writer = new SqlHistory();
         writer.remember("a", "SELECT legacy_col FROM t");
         old.write(writer.snapshot());
         var loaded = new SqlHistory();
         loaded.restore(old.read());
         var upgraded = new KnowledgeEngine(loaded, knowledge.index(), knowledge.graph(), knowledge.feedback());
         check(upgraded.recentContinuations(scope, "SELECT").isEmpty(), "unscoped row offered");
         check(loaded.snapshot().stream().anyMatch(row -> row.line().contains("legacy_col")), "unscoped row destroyed");
         loaded.remember("a", "SELECT scoped_col FROM t", SQL_ID, "c", "s");
         old.write(loaded.snapshot());
         var reloaded = new SqlHistory();
         reloaded.restore(old.read());
         check(!reloaded.recentContinuations(scope.lines(), "SELECT").isEmpty(), "scoped row lost on restart");
         reloaded.clear("a");
         check(reloaded.snapshot().isEmpty(), "clear kept rows");

         // #166: joins observed by execution survive a restart, a reconnect and apply once the tables are verified.
         var verified = List.of("orders", "items");
         String j = SchemaGraph.scope("j", "c", SQL_ID);
         knowledge.graph().verifyTables(j, "s", verified);
         knowledge.executed("j", "SELECT o.id FROM orders o JOIN items i ON o.id = i.order_id", null, "c", "s");
         var live = knowledge.graph().snapshot(j);
         check(!live.isEmpty(), "join not observed");
         knowledge.graph().invalidate("j");
         check(knowledge.graph().snapshot(j).isEmpty(), "edges kept for unverified tables");
         knowledge.graph().verifyTables(j, "s", verified);
         check(knowledge.graph().snapshot(j).equals(live), "join lost on reconnect");

         // #169: join evidence of one catalog or dialect is not read in another, live or reloaded.
         joinScopes(directory);

         // A full journal must not delay the next execution behind the batched rebuild.
         for (int i = 0; i < RankingConfig.MAX_HISTORY_PER_CONNECTION; i++) {
            knowledge.executed("full", "SELECT a FROM t" + i, null, "c", "s");
         }
         knowledge.executed("full", "UPDATE newest SET a = b", null, "c", "s");
         var full = new KnowledgeEngine.Scope("full", SQL_ID, "c", "s");
         check(!knowledge.statements(full, List.of("UPDATE"), "", NEVER).isEmpty(), "saturated journal delays learning");

         // Restart reload, after a write that was interrupted: a torn row and an orphan temporary file.
         close(knowledge);
         for (var row : new PredictionHistoryFile(journal).read()) check(!row.sql().contains("zed"), "literal kept without opt-in");
         Files.writeString(journal, "dG9ybg==\tc3Fs\ttorn", StandardOpenOption.APPEND);
         Files.writeString(directory.resolve("sql-ghost-orphan.tmp"), "partial");
         var restarted = open(journal);
         restarted.published().get(10, TimeUnit.SECONDS);
         check(count(restarted, scope) == 1, "lost on restart");
         restarted.graph().verifyTables(j, "s", verified);
         check(restarted.graph().snapshot(j).equals(live), "join lost on restart: " + restarted.graph().snapshot(j));
         check(restarted.feedback().clear("j"), "clear rejected");
         restarted.published().get(10, TimeUnit.SECONDS);
         restarted.graph().verifyTables(j, "s", verified);
         check(restarted.graph().snapshot(j).isEmpty(), "cleared join kept");

         // Clearing is covered by the same barrier and survives a restart.
         check(restarted.feedback().clear("a"), "clear rejected");
         restarted.published().get(10, TimeUnit.SECONDS);
         check(count(restarted, scope) == 0, "clear not published");
         close(restarted);
         var cleared = open(journal);
         cleared.published().get(10, TimeUnit.SECONDS);
         check(count(cleared, scope) == 0, "cleared knowledge returned");
         cleared.graph().verifyTables(j, "s", verified);
         check(cleared.graph().snapshot(j).isEmpty(), "cleared join returned");
         close(cleared);

         // The production execution handler: failed statements and recording off teach nothing.
         HistoryCapture.FEEDBACK.open(directory.resolve("handler.tsv"), error -> { throw new AssertionError(error); });
         var field = HistoryCapture.class.getDeclaredField("handler");
         field.setAccessible(true);
         var handler = (QMExecutionHandler) field.get(new HistoryCapture());
         var generic = new KnowledgeEngine.Scope("h", SQL_ID, "", "");
         GhostPreferences.STORE.setValue(GhostPreferences.RECORD, true);
         handler.handleStatementExecuteEnd(statement("h"), 0, new Exception("failed"));
         check(count(HistoryCapture.KNOWLEDGE, generic) == 0, "failed statement learned");
         GhostPreferences.STORE.setValue(GhostPreferences.RECORD, false);
         handler.handleStatementExecuteEnd(statement("h"), 0, null);
         check(count(HistoryCapture.KNOWLEDGE, generic) == 0, "learned with recording off");
         GhostPreferences.STORE.setValue(GhostPreferences.RECORD, true);
         handler.handleStatementExecuteEnd(statement("h"), 0, null);
         check(count(HistoryCapture.KNOWLEDGE, generic) == 1, "handler did not publish");
         close(HistoryCapture.KNOWLEDGE);
         System.out.println("Knowledge engine passed");
      } finally {
         try (var files = Files.list(directory)) {
            for (Path path : files.toList()) Files.delete(path);
         }
         Files.delete(directory);
      }
   }

   private static void joinScopes(Path directory) throws Exception {
      Path journal = directory.resolve("joins.tsv");
      var tables = List.of("orders", "items");
      String join = "SELECT o.id FROM orders o JOIN items i ON o.id = i.order_id";
      var own = new KnowledgeEngine.Scope("g", SQL_ID, "c1", "s");
      var others = List.of(new KnowledgeEngine.Scope("g", SQL_ID, "c2", "s"), new KnowledgeEngine.Scope("g", "other", "c1", "s"));
      // Journal rows without a catalog: kept, and read in no catalog.
      var legacy = new PredictionHistoryFile(journal);
      legacy.remember(new PredictionHistoryFile.Entry("g", SQL_ID, "old", join, 1, HistoryIndex.ObservationType.EXECUTION, null, "s"));
      legacy.write();
      for (boolean restarted : new boolean[] {false, true}) {
         var knowledge = open(journal);
         if (!restarted) knowledge.executed("g", join, null, "c1", "s");
         knowledge.published().get(10, TimeUnit.SECONDS);
         for (var scope : List.of(own, others.get(0), others.get(1), new KnowledgeEngine.Scope("g", SQL_ID, "", "s")))
            knowledge.graph().verifyTables(SchemaGraph.scope(scope.connection(), scope.catalog(), scope.dialect()), "s", tables);
         check(!knowledge.relations(own).edgeSet().isEmpty(), "own join not read, restarted " + restarted);
         for (var other : others) check(knowledge.relations(other).edgeSet().isEmpty(), "join read in " + other);
         check(knowledge.relations(new KnowledgeEngine.Scope("g", SQL_ID, "", "s")).edgeSet().isEmpty(), "join without a catalog read");
         knowledge.graph().invalidate("g");
         check(knowledge.relations(own).edgeSet().isEmpty(), "verification kept after disconnect");
         close(knowledge);
      }
      check(new PredictionHistoryFile(journal).read().stream().anyMatch(row -> row.id().equals("old")), "old evidence destroyed");
   }

   private static KnowledgeEngine open(Path journal) {
      var index = new HistoryIndex();
      var graph = new SchemaGraph();
      var feedback = new FeedbackCollector(index, graph);
      feedback.learnValues = false;
      feedback.open(journal, error -> { throw new AssertionError(error); });
      return new KnowledgeEngine(new SqlHistory(), index, graph, feedback);
   }

   private static void close(KnowledgeEngine knowledge) throws Exception {
      knowledge.feedback().close();
      check(knowledge.feedback().awaitClosed(30, TimeUnit.SECONDS), "feedback did not stop");
   }

   private static int count(KnowledgeEngine knowledge, KnowledgeEngine.Scope scope) {
      return knowledge.statements(scope, List.of("SELECT"), "", NEVER).size();
   }

   private static DBCStatement statement(String connection) {
      var source = stub(DBPDataSource.class, Map.of("getContainer", stub(DBPDataSourceContainer.class, Map.of("getId", connection))));
      var session = stub(DBCSession.class, Map.of("getPurpose", DBCExecutionPurpose.USER, "getDataSource", source));
      return stub(DBCStatement.class, Map.of("getSession", session, "getQueryString", "SELECT a FROM t"));
   }

   private static <T> T stub(Class<T> type, Map<String, Object> answers) {
      return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class[]{type},
         (proxy, method, args) -> answers.get(method.getName())));
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
