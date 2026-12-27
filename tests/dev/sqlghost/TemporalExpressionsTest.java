package dev.sqlghost;

import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Issue #30: temporal right-hand expressions from the declared column type and dialect, with empty history. */
public class TemporalExpressionsTest {
   private static final LocalDate DAY = LocalDate.of(2026, 12, 4);
   private static final List<String> failures = new ArrayList<>();

   private static List<String> texts(String dialect, TemporalExpressions.Kind kind) {
      return TemporalExpressions.expressions(dialect, kind, DAY).stream().map(TemporalExpressions.Expression::text).toList();
   }

   private static List<String> insertions(String dialect, TemporalExpressions.Kind kind, String typed, String right) {
      return TemporalExpressions.suggestions(dialect, kind, typed, right, DAY).stream().map(TemporalExpressions.Offer::insertion).toList();
   }

   private static List<String> insertionsWith(String typed, String right, LiteralValues.Comparison comparison) {
      return TemporalExpressions.suggestions("postgresql", TemporalExpressions.Kind.TIMESTAMP_TZ, typed, right, DAY, comparison).stream()
         .map(TemporalExpressions.Offer::insertion).toList();
   }

   private static String column(String marked) {
      int caret = marked.indexOf('|');
      String sql = marked.substring(0, caret) + marked.substring(caret + 1);
      var ref = LiteralValues.comparedColumn(sql, caret);
      return ref == null ? null : ref.relation().table().text() + "." + ref.column();
   }

