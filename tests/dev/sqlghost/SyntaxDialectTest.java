package dev.sqlghost;

import java.util.List;

public class SyntaxDialectTest {
   private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
   private static void template(String input, String expected) {
      var analysis = SqlCompletionContext.analyze(input, input.length(), true);
      var choice = analysis == null ? null : SqlSyntax.likeTemplate(analysis.syntax(), input);
      check(choice != null, "Missing template for " + input);
      String result = input + choice.suffix();
      int caret = result.length() - choice.cursorBack();
      result = result.substring(0, caret) + "AbC" + result.substring(caret);
      check(result.equals(expected), "Template and cursor: " + result);
   }
   public static void main(String[] args) {
      var singleLetter = SqlSyntax.choices(new SqlSyntax.Site("S", SqlSyntax.Slot.START), List.of("SHOW", "SET"), false, "S", "sqlite");
      check(!singleLetter.isEmpty() && singleLetter.getFirst().suffix().equalsIgnoreCase("ELECT"), "S should prefer SELECT: " + singleLetter);
      check(SqlSyntax.choices(new SqlSyntax.Site("", SqlSyntax.Slot.START), List.of(), false).isEmpty(), "Do not suggest statements before typing");
      check(GhostTextAddIn.closersOnly(")") && GhostTextAddIn.closersOnly(" ));") && !GhostTextAddIn.closersOnly("") && !GhostTextAddIn.closersOnly(") x")
         && !GhostTextAddIn.closersOnly("; x"), "only auto-closed brackets count as the end of a line");
      check(SqlSyntax.following("select a from t union ").equals(List.of("ALL", "DISTINCT", "SELECT")), "UNION");
      check(SqlSyntax.following("select a from t union all ").equals(List.of("SELECT")), "UNION ALL");
      check(SqlSyntax.following("select a from t except ").equals(List.of("SELECT")), "EXCEPT");
      check(SqlSyntax.following("select * from t where a in (").equals(List.of("SELECT")), "IN (");
      check(SqlSyntax.following("with c as (select 1) ").equals(List.of("SELECT")), "after a CTE");
      check(SqlSyntax.following("with c ").equals(List.of("AS")), "CTE name");
      check(SqlSyntax.following("select sum(a) over (order by b rows between ").equals(List.of("UNBOUNDED", "CURRENT ROW")), "frame start");
      check(SqlSyntax.following("select sum(a) over (order by b rows between unbounded ").equals(List.of("PRECEDING", "FOLLOWING")), "frame bound");
      check(SqlSyntax.following("select a from t where a = 1 ").size() == 3, "WHERE clause unchanged");
      check(SqlSyntax.following("create table t (a int) ", "starrocks").contains("DUPLICATE KEY"), "StarRocks table clauses");
      check(SqlSyntax.following("create table t (a int) duplicate key(a) distributed by ", "starrocks").equals(List.of("HASH(", "RANDOM")), "distribution");
      check(SqlSyntax.following("create table t (a int) duplicate key(a) distributed by hash(a) ", "starrocks").contains("BUCKETS"), "buckets");
      check(SqlSyntax.following("create table t (a int ", "postgresql").contains("PRIMARY KEY"), "column attributes");
      check(SqlSyntax.following("drop table ", "mysql").equals(List.of("IF EXISTS")), "drop table");
      check(SqlSyntax.following("show create ", "starrocks").contains("MATERIALIZED VIEW"), "show create");
      check(SqlSyntax.following("show ", "postgresql").isEmpty(), "PostgreSQL SHOW names a setting");
      check(SqlSyntax.following("alter table t add ", "starrocks").contains("PARTITION"), "alter add");
      check(SqlSyntax.following("select a from t where a = 1 ", "starrocks").size() == 3, "query grammar untouched");
      check(SqlSyntax.following("update t set a = 1 ", "starrocks").equals(List.of("WHERE", "FROM")), "update where");
      check(SqlSyntax.following("update t set a = ", "starrocks").isEmpty(), "no clause mid-assignment");
      check(SqlSyntax.following("select a from t group by ", "starrocks").contains("ROLLUP ("), "group by rollup");
      check(SqlSyntax.following("select a from t group by grouping ", "postgresql").equals(List.of("SETS")), "grouping sets");
      var window = PredictionEngine.context("sample", "postgresql", "public", "SELECT row_number() OVER (PARTITION BY customer_id o", 52, "editor");
      var ghost = SqlSyntax.dialectTemplate(window);
      check(ghost != null && ghost.suffix().equals("rder by "), "ORDER BY ghost after PARTITION BY: " + ghost);
      check(SqlSyntax.choices(new SqlSyntax.Site("SELECT", SqlSyntax.Slot.START), List.of(), false, "SELECT", "sqlite").getFirst().suffix().equals(" * FROM "),
         "SELECT should continue with * FROM");
      check(SqlSyntax.choices(new SqlSyntax.Site("", SqlSyntax.Slot.SELECT_LIST), List.of(), false, "SELECT ", "sqlite").getFirst().suffix().equals("* FROM "),
         "SELECT plus space should continue with * FROM");
      // #43: a WITH statement's main SELECT consumes CTEs; the opening template must defer to history and semantics.
      for (String sql : List.of("WITH ranked AS (SELECT 1 AS rn)\nSELECT ", "with a as (select 1), b as (select 2) select ")) {
         var main = SqlCompletionContext.analyze(sql, sql.length(), true);
         check(main != null && SqlSyntax.openingChoices(main.syntax(), sql, false, List.of(), java.util.Map.of()) == null,
            "WITH main query must not offer the * FROM template: " + sql);
      }
      for (String sql : List.of("SELECT ", "SELECT id FROM t WHERE id IN (SELECT ")) {
         var plain = SqlCompletionContext.analyze(sql, sql.length(), true);
         var choices = plain == null ? null : SqlSyntax.openingChoices(plain.syntax(), sql, false, List.of(), java.util.Map.of());
         check(choices != null && !choices.isEmpty() && choices.getFirst().suffix().equals("* FROM "), "Template kept for " + sql + ": " + choices);
      }
      template("select * from users where name li", "select * from users where name like '%AbC%'");
      template("SELECT * FROM users WHERE name LI", "SELECT * FROM users WHERE name LIKE '%AbC%'");
      String comment = "select * from users -- where name li";
      var analysis = SqlCompletionContext.analyze(comment, comment.length(), true);
      check(analysis == null || SqlSyntax.likeTemplate(analysis.syntax(), comment) == null, "Comment must not offer template");
      String literal = "select * from users where name = 'li";
      analysis = SqlCompletionContext.analyze(literal, literal.length(), true);
      check(analysis == null || SqlSyntax.likeTemplate(analysis.syntax(), literal) == null, "Literal must not offer template");
      var site = new SqlSyntax.Site("ili", SqlSyntax.Slot.EXPRESSION);
      check(SqlSyntax.choices(site, List.of(), true, "", "postgresql").stream().anyMatch(c -> c.label().startsWith("ilike")), "PostgreSQL ILIKE");
      check(SqlSyntax.choices(site, List.of(), true, "", "sqlite").stream().noneMatch(c -> c.label().toLowerCase().contains("ilike")), "SQLite ILIKE");
      var start = new SqlSyntax.Site("sho", SqlSyntax.Slot.START);
      check(SqlSyntax.choices(start, List.of(), true, "sho", "mysql", List.of("SHOW")).stream().anyMatch(c -> c.label().startsWith("show")), "DBeaver dialect keywords");
      check(SqlSyntax.choices(start, List.of(), true, "sho", "sqlite", List.of()).stream().noneMatch(c -> c.label().startsWith("show")), "Dialect keyword isolation");
      var expression = new SqlSyntax.Site("reg", SqlSyntax.Slot.EXPRESSION);
      check(SqlSyntax.choices(expression, List.of(), true, "where name reg", "mysql", List.of(), List.of("REGEXP")).stream().anyMatch(c -> c.label().startsWith("regexp")), "DBeaver dialect-specific predicate");
      check(SqlSyntax.choices(expression, List.of(), true, "where name reg", "sqlite", List.of(), List.of()).stream().noneMatch(c -> c.label().startsWith("regexp")), "Predicate dialect isolation");
      var distinct = new SqlSyntax.Site("DI", SqlSyntax.Slot.EXPRESSION);
      check(SqlSyntax.choices(distinct, List.of(), true, "SELECT x FROM t WHERE x IS\nDI", "mysql").stream()
         .noneMatch(c -> c.label().startsWith("DISTINCT")), "MySQL popup must not offer IS DISTINCT");
      check(SqlSyntax.choices(distinct, List.of(), true, "SELECT x FROM t WHERE x IS NOT DI", "mysql").stream()
         .noneMatch(c -> c.label().startsWith("DISTINCT")), "MySQL popup must not offer IS NOT DISTINCT");
      check(SqlSyntax.choices(distinct, List.of(), true, "SELECT x FROM t WHERE x IS DI", "mysql", List.of(), List.of("DISTINCT FROM"))
         .stream().noneMatch(c -> c.label().startsWith("DISTINCT")), "Dialect matches must not bypass the predicate guard");
      check(SqlSyntax.choices(distinct, List.of(), true, "SELECT DI", "mysql").stream()
         .anyMatch(c -> c.label().startsWith("DISTINCT")), "MySQL must retain SELECT DISTINCT");
      check(SqlSyntax.choices(distinct, List.of(), true, "SELECT x FROM t WHERE x IS DI", "postgresql").stream()
         .anyMatch(c -> c.label().startsWith("DISTINCT")), "PostgreSQL popup must retain IS DISTINCT");
      String ambiguous = "SELECT x FROM t WHERE x IS N";
      var context = PredictionEngine.context("sample", "mysql", "main", ambiguous, ambiguous.length(), "editor");
      for (String dialect : List.of("postgresql", "starrocks")) {
         String base = "SELECT a, sum(b) FROM t GROUP BY ";
         String[][] cases = {{"ro", "LLUP ("}, {"cu", "BE ("}, {"gr", "OUPING SETS ("}, {"c", null}, {"r", null}};
         for (String[] row : cases) {
            var found = SqlSyntax.dialectTemplate(PredictionEngine.context("sample", dialect, "public", base + row[0], (base + row[0]).length(), "editor"));
            check(row[1] == null ? found == null : found != null && found.suffix().equalsIgnoreCase(row[1]), dialect + " GROUP BY " + row[0] + ": " + (found == null ? null : found.suffix()));
         }
      }
      check(SqlSyntax.dialectTemplate(PredictionEngine.context("sample", "mysql", "public", "SELECT a FROM t GROUP BY ro", 27, "editor")) == null, "no ROLLUP template for MySQL");
      check(SqlSyntax.dialectTemplate(context) == null, "IS N is ambiguous between NOT and NULL");
      String partial = "SELECT x FROM t WHERE x IS No";
      context = PredictionEngine.context("sample", "mysql", "main", partial, partial.length(), "editor");
      var safe = SqlSyntax.dialectTemplate(context);
      check(safe != null && safe.suffix().equals("T"), "IS No must not force NULL: " + safe);
      for (var example : java.util.Map.of(
            "SELECT x FROM t WHERE x IS DI", "STINCT FROM ",
            "select x from t where x is not di", "stinct from ",
            "SELECT x FROM t WHERE x IS DISTINCT F", "ROM ").entrySet()) {
         var sql = example.getKey();
         var pg = PredictionEngine.context("sample", "postgresql", "public", sql, sql.length(), "editor");
         var proposal = SqlSyntax.dialectTemplate(pg);
         check(proposal != null && proposal.suffix().equals(example.getValue()), "PostgreSQL DISTINCT FROM: " + sql + " " + proposal);
         check(SqlSyntax.dialectTemplatePrefix(pg.partialToken()), "Template must be reached by editor path");
         check(SqlSyntax.dialectTemplatePrefix("ro") && SqlSyntax.dialectTemplatePrefix("cu"), "ROLLUP/CUBE reach the editor path");
         var mysql = PredictionEngine.context("sample", "mysql", "main", sql, sql.length(), "editor");
         var other = SqlSyntax.dialectTemplate(mysql);
         check(other == null || !other.suffix().equalsIgnoreCase(example.getValue()), "PostgreSQL syntax must not leak to MySQL");
      }
      // StarRocks behind the MySQL driver: only MySQL 5.1.0 is asked, a version number answers, history keys keep the driver's id.
      check(ServerFlavor.candidate("MySQL", "5.1.0") && ServerFlavor.candidate("MySQL", "5.1.0-StarRocks-3.3"), "StarRocks reports MySQL 5.1.0");
      check(!ServerFlavor.candidate("MySQL", "8.0.36") && !ServerFlavor.candidate("MariaDB", "10.11.14-MariaDB") && !ServerFlavor.candidate("PostgreSQL", "16"),
         "real MySQL, MariaDB and PostgreSQL are never asked");
      check(ServerFlavor.answers("3.3.22-753696f") && !ServerFlavor.answers(null) && !ServerFlavor.answers("Ubuntu 24.04"), "current_version() reply");
      check(ServerFlavor.stored("c1", "starrocks").equals("starrocks") && ServerFlavor.dialectId("c1", null, "mysql").equals("mysql"), "no override without an answer");
      // #161: an alias after AS gets no keyword, a type after CAST(... AS still does.
      check(SqlSyntax.aliasAfterAs("select a from t as ") && SqlSyntax.aliasAfterAs("select a as "), "alias after AS");
      check(!SqlSyntax.aliasAfterAs("select cast(a as ") && !SqlSyntax.aliasAfterAs("create view v as ") && !SqlSyntax.aliasAfterAs("with c as "),
         "AS that is not an alias");
      check(SqlSyntax.aliasAfterAs("select cast(a as int), b as "), "alias after a closed CAST");
      for (String dialect : new String[] {"starrocks", "postgresql", "mysql"}) {
         String sql = "select a from t as gro";
         var asSite = SqlCompletionContext.analyzeStatement(sql, sql.length(), true, dialect);
         check(SqlSyntax.choices(asSite.syntax(), List.of(), true, sql, dialect, List.of(), List.of(), "").isEmpty(), "no keyword after AS in " + dialect);
         check(SqlSyntax.dialectTemplate(PredictionEngine.context("s", dialect, "public", sql, sql.length(), "editor")) == null, "no ghost after AS in " + dialect);
      }
      // #227: where an operand starts, operand-continuing words are not offered; after an operand they are.
      for (String[] ex : new String[][] {{"select count(*), cat from orders group by ", "IS NOT NULL"}, {"select a from t order by ", "ASC"},
            {"select a, ", "AS"}, {"select a from t where a = ", "AND"}, {"select a from t where ", "BETWEEN"}}) {
         var exSite = SqlCompletionContext.analyzeStatement(ex[0], ex[0].length(), true, "postgresql");
         var words = SqlSyntax.choices(exSite.syntax(), List.of(), true, ex[0], "postgresql", List.of(), List.of(), "16").stream()
            .map(row -> (exSite.syntax().prefix() + row.suffix()).strip().toUpperCase(java.util.Locale.ROOT)).toList();
         check(!words.contains(ex[1]) && !words.isEmpty(), "operand start in '" + ex[0] + "': " + words);
      }
      for (String noAs : new String[] {"select a from t where a > 1 ", "select a from t group by a ", "select a from t qualify row_number() over (order by a) = 1 "}) {
         var asSite2 = SqlCompletionContext.analyzeStatement(noAs, noAs.length(), true, "starrocks");
         check(SqlSyntax.choices(asSite2.syntax(), List.of(), true, noAs, "starrocks", List.of(), List.of(), "3.3.22").stream()
            .noneMatch(row -> row.suffix().equalsIgnoreCase("as")), "no AS in a condition: " + noAs);
      }
      var afterOperand = SqlCompletionContext.analyzeStatement("select a from t where a ", 24, true, "postgresql");
      check(SqlSyntax.choices(afterOperand.syntax(), List.of(), true, "select a from t where a ", "postgresql", List.of(), List.of(), "16").stream()
         .anyMatch(row -> row.suffix().equalsIgnoreCase("and")), "AND after an operand");
      // Certain next word, shown before a letter is typed; several or optional words stay a list.
      String[][] certain = {
         {"starrocks", "select a from t group ", "by"}, {"starrocks", "select a from t order ", "by"},
         {"starrocks", "select row_number() over (partition by a ", "order by "},
         {"starrocks", "create table t (a int) duplicate key(a) distributed ", "by"},
         {"starrocks", "create table t (a int) duplicate key(a) distributed by ", "hash("},
         {"starrocks", "create table t (a int) duplicate ", "key"}, {"postgresql", "select a from t group by grouping ", "sets"},
         {"starrocks", "select a from t union all ", "select"}, {"starrocks", "with c ", "as"},
         {"postgresql", "SELECT a FROM t GROUP ", "BY"}};
      for (var row : certain) {
         var ctx = PredictionEngine.context("sample", row[0], "public", row[1], row[1].length(), "editor");
         var got = SqlSyntax.dialectTemplate(ctx);
         check(got != null && got.suffix().strip().equals(row[2].strip()), "certain ghost " + row[1] + " -> " + (got == null ? null : got.suffix()));
      }
      for (String silent : new String[] {"select a from t ", "select a from t where ", "select ", "drop table ", "create table t (a int) ", "alter table t "}) {
         var ctx = PredictionEngine.context("sample", "starrocks", "public", silent, silent.length(), "editor");
         check(SqlSyntax.dialectTemplate(ctx) == null, "no certain ghost for " + silent);
      }
      // Grammar lists keep the table's order (most common first), not length order.
      for (String[] order : new String[][] {{"starrocks", "alter table t ", "add"}, {"starrocks", "create ", "table"},
            {"postgresql", "create table t (a int) ", "partition by"}, {"mysql", "show ", "tables"}}) {
         var orderSite = SqlCompletionContext.analyzeStatement(order[1], order[1].length(), true, order[0]);
         var rows = SqlSyntax.choices(orderSite.syntax(), List.of(), true, order[1], order[0], List.of(), List.of(), "3.3.22");
         check(!rows.isEmpty() && (orderSite.syntax().prefix() + rows.getFirst().suffix()).strip().equalsIgnoreCase(order[2]),
            "first grammar word for " + order[1] + ": " + rows.stream().map(CompletionChoices.Choice::suffix).toList());
      }
      String right = "SELECT x FROM t WHERE x IS DI FROM y";
      var beforeRight = PredictionEngine.context("sample", "postgresql", "public", right, right.indexOf("DI FROM") + 2, "editor");
      var trimmed = SqlSyntax.dialectTemplate(beforeRight);
      check(trimmed != null && trimmed.suffix().equals("STINCT"), "Existing FROM must not be duplicated: " + trimmed);
      for (String dialect : List.of("postgresql", "mysql", "sqlite", "starrocks")) {
         // #124: NOT IN after an operand; a lone I could still be PostgreSQL's ILIKE.
         String typed = dialect.equals("postgresql") ? "IN" : "I";
         String clause = "SELECT x FROM t WHERE x NOT " + typed;
         var in = SqlSyntax.dialectTemplate(PredictionEngine.context("sample", dialect, "public", clause, clause.length(), "editor"));
         check(in != null && in.suffix().equals(dialect.equals("postgresql") ? " (" : "N ("), "NOT IN on " + dialect + ": " + in);
         String unary = "SELECT x FROM t WHERE NOT " + typed;
         check(SqlSyntax.dialectTemplate(PredictionEngine.context("sample", dialect, "public", unary, unary.length(), "editor")) == null,
            "Unary NOT must not imply IN on " + dialect);
      }
      String open = "SELECT x FROM t WHERE x NOT I";
      check(SqlSyntax.dialectTemplate(PredictionEngine.context("sample", "postgresql", "public", open, open.length(), "editor")) == null,
         "NOT I stays open on PostgreSQL");
      System.out.println("Dialect and LIKE template scenarios passed");
   }
}
