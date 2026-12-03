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
      check(SqlSyntax.choices(new SqlSyntax.Site("SELECT", SqlSyntax.Slot.START), List.of(), false, "SELECT", "sqlite").getFirst().suffix().equals(" * FROM "),
         "SELECT should continue with * FROM");
      check(SqlSyntax.choices(new SqlSyntax.Site("", SqlSyntax.Slot.SELECT_LIST), List.of(), false, "SELECT ", "sqlite").getFirst().suffix().equals("* FROM "),
         "SELECT plus space should continue with * FROM");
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
      String ambiguous = "SELECT x FROM t WHERE x IS N";
      var context = PredictionEngine.context("sample", "mysql", "main", ambiguous, ambiguous.length(), "editor");
      check(SqlSyntax.dialectTemplate(context) == null, "IS N is ambiguous between NOT and NULL");
      String partial = "SELECT x FROM t WHERE x IS No";
      context = PredictionEngine.context("sample", "mysql", "main", partial, partial.length(), "editor");
      var safe = SqlSyntax.dialectTemplate(context);
      check(safe != null && safe.suffix().equals("T"), "IS No must not force NULL: " + safe);
      System.out.println("Dialect and LIKE template scenarios passed");
   }
}
