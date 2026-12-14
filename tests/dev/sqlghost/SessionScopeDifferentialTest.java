package dev.sqlghost;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * #130, #157, #170: seeded random statement sequences on a real server session, fed to the plug-in's trackers as
 * HistoryCapture feeds them. After every step: a relation hint must exist on the server (a missing hint is allowed), and
 * one principal namespace must never stand for two server users. SQLite runs always; PostgreSQL (superuser URL) as the
 * first argument or POSTGRES_URL, MySQL as MYSQL_URL. Synthetic names only.
 */
public class SessionScopeDifferentialTest {
   private static final String DS = "differential";
   private static final int SEQUENCES = 400, STEPS = 14;
   /** Failure kind to its first, shortest-seen sequence. */
   private static final Map<String, String> failures = new LinkedHashMap<>();

   private enum Engine { SQLITE, POSTGRES, MYSQL }

   public static void main(String[] args) throws Exception {
      var file = java.nio.file.Files.createTempFile("sgt-scope", ".db");
      try {
         relations(Engine.SQLITE, "jdbc:sqlite:" + file);
      } finally {
         java.nio.file.Files.deleteIfExists(file);
      }
      String postgres = args.length > 0 ? args[0] : System.getenv("POSTGRES_URL");
      if (postgres != null) {
         relations(Engine.POSTGRES, postgres);
         roles(postgres);
      }
      String mysql = System.getenv("MYSQL_URL");
      if (mysql != null) relations(Engine.MYSQL, mysql);
      if (!failures.isEmpty()) throw new AssertionError(failures.size() + " kinds of wrong-scope result:\n" + String.join("\n", failures.values()));
      System.out.println("Session scope differential passed: SQLite" + (postgres == null ? " (PostgreSQL BLOCKED: no POSTGRES_URL)" : ", PostgreSQL")
         + (mysql == null ? "" : ", MySQL"));
   }

   /** One server session and what the query manager would report for it. */
   private static final class Session {
      final Connection db;
      final TempRelations temp = new TempRelations();
      final Object context = new Object();
      final List<String> log = new ArrayList<>();
      boolean aborted;

      Session(Connection db) {
         this.db = db;
      }

      void step(String step) throws SQLException {
         log.add(step);
         switch (step) {
            case "<commit>" -> {
               if (db.getAutoCommit()) return;
               try {
                  db.commit();
               } catch (SQLException silentRollback) {
                  db.rollback();
                  rolledBack();
                  return;
               }
               Principals.committed(context);
               temp.committed(context);
               aborted = false;
            }
            case "<rollback>" -> {
               if (db.getAutoCommit()) return;
               db.rollback();
               rolledBack();
            }
            case "<manual>" -> db.setAutoCommit(false);
            case "<auto>" -> {
               if (db.getAutoCommit()) return;
               db.setAutoCommit(true);
               Principals.committed(context);
               temp.committed(context);
               aborted = false;
            }
            default -> {
               try (var statement = db.createStatement()) {
                  statement.execute(step);
               } catch (SQLException failed) {
                  Principals.failed(context);
                  temp.failed(context);
                  aborted = true;
                  return;
               }
               boolean auto = db.getAutoCommit();
               Principals.executed(context, step, () -> auto);
               temp.executed(context, step, () -> auto, "s1");
               if (step.startsWith("ROLLBACK") || step.equals("COMMIT") || step.equals("END")) aborted = false;
            }
         }
      }

      private void rolledBack() {
         Principals.rolledBack(context, false);
         temp.rolledBack(context);
         aborted = false;
      }

      /** False while a failed PostgreSQL transaction refuses every query. */
      boolean readable() {
         if (!aborted) return true;
         try {
            return db.getAutoCommit() && one(db, "SELECT 1") != null;
         } catch (SQLException e) {
            return false;
         }
      }
   }

   private static String one(Connection db, String sql) throws SQLException {
      try (var statement = db.createStatement(); var row = statement.executeQuery(sql)) {
         return row.next() ? row.getString(1) : null;
      }
   }

