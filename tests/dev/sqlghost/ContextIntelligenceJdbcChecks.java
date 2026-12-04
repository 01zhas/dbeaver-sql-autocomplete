package dev.sqlghost;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 3.2.0 context intelligence executed on MySQL-protocol servers (MySqlTest, StarRocksTest): every offer is inserted as
 * the editor would and run on the server, so the dialect spelling and the selected rows are checked, not just text.
 * Synthetic objects only, named with the caller's random suffix and dropped afterwards.
 */
final class ContextIntelligenceJdbcChecks {
   private ContextIntelligenceJdbcChecks() {}

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   /**
    * #30: rows selected after accepting the day range before different right contexts, and no range before a continuing
    * expression. Rows: 1 today 12:00, 2 tomorrow 12:00, 3 yesterday 12:00, 4 today 00:00, 5 tomorrow 00:00.
    */
   static void dayRange(Connection db, String dialect, String table, String tableSuffix) throws SQLException {
      try (Statement sql = db.createStatement()) {
         sql.execute("CREATE TABLE " + table + " (id INT NOT NULL, `Event Ts` DATETIME, flag BOOLEAN)" + tableSuffix);
         try {
            sql.execute("INSERT INTO " + table + " VALUES (1, DATE_ADD(CURRENT_DATE(), INTERVAL 12 HOUR), true),"
               + " (2, DATE_ADD(CURRENT_DATE(), INTERVAL 36 HOUR), true), (3, DATE_ADD(CURRENT_DATE(), INTERVAL -12 HOUR), true),"
               + " (4, DATE_ADD(CURRENT_DATE(), INTERVAL 0 HOUR), false), (5, DATE_ADD(CURRENT_DATE(), INTERVAL 24 HOUR), true)");
            TemporalExpressions.Kind kind = null;
            try (var rows = db.getMetaData().getColumns(db.getCatalog(), null, table, "Event Ts")) {
               if (rows.next()) kind = TemporalExpressions.kind(rows.getInt("DATA_TYPE"), rows.getString("TYPE_NAME"));
            }
            check(kind == TemporalExpressions.Kind.TIMESTAMP, dialect + ": DATETIME kind from server metadata: " + kind);
            for (String operand : List.of("f.`Event Ts`", "`Event Ts`")) {
               String prefix = "SELECT id FROM " + table + " f WHERE " + operand + " >= ";
               String[][] cases = {{"", "1,4"}, {" AND f.flag", "1"}, {"\nORDER BY id", "1,4"}};
               for (String[] c : cases) {
                  var range = TemporalExpressions.suggestions(dialect, kind, "", c[0], LocalDate.now(),
                     LiteralValues.comparison(prefix, prefix.length())).stream().filter(o -> o.insertion().contains(" AND ")).findFirst();
                  check(range.isPresent(), dialect + " " + operand + ": range offered before '" + c[0] + "'");
                  String query = prefix + range.get().insertion() + c[0];
                  check(ids(sql, query).equals(c[1]), dialect + " " + operand + " right '" + c[0] + "': expected rows " + c[1] + ", got " + ids(sql, query) + " for " + query);
               }
               String suffix = " + INTERVAL 1 DAY";
               var offers = TemporalExpressions.suggestions(dialect, kind, "", suffix, LocalDate.now(), LiteralValues.comparison(prefix, prefix.length()));
               check(offers.stream().noneMatch(o -> o.insertion().contains(" AND ")), dialect + " " + operand + ": no range before '" + suffix + "'");
               for (var offer : offers) ids(sql, prefix + offer.insertion() + suffix); // single expressions stay valid
            }
         } finally {
            sql.execute("DROP TABLE IF EXISTS " + table);
         }
      }
   }

   /**
    * #68: a database (MySQL schema) found by a fragment from the middle of its name, the exact match first, and every
    * offered name usable as inserted (a mixed-case name included).
    */
   static void databaseFragments(Connection db, String suffix) throws SQLException {
      String target = "sg_zz_large_catalog_" + suffix, near = "sg_zz_large_catalog_" + suffix + "_l", mixed = "Sg_Mixed_Catalog_" + suffix;
      try (Statement sql = db.createStatement()) {
         for (String name : List.of(target, near, mixed)) sql.execute("CREATE DATABASE `" + name + "`");
         try {
            var loaded = JdbcNames.schemasMatching(db.getMetaData(), null, "zz_large_catalog_" + suffix);
            check(loaded.names().equals(List.of(target, near)), "fragment from the middle, prefix order: " + loaded.names());
            check(loaded.complete(), "small catalog list is complete");
            var exact = JdbcNames.schemasMatching(db.getMetaData(), null, target);
            check(!exact.names().isEmpty() && exact.names().get(0).equals(target), "exact match first: " + exact.names());
            var mixedNames = JdbcNames.schemasMatching(db.getMetaData(), null, "mixed_catalog_" + suffix).names();
            check(mixedNames.size() == 1, "mixed-case database found case-insensitively: " + mixedNames);
            for (String inserted : List.of(target, mixedNames.get(0))) {
               try {
                  sql.executeQuery("SHOW TABLES FROM " + inserted).close();
               } catch (SQLException e) {
                  throw new AssertionError("offered database name is not usable as inserted: " + inserted + " — " + e.getMessage(), e);
               }
            }
         } finally {
            for (String name : List.of(target, near, mixed)) sql.execute("DROP DATABASE IF EXISTS `" + name + "`");
         }
      }
   }

   /** #32: the declared key's index note from the server's index metadata (InnoDB indexes every foreign key). */
   static void indexNote(Connection db, String parent, String child) throws SQLException {
      String query = "select * from " + parent + " p join " + child + " c on ";
      var keys = JoinSuggestions.readNamed(db.getMetaData(), db.getCatalog(), null, JoinSuggestions.detect(query, query.length()));
      check(keys.size() == 1 && keys.get(0).childIndexed() && keys.get(0).parentIndexed(), "index evidence on both sides: " + keys);
      check(JoinSuggestions.indexNote(keys.get(0).childIndexed(), keys.get(0).parentIndexed(), "c", "p").equals("indexed on both sides"), "index note");
   }

   private static String ids(Statement sql, String query) {
      try (var rows = sql.executeQuery(query.contains("ORDER BY") ? query : query + " ORDER BY id")) {
         var ids = new ArrayList<String>();
         while (rows.next()) ids.add(rows.getString(1));
         return String.join(",", ids);
      } catch (SQLException e) {
         throw new AssertionError("rejected by the server: " + query + " — " + e.getMessage(), e);
      }
   }
}
