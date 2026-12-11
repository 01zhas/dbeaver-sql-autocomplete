package dev.sqlghost;

import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/** Workstream F: Oracle words, functions, snippets and version limits; none of them reaches another dialect. */
public final class OracleDialectTest {
   private static final List<String> OTHERS = List.of("postgresql", "starrocks", "mysql", "sqlite", "");
   private static final String V19 = "Oracle Database 19c Enterprise Edition Release 19.0.0.0.0 - Production\nVersion 19.3.0.0.0";
   private static final String V11 = "Oracle Database 11g Release 11.2.0.4.0 - 64bit Production";

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static PredictionEngine.SQLContext context(String dialect, String sql) {
      return PredictionEngine.context("c", dialect, "s", sql, sql.length(), "");
   }

   private static String fact(String dialect, String sql, String version) {
      return SqlSyntax.grammarFact(context(dialect, sql), List.of(), true, version);
   }

   private static List<String> words(String dialect, String sql, String version) {
      var context = context(dialect, sql);
      return SqlSyntax.choices(context.parser().syntax(), List.of(), true, sql, dialect, List.of(), List.of(), version).stream()
         .map(row -> (context.partialToken() + row.suffix()).toUpperCase(Locale.ROOT)).toList();
   }

   private static List<String> functions(String product, String sql, String version) {
      var context = context(product, sql);
      var snapshot = new DatabaseCapabilities.Snapshot(product, version, "", List.of(), List.of(), false);
      check(snapshot.best(context, Long.MAX_VALUE).isEmpty(), "an unverified function became automatic: " + sql);
      return snapshot.popup(context, Long.MAX_VALUE).stream().map(row -> context.partialToken() + row.suffix()).toList();
   }

   private static List<String> snippets(String dialect, String sql, String version) {
      return SqlSnippets.choices(context(dialect, sql).parser().syntax(), dialect, "", false, sql, version).stream()
         .map(CompletionChoices.Choice::suffix).toList();
   }

