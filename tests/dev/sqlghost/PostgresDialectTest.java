package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;

/** #182: PostgreSQL words the written statement settles. */
public final class PostgresDialectTest {
   /** The shape of the pg_proc query: schema, name, args, result, prokind, types, names, defaults, variadic, retset. */
   private static final List<String[]> CATALOG = List.of(
      new String[] {"pg_catalog", "row_number", "", "bigint", "w", "", "", "0", "0", "f"},
      new String[] {"public", "rank", "t text", "bigint", "f", "text", "t", "0", "0", "f"},
      new String[] {"pg_catalog", "dense_rank", "VARIADIC \"any\"", "bigint", "a", "any", "", "0", "0", "f"},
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

   private static String fact(String dialect, String sql, List<String> names, String version) {
      return SqlSyntax.grammarFact(PredictionEngine.context("c", dialect, "s", sql, sql.length(), ""), names, true, version);
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   public static void main(String[] args) {
      // #253: MySQL and MariaDB publish no function catalog; their documented window functions are offered with OVER.
      for (String version : new String[] {"8.0.36", "5.5.5-10.11.14-MariaDB-0+deb12u2", "10.11.14-MariaDB"}) {
         var snapshot = new DatabaseCapabilities.Snapshot("mysql", version, "", List.of(), List.of(), false);
         var context = PredictionEngine.context("c", "mysql", "s", "SELECT id, row_n", "SELECT id, row_n".length(), "");
         var rows = snapshot.popup(context, Long.MAX_VALUE).stream().map(row -> context.partialToken() + row.suffix()).toList();
         check(rows.equals(List.of("row_number() over (")), "MySQL window function " + version + ": " + rows);
         check(snapshot.popup(PredictionEngine.context("c", "mysql", "s", "SELECT * FROM t WHERE row_n", 27, ""), Long.MAX_VALUE).isEmpty(),
            "no window function in WHERE");
      }
      check(DatabaseCapabilities.product("MariaDB", "10.11.14-MariaDB", "mariadb", "mariadb").equals("mysql"), "MariaDB uses the MySQL lookups");
      check(DatabaseCapabilities.product("MySQL", "5.1.0", "mysql8", "starrocks").equals("starrocks"), "StarRocks behind the MySQL driver once the dialect says so");
      check(DatabaseCapabilities.product("MySQL", "5.1.0", "mysql8", "mysql").equals("mysql"), "a MySQL dialect stays MySQL");
      check(DatabaseCapabilities.product("MySQL", "8.0.36", "", "mysql").equals("mysql"), "MySQL product");
      check(DatabaseCapabilities.product("Apache Doris", "2.1", "", "doris").equals("doris"), "Doris keeps its own product");
      check(DatabaseCapabilities.product("Oracle", "19", "", "oracle").equals("oracle"), "Oracle product");
      for (String old : new String[] {"5.7.44", "5.5.5-10.1.48-MariaDB", ""}) {
         var snapshot = new DatabaseCapabilities.Snapshot("mysql", old, "ro", List.of(), List.of(), true);
         var context = PredictionEngine.context("c", "mysql", "s", "SELECT id, row_n", 16, "");
         check(snapshot.popup(context, Long.MAX_VALUE).isEmpty(), "no window functions before MySQL 8.0.2 / MariaDB 10.2: " + old);
      }
      // QA-DBK-007..009: a window function is not a complete call until OVER is written, so the offer brings OVER along.
      check(offered("postgresql", "SELECT row_n", "").equals(List.of("row_number() over (")), "window function without OVER: " + offered("postgresql", "SELECT row_n", ""));
      check(offered("postgresql", "SELECT ROW_N", "").equals(List.of("ROW_NUMBER() OVER (")), "upper case");
      check(offered("postgresql", "SELECT row_n", "() OVER (ORDER BY a)").equals(List.of("row_number")), "OVER already written: " + offered("postgresql", "SELECT row_n", "() OVER (ORDER BY a)"));
      check(offered("postgresql", "SELECT * FROM t WHERE row_n", "").isEmpty(), "no window function outside the select list");

      // A scalar function that only shares the name of a window function stays a plain call.
      check(offered("postgresql", "SELECT x FROM t WHERE ran", "").equals(List.of("rank(")), "scalar rank: " + offered("postgresql", "SELECT x FROM t WHERE ran", ""));

      check(offered("postgresql", "SELECT dense_r", "").stream().noneMatch(text -> text.contains("over")), "hypothetical-set aggregate is no window: " + offered("postgresql", "SELECT dense_r", ""));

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
      for (String[] probe : new String[][] {
            {"SELECT percentile_cont(0.5) with", "in"},
            {"SELECT percentile_cont(0.5) WITHIN gr", "oup"},
            {"SELECT a FROM t WHERE b ili", "ke"},
            {"SELECT a FROM t ORDER BY b nu", "lls"},
            {"SELECT a FROM t ORDER BY b DESC nu", "lls"},
            {"UPDATE t SET a = 1 WHERE b = 2 ret", "urning"},
            {"DELETE FROM t WHERE b IN (SELECT c FROM u) ret", "urning"},
            {"INSERT INTO t (a) VALUES (1) ret", "urning"},
            {"SELECT stddev(a) fil", "ter"}})
         check(fact("postgresql", probe[0], List.of()).equals(probe[1]), "PostgreSQL word: " + probe[0]);
      check(fact("starrocks", "SELECT a FROM t ORDER BY b nu", List.of()).equals("lls"), "StarRocks NULLS");
      for (String[] probe : new String[][] {{"mysql", "SELECT a FROM t ORDER BY b nu"}, {"mysql", "SELECT a FROM t WHERE b ili"},
            {"starrocks", "SELECT a FROM t WHERE b ili"}, {"mysql", "DELETE FROM t WHERE b = 2 ret"},
            {"starrocks", "DELETE FROM t WHERE b = 2 ret"}, {"postgresql", "SELECT a FROM t ORDER BY nu"},
            {"postgresql", "SELECT a FROM t WHERE b IS nu"}, {"postgresql", "DELETE FROM t ret"},
            {"postgresql", "UPDATE t SET a = 1 WHERE b IN (SELECT c FROM u WHERE d = 1 ret"},
            {"postgresql", "SELECT a FROM t WHERE b = 1 ret"}, {"postgresql", "SELECT count(*) with"}})
         check(fact(probe[0], probe[1], List.of()).isEmpty(), "no word: " + probe[0] + " " + probe[1]);

      // MERGE exists from PostgreSQL 15; without a known server version nothing is offered.
      String merge = "MERGE INTO t USING s ON t.id = s.id ";
      for (String[] probe : new String[][] {{"merge in", "to"}, {"MERGE INTO t usi", "ng"}, {merge + "WHEN mat", "ched"},
            {merge + "WHEN NOT ma", "tched"}, {merge + "WHEN MATCHED th", "en"}, {merge + "WHEN MATCHED THEN del", "ete"},
            {merge + "WHEN MATCHED THEN up", "date"}, {merge + "WHEN NOT MATCHED THEN ins", "ert"},
            {merge + "WHEN MATCHED THEN DO no", "thing"}}) {
         check(fact("postgresql", probe[0], List.of(), "16.4 (Debian 16.4-1.pgdg120+1)").equals(probe[1]), "MERGE: " + probe[0]);
         check(fact("postgresql", probe[0], List.of(), "14.9").isEmpty(), "no MERGE before 15: " + probe[0]);
         check(fact("postgresql", probe[0], List.of()).isEmpty(), "no MERGE for an unknown version: " + probe[0]);
      }

      // pg_proc buckets above the cap keep every name, not the first overloads in scan order.
      var overloads = new ArrayList<String[]>();
      for (int i = 0; i < 120; i++)
         overloads.add(new String[] {"public", "re_first", "v" + i + " text", "text", "f", "text", "v" + i, "0", "0", "f"});
      overloads.add(new String[] {"pg_catalog", "regexp_replace", "text", "text", "f", "text", "", "0", "0", "f"});
      var context = PredictionEngine.context("c", "postgresql", "s", "SELECT regexp_r", 15, "");
      check(PostgresDialectEval.snapshot(overloads, context.leftText()).popup(context, Long.MAX_VALUE).size() == 1,
         "overloads must not crowd out another name");
      // The "SQL keyword case" setting styles function names too: the typed part is replaced by the styled name.
      var cased = PredictionEngine.context("c", "postgresql", "s", "SELECT String_", 14, "");
      var catalog = PostgresDialectEval.snapshot(CATALOG, cased.leftText());
      String old = GhostPreferences.STORE.getString(GhostPreferences.KEYWORD_CASE);
      try {
         GhostPreferences.STORE.setValue(GhostPreferences.KEYWORD_CASE, "upper");
         var up = catalog.popup(cased, Long.MAX_VALUE).getFirst();
         check(up.suffix().equals("STRING_AGG(") && up.replace() == 7, "upper: " + up);
         GhostPreferences.STORE.setValue(GhostPreferences.KEYWORD_CASE, "lower");
         var low = PostgresDialectEval.snapshot(CATALOG, "SELECT STRING_").popup(
            PredictionEngine.context("c", "postgresql", "s", "SELECT STRING_", 14, ""), Long.MAX_VALUE).getFirst();
         check(low.suffix().equals("string_agg(") && low.replace() == 7, "lower: " + low);
      } finally {
         GhostPreferences.STORE.setValue(GhostPreferences.KEYWORD_CASE, old);
      }
      System.out.println("PostgreSQL dialect knowledge passed");
   }
}
