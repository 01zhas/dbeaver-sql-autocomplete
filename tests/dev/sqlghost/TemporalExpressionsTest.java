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

      if (!failures.isEmpty()) throw new AssertionError(failures.size() + " temporal failures:\n" + String.join("\n", failures));
      System.out.println("Temporal expressions passed");
   }

   private static void check(boolean condition, String message) {
      if (!condition) failures.add(message);
   }
}
