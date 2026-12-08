package dev.sqlghost;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** #157: learned lines, statements and join evidence of one database user or role are not read by another. */
public class PrincipalIsolationTest {
   private static final String DS = "principals", SQL = "SELECT * FROM orders JOIN clients ON orders.client = clients.id";

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   public static void main(String[] args) throws Exception {
      var lines = new SqlHistory();
      var index = new HistoryIndex();
      var graph = new SchemaGraph();
      var feedback = new FeedbackCollector(index, graph);
      var knowledge = new KnowledgeEngine(lines, index, graph, feedback);
      var scope = new KnowledgeEngine.Scope(DS, org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect.INSTANCE.getDialectId(), "shop", "public");
      Object session = new Object();

      // Learned before any principal is known (an existing history file).
      learn(knowledge, "SELECT * FROM legacy");
      Principals.use(DS, session, "alice", null);
      check(seen(knowledge, scope, "legacy"), "knowledge learned before the upgrade is lost for the datasource's login");

      learn(knowledge, SQL);
      graph.verifyTables(DS, "public", List.of("orders", "clients"));
      check(seen(knowledge, scope, "orders"), "own knowledge");
      check(knowledge.relations(DS).edgeSet().size() > 0, "own join evidence");

      for (String[] change : new String[][] {{"SET ROLE auditor", "RESET ROLE"}, {"/* x */ SET SESSION ROLE 'auditor';", "SET ROLE NONE"},
            {"SET SESSION AUTHORIZATION bob", "RESET SESSION AUTHORIZATION"}, {"EXECUTE AS bob WITH NO REVERT", "DISCARD ALL"}}) {
         Principals.executed(session, change[0]);
         Principals.use(DS, session, "alice", null);
         check(!seen(knowledge, scope, "orders") && !seen(knowledge, scope, "legacy"), "read after " + change[0]);
         graph.verifyTables(DS, "public", List.of("orders", "clients"));
         check(knowledge.relations(DS).edgeSet().isEmpty(), "join evidence read after " + change[0]);
         Principals.executed(session, change[1]);
         Principals.use(DS, session, "alice", null);
         check(seen(knowledge, scope, "orders"), "not restored by " + change[1]);
      }

      // Another configured login of the same datasource, and a role configured on the connection.
      for (String[] other : new String[][] {{"bob", null}, {"alice", "auditor"}}) {
         Principals.use(DS, new Object(), other[0], other[1]);
         check(!seen(knowledge, scope, "orders"), "read by " + other[0] + " " + other[1]);
      }
      learn(knowledge, "SELECT * FROM secrets");
      Principals.use(DS, session, "alice", null);
      check(!seen(knowledge, scope, "secrets"), "the login read what a role learned");

      // A SET ROLE belongs to its session only, and ends with it.
      Principals.executed(session, "SET LOCAL ROLE auditor");
      Principals.use(DS, new Object(), "alice", null);
      check(seen(knowledge, scope, "orders"), "another session inherited the role");
      Principals.reset(session);
      Principals.use(DS, session, "alice", null);
      check(seen(knowledge, scope, "orders"), "a reopened session kept the role");

      knowledge.graph().clear(DS);
      Principals.use(DS, new Object(), "bob", null);
      check(knowledge.relations(DS).edgeSet().isEmpty(), "clear left another principal's graph");
      feedback.close();
      check(feedback.awaitClosed(5, TimeUnit.SECONDS), "worker did not stop");
      System.out.println("Principal knowledge isolation passed");
   }

   private static void learn(KnowledgeEngine knowledge, String sql) throws Exception {
      knowledge.executed(DS, sql, null, "shop", "public");
      knowledge.published().get(5, TimeUnit.SECONDS);
   }

   private static boolean seen(KnowledgeEngine knowledge, KnowledgeEngine.Scope scope, String table) {
      boolean line = !knowledge.lineMatches(scope, "SELECT * FROM " + table.substring(0, 3), false).isEmpty();
      boolean statement = knowledge.statements(scope, List.of("SELECT", "*", "FROM"), table, Long.MAX_VALUE).size() > 0;
      if (line != statement) throw new AssertionError("line history and statement history disagree for " + table);
      return line;
   }
}
