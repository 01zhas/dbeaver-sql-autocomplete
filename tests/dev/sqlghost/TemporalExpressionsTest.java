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
      check(texts("PostgreSQL", TemporalExpressions.Kind.DATE).equals(List.of("CURRENT_DATE", "DATE '2026-12-04'")), "PG date " + texts("PostgreSQL", TemporalExpressions.Kind.DATE));
      check(texts("postgresql", TemporalExpressions.Kind.TIMESTAMP).equals(List.of("LOCALTIMESTAMP", "TIMESTAMP '2026-12-04 00:00:00'")), "PG timestamp");
      check(texts("postgresql", TemporalExpressions.Kind.TIMESTAMP_TZ).equals(List.of("now()", "TIMESTAMPTZ '2026-12-04 00:00:00+00'")), "PG timestamptz");
      check(texts("MySQL", TemporalExpressions.Kind.DATE).equals(List.of("CURRENT_DATE", "DATE '2026-12-04'")), "MySQL date");
      check(texts("mariadb", TemporalExpressions.Kind.TIMESTAMP).equals(List.of("NOW()", "TIMESTAMP '2026-12-04 00:00:00'")), "MariaDB datetime");
      check(texts("StarRocks", TemporalExpressions.Kind.DATE).equals(List.of("CURRENT_DATE()", "'2026-12-04'")), "StarRocks date");
      check(texts("starrocks", TemporalExpressions.Kind.TIMESTAMP).equals(List.of("NOW()", "'2026-12-04 00:00:00'")), "StarRocks datetime");
      // SQLite storage (ISO text, Julian day, Unix epoch) is not verifiable from metadata: no PostgreSQL literal or NOW().
      check(texts("sqlite", TemporalExpressions.Kind.DATE).isEmpty() && texts("sqlite", TemporalExpressions.Kind.TIMESTAMP).isEmpty(), "SQLite abstains");
      check(texts("oracle", TemporalExpressions.Kind.DATE).isEmpty() && texts("", TemporalExpressions.Kind.DATE).isEmpty(), "unknown dialect abstains");
      check(texts("postgresql", null).isEmpty(), "no kind, nothing");

      // Typed fragments: open quote completes only the plain literal; auto-closed quote is not duplicated.
      check(insertions("postgresql", TemporalExpressions.Kind.DATE, "", "").equals(List.of("CURRENT_DATE", "DATE '2026-12-04'")), "empty slot");
      check(insertions("postgresql", TemporalExpressions.Kind.DATE, "'", "").equals(List.of("2026-12-04'")), "open quote: " + insertions("postgresql", TemporalExpressions.Kind.DATE, "'", ""));
      check(insertions("postgresql", TemporalExpressions.Kind.DATE, "'", "'").equals(List.of("2026-12-04")), "auto-closed quote");
      check(insertions("postgresql", TemporalExpressions.Kind.DATE, "DATE '", "'").equals(List.of("2026-12-04")), "typed DATE keyword");
      check(insertions("postgresql", TemporalExpressions.Kind.DATE, "'2027", "'").isEmpty(), "different typed date is not overridden");
      check(insertions("sqlite", TemporalExpressions.Kind.DATE, "'", "'").isEmpty(), "SQLite open quote abstains");

      // "Any time today" on a timestamp after >=: a half-open calendar-day range, never current-instant equality.
      var ge = new LiteralValues.Comparison(">=", "o.created_at");
      var range = TemporalExpressions.suggestions("postgresql", TemporalExpressions.Kind.TIMESTAMP_TZ, "", "", DAY, ge).stream()
         .map(TemporalExpressions.Offer::insertion).toList();
      check(range.equals(List.of("now()", "CURRENT_DATE AND o.created_at < CURRENT_DATE + 1", "TIMESTAMPTZ '2026-12-04 00:00:00+00'")),
         "PG day range: " + range);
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
      check(insertionsWith("", "x", ge).size() == 2, "text glued to the caret: no range");
      check(insertionsWith("", " ORDER BY 1", ge).size() == 3, "range before a following clause");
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
      check("orders.order_date".equals(column("SELECT * FROM orders WHERE order_date < '|'")), "open quote");
      check("orders.Order Date".equals(column("SELECT * FROM orders WHERE \"Order Date\" = |")), "quoted column: " + column("SELECT * FROM orders WHERE \"Order Date\" = |"));
      check(column("SELECT * FROM orders WHERE order_date LIKE '|'") == null, "LIKE abstains");
      check(column("SELECT * FROM orders WHERE order_date IN (|") == null, "IN abstains");
      check(column("SELECT * FROM orders WHERE order_date IS |") == null, "IS abstains");
      check(column("SELECT * FROM orders, items WHERE order_date = |") == null, "two relations abstain");
      check(column("SELECT * FROM orders WHERE order_date|") == null, "no operator");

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
      } catch (java.sql.SQLException e) {
         failures.add("PostgreSQL: " + e.getMessage());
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
