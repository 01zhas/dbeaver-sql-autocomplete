package dev.sqlghost;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Workstream F: StarRocks function catalog shape (overload rows, window functions listed as aggregates) and keywords. */
public final class StarRocksDialectTest {
   private static final List<String[]> CATALOG = catalog();

   /** The shape of SHOW FULL BUILTIN FUNCTIONS: one row per overload, in name order. */
   private static List<String[]> catalog() {
      var rows = new ArrayList<String[]>();
      for (int i = 0; i < 200; i++) rows.add(new String[] {"min_by(T" + i + ",INT)", "T" + i, "Aggregate"});
      rows.add(new String[] {"minutes_diff(DATETIME,DATETIME)", "BIGINT", "Scalar"});
      rows.add(new String[] {"row_number()", "BIGINT", "Aggregate"});
      rows.add(new String[] {"unnest(ARRAY)", "ARRAY", "Table"});
      return rows;
   }

   private static List<String> offered(String sql) {
      var context = PredictionEngine.context("c", "starrocks", "s", sql, sql.length(), "");
      return StarRocksDialectEval.snapshot(CATALOG, sql).popup(context, Long.MAX_VALUE).stream()
         .map(row -> context.partialToken() + row.suffix()).toList();
   }

   private static String fact(String dialect, String sql) {
      return SqlSyntax.grammarFact(PredictionEngine.context("c", dialect, "s", sql, sql.length(), ""), List.of(), true);
   }

   private static List<String> structures(String dialect, String sql) {
      return SqlStructures.offers(sql, PredictionEngine.context("c", dialect, "s", sql, sql.length(), "").partialToken(), dialect)
         .stream().map(SqlStructures.Offer::text).toList();
   }

   private static List<String> words(String sql) {
      return HistoryIndex.tokenize(sql).stream().map(HistoryIndex.Lexeme::token).toList();
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   public static void main(String[] args) {
      check(offered("SELECT id, minutes_d").contains("minutes_diff("), "overloads must not crowd out another name");
      check(offered("SELECT id, min_b").contains("min_by("), "aggregate after a select-list comma");
      check(offered("SELECT id, row_n").contains("row_number() over ("), "window function after a select-list comma");
      check(offered("SELECT id FROM t QUALIFY row_n").contains("row_number() over ("), "ranking function after QUALIFY");
      check(offered("SELECT id FROM t GROUP BY id HAVING row_n").isEmpty(), "no window function in HAVING");
      check(offered("SELECT id FROM t WHERE a = 1, min_b").isEmpty(), "no aggregate after a comma outside the select list");
      check(offered("SELECT 1 FROM t o, un").contains("unnest("), "table function after a FROM comma");
      check(offered("SELECT 1 FROM t o CROSS JOIN LATERAL un").contains("unnest("), "table function after LATERAL");

      check(fact("starrocks", "SELECT id FROM t qu").equals("alify"), "QUALIFY after FROM");
      check(fact("starrocks", "SELECT id FROM t WHERE id > 0 qu").equals("alify"), "QUALIFY after WHERE");
      check(fact("starrocks", "SELECT id FROM t o LEFT an").equals("ti"), "LEFT ANTI");
      check(fact("starrocks", "SELECT id FROM t o RIGHT se").equals("mi"), "RIGHT SEMI");
      check(fact("starrocks", "SELECT o.id FROM s.t o le").equals("ft"), "LEFT after a table alias");
      check(fact("starrocks", "SELECT o.id FROM s.t AS o ri").equals("ght"), "RIGHT after a table alias");
      check(fact("starrocks", "SELECT id FROM t lef").equals("t"), "LEFT after a table");
      check(fact("starrocks", "SELECT id FROM t le").isEmpty(), "two letters may still be an alias");
      check(fact("starrocks", "SELECT id FROM s.t le").isEmpty(), "a qualified table is not an alias");
      check(fact("starrocks", "SELECT id FROM t WHERE a lef").isEmpty(), "no join after WHERE");

      check(structures("starrocks", "SELECT id FROM s.t par").equals(List.of("partition (")), "PARTITION ( after a table");
      check(fact("starrocks", "SELECT id FROM s.t part").equals("ition"), "PARTITION ghost");
      check(fact("starrocks", "SELECT id FROM s.t pa").isEmpty(), "two letters may still be an alias");
      check(structures("starrocks", "SELECT id FROM t o par").isEmpty(), "no PARTITION after an alias");
      check(structures("starrocks", "SELECT id FROM t WHERE a par").isEmpty(), "no PARTITION outside FROM");
      check(structures("mysql", "SELECT id FROM s.t par").isEmpty(), "no PARTITION ( for mysql");
      check(!SqlSyntax.offersHere("starrocks", words("SELECT id FROM t PARTITION"), "BY", false), "no PARTITION BY in FROM");
      check(SqlSyntax.offersHere("starrocks", words("SELECT sum(a) OVER (PARTITION"), "BY", false), "PARTITION BY in a window");

      // A StarRocks server behind a MySQL driver keeps the dialect id mysql; its catalog still says what a window function is.
      var mysql = PredictionEngine.context("c", "mysql", "s", "SELECT id FROM t GROUP BY id HAVING row_n", 41, "");
      check(StarRocksDialectEval.snapshot(CATALOG, mysql.leftText()).popup(mysql, Long.MAX_VALUE).isEmpty(),
         "window function in HAVING over a MySQL driver");

      var rows = new LinkedHashSet<String>();
      var many = new ArrayList<String[]>();
      for (int i = 0; i < 100; i++) many.add(new String[] {"min_f" + i + "(INT)", "INT", "Scalar"});
      try {
         check(!DatabaseCapabilities.nativeFunctions(StarRocksDialectEval.catalogConnection(many), "starrocks", "", "", "mi", rows),
            "dropped names must not count as a complete catalog");
      } catch (java.sql.SQLException e) {
         throw new IllegalStateException(e);
      }
      for (String other : List.of("mysql", "postgresql", "sqlite")) {
         check(fact(other, "SELECT id FROM t qu").isEmpty(), "no QUALIFY in " + other);
         check(fact(other, "SELECT id FROM t o LEFT an").isEmpty(), "no ANTI join in " + other);
      }
      System.out.println("StarRocks dialect knowledge passed");
   }
}
