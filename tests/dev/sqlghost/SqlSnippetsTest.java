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

   public static void main(String[] args) {
      var list = new SqlSyntax.Site("", SqlSyntax.Slot.SELECT_LIST);
      var all = bodies(list, "postgresql", " FROM orders");
      check(all.size() == 3, "ROW_NUMBER, RANK and CASE in a select list: " + all);
      check(all.get(0).equals("ROW_NUMBER() OVER (PARTITION BY group_expression ORDER BY sort_expression)"), all.get(0));
      check(all.get(2).equals("CASE WHEN condition THEN result ELSE fallback END"), all.get(2));

      var typed = bodies(new SqlSyntax.Site("row", SqlSyntax.Slot.SELECT_LIST), "mysql", "");
      check(typed.size() == 1 && typed.get(0).startsWith("ROW_NUMBER()"), "prefix narrows: " + typed);
      check(SqlSnippets.choices(new SqlSyntax.Site("row", SqlSyntax.Slot.SELECT_LIST), "mysql", "", false).get(0).replace() == 3,
         "the typed prefix is replaced");
      check(bodies(new SqlSyntax.Site("zzz", SqlSyntax.Slot.SELECT_LIST), "mysql", "").isEmpty(), "no match, no row");

      check(bodies(new SqlSyntax.Site("", SqlSyntax.Slot.RELATION), "postgresql", "").isEmpty(), "not in a relation slot");
      check(bodies(new SqlSyntax.Site("", SqlSyntax.Slot.START), "postgresql", "").isEmpty(), "not at a statement start");
      check(bodies(list, "", "").isEmpty() && bodies(list, null, "").isEmpty(), "unknown dialect: nothing");
      check(bodies(list, "access", "").size() == 1 && bodies(list, "access", "").get(0).startsWith("CASE"),
         "a dialect without verified window support still gets CASE only: " + bodies(list, "access", ""));
      check(bodies(list, "postgresql", " OVER (PARTITION BY x)").isEmpty(), "an existing OVER to the right: nothing");
      check(bodies(list, "postgresql", " END").isEmpty(), "text to the right that is not a boundary: nothing");
      check(bodies(list, "postgresql", ", b FROM t").size() == 3 && bodies(list, "postgresql", ")").size() == 3, "a comma or closing parenthesis to the right is a boundary");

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
      System.out.println("SQL snippets passed");
   }
}
