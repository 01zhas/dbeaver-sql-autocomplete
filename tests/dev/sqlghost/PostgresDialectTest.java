package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;

/** #182: PostgreSQL words the written statement settles. */
public final class PostgresDialectTest {
   /** The shape of the pg_proc query: schema, name, args, result, prokind, types, names, defaults, variadic, retset. */
   private static final List<String[]> CATALOG = List.of(
      new String[] {"pg_catalog", "row_number", "", "bigint", "w", "", "", "0", "0", "f"},
      new String[] {"pg_catalog", "lag", "value anyelement", "anyelement", "w", "anyelement", "value", "0", "0", "f"},
      // #184: SQL cannot call an internal argument or result, nor a trigger function.
      new String[] {"pg_catalog", "string_agg", "value text, delimiter text", "text", "a", "text|text", "value|delimiter", "0", "0", "f"},
      new String[] {"pg_catalog", "string_agg_finalfn", "internal", "text", "f", "internal", "", "0", "0", "f"},
      new String[] {"pg_catalog", "string_agg_transfn", "internal, text, text", "internal", "f", "internal|text|text", "", "0", "0", "f"},
      new String[] {"pg_catalog", "string_internal", "text", "internal", "f", "text", "", "0", "0", "f"},
      new String[] {"public", "string_trigger", "", "trigger", "f", "", "", "0", "0", "f"},
      new String[] {"public", "string_event", "", "event_trigger", "f", "", "", "0", "0", "f"});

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
      // QA-DBK-007..009: a window function is not a complete call until OVER is written.
      check(offered("postgresql", "SELECT row_n", "").isEmpty(), "window function offered without OVER");

      var strings = offered("postgresql", "SELECT string_", "");
      check(strings.equals(List.of("string_agg(")), "uncallable functions offered: " + strings);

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
            // StarRocks has CROSS JOIN LATERAL too (#182).
            if (!(other.equals("starrocks") && probe[1].equals("eral"))) check(!fact(other, probe[0], List.of()).equals(probe[1]), "unchanged for " + other + ": " + probe[0]);
      }
      for (String sql : List.of("SELECT a FROM t JOIN u ON co", "INSERT INTO t SELECT * FROM a JOIN b ON co",
            "SELECT lower(a) fil", "SELECT a fil", "SELECT a FROM t wind", "UPDATE t SET a = excl"))
         check(fact("postgresql", sql, List.of()).isEmpty(), "no PostgreSQL word: " + sql);
      System.out.println("PostgreSQL dialect knowledge passed");
   }
}