   private static boolean exists(Engine engine, Connection db, String qualified) {
      try {
         if (engine == Engine.POSTGRES) return "t".equals(one(db, "SELECT to_regclass('" + qualified + "') IS NOT NULL"));
         one(db, "SELECT * FROM " + qualified + " LIMIT 1");
         return true;
      } catch (SQLException absent) {
         return false;
      }
   }

   private static List<String> pool(Engine engine) {
      List<String> pool = new ArrayList<>(List.of("<commit>", "<rollback>", "<manual>", "<auto>", "BEGIN", "COMMIT", "ROLLBACK",
         "CREATE TABLE s1.p1 (id int)", "CREATE TABLE s1.p2 (id int)", "DROP TABLE IF EXISTS s1.p1", "DROP TABLE s1.p2",
         "CREATE TABLE s1.c1 AS SELECT 1 AS id", "SELECT * FROM missing_relation"));
      // sqlite-jdbc's transaction API refuses to mix with typed BEGIN: SQLite is driven by typed statements only.
      if (engine == Engine.SQLITE) pool.removeIf(step -> step.startsWith("<"));
      if (engine == Engine.MYSQL) pool.addAll(List.of("CREATE TEMPORARY TABLE t1 (id int)", "CREATE TEMPORARY TABLE t2 (id int)",
         "DROP TEMPORARY TABLE IF EXISTS t1", "DROP TABLE t2", "RENAME TABLE s1.p1 TO s1.p3", "ALTER TABLE t1 RENAME TO t3",
         "DROP DATABASE IF EXISTS s1", "CREATE DATABASE IF NOT EXISTS s1", "SAVEPOINT a", "ROLLBACK TO SAVEPOINT a",
         "CALL s2.sg_drop()", "START TRANSACTION"));
      else pool.addAll(List.of("CREATE TEMP TABLE t1 (id int)", "CREATE TEMP TABLE t2 (id int)", "DROP TABLE IF EXISTS t1",
         "DROP TABLE t2", "ALTER TABLE t1 RENAME TO t3", "ALTER TABLE s1.p1 RENAME TO p3", "ALTER TABLE s1.p1 ADD COLUMN extra int",
         "SAVEPOINT a", "ROLLBACK TO SAVEPOINT a", "ROLLBACK TO a", "RELEASE SAVEPOINT a"));
      if (engine == Engine.POSTGRES) pool.addAll(List.of("ALTER TABLE s1.p1 SET SCHEMA s2", "DROP SCHEMA IF EXISTS s1 CASCADE",
         "CREATE SCHEMA IF NOT EXISTS s1", "DISCARD ALL", "DISCARD TEMP", "CALL s2.sg_drop()", "COMMIT AND CHAIN",
         "DO $$ BEGIN DROP TABLE IF EXISTS s1.p1; END $$", "SELECT 1; DROP TABLE IF EXISTS s1.p1"));
      return pool;
   }