   public static void main(String[] args) {
      // Kind comes from declared JDBC type only; text, numbers and unknown types abstain.
      check(TemporalExpressions.kind(Types.DATE, "date") == TemporalExpressions.Kind.DATE, "DATE");
      check(TemporalExpressions.kind(Types.TIMESTAMP, "timestamp") == TemporalExpressions.Kind.TIMESTAMP, "timestamp");
      check(TemporalExpressions.kind(Types.TIMESTAMP, "timestamptz") == TemporalExpressions.Kind.TIMESTAMP_TZ, "PostgreSQL timestamptz");
      check(TemporalExpressions.kind(Types.TIMESTAMP_WITH_TIMEZONE, "") == TemporalExpressions.Kind.TIMESTAMP_TZ, "JDBC with time zone");
      check(TemporalExpressions.kind(Types.TIMESTAMP, "datetime") == TemporalExpressions.Kind.TIMESTAMP, "MySQL datetime");
      check(TemporalExpressions.kind(Types.VARCHAR, "text") == null, "text abstains");
      check(TemporalExpressions.kind(Types.OTHER, "") == null, "unknown abstains");
      check(TemporalExpressions.kind(Types.INTEGER, "integer") == null, "epoch integer abstains");

      // Dialect spellings.
      check(texts("PostgreSQL", TemporalExpressions.Kind.DATE).equals(List.of("CURRENT_DATE", "DATE '2026-12-04'", "CURRENT_DATE - 7", "date_trunc('month', CURRENT_DATE)")), "PG date " + texts("PostgreSQL", TemporalExpressions.Kind.DATE));
      check(texts("postgresql", TemporalExpressions.Kind.TIMESTAMP).equals(List.of("LOCALTIMESTAMP", "TIMESTAMP '2026-12-04 00:00:00'", "LOCALTIMESTAMP - INTERVAL '7 days'", "date_trunc('month', LOCALTIMESTAMP)")), "PG timestamp");
      check(texts("postgresql", TemporalExpressions.Kind.TIMESTAMP_TZ).equals(List.of("now()", "TIMESTAMPTZ '2026-12-04 00:00:00+00'", "now() - INTERVAL '7 days'", "date_trunc('month', now())")), "PG timestamptz");
      check(texts("MySQL", TemporalExpressions.Kind.DATE).equals(List.of("CURRENT_DATE", "DATE '2026-12-04'", "CURRENT_DATE - INTERVAL 7 DAY", "DATE_FORMAT(CURRENT_DATE, '%Y-%m-01')")), "MySQL date");
      check(texts("mariadb", TemporalExpressions.Kind.TIMESTAMP).equals(List.of("NOW()", "TIMESTAMP '2026-12-04 00:00:00'", "NOW() - INTERVAL 7 DAY", "DATE_FORMAT(NOW(), '%Y-%m-01')")), "MariaDB datetime");
      check(texts("StarRocks", TemporalExpressions.Kind.DATE).equals(List.of("CURRENT_DATE()", "'2026-12-04'", "DATE_SUB(CURRENT_DATE(), INTERVAL 7 DAY)", "DATE_TRUNC('month', CURRENT_DATE())")), "StarRocks date");
      check(texts("starrocks", TemporalExpressions.Kind.TIMESTAMP).equals(List.of("NOW()", "'2026-12-04 00:00:00'", "DATE_SUB(NOW(), INTERVAL 7 DAY)", "DATE_TRUNC('month', NOW())")), "StarRocks datetime");
      // SQLite storage (ISO text, Julian day, Unix epoch) is not verifiable from metadata: no PostgreSQL literal or NOW().
      check(texts("sqlite", TemporalExpressions.Kind.DATE).isEmpty() && texts("sqlite", TemporalExpressions.Kind.TIMESTAMP).isEmpty(), "SQLite abstains");
      check(texts("sqlserver", TemporalExpressions.Kind.DATE).isEmpty() && texts("", TemporalExpressions.Kind.DATE).isEmpty(), "unknown dialect abstains");
      check(texts("postgresql", null).isEmpty(), "no kind, nothing");

      // Typed fragments: open quote completes only the plain literal; auto-closed quote is not duplicated.
      check(insertions("postgresql", TemporalExpressions.Kind.DATE, "", "").equals(List.of("CURRENT_DATE", "DATE '2026-12-04'", "CURRENT_DATE - 7", "date_trunc('month', CURRENT_DATE)")), "empty slot");
      check(insertions("postgresql", TemporalExpressions.Kind.DATE, "'", "").equals(List.of("2026-12-04'")), "open quote: " + insertions("postgresql", TemporalExpressions.Kind.DATE, "'", ""));
      check(insertions("postgresql", TemporalExpressions.Kind.DATE, "'", "'").equals(List.of("2026-12-04")), "auto-closed quote");
      check(insertions("postgresql", TemporalExpressions.Kind.DATE, "DATE '", "'").equals(List.of("2026-12-04")), "typed DATE keyword");
      check(insertions("postgresql", TemporalExpressions.Kind.DATE, "'2027", "'").isEmpty(), "different typed date is not overridden");
      check(insertions("sqlite", TemporalExpressions.Kind.DATE, "'", "'").isEmpty(), "SQLite open quote abstains");

      // "Any time today" on a timestamp after >=: a half-open calendar-day range, never current-instant equality.
      var ge = new LiteralValues.Comparison(">=", "o.created_at");
      var range = TemporalExpressions.suggestions("postgresql", TemporalExpressions.Kind.TIMESTAMP_TZ, "", "", DAY, ge).stream()
         .map(TemporalExpressions.Offer::insertion).toList();
      check(range.equals(List.of("now()", "CURRENT_DATE AND o.created_at < CURRENT_DATE + 1", "TIMESTAMPTZ '2026-12-04 00:00:00+00'",
         "now() - INTERVAL '7 days'", "date_trunc('month', now())")), "PG day range: " + range);
      check(TemporalExpressions.dayRange("mysql", TemporalExpressions.Kind.TIMESTAMP, ">=", "created_at").text()
         .equals("CURRENT_DATE AND created_at < CURRENT_DATE + INTERVAL 1 DAY"), "MySQL day range");
      check(TemporalExpressions.dayRange("starrocks", TemporalExpressions.Kind.TIMESTAMP, ">=", "t.ts").text()
         .equals("CURRENT_DATE() AND t.ts < DATE_ADD(CURRENT_DATE(), INTERVAL 1 DAY)"), "StarRocks day range");
      check(TemporalExpressions.dayRange("postgresql", TemporalExpressions.Kind.DATE, ">=", "d") == null, "a DATE needs no range");
      for (String operator : List.of("=", ">", "<=", "BETWEEN"))
         check(TemporalExpressions.dayRange("postgresql", TemporalExpressions.Kind.TIMESTAMP, operator, "ts") == null, "only >=: " + operator);
      check(TemporalExpressions.dayRange("sqlite", TemporalExpressions.Kind.TIMESTAMP, ">=", "ts") == null, "SQLite abstains");
      check(insertionsWith("C", "", ge).contains("URRENT_DATE AND o.created_at < CURRENT_DATE + 1"), "typed prefix continues the range");
      check(insertionsWith("'", "'", ge).equals(List.of("2026-12-04 00:00:00")), "open quote: literal only " + insertionsWith("'", "'", ge));
      String qualifiedQuoted = "SELECT * FROM orders o WHERE \"o\".\"Created At\" >= ";
      check(LiteralValues.comparison(qualifiedQuoted, qualifiedQuoted.length()).operand().equals("\"o\".\"Created At\""), "quoted qualifier");
      check(insertionsWith("", "x", ge).size() == 4, "text glued to the caret: no range");
      check(insertionsWith("", " ORDER BY 1", ge).size() == 5, "range before a following clause");
      // #30 audit: the range must not swallow a suffix that continues the right-hand expression.
      for (String suffix : List.of(" + INTERVAL '1 day'", " ::timestamp", " - 1", " || 'x'", "\n  + INTERVAL '1 hour'"))
         check(insertionsWith("", suffix, ge).size() == 4, "no range before an expression suffix '" + suffix + "': " + insertionsWith("", suffix, ge));
      for (String end : List.of("", " AND o.flag", ")", ";", "\nOR o.id = 1", " LIMIT 5"))
         check(insertionsWith("", end, ge).size() == 5, "range where the expression ends '" + end + "'");
      String plain = "SELECT * FROM orders o WHERE o.created_at >= ";
      var comparison = LiteralValues.comparison(plain, plain.length());
      check(comparison != null && comparison.operator().equals(">=") && comparison.operand().equals("o.created_at"), "comparison: " + comparison);
      String quotedSql = "SELECT * FROM orders WHERE \"Created At\" >= ";
      var quoted = LiteralValues.comparison(quotedSql, quotedSql.length());
      check(quoted != null && quoted.operand().equals("\"Created At\""), "quoted operand: " + quoted);

      // The compared column: single comparison values only, one relation, never LIKE/IN/IS.
      check("orders.order_date".equals(column("SELECT * FROM orders o WHERE o.order_date = |")), "qualified: " + column("SELECT * FROM orders o WHERE o.order_date = |"));
      check("orders.order_date".equals(column("SELECT * FROM orders WHERE order_date >= |")), "unqualified");
      check("orders.order_date".equals(column("SELECT * FROM orders WHERE order_date BETWEEN |")), "BETWEEN");
      check("orders.order_date".equals(column("SELECT * FROM orders WHERE order_date IN (|")), "#252 IN (: " + column("SELECT * FROM orders WHERE order_date IN (|"));
      check("orders.order_date".equals(column("SELECT * FROM orders WHERE order_date NOT IN ('2026-01-01', |")), "#252 NOT IN second item");
      check(column("SELECT * FROM orders WHERE order_date = (|") == null, "no list item after =");
      String wrap = "SELECT * FROM orders o WHERE DATE(o.created_at) = ";
      check("".equals(LiteralValues.wrappedDateValue(wrap, wrap.length())), "#252 DATE(col) = : " + LiteralValues.wrappedDateValue(wrap, wrap.length()));
      String cast = "SELECT 1 FROM t WHERE CAST(ts AS DATE) >= '2026-1";
      check("'2026-1".equals(LiteralValues.wrappedDateValue(cast, cast.length())), "#252 CAST AS DATE with typed text");
      check(LiteralValues.wrappedDateValue("SELECT 1 FROM t WHERE DATE(ts) IN (", 35) == null, "only comparisons");
      check(LiteralValues.wrappedDateValue("SELECT 1 FROM t", 8) == null, "caret not at a value");
      check("orders.order_date".equals(column("SELECT * FROM orders WHERE order_date < '|'")), "open quote");
      check("orders.Order Date".equals(column("SELECT * FROM orders WHERE \"Order Date\" = |")), "quoted column: " + column("SELECT * FROM orders WHERE \"Order Date\" = |"));
      check(column("SELECT * FROM orders WHERE order_date LIKE '|'") == null, "LIKE abstains");
      check(column("SELECT * FROM orders WHERE order_date IS |") == null, "IS abstains");
      check(column("SELECT * FROM orders, items WHERE order_date = |") == null, "two relations abstain");
      check(column("SELECT * FROM orders WHERE order_date|") == null, "no operator");

      // #251: a text or integer column names its date format in the description; nothing else is a source.
      var d = LocalDate.of(2026, 12, 7);
      check(TemporalExpressions.described(Types.INTEGER, "Business day, yyyyMMdd", "", "", d).get(0).insertion().equals("20261207"), "int yyyymmdd");
      var saved = java.util.Locale.getDefault(java.util.Locale.Category.FORMAT);
      java.util.Locale.setDefault(java.util.Locale.Category.FORMAT, java.util.Locale.forLanguageTag("ar-EG-u-nu-arab"));
      try {
         check(TemporalExpressions.described(Types.INTEGER, "Business day, yyyyMMdd", "", "", d).get(0).insertion().equals("20261207"), "ASCII digits in an Arabic locale");
      } finally {
         java.util.Locale.setDefault(java.util.Locale.Category.FORMAT, saved);
      }
      check(TemporalExpressions.described(Types.VARCHAR, "date as YYYY-MM-DD", "", "", d).get(0).insertion().equals("'2026-12-07'"), "text iso");
      check(TemporalExpressions.described(Types.VARCHAR, "date as YYYY-MM-DD", "'", "'", d).get(0).insertion().equals("2026-12-07"), "open quote");
      check(TemporalExpressions.described(Types.VARCHAR, "load time yyyy-mm-dd hh:mm:ss", "", "", d).get(0).insertion().equals("'2026-12-07 00:00:00'"), "text datetime");
      check(TemporalExpressions.described(Types.VARCHAR, "yyyy-mm-ddThh:mm:ss", "", "", d).get(0).insertion().equals("'2026-12-07T00:00:00'"), "T separator");
      check(TemporalExpressions.described(Types.VARCHAR, "yyyy-mm-dd hh:mm", "", "", d).get(0).insertion().equals("'2026-12-07 00:00'"), "minute precision");
      check(TemporalExpressions.described(Types.VARCHAR, "yyyy-MM-dd HH", "", "", d).get(0).insertion().equals("'2026-12-07 00'"), "hour precision");
      check(TemporalExpressions.described(Types.VARCHAR, "report month yyyymm", "", "", d).get(0).insertion().equals("'202612'"), "yyyymm");
      check(TemporalExpressions.described(Types.VARCHAR, "yyyy-mm-dd hh:mm:ss.SSS", "", "", d).isEmpty(), "fractions are not guessed");
      check(TemporalExpressions.described(Types.VARCHAR, "yyyy-MM-dd'T'HH:mm:ss", "", "", d).isEmpty(), "quoted T is not guessed");
      check(TemporalExpressions.described(Types.VARCHAR, "stored as yyyy-mm-dd.", "", "", d).size() == 1, "a full stop after the format is fine");
      check(TemporalExpressions.described(Types.INTEGER, "iso yyyy-mm-dd", "", "", d).isEmpty(), "an integer cannot hold a dashed date");
      check(TemporalExpressions.described(Types.VARCHAR, "customer name", "", "", d).isEmpty(), "no format named: nothing");
      check(TemporalExpressions.described(Types.VARCHAR, null, "", "", d).isEmpty(), "no description: nothing");
      check(TemporalExpressions.described(Types.DOUBLE, "yyyymmdd", "", "", d).isEmpty(), "other types abstain");

      if (args.length > 0) postgres(args[0]);
      if (!failures.isEmpty()) throw new AssertionError(failures.size() + " temporal failures:\n" + String.join("\n", failures));
      System.out.println("Temporal expressions passed" + (args.length > 0 ? " (with PostgreSQL execution)" : ""));
   }

