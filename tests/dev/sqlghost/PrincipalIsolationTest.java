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
      graph.verifyTables(SchemaGraph.scope(DS, scope.catalog(), scope.dialect()), "public", List.of("orders", "clients"));
      check(seen(knowledge, scope, "orders"), "own knowledge");
      check(knowledge.relations(scope).edgeSet().size() > 0, "own join evidence");

      for (String[] change : new String[][] {{"SET ROLE auditor", "RESET ROLE"}, {"/* x */ SET SESSION ROLE 'auditor';", "SET ROLE NONE"},
            {"SET SESSION AUTHORIZATION bob", "RESET SESSION AUTHORIZATION"}, {"EXECUTE AS bob WITH NO REVERT", "DISCARD ALL"}}) {
         Principals.executed(session, change[0]);
         Principals.use(DS, session, "alice", null);
         check(!seen(knowledge, scope, "orders") && !seen(knowledge, scope, "legacy"), "read after " + change[0]);
         graph.verifyTables(SchemaGraph.scope(DS, scope.catalog(), scope.dialect()), "public", List.of("orders", "clients"));
         check(knowledge.relations(scope).edgeSet().isEmpty(), "join evidence read after " + change[0]);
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
      check(knowledge.relations(scope).edgeSet().isEmpty(), "clear left another principal's graph");
      roleGaps(knowledge, scope);
      sessionScope(knowledge, scope);
      twoEditors(knowledge, scope);
      feedback.close();
      check(feedback.awaitClosed(5, TimeUnit.SECONDS), "worker did not stop");
      System.out.println("Principal knowledge isolation passed");
   }

   /** #170: transaction ends, hidden role changes, initialisation SQL and work off the editor's thread. */
   private static void roleGaps(KnowledgeEngine knowledge, KnowledgeEngine.Scope scope) throws Exception {
      Principals.use(DS, new Object(), "alice", null);
      learn(knowledge, "SELECT * FROM mine");
      Object session = new Object();
      // SET LOCAL ROLE ends with the transaction, through DBeaver's buttons or typed.
      Principals.executed(session, "SET LOCAL ROLE auditor", () -> false);
      check(!mine(knowledge, scope, session), "SET LOCAL ROLE not followed");
      Principals.committed(session);
      check(mine(knowledge, scope, session), "SET LOCAL ROLE outlived the commit");
      Principals.executed(session, "BEGIN");
      Principals.executed(session, "SET LOCAL ROLE auditor");
      Principals.executed(session, "COMMIT");
      check(mine(knowledge, scope, session), "SET LOCAL ROLE outlived a typed COMMIT");
      Principals.executed(session, "SET LOCAL ROLE auditor", () -> false);
      Principals.rolledBack(session, false);
      check(mine(knowledge, scope, session), "SET LOCAL ROLE outlived the rollback");
      Principals.executed(session, "SET LOCAL ROLE auditor"); // autocommit: no effect in the database
      check(mine(knowledge, scope, session), "SET LOCAL ROLE outside a transaction");

      // Whether a rollback undoes a session switch depends on the database: unknown, neither read nor stored.
      Principals.executed(session, "SET ROLE auditor");
      Principals.executed(session, "BEGIN");
      Principals.executed(session, "RESET ROLE");
      Principals.executed(session, "ROLLBACK");
      unknown(knowledge, scope, session, "undone_reset");
      Principals.executed(session, "RESET ROLE");
      check(mine(knowledge, scope, session), "RESET ROLE after an unknown role");
      Principals.executed(session, "SET ROLE auditor", () -> false);
      Principals.rolledBack(session, false);
      unknown(knowledge, scope, session, "undone_set");
      Principals.executed(session, "RESET ROLE");
      Principals.executed(session, "SET ROLE auditor", () -> false);
      Principals.rolledBack(session, true);
      unknown(knowledge, scope, session, "savepoint");
      Principals.reset(session);
      Principals.executed(session, "SET ROLE auditor", () -> false);
      Principals.failed(session);
      Principals.committed(session); // PostgreSQL rolls an aborted transaction back
      unknown(knowledge, scope, session, "aborted");
      Principals.reset(session);
      Principals.executed(session, "SET ROLE auditor", () -> false);
      Principals.committed(session);
      Principals.rolledBack(session, false);
      check(!mine(knowledge, scope, session), "a committed role was lost");

      // Role changes written in the statement itself.
      for (String hidden : new String[] {"SELECT set_config('role', 'auditor', false)",
            "DO $$ BEGIN SET ROLE auditor; END $$", "SELECT pg_catalog.set_config('session_authorization','bob',false)"}) {
         Principals.reset(session);
         Principals.executed(session, hidden);
         unknown(knowledge, scope, session, "hidden");
      }
      Principals.reset(session);
      Principals.executed(session, "SET role TO none");
      check(mine(knowledge, scope, session), "SET role TO none");

      // Initialisation SQL and the configured role of the connection.
      Object fresh = new Object();
      Principals.use(DS, fresh, "alice", null, List.of("SET search_path = shop", "SET ROLE auditor"), false);
      check(!seen(knowledge, scope, "mine"), "initialisation SQL role not followed");
      Principals.executed(fresh, "RESET ROLE");
      Principals.use(DS, fresh, "alice", null, List.of("SET ROLE auditor"), false);
      check(seen(knowledge, scope, "mine"), "RESET ROLE after initialisation SQL");
      Principals.use(DS, new Object(), "alice", null, List.of("SET ROLE auditor"), true);
      check(Principals.unknown(Principals.suffix(DS)), "an ignorable initialisation role is not certain");
      Principals.use(DS, fresh, "alice", "auditor");
      check(seen(knowledge, scope, "mine"), "RESET ROLE leaves a configured role");

      // Work for one session is not moved by what another editor of the datasource selects meanwhile.
      Principals.use(DS, new Object(), "alice", null);
      String login = Principals.suffix(DS);
      Principals.use(DS, new Object(), "bob", null);
      Principals.pinned(DS, login, () -> check(seen(knowledge, scope, "mine"), "pinned principal"));
      check(!seen(knowledge, scope, "mine"), "the pin outlived its work");
   }

   /** #157, #170: REVERT, procedures, batches, and join evidence of a role that cannot be told. */
   private static void sessionScope(KnowledgeEngine knowledge, KnowledgeEngine.Scope scope) throws Exception {
      Object session = new Object();
      Principals.executed(session, "EXECUTE AS USER = 'bob'");
      Principals.executed(session, "REVERT");
      check(mine(knowledge, scope, session), "REVERT not followed");
      Principals.executed(session, "EXECUTE AS USER = 'bob'; EXECUTE AS USER = 'carol'");
      Principals.executed(session, "REVERT");
      unknown(knowledge, scope, session, "nested");
      Principals.reset(session);
      Principals.executed(session, "CALL change_role()");
      unknown(knowledge, scope, session, "procedure");
      Principals.reset(session);
      // The body of a definition was not run.
      Principals.executed(session, "CREATE PROCEDURE p() BEGIN SELECT 1; SET ROLE auditor; END");
      check(mine(knowledge, scope, session), "a definition switched the role");
      check(Principals.executed(session, "SELECT set_config('role', 'auditor', false)", () -> true), "set_config not reported");
      check(!Principals.executed(new Object(), "SELECT 1", () -> true), "a query reported as an identity change");
      // Two roles that cannot be told share no join evidence.
      var graph = knowledge.graph();
      String joins = SchemaGraph.scope(DS, scope.catalog(), scope.dialect());
      Principals.executed(session, "SELECT set_config('role', 'auditor', false)");
      Principals.use(DS, session, "alice", null);
      graph.verifyTables(joins, "public", List.of("orders", "clients"));
      graph.foreignKey(joins, "public.orders", "public.clients");
      Object other = new Object();
      Principals.executed(other, "SELECT set_config('role', 'manager', false)");
      Principals.use(DS, other, "alice", null);
      check(graph.snapshot(joins).isEmpty(), "join evidence shared between unknown roles");
   }

   /** #170: an editor's prediction worker reads the role its editor had when it asked, whatever another editor selects meanwhile. */
   private static void twoEditors(KnowledgeEngine knowledge, KnowledgeEngine.Scope scope) throws Exception {
      Object first = new Object(), second = new Object();
      Principals.use(DS, first, "alice", "reader");
      learn(knowledge, "SELECT * FROM readers_only");
      var firstEditor = Principals.use(DS, first, "alice", "reader"); // the editor asks: its principal is fixed here
      var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
      boolean[] saw = new boolean[2]; // {work bound by its editor, unbound work}
      for (int i = 0; i < 2; i++) {
         int which = i;
         var asked = new java.util.concurrent.CountDownLatch(1);
         var selected = new java.util.concurrent.CountDownLatch(1);
         Runnable work = () -> {
            asked.countDown();
            try {
               selected.await();
            } catch (InterruptedException e) {
               throw new IllegalStateException(e);
            }
            saw[which] = seen(knowledge, scope, "readers_only");
         };
         var done = worker.submit(which == 0 ? firstEditor.apply(work) : work);
         asked.await();
         Principals.use(DS, second, "alice", "writer"); // another editor of the datasource, another role, in between
         selected.countDown();
         done.get(5, TimeUnit.SECONDS);
         Principals.use(DS, first, "alice", "reader");
      }
      worker.shutdownNow();
      check(saw[0], "the worker did not read its editor's role after another editor selected its own");
      check(!saw[1], "control: unbound work no longer shows the race it is meant to prevent");
   }

   private static boolean mine(KnowledgeEngine knowledge, KnowledgeEngine.Scope scope, Object session) {
      Principals.use(DS, session, "alice", null);
      return seen(knowledge, scope, "mine");
   }

   private static void unknown(KnowledgeEngine knowledge, KnowledgeEngine.Scope scope, Object session, String table)
         throws Exception {
      check(!mine(knowledge, scope, session), "read under an unknown role: " + table);
      learn(knowledge, "SELECT * FROM " + table);
      check(!seen(knowledge, scope, table), "stored under an unknown role: " + table);
      Principals.use(DS, new Object(), "alice", null);
      check(!seen(knowledge, scope, table), "stored for the login from an unknown role: " + table);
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