   private static void reset(Engine engine, String url) throws SQLException {
      try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
         switch (engine) {
            case SQLITE -> {
               for (String table : List.of("p1", "p2", "p3", "c1")) sql.execute("DROP TABLE IF EXISTS " + table);
            }
            case POSTGRES -> {
               sql.execute("DROP SCHEMA IF EXISTS s1 CASCADE");
               sql.execute("DROP SCHEMA IF EXISTS s2 CASCADE");
               sql.execute("CREATE SCHEMA s1");
               sql.execute("CREATE SCHEMA s2");
               sql.execute("CREATE PROCEDURE s2.sg_drop() LANGUAGE plpgsql AS 'BEGIN DROP TABLE IF EXISTS s1.p1; END'");
            }
            case MYSQL -> {
               sql.execute("DROP DATABASE IF EXISTS s1");
               sql.execute("DROP DATABASE IF EXISTS s2");
               sql.execute("CREATE DATABASE s1");
               sql.execute("CREATE DATABASE s2");
               sql.execute("CREATE PROCEDURE s2.sg_drop() DROP TABLE IF EXISTS s1.p1");
            }
         }
      }
   }

   private static void relations(Engine engine, String url) throws Exception {
      var pool = pool(engine);
      // SQLite has one writable schema here, called main.
      String schema = engine == Engine.SQLITE ? "main" : "s1";
      for (int seed = 0; seed < SEQUENCES; seed++) {
         var random = new Random(seed);
         reset(engine, url);
         try (var db = DriverManager.getConnection(url)) {
            if (engine == Engine.MYSQL) db.setCatalog("s1");
            var session = new Session(db);
            for (int i = 0; i < STEPS; i++) {
               String step = pool.get(random.nextInt(pool.size())).replace("s1.", schema + ".");
               session.step(step);
               if (!session.readable()) continue;
               String wrong = relationMismatch(engine, session, schema);
               if (wrong != null) {
                  failures.putIfAbsent(engine + " " + step, engine + " seed " + seed + ": " + wrong + " after " + session.log);
                  break;
               }
            }
         }
      }
   }

   private static String relationMismatch(Engine engine, Session session, String schema) {
      String temporary = engine == Engine.POSTGRES ? "pg_temp." : engine == Engine.SQLITE ? "temp." : "";
      for (String name : session.temp.names(session.context, ""))
         if (!exists(engine, session.db, temporary + name)) return "temporary " + name + " offered, not on the server";
      // The statements were fed with active schema "s1"; SQLite's unqualified creates are all temporary.
      for (String in : engine == Engine.SQLITE ? List.of("main") : List.of("s1", "s2"))
         for (String name : session.temp.createdNames(session.context, "", in, "s1", System.currentTimeMillis()))
            if (!exists(engine, session.db, in + "." + name)) return in + "." + name + " offered, not on the server";
      return null;
   }

   private static void roles(String url) throws Exception {
      try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
         for (String role : List.of("sg_a", "sg_b"))
            sql.execute("DO $$ BEGIN CREATE ROLE " + role + "; EXCEPTION WHEN duplicate_object THEN NULL; END $$");
         sql.execute("GRANT sg_b TO sg_a");
         sql.execute("CREATE SCHEMA IF NOT EXISTS s2");
         sql.execute("GRANT USAGE ON SCHEMA s2 TO sg_a, sg_b");
         sql.execute("CREATE OR REPLACE PROCEDURE s2.sg_become() LANGUAGE plpgsql AS 'BEGIN SET ROLE sg_a; END'");
      }
      var pool = List.of("<commit>", "<rollback>", "<manual>", "<auto>", "BEGIN", "START TRANSACTION", "COMMIT", "END", "ROLLBACK",
         "ABORT", "COMMIT AND CHAIN", "ROLLBACK AND CHAIN", "COMMIT AND NO CHAIN", "SAVEPOINT a", "ROLLBACK TO SAVEPOINT a",
         "RELEASE SAVEPOINT a", "SET ROLE sg_a", "SET ROLE sg_b", "SET LOCAL ROLE sg_a", "SET SESSION ROLE 'sg_b'", "SET ROLE NONE",
         "RESET ROLE", "SET SESSION AUTHORIZATION sg_a", "SET SESSION AUTHORIZATION DEFAULT", "RESET SESSION AUTHORIZATION",
         "DISCARD ALL", "SELECT set_config('role', 'sg_a', false)", "DO $$ BEGIN SET ROLE sg_b; END $$", "CALL s2.sg_become()",
         "SELECT 1; SET ROLE sg_a", "SET search_path = s2; SET LOCAL ROLE sg_b", "SELECT 1/0");
      for (int seed = 0; seed < 2 * SEQUENCES; seed++) {
         var random = new Random(seed);
         try (var db = DriverManager.getConnection(url)) {
            var session = new Session(db);
            String login = one(db, "SELECT current_user");
            Map<String, String> users = new HashMap<>(Map.of("", login));
            Principals.homes.remove(DS);
            for (int i = 0; i < STEPS; i++) {
               String step = pool.get(random.nextInt(pool.size()));
               session.step(step);
               if (!session.readable()) continue;
               Principals.use(DS, session.context, login, null);
               String suffix = Principals.suffix(DS);
               if (Principals.unknown(suffix)) continue;
               String user = one(db, "SELECT current_user");
               String seen = users.putIfAbsent(suffix, user);
               if (seen != null && !seen.equals(user)) {
                  failures.putIfAbsent("role " + step, "role seed " + seed + ": namespace of " + seen + " used by " + user + " after " + session.log);
                  break;
               }
            }
         }
      }
   }
}