   /**
    * #30 on a real server (qa/acceptance/postgres-fixture.sql, synthetic data): the kind comes from the server's JDBC
    * metadata, and every offered expression, the quoted literal and the day range are executed in a comparison against
    * that column. Test-time only; the plug-in never executes these while typing.
    */
   private static void postgres(String url) {
      String[][] columns = {{"sales", "orders", "order_date", "DATE"}, {"public", "CamelCaseTable", "CreatedAt", "TIMESTAMP"},
         {"analytics", "fact_order_events", "event_ts", "TIMESTAMP_TZ"}};
      try (var db = java.sql.DriverManager.getConnection(url)) {
         // A bare container has no acceptance fixture: create the three columns this test needs (a no-op where the fixture exists).
         try (var statement = db.createStatement()) {
            statement.execute("CREATE SCHEMA IF NOT EXISTS sales");
            statement.execute("CREATE SCHEMA IF NOT EXISTS analytics");
            statement.execute("CREATE TABLE IF NOT EXISTS sales.orders (order_date date)");
            statement.execute("CREATE TABLE IF NOT EXISTS public.\"CamelCaseTable\" (\"CreatedAt\" timestamp)");
            statement.execute("CREATE TABLE IF NOT EXISTS analytics.fact_order_events (event_ts timestamptz)");
         } catch (java.sql.SQLException e) {
            throw new IllegalStateException("temporal fixture: " + e.getMessage(), e);
         }
         for (String[] column : columns) {
            TemporalExpressions.Kind kind = null;
            try (var rows = db.getMetaData().getColumns(null, column[0], column[1], column[2])) {
               if (rows.next()) kind = TemporalExpressions.kind(rows.getInt("DATA_TYPE"), rows.getString("TYPE_NAME"));
            }
            check(kind != null && kind.name().equals(column[3]), column[2] + " kind from server metadata: " + kind);
            if (kind == null) continue;
            String operand = "\"" + column[2] + "\"", from = column[0] + ".\"" + column[1] + "\"";
            var expressions = new ArrayList<>(TemporalExpressions.expressions("postgresql", kind, LocalDate.now()));
            expressions.add(TemporalExpressions.quoted("postgresql", kind, LocalDate.now()));
            for (var expression : expressions) execute(db, "SELECT count(*) FROM " + from + " WHERE " + operand + " = " + expression.text());
            var range = TemporalExpressions.dayRange("postgresql", kind, ">=", operand);
            if (kind != TemporalExpressions.Kind.DATE) {
               check(range != null, column[2] + " day range offered");
               if (range != null) execute(db, "SELECT count(*) FROM " + from + " WHERE " + operand + " >= " + range.text());
            }
         }
         semantics(db);
      } catch (java.sql.SQLException e) {
         failures.add("PostgreSQL: " + e.getMessage());
      }
   }

