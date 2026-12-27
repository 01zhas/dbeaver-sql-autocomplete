package dev.sqlghost;

import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Right-hand expressions for a comparison against a column whose declared type is temporal (#30). Works without
 * history: the current date or instant in the dialect's documented spelling, and a typed literal to edit.
 * The type comes from JDBC metadata only, never from the column name; unknown dialects and SQLite (whose storage
 * convention metadata cannot verify) get nothing.
 */
final class TemporalExpressions {
   enum Kind { DATE, TIMESTAMP, TIMESTAMP_TZ }
   record Expression(String text, String detail) {}
   record Offer(String insertion, Expression expression) {}

   /** Marks a list row as a date offer (carried in {@code Choice.columnAlias}): an automatic list stays open for it. */
   static final String MARK = "\u0000temporal";

   static boolean is(CompletionChoices.Choice choice) {
      return MARK.equals(choice.columnAlias());
   }

   private TemporalExpressions() {}

   /** The temporal kind of a declared column type, or null for text, numbers and unknown types. */
   static Kind kind(int jdbcType, String typeName) {
      String name = typeName == null ? "" : typeName.toLowerCase(Locale.ROOT).strip();
      // Oracle reports "TIMESTAMP(6) WITH TIME ZONE" with its own JDBC type code.
      if (jdbcType == Types.TIMESTAMP_WITH_TIMEZONE || name.equals("timestamptz") || name.equals("timestamp with time zone")
            || name.matches("timestamp\\(\\d\\) with time zone"))
         return Kind.TIMESTAMP_TZ;
      if (jdbcType == Types.DATE || name.equals("date")) return Kind.DATE;
      if (jdbcType == Types.TIMESTAMP || name.equals("timestamp") || name.equals("timestamp without time zone")
            || name.equals("datetime")) return Kind.TIMESTAMP;
      return null;
   }

   private static String dialect(String dialect) {
      String name = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      if (name.contains("starrocks") || name.contains("doris")) return "starrocks";
      if (name.contains("postgres")) return "postgresql";
      if (name.contains("mysql") || name.contains("mariadb")) return "mysql";
      if (name.contains("oracle")) return "oracle";
      return "";
   }

   /** Documented spellings for {@code dialect}; {@code today} only illustrates the literal's format. */
   static List<Expression> expressions(String dialect, Kind kind, LocalDate today) {
      if (kind == null) return List.of();
      String date = today.toString(), midnight = date + " 00:00:00";
      var result = new ArrayList<Expression>();
      switch (dialect(dialect)) {
         case "postgresql" -> {
            switch (kind) {
               case DATE -> {
                  result.add(new Expression("CURRENT_DATE", "Current date (session time zone)"));
                  result.add(new Expression("DATE '" + date + "'", "Date literal: DATE 'YYYY-MM-DD'"));
               }
               case TIMESTAMP -> {
                  result.add(new Expression("LOCALTIMESTAMP", "Current instant as timestamp without time zone"));
                  result.add(new Expression("TIMESTAMP '" + midnight + "'", "Timestamp literal: TIMESTAMP 'YYYY-MM-DD hh:mm:ss'"));
               }
               case TIMESTAMP_TZ -> {
                  result.add(new Expression("now()", "Current instant (transaction start)"));
                  result.add(new Expression("TIMESTAMPTZ '" + midnight + "+00'", "Timestamp literal with offset: 'YYYY-MM-DD hh:mm:ss+hh'"));
               }
            }
         }
         case "mysql" -> {
            if (kind == Kind.DATE) {
               result.add(new Expression("CURRENT_DATE", "Current date (session time zone)"));
               result.add(new Expression("DATE '" + date + "'", "Date literal: DATE 'YYYY-MM-DD'"));
            } else {
               result.add(new Expression("NOW()", "Current instant (statement start, session time zone)"));
               result.add(new Expression("TIMESTAMP '" + midnight + "'", "Timestamp literal: TIMESTAMP 'YYYY-MM-DD hh:mm:ss'"));
            }
         }
         case "starrocks" -> {
            if (kind == Kind.DATE) {
               result.add(new Expression("CURRENT_DATE()", "Current date"));
               result.add(new Expression("'" + date + "'", "Date string: 'YYYY-MM-DD'"));
            } else {
               result.add(new Expression("NOW()", "Current instant"));
               result.add(new Expression("'" + midnight + "'", "Datetime string: 'YYYY-MM-DD hh:mm:ss'"));
            }
         }
         // An Oracle DATE also holds a time of day, so "today" is truncated.
         case "oracle" -> {
            switch (kind) {
               case DATE -> {
                  result.add(new Expression("TRUNC(CURRENT_DATE)", "Today at midnight (session time zone)"));
                  result.add(new Expression("DATE '" + date + "'", "Date literal: DATE 'YYYY-MM-DD'"));
               }
               case TIMESTAMP -> {
                  result.add(new Expression("LOCALTIMESTAMP", "Current instant in the session time zone"));
                  result.add(new Expression("TIMESTAMP '" + midnight + "'", "Timestamp literal: TIMESTAMP 'YYYY-MM-DD hh:mm:ss'"));
               }
               case TIMESTAMP_TZ -> {
                  result.add(new Expression("CURRENT_TIMESTAMP", "Current instant with the session time zone"));
                  result.add(new Expression("TIMESTAMP '" + midnight + " +00:00'", "Timestamp literal with offset"));
               }
            }
         }
         default -> { }
      }
      result.addAll(relative(dialect(dialect), kind));
      return List.copyOf(result);
   }

   /** Typical bounds of a filter: seven days back and the start of the month, in each dialect's documented spelling. */
   private static List<Expression> relative(String dialect, Kind kind) {
      boolean date = kind == Kind.DATE;
      String back = "7 days ago", month = "Start of the current month";
      return switch (dialect) {
         case "postgresql" -> List.of(
            new Expression(date ? "CURRENT_DATE - 7" : kind == Kind.TIMESTAMP ? "LOCALTIMESTAMP - INTERVAL '7 days'" : "now() - INTERVAL '7 days'", back),
            new Expression("date_trunc('month', " + (date ? "CURRENT_DATE" : kind == Kind.TIMESTAMP ? "LOCALTIMESTAMP" : "now()") + ")", month));
         case "mysql" -> List.of(
            new Expression(date ? "CURRENT_DATE - INTERVAL 7 DAY" : "NOW() - INTERVAL 7 DAY", back),
            new Expression("DATE_FORMAT(" + (date ? "CURRENT_DATE" : "NOW()") + ", '%Y-%m-01')", month));
         case "starrocks" -> List.of(
            new Expression(date ? "DATE_SUB(CURRENT_DATE(), INTERVAL 7 DAY)" : "DATE_SUB(NOW(), INTERVAL 7 DAY)", back),
            new Expression("DATE_TRUNC('month', " + (date ? "CURRENT_DATE()" : "NOW()") + ")", month));
         case "oracle" -> List.of(
            new Expression(date ? "TRUNC(CURRENT_DATE) - 7" : kind == Kind.TIMESTAMP ? "LOCALTIMESTAMP - INTERVAL '7' DAY"
               : "CURRENT_TIMESTAMP - INTERVAL '7' DAY", back),
            new Expression("TRUNC(CURRENT_DATE, 'MM')", month));
         default -> List.of();
      };
   }

   /**
    * #30 "any time today" for a timestamp column after {@code >=}: the half-open range [today, tomorrow) in the
    * session time zone, completing the comparison with {@code AND <operand> < tomorrow}. Calendar-day arithmetic,
    * not 24 hours, so DST transitions keep whole days. Null for dates, other operators and unsupported dialects.
    */
   static Expression dayRange(String dialect, Kind kind, String operator, String operand) {
      if (kind != Kind.TIMESTAMP && kind != Kind.TIMESTAMP_TZ || !">=".equals(operator) || operand == null || operand.isBlank()) return null;
      String detail = "Any time today: [today, tomorrow) in the session time zone, by calendar day";
      return switch (dialect(dialect)) {
         case "oracle" -> new Expression("TRUNC(CURRENT_DATE) AND " + operand + " < TRUNC(CURRENT_DATE) + 1", detail);
         case "postgresql" -> new Expression("CURRENT_DATE AND " + operand + " < CURRENT_DATE + 1", detail);
         case "mysql" -> new Expression("CURRENT_DATE AND " + operand + " < CURRENT_DATE + INTERVAL 1 DAY", detail);
         case "starrocks" -> new Expression("CURRENT_DATE() AND " + operand + " < DATE_ADD(CURRENT_DATE(), INTERVAL 1 DAY)", detail);
         default -> null;
      };
   }

   /**
    * #30: the day range adds a second predicate, so it is offered only where the right-hand expression verifiably
    * ends at the caret: nothing, a closing parenthesis or semicolon, or a keyword that starts the next predicate or
    * clause. A suffix such as {@code + INTERVAL '1 day'} or {@code ::timestamp} would otherwise attach to the range's
    * upper bound and change which rows match.
    */
   private static final java.util.regex.Pattern EXPRESSION_END = java.util.regex.Pattern.compile(
      "(?is)\\s*(|[);].*|(AND|OR|ORDER|GROUP|HAVING|LIMIT|OFFSET|FETCH|UNION|INTERSECT|EXCEPT|WINDOW|RETURNING)\\b.*)");

   static boolean endsExpression(String right) {
      return right.isEmpty() || (Character.isWhitespace(right.charAt(0)) || ");".indexOf(right.charAt(0)) >= 0) && EXPRESSION_END.matcher(right).matches();
   }

   private static final java.util.regex.Pattern FORMAT = java.util.regex.Pattern.compile(
      "(?i)\\b(yyyy-mm-dd(?:[ T]hh(?::(?:mi|mm))?(?::ss)?)?|yyyymmdd|yyyymm|yyyy/mm/dd|dd\\.mm\\.yyyy)\\b");

   /**
    * #251: a date kept in a text or integer column has no type to read, but its owner often writes the format in the column
    * description (JDBC REMARKS, already loaded with the column; no extra query). Only a format named there is offered, as
    * today's date in that format; a column name or a guess never is. {@code description}: the text after "Description:".
    */
   static List<Offer> described(int jdbcType, String description, String typed, String right, LocalDate today) {
      boolean number = jdbcType == Types.INTEGER || jdbcType == Types.BIGINT || jdbcType == Types.SMALLINT || jdbcType == Types.TINYINT;
      boolean text = jdbcType == Types.VARCHAR || jdbcType == Types.CHAR || jdbcType == Types.LONGVARCHAR || jdbcType == Types.NVARCHAR;
      if (description == null || !(number || text) || typed.startsWith("'") && number) return List.of();
      var found = FORMAT.matcher(description);
      if (!found.find()) return List.of();
      // A longer or different format (fractions, quoted T, a zone) is not rendered by guessing: abstain.
      if (description.substring(found.end()).matches("(?s)(\\.[A-Za-z0-9]|['A-Za-z0-9_:/-]).*")
            || found.start() > 0 && "'\"/-_.".indexOf(description.charAt(found.start() - 1)) >= 0) return List.of();
      String shown = found.group(1), format = shown.toLowerCase(Locale.ROOT);
      String value = switch (format.length() > 10 && format.startsWith("yyyy-mm-dd") ? "yyyy-mm-dd hh" : format) {
         case "yyyymmdd" -> String.format(Locale.ROOT, "%tY%<tm%<td", today);
         case "yyyymm" -> String.format(Locale.ROOT, "%tY%<tm", today);
         case "yyyy/mm/dd" -> String.format(Locale.ROOT, "%tY/%<tm/%<td", today);
         case "dd.mm.yyyy" -> String.format(Locale.ROOT, "%td.%<tm.%<tY", today);
         case "yyyy-mm-dd" -> today.toString();
         // The separator and the precision are the ones the description names: a text column compares them literally.
         default -> today + shown.substring(10, 11) + shown.substring(11).replaceAll("(?i)hh|mi|mm|ss", "00");
      };
      if (number && !value.chars().allMatch(Character::isDigit)) return List.of();
      String literal = number ? value : "'" + value + "'";
      var expression = new Expression(literal, "Format from the column description: " + found.group(1));
      String insertion = LiteralValues.insertion(literal, typed, right);
      return insertion.isEmpty() ? List.of() : List.of(new Offer(insertion, expression));
   }

   /** The plain quoted literal for an already opened quote; null when the dialect is not supported. */
   static Expression quoted(String dialect, Kind kind, LocalDate today) {
      if (kind == null || dialect(dialect).isEmpty()) return null;
      String text = kind == Kind.DATE ? today.toString() : today + " 00:00:00";
      return new Expression("'" + text + "'", kind == Kind.DATE ? "Date string: 'YYYY-MM-DD'" : "Timestamp string: 'YYYY-MM-DD hh:mm:ss'");
   }

   /** Insertions for the value typed so far; respects an auto-closed quote right of the caret. */
   static List<Offer> suggestions(String dialect, Kind kind, String typed, String right, LocalDate today) {
      return suggestions(dialect, kind, typed, right, today, null);
   }

   /** As above; {@code comparison} adds the day range after {@code >=} (second, after the current instant). */
   static List<Offer> suggestions(String dialect, Kind kind, String typed, String right, LocalDate today, LiteralValues.Comparison comparison) {
      var candidates = typed.startsWith("'") ? java.util.Optional.ofNullable(quoted(dialect, kind, today)).map(List::of).orElse(List.of())
         : expressions(dialect, kind, today);
      Expression range = typed.startsWith("'") || comparison == null ? null : dayRange(dialect, kind, comparison.operator(), comparison.operand());
      if (range != null && endsExpression(right)) {
         var withRange = new ArrayList<>(candidates);
         withRange.add(Math.min(1, withRange.size()), range);
         candidates = withRange;
      }
      var result = new ArrayList<Offer>();
      for (var expression : candidates) {
         String insertion = LiteralValues.insertion(expression.text(), typed, right);
         if (!insertion.isEmpty()) result.add(new Offer(insertion, expression));
      }
      return List.copyOf(result);
   }
}
