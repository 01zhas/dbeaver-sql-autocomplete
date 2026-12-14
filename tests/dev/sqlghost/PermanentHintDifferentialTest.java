package dev.sqlghost;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * #130: generated DDL under autocommit, transactions, rollbacks and savepoints on a real engine. Every permanent-relation
 * hint the registry offers must exist in the engine's catalog as the creating session sees it; missing hints are allowed.
 * Argument: a JDBC URL (PostgreSQL or MySQL); none: SQLite in memory.
 */
public class PermanentHintDifferentialTest {
   private static final int SEQUENCES = 150, STEPS = 30;
   private static final String OTHER = "sgd_other";

   public static void main(String[] args) throws SQLException {
      String url = args.length > 0 ? args[0] : "jdbc:sqlite::memory:";
      boolean postgres = url.startsWith("jdbc:postgresql"), mysql = url.startsWith("jdbc:mysql");
      try (Connection db = DriverManager.getConnection(url)) {
         String active = postgres ? "public" : mysql ? db.getCatalog() : "main";
         List<String> schemas = postgres || mysql ? List.of(active, OTHER) : List.of(active);
         if (postgres) execute(db, "CREATE SCHEMA IF NOT EXISTS " + OTHER);
         if (mysql) execute(db, "CREATE DATABASE IF NOT EXISTS " + OTHER);
         long offered = 0;
         // SQLite and MySQL sequences are cheap on the former only; a server pays a round trip per statement.
         for (int seed = 0; seed < (postgres || mysql ? SEQUENCES / 5 : SEQUENCES); seed++) offered += sequence(db, seed, active, schemas, postgres, mysql);
         if (offered == 0) throw new AssertionError("No hint was ever offered: the check is vacuous");
         System.out.println("Permanent-hint differential passed (" + db.getMetaData().getDatabaseProductName() + ", " + offered + " hints verified)");
      }
   }

   private static long sequence(Connection db, int seed, String active, List<String> schemas, boolean postgres, boolean mysql) throws SQLException {
      db.setAutoCommit(true);
      for (String schema : schemas) for (String[] object : objects(db, schema, postgres, mysql))
         execute(db, "DROP " + object[1] + " IF EXISTS " + schema + "." + object[0] + (postgres ? " CASCADE" : ""));
      var random = new Random(seed);
      var registry = new TempRelations();
      Savepoint savepoint = null;
      List<String> history = new ArrayList<>();
      long offered = 0;
      for (int step = 0; step < STEPS; step++) {
         int choice = random.nextInt(12);
         if (choice == 0) {
            if (!db.getAutoCommit()) { db.commit(); registry.committed(db); savepoint = null; }
            db.setAutoCommit(!db.getAutoCommit());
            history.add("autocommit=" + db.getAutoCommit());
         } else if (choice == 1 && !db.getAutoCommit()) {
            if (random.nextBoolean()) { db.commit(); registry.committed(db); history.add("COMMIT"); }
            else { db.rollback(); registry.rolledBack(db); history.add("ROLLBACK"); }
            savepoint = null;
         } else if (choice == 2 && !db.getAutoCommit()) {
            if (savepoint == null) { savepoint = db.setSavepoint(); history.add("SAVEPOINT"); }
            else {
               // MySQL DDL commits implicitly and discards the savepoint; the rollback then fails and changes nothing.
               try { db.rollback(savepoint); registry.rolledBack(db); history.add("ROLLBACK TO SAVEPOINT"); } catch (SQLException ignored) { }
               savepoint = null;
            }
         } else {
            String sql = statement(random, schemas, postgres, mysql);
            try {
               execute(db, sql);
               registry.executed(db, sql, () -> autoCommit(db), active);
               history.add(sql);
            } catch (SQLException failed) {
               // PostgreSQL aborts the transaction on any error; only a rollback continues it.
               if (postgres && !db.getAutoCommit()) { db.rollback(); registry.rolledBack(db); savepoint = null; history.add("ROLLBACK after error"); }
            }
         }
         for (String schema : schemas) {
            var hints = registry.createdNames(db, "sgd_", schema.equals(active) ? null : schema, active, System.currentTimeMillis());
            if (hints.isEmpty()) continue;
            var catalog = objects(db, schema, postgres, mysql).stream().map(object -> object[0].toLowerCase(Locale.ROOT)).toList();
            for (String hint : hints) if (!catalog.contains(hint.toLowerCase(Locale.ROOT)))
               throw new AssertionError("seed " + seed + ": hint " + schema + "." + hint + " is not in the catalog " + catalog + "\n" + String.join("\n", history));
            offered += hints.size();
         }
      }
      if (!db.getAutoCommit()) db.rollback();
      return offered;
   }

   private static String statement(Random random, List<String> schemas, boolean postgres, boolean mysql) {
      String name = "sgd_" + random.nextInt(4), target = "sgd_" + random.nextInt(4);
      // Unqualified most of the time; a qualified name otherwise.
      String qualifier = random.nextInt(3) == 0 ? schemas.get(random.nextInt(schemas.size())) + "." : "";
      return switch (random.nextInt(8)) {
         case 0, 1 -> "CREATE TABLE " + qualifier + name + " (id INTEGER)";
         case 2 -> "CREATE TABLE IF NOT EXISTS " + qualifier + name + " (id INTEGER)";
         case 3 -> "CREATE VIEW " + qualifier + name + " AS SELECT 1 AS one";
         case 4 -> "DROP TABLE IF EXISTS " + qualifier + name;
         case 5 -> "DROP VIEW IF EXISTS " + qualifier + name;
         case 6 -> mysql ? "RENAME TABLE " + qualifier + name + " TO " + qualifier + target : "ALTER TABLE " + qualifier + name + " RENAME TO " + target;
         default -> postgres ? "ALTER TABLE " + qualifier + name + " SET SCHEMA " + schemas.get(random.nextInt(schemas.size()))
            : "DROP TABLE " + qualifier + name + (random.nextBoolean() ? ", " + target : "");
      };
   }

   /** Relations of {@code schema} as this session sees them: name and TABLE or VIEW. */
   private static List<String[]> objects(Connection db, String schema, boolean postgres, boolean mysql) throws SQLException {
      String sql = postgres || mysql
         ? "SELECT table_name, CASE WHEN table_type = 'VIEW' THEN 'VIEW' ELSE 'TABLE' END FROM information_schema.tables WHERE table_schema = '"
            + schema + "' AND table_name LIKE 'sgd%'"
         : "SELECT name, upper(type) FROM sqlite_master WHERE type IN ('table', 'view') AND name LIKE 'sgd%'";
      List<String[]> found = new ArrayList<>();
      try (var statement = db.createStatement(); var rows = statement.executeQuery(sql)) {
         while (rows.next()) found.add(new String[] {rows.getString(1), rows.getString(2)});
      }
      return found;
   }

   private static boolean autoCommit(Connection db) {
      try { return db.getAutoCommit(); } catch (SQLException e) { throw new IllegalStateException(e); }
   }

   private static void execute(Connection db, String sql) throws SQLException {
      try (var statement = db.createStatement()) { statement.execute(sql); }
   }
}
