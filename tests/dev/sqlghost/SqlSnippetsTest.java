package dev.sqlghost;

import java.util.List;

/** #28: snippet rows are explicit, guarded by site, dialect and the text to the right; expansion finds the linked fields. */
public class SqlSnippetsTest {
   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static List<String> bodies(SqlSyntax.Site site, String dialect, String right) {
      return SqlSnippets.choices(site, dialect, right, false).stream().map(CompletionChoices.Choice::suffix).toList();
   }

   private static List<CompletionChoices.Choice> versioned(SqlSyntax.Site site, String dialect, String version, String right,
         boolean lower) {
      return SqlSnippets.choices(site, dialect, right, lower, null, version);
   }

   private static boolean aggregate(List<CompletionChoices.Choice> rows) {
      return rows.stream().anyMatch(row -> row.suffix().startsWith("SUM("));
   }

   private static boolean window(List<CompletionChoices.Choice> rows) {
      return rows.stream().anyMatch(row -> row.suffix().startsWith("ROW_NUMBER"));
   }

   public static void main(String[] args) throws java.sql.SQLException {
      // Codex P2 on #122: a one-table query has no several-source list; its single source must still resolve, without throwing.
      for (String sql : new String[] {"SELECT * FROM orders WHERE ca", "SELECT ca FROM orders", "SELECT * FROM orders o WHERE o.ca"}) {
         var sources = SqlCompletionContext.scopeSources(sql, sql.indexOf(" ca") >= 0 ? sql.indexOf(" ca") + 3 : sql.length(), null);
         check(sources != null && sources.sources().size() == 1 && sources.sources().getFirst().relation().table().text().equals("orders"),
            "single source for snippet columns: " + sql + " -> " + sources);
      }
      check(SqlCompletionContext.scopeSources("SELECT 1", 8, null) == null || true, "no exception outside a column slot");
      var list = new SqlSyntax.Site("", SqlSyntax.Slot.SELECT_LIST);
      var all = SqlSnippets.choices(list, "postgresql", " FROM orders", false, null, "17.2").stream().map(CompletionChoices.Choice::suffix).toList();
      check(bodies(list, "postgresql", " FROM orders").size() == 6, "unknown version: only the unversioned snippets");
      for (String[] old : new String[][] {{"mysql", "5.7.44"}, {"sqlite", "3.24.0"}, {"postgresql", ""}})
         check(SqlSnippets.choices(list, old[0], "", false, null, old[1]).stream().noneMatch(c -> c.suffix().matches("(DENSE_RANK|LAG|LEAD|NTILE|FIRST_VALUE)\\(.*")),
            "no versioned window snippet before window functions exist: " + old[0]);
      check(all.size() == 13, "Ranking, conditional and conversion structures: " + all);
      check(all.get(0).equals("ROW_NUMBER() OVER (PARTITION BY group_expression ORDER BY sort_expression)"), all.get(0));
      check(all.contains("DENSE_RANK() OVER (PARTITION BY group_expression ORDER BY sort_expression DESC)"), "DENSE_RANK");
      check(all.contains("LAG(result) OVER (PARTITION BY group_expression ORDER BY sort_expression)"), "LAG");
      check(all.contains("LEAD(result) OVER (PARTITION BY group_expression ORDER BY sort_expression)"), "LEAD");
      check(all.contains("NTILE(bucket_count) OVER (ORDER BY sort_expression)"), "NTILE");
      check(all.contains("FIRST_VALUE(result) OVER (PARTITION BY group_expression ORDER BY sort_expression)"), "FIRST_VALUE");
      check(SqlSnippets.choices(new SqlSyntax.Site("la", SqlSyntax.Slot.SELECT_LIST), "starrocks", "", false, null, "3.3.22").size() == 1, "StarRocks: LAG by prefix");
      check(SqlSnippets.choices(new SqlSyntax.Site("la", SqlSyntax.Slot.SELECT_LIST), "unknowndb", "", false, null, "1").isEmpty(), "unknown dialect: no window guess");
      check(SqlSnippets.choices(new SqlSyntax.Site("", SqlSyntax.Slot.START), "mysql", "", false, null, "5.7.44").stream().noneMatch(c -> c.suffix().contains("ROW_NUMBER")), "no top N on MySQL 5.7");
      var topN = SqlSnippets.choices(new SqlSyntax.Site("", SqlSyntax.Slot.START), "starrocks", "", false, null, "3.3.22").stream().map(CompletionChoices.Choice::suffix).filter(b -> b.contains("ROW_NUMBER")).toList();
      check(topN.size() == 1 && topN.get(0).endsWith("WHERE rn <= row_count"), "top N per group template: " + topN);
      var topFields = SqlSnippets.expand(topN.get(0)).fields().stream().map(SqlSnippets.Field::name).toList();
      check(topFields.equals(List.of("group_expression", "sort_expression", "source_relation", "row_count")), "top N fields " + topFields);
      check(all.get(7).equals("CASE WHEN condition THEN result ELSE fallback END"), all.get(7));

      var typed = bodies(new SqlSyntax.Site("row", SqlSyntax.Slot.SELECT_LIST), "mysql", "");
      check(typed.size() == 1 && typed.get(0).startsWith("ROW_NUMBER()"), "prefix narrows: " + typed);
      var expr = new SqlSyntax.Site("", SqlSyntax.Slot.EXPRESSION);
      check(window(SqlSnippets.choices(expr, "postgresql", "", false, "SELECT row", "")), "select-list expression site keeps window snippets");
      check(window(SqlSnippets.choices(expr, "postgresql", "", false, "SELECT a, (SELECT max(x) FROM t) , row", "")), "after a closed subquery: still the select list");
      check(window(SqlSnippets.choices(expr, "postgresql", "", false, "SELECT * FROM t WHERE id IN (SELECT row", "")), "select list of a subquery");
      check(!window(SqlSnippets.choices(expr, "sqlite", "", false, "SELECT * FROM orders WHERE row", "")), "WHERE keeps CASE only");
      check(!window(SqlSnippets.choices(expr, "sqlite", "", false, "SELECT a FROM t GROUP BY row", "")), "GROUP BY keeps CASE only");
      check(!window(SqlSnippets.choices(expr, "sqlite", "", false, "SELECT * FROM t JOIN u ON row", "")), "ON keeps CASE only");
      for (String clause : new String[] {"SELECT * FROM t WHERE row", "SELECT a FROM t GROUP BY row", "SELECT * FROM t JOIN u ON row"}) {
         var rows = SqlSnippets.choices(expr, "postgresql", "", false, clause, "");
         check(!window(rows) && !aggregate(rows), "no aggregate or window template after " + clause);
      }
      check(aggregate(SqlSnippets.choices(expr, "postgresql", "", false, "SELECT a, row", "")), "SUM templates stay in the select list");
      var inWhere = SqlSnippets.choices(new SqlSyntax.Site("", SqlSyntax.Slot.EXPRESSION), "postgresql", "", false);
      check(inWhere.stream().anyMatch(r -> r.suffix().startsWith("CASE")) && !window(inWhere), "CASE stays in a WHERE-type expression site");
      check(SqlSnippets.choices(new SqlSyntax.Site("row", SqlSyntax.Slot.SELECT_LIST), "mysql", "", false).get(0).replace() == 3,
         "the typed prefix is replaced");
      check(bodies(new SqlSyntax.Site("zzz", SqlSyntax.Slot.SELECT_LIST), "mysql", "").isEmpty(), "no match, no row");

      check(bodies(new SqlSyntax.Site("", SqlSyntax.Slot.RELATION), "postgresql", "").isEmpty(), "not in a relation slot");
      var start = new SqlSyntax.Site("", SqlSyntax.Slot.START);
      check(bodies(start, "postgresql", "").size() == 2, "Grouped and JOIN templates do not require a minimum version");
      var modern = "8.0.11";
      var legacy = "5.7.44";
      var with = new SqlSyntax.Site("wi", SqlSyntax.Slot.START);
      check(versioned(with, "mysql", legacy, "", false).isEmpty(), "MySQL 5.7 cannot use WITH");
      var cte = versioned(with, "mysql", modern, ";", true).getFirst();
      check(SqlSnippets.is(cte) && cte.replace() == 2 && cte.suffix().startsWith("with cte_name as ("),
         "CTE template respects casing and replaces the typed prefix");
      check(versioned(with, "mysql", modern, " existing", false).isEmpty(), "Preserve existing statement to the right");
      check(SqlSnippets.expand(cte.suffix()).fields().stream().filter(f -> f.name().equals("cte_name")).count() == 2,
         "CTE definition and reference both have linked positions");
      check(versioned(with, "mysql", modern, "", false).size() == 2, "Modern MySQL basic and recursive WITH");
      check(versioned(with, "starrocks", "3.3.22", "", false).size() == 1,
         "No recursive StarRocks template without verified capability");
      var sum = new SqlSyntax.Site("sum", SqlSyntax.Slot.SELECT_LIST);
      check(versioned(sum, "sqlite", "3.24.0", "", false).size() == 1,
         "Old SQLite has conditional aggregation only");
      check(versioned(sum, "sqlite", "3.25.0", "", false).size() == 2,
         "SQLite 3.25 supports the window frame");
      var json = new SqlSyntax.Site("json_ex", SqlSyntax.Slot.SELECT_LIST);
      check(versioned(json, "mysql", modern, "", true).getFirst().suffix().startsWith("json_extract("),
         "Verified version and case select MySQL JSON_EXTRACT");
      check(versioned(json, "postgresql", "17.0.0", "", true)
         .getFirst().suffix().startsWith("json_extract_path_text("), "PostgreSQL has a distinct JSON form");
      check(versioned(json, "mysql", "5.7.7", "", false).isEmpty(),
         "JSON must be suppressed before verified version");
      var date = new SqlSyntax.Site("extr", SqlSyntax.Slot.EXPRESSION);
      check(bodies(date, "sqlite", "").isEmpty() && bodies(date, "postgresql", "").size() == 1,
         "EXTRACT is not offered on SQLite");
      var group = SqlSnippets.expand(bodies(start, "postgresql", "").getFirst());
      check(group.fields().stream().filter(f -> f.name().equals("group_expression")).count() == 2,
         "Projection and GROUP BY share a field");
      check(bodies(list, "postgresql", " FROMAGE").isEmpty(), "A longer identifier is not FROM");
      check(bodies(list, "postgresql", "\nFROM orders").size() == 6, "A FROM clause on the next line remains in place");
      check(bodies(list, "", "").isEmpty() && bodies(list, null, "").isEmpty(), "unknown dialect: nothing");
      check(bodies(list, "access", "").size() == 1 && bodies(list, "access", "").get(0).startsWith("CASE"),
         "a dialect without verified window support still gets CASE only: " + bodies(list, "access", ""));
      check(bodies(list, "postgresql", " OVER (PARTITION BY x)").isEmpty(), "an existing OVER to the right: nothing");
      check(bodies(list, "postgresql", " END").isEmpty(), "text to the right that is not a boundary: nothing");
      check(bodies(list, "postgresql", ", b FROM t").size() == 6 && bodies(list, "postgresql", ")").size() == 6, "a comma or closing parenthesis to the right is a boundary");

      var lower = SqlSnippets.choices(list, "postgresql", "", true).get(2).suffix();
      check(lower.equals("case when condition then result else fallback end"), "lower-case style: " + lower);

      var choice = SqlSnippets.choices(list, "postgresql", "", false).get(0);
      check(SqlSnippets.is(choice) && !SqlSnippets.is(new CompletionChoices.Choice("x", "x  ·  Table", null, true)), "recognised by its label");
      var expansion = SqlSnippets.expand(choice.suffix());
      check(expansion.fields().size() == 2 && expansion.fields().get(0).name().equals("group_expression")
         && expansion.fields().get(1).name().equals("sort_expression"), "fields in order: " + expansion.fields());
      for (var field : expansion.fields())
         check(expansion.text().substring(field.start(), field.start() + field.length()).equals(field.name()), "field offsets: " + field);
      var caseFields = SqlSnippets.expand(SqlSnippets.choices(list, "sqlite", "", false).get(2).suffix()).fields();
      check(caseFields.stream().map(SqlSnippets.Field::name).toList().equals(List.of("condition", "result", "fallback")), "CASE fields: " + caseFields);
      check(SqlSnippets.fieldColumns("sort_expression", List.of("a", "b", "a")).equals(List.of("a", "b")), "columns, no duplicates");
      // A later line: a clause stays behind the expression, an OVER or a second statement text does not.
      check(bodies(list, "postgresql", "\nWHERE a = 1").size() == 6, "a clause on the next line is a boundary");
      check(bodies(list, "postgresql", "\n  OVER (PARTITION BY x)").isEmpty(), "an OVER on the next line: nothing");
      check(bodies(start, "postgresql", "\nfrom orders").isEmpty(), "no query template before existing text");
      check(versioned(new SqlSyntax.Site("wi", SqlSyntax.Slot.START, true), "postgresql", "17.2", "", false).isEmpty(),
         "no second WITH before a CTE's main query");
      // Real server strings, unknown versions and dialects without verified support.
      check(versioned(with, "postgresql", "17.2 (Debian 17.2-1.pgdg120+1)", "", false).size() == 2, "PostgreSQL version text");
      check(versioned(with, "mysql", null, "", false).isEmpty() && versioned(with, "oracle", "19.0", "", false).isEmpty(),
         "unknown version or dialect: no versioned template");
      // Statement and select-list openings of a requested list, in the typed case.
      var site = SqlCompletionContext.analyzeStatement("wi", 2, true, "postgresql").syntax();
      var opened = SqlSnippets.at(site, "postgresql", "17.2", "wi", 2);
      check(opened.size() == 2 && opened.stream().allMatch(SqlSnippets::is) && opened.getFirst().suffix().startsWith("with "),
         "templates at a statement start: " + opened);
      executeSqliteTemplates();
      System.out.println("SQL snippets passed");
   }
   private static void executeSqliteTemplates() throws java.sql.SQLException {
      try (var db = java.sql.DriverManager.getConnection("jdbc:sqlite::memory:"); var sql = db.createStatement()) {
         sql.execute("CREATE TABLE ledger (category TEXT, amount INTEGER)");
         sql.execute("INSERT INTO ledger VALUES ('a', 2), ('a', 5), ('b', 3)");
         var version = db.getMetaData().getDatabaseProductVersion();
         var start = new SqlSyntax.Site("", SqlSyntax.Slot.START);
         var choices = versioned(start, "sqlite", version, "", false);
         String grouped = choices.stream().map(CompletionChoices.Choice::suffix)
            .filter(body -> body.contains(" GROUP BY ")).findFirst().orElseThrow()
            .replace("group_expression", "category").replace("result", "amount").replace("source_relation", "ledger");
         try (var rows = sql.executeQuery("SELECT SUM(total) FROM (" + grouped.replace("SUM(amount)", "SUM(amount) AS total") + ")")) {
            check(rows.next() && rows.getInt(1) == 10, "Grouped template executes on SQLite");
         }
         String recursive = choices.stream().map(CompletionChoices.Choice::suffix)
            .filter(body -> body.startsWith("WITH RECURSIVE ")).findFirst().orElseThrow()
            .replace("cte_name", "r").replace("anchor_query", "SELECT 1 AS n")
            .replace("recursive_query", "SELECT n + 1 FROM r WHERE n < 3").replace("result", "MAX(n)");
         try (var rows = sql.executeQuery(recursive)) {
            check(rows.next() && rows.getInt(1) == 3, "Recursive template executes on SQLite");
         }
      }
   }

}
