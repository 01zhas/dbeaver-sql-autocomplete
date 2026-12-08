package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;

/** #182: PostgreSQL window functions before OVER is typed, and words the written statement settles. */
public final class PostgresDialectTest {
   /** The shape of the pg_proc query: schema, name, args, result, prokind, types, names, defaults, variadic, retset. */
   private static final List<String[]> CATALOG = List.of(
      new String[] {"pg_catalog", "row_number", "", "bigint", "w", "", "", "0", "0", "f"},
      new String[] {"pg_catalog", "lag", "value anyelement", "anyelement", "w", "anyelement", "value", "0", "0", "f"});

   private static List<String> offered(String dialect, String sql, String right) {
      var context = PredictionEngine.context("c", dialect, "s", sql + right, sql.length(), "");
      return PostgresDialectEval.snapshot(CATALOG, sql).popup(context, Long.MAX_VALUE).stream()
         .map(row -> context.partialToken() + row.suffix()).toList();
   }

   private static String fact(String dialect, String sql, List<String> names) {
      return SqlSyntax.grammarFact(PredictionEngine.context("c", dialect, "s", sql, sql.length(), ""), names, true);
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   public static void main(String[] args) {
      for (String sql : List.of("SELECT row_n", "SELECT id, row_n", "SELECT id FROM t ORDER BY row_n",
            "SELECT * FROM (SELECT id FROM t ORDER BY row_n"))
         check(offered("postgresql", sql, "").contains("row_number("), "window function before OVER: " + sql);
      for (String sql : List.of("SELECT id FROM t WHERE row_n", "SELECT id FROM t GROUP BY row_n", "SELECT id FROM t GROUP BY id, row_n",
            "SELECT sum(a) OVER (ORDER BY row_n", "SELECT sum(a) OVER (ORDER BY b, row_n", "SELECT sum(row_n",
            "SELECT string_agg(a, ',' ORDER BY row_n"))
         check(offered("postgresql", sql, "").isEmpty(), "no window function: " + sql);
      check(offered("postgresql", "SELECT la", "(a) FROM t").isEmpty(), "a written call without OVER is not a window call");
      check(offered("mysql", "SELECT row_n", "").isEmpty(), "other dialects keep requiring OVER");

      String insert = "INSERT INTO t (a, b) VALUES (1, 2) ";
      var expected = new ArrayList<String[]>();
      expected.add(new String[] {insert + "on co", "nflict"});
      expected.add(new String[] {insert + "ON CONFLICT (a) DO no", "thing"});
      expected.add(new String[] {insert + "ON CONFLICT (a) DO up", "date"});
      expected.add(new String[] {insert + "ON CONFLICT (a) DO UPDATE se", "t"});
      expected.add(new String[] {insert + "ON CONFLICT (a) DO UPDATE SET b = excl", "uded"});
      expected.add(new String[] {"with rec", "ursive"});
      expected.add(new String[] {"SELECT 1 UNION al", "l"});
      expected.add(new String[] {"SELECT a FROM t CROSS JOIN lat", "eral"});
      expected.add(new String[] {"SELECT count(*) fil", "ter"});
      expected.add(new String[] {"SELECT count(*) FILTER (wh", "ere"});
      expected.add(new String[] {"SELECT ntile(4) ov", "er"});
      expected.add(new String[] {"SELECT count(*) OVER w FROM t wind", "ow"});
      for (String[] probe : expected) {
         check(fact("postgresql", probe[0], List.of()).equals(probe[1]), "PostgreSQL word: " + probe[0]);
         for (String other : List.of("mysql", "starrocks", "sqlite"))
            check(!fact(other, probe[0], List.of()).equals(probe[1]), "unchanged for " + other + ": " + probe[0]);
      }
      for (String sql : List.of("SELECT a FROM t JOIN u ON co", "INSERT INTO t SELECT * FROM a JOIN b ON co",
            "SELECT lower(a) fil", "SELECT a fil", "SELECT a FROM t wind", "UPDATE t SET a = excl"))
         check(fact("postgresql", sql, List.of()).isEmpty(), "no PostgreSQL word: " + sql);
      System.out.println("PostgreSQL dialect knowledge passed");
   }
}