   public static void main(String[] args) {
      String from = "SELECT employee_id FROM hr.employees ";
      String merge = "MERGE INTO hr.employees t USING hr.staging s ON (t.id = s.id) ";
      for (String[] probe : new String[][] {
            {from + "WHERE salary > 0 conn", "ect"},
            {from + "START wi", "th"},
            {from + "CONNECT BY pri", "or"},
            {from + "CONNECT BY PRIOR id = boss ORDER sib", "lings"},
            {from + "ORDER BY salary fet", "ch"},
            {from + "FETCH fi", "rst"},
            {from + "minu", "s"},
            {"MERGE INTO hr.employees t usi", "ng"},
            {merge + "WHEN MAT", "CHED"},
            {merge + "WHEN NOT MATCHED th", "en"},
            {"SELECT listagg(name, ',') wit", "hin"},
            {"SELECT employee_id FROM hr.employees WHERE hired < sysd", "ate"}}) {
         check(fact("oracle", probe[0], V19).equals(probe[1]), "Oracle word: " + probe[0] + " -> " + fact("oracle", probe[0], V19));
         for (String other : OTHERS)
            // PostgreSQL 15+ has MERGE too (#182).
            if (!(other.equals("postgresql") && probe[0].startsWith("MERGE")))
               check(!fact(other, probe[0], V19).equals(probe[1]), "Oracle word in '" + other + "': " + probe[0]);
      }

      // Row limiting is 12.1; an unknown version is treated as older.
      check(fact("oracle", from + "ORDER BY salary fet", V11).isEmpty() && fact("oracle", from + "ORDER BY salary fet", "").isEmpty(),
         "FETCH before 12.1");
      check(words("oracle", from + "fe", V19).contains("FETCH FIRST") && !words("oracle", from + "fe", V11).contains("FETCH FIRST"), "list gate");
      check(!SqlSyntax.oracleAtLeast("12.1.0.1.0", "12.1.0.2") && SqlSyntax.oracleAtLeast("12.1.0.2.0", "12.1.0.2")
         && SqlSyntax.oracleAtLeast(V19, "12.2") && !SqlSyntax.oracleAtLeast(V19, "21"), "version comparison");

      check(!words("oracle", from + "li", V19).contains("LIMIT") && words("postgresql", from + "li", V19).contains("LIMIT"), "LIMIT");
      for (String other : OTHERS)
         check(!words(other, from + "conn", V19).contains("CONNECT BY"), "CONNECT BY in " + other);
      for (String word : List.of("LIMIT", "ILIKE", "RECURSIVE", "QUALIFY"))
         check(!SqlSyntax.offersHere("oracle", List.of("SELECT", "A", "FROM", "T"), word, false), "Oracle rejects " + word);
      var opening = SqlSyntax.openingChoices(context("oracle", "MER").parser().syntax(), "MER", true, List.of(),
         java.util.Map.of(), "oracle", V19);
      check(opening.stream().anyMatch(row -> row.suffix().equals("GE INTO")) && opening.stream().anyMatch(SqlSnippets::is), "MERGE opening");

      check(functions("oracle", "SELECT nv", V19).containsAll(List.of("nvl(", "nvl2(")), "NVL");
      check(functions("oracle", "SELECT deco", "").equals(List.of("decode(")), "DECODE");
      check(functions("oracle", "SELECT json_tr", V19).isEmpty() && !functions("oracle", "SELECT json_tr", "21.0.0.0.0").isEmpty(), "21 function");
      check(functions("oracle", "SELECT lista", V19).equals(List.of("listagg(")), "LISTAGG");
      check(functions("oracle", "SELECT a FROM t WHERE lista", V19).isEmpty(), "aggregate in WHERE");
      for (String other : List.of("postgresql", "starrocks", "mysql", "sqlite"))
         check(functions(other, "SELECT deco", "").isEmpty(), "DECODE in " + other);

      var list = snippets("oracle", "SELECT ", V19);
      check(list.stream().anyMatch(s -> s.startsWith("DECODE(")) && list.stream().anyMatch(s -> s.startsWith("LISTAGG(")), "expressions: " + list);
      var after = snippets("oracle", from, V19);
      check(after.stream().anyMatch(s -> s.startsWith("START WITH")) && after.contains("FETCH FIRST row_count ROWS ONLY"), "clauses: " + after);
      check(snippets("oracle", from, V11).stream().noneMatch(s -> s.startsWith("FETCH")), "FETCH snippet before 12.1");
      for (String other : OTHERS) {
         var rows = snippets(other, from, V19);
         check(rows.stream().noneMatch(s -> s.startsWith("START WITH") || s.startsWith("FETCH") || s.startsWith("DECODE")),
            "Oracle snippet in '" + other + "': " + rows);
         check(snippets(other, "SELECT ", V19).stream().noneMatch(s -> s.startsWith("DECODE") || s.startsWith("LISTAGG")), "in " + other);
      }
      var statement = SqlSnippets.statements(context("oracle", "mer").parser().syntax(), "oracle", "mer").getFirst().suffix();
      check(statement.startsWith("merge into target_table t using source_table s on (join_condition)"), statement);
      var fields = SqlSnippets.expand(statement).fields();
      check(fields.stream().map(SqlSnippets.Field::name).toList().equals(List.of("target_table", "source_table", "join_condition",
         "update_assignments", "insert_columns", "insert_values")), "MERGE fields: " + fields);

      var today = LocalDate.of(2026, 1, 2);
      var date = TemporalExpressions.kind(Types.TIMESTAMP, "DATE");
      check(TemporalExpressions.expressions("oracle", date, today).getFirst().text().equals("TRUNC(CURRENT_DATE)"), "Oracle date");
      check(TemporalExpressions.kind(-101, "TIMESTAMP(6) WITH TIME ZONE") == TemporalExpressions.Kind.TIMESTAMP_TZ, "Oracle time zone type");
      System.out.println("Oracle dialect knowledge passed");
   }
}