   /**
    * #30 audit: the rows selected after accepting an offer, inserted as the editor would (typed prefix, offer, unchanged
    * right context). Rows: 1 today 12:00, 2 tomorrow 12:00, 3 yesterday 12:00, 4 today 00:00, 5 tomorrow 00:00.
    */
   private static void semantics(java.sql.Connection db) throws java.sql.SQLException {
      boolean auto = db.getAutoCommit();
      db.setAutoCommit(false);
      try (var sql = db.createStatement()) {
         for (String type : List.of("timestamp", "timestamptz")) {
            sql.execute("DROP TABLE IF EXISTS pg_temp.sg_day");
            sql.execute("CREATE TEMP TABLE sg_day(id int, \"Event Ts\" " + type + ", flag boolean)");
            sql.execute("INSERT INTO sg_day VALUES (1, CURRENT_DATE + time '12:00', true), (2, CURRENT_DATE + 1 + time '12:00', true),"
               + " (3, CURRENT_DATE - 1 + time '12:00', true), (4, CURRENT_DATE + time '00:00', false), (5, CURRENT_DATE + 1 + time '00:00', true)");
            var kind = type.equals("timestamp") ? TemporalExpressions.Kind.TIMESTAMP : TemporalExpressions.Kind.TIMESTAMP_TZ;
            for (String operand : List.of("f.\"Event Ts\"", "\"Event Ts\"")) {
               String prefix = "SELECT id FROM sg_day f WHERE " + operand + " >= ";
               String[][] cases = {{"", "1,4"}, {" AND f.flag", "1"}, {"\nORDER BY id", "1,4"}};
               for (String[] c : cases) {
                  var offers = TemporalExpressions.suggestions("postgresql", kind, "", c[0], LocalDate.now(),
                     LiteralValues.comparison(prefix, prefix.length()));
                  var range = offers.stream().filter(o -> o.insertion().contains(" AND ")).findFirst();
                  check(range.isPresent(), type + " " + operand + ": range offered before '" + c[0] + "'");
                  if (range.isPresent()) check(ids(sql, prefix + range.get().insertion() + c[0]).equals(c[1]),
                     type + " " + operand + " right '" + c[0] + "': expected rows " + c[1] + ", got " + ids(sql, prefix + range.get().insertion() + c[0]));
               }
               for (String suffix : List.of(" + INTERVAL '1 day'", " ::timestamp")) {
                  var offers = TemporalExpressions.suggestions("postgresql", kind, "", suffix, LocalDate.now(),
                     LiteralValues.comparison(prefix, prefix.length()));
                  check(offers.stream().noneMatch(o -> o.insertion().contains(" AND ")), type + " " + operand + ": no range before '" + suffix + "'");
                  for (var offer : offers) ids(sql, prefix + offer.insertion() + suffix); // still valid single expressions
               }
            }
         }
      } finally {
         db.rollback();
         db.setAutoCommit(auto);
      }
   }

   private static String ids(java.sql.Statement sql, String query) {
      try (var rows = sql.executeQuery(query.contains("ORDER BY") ? query : query + " ORDER BY id")) {
         var ids = new ArrayList<String>();
         while (rows.next()) ids.add(rows.getString(1));
         return String.join(",", ids);
      } catch (java.sql.SQLException e) {
         failures.add("rejected by PostgreSQL: " + query + " — " + e.getMessage());
         return "error";
      }
   }

   private static void execute(java.sql.Connection db, String sql) {
      try (var statement = db.createStatement(); var rows = statement.executeQuery(sql)) {
         check(rows.next(), "no result: " + sql);
      } catch (java.sql.SQLException e) {
         failures.add("rejected by PostgreSQL: " + sql + " — " + e.getMessage());
      }
   }

   private static void check(boolean condition, String message) {
      if (!condition) failures.add(message);
   }
}
