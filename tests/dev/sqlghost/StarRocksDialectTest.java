package dev.sqlghost;

import java.util.ArrayList;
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

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   public static void main(String[] args) {
      check(offered("SELECT id, minutes_d").contains("minutes_diff("), "overloads must not crowd out another name");
      check(offered("SELECT id, min_b").contains("min_by("), "aggregate after a select-list comma");
      check(offered("SELECT id, row_n").contains("row_number("), "window function after a select-list comma");
      check(offered("SELECT id FROM t QUALIFY row_n").contains("row_number("), "ranking function after QUALIFY");
      check(offered("SELECT id FROM t GROUP BY id HAVING row_n").isEmpty(), "no window function in HAVING");
      check(offered("SELECT id FROM t WHERE a = 1, min_b").isEmpty(), "no aggregate after a comma outside the select list");
      check(offered("SELECT 1 FROM t o, un").contains("unnest("), "table function after a FROM comma");
      check(offered("SELECT 1 FROM t o CROSS JOIN LATERAL un").contains("unnest("), "table function after LATERAL");

      check(fact("starrocks", "SELECT id FROM t qu").equals("alify"), "QUALIFY after FROM");
      check(fact("starrocks", "SELECT id FROM t WHERE id > 0 qu").equals("alify"), "QUALIFY after WHERE");
      check(fact("starrocks", "SELECT id FROM t o LEFT an").equals("ti"), "LEFT ANTI");
      check(fact("starrocks", "SELECT id FROM t o RIGHT se").equals("mi"), "RIGHT SEMI");
      for (String other : List.of("mysql", "postgresql", "sqlite")) {
         check(fact(other, "SELECT id FROM t qu").isEmpty(), "no QUALIFY in " + other);
         check(fact(other, "SELECT id FROM t o LEFT an").isEmpty(), "no ANTI join in " + other);
      }
      System.out.println("StarRocks dialect knowledge passed");
   }
}
