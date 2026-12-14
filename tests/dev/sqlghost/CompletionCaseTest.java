package dev.sqlghost;

public final class CompletionCaseTest {
   private static void equal(Object expected, Object actual) {
      if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + " but got " + actual);
   }

   private static CompletionChoices.Choice choice(String suffix, String label) {
      return new CompletionChoices.Choice(suffix, label, null, false);
   }

   public static void main(String[] args) {
      var opening = choice("ect * from ", "select * from  ·  SQL template");
      equal(opening, CompletionCase.display(opening, "sel", "auto", true));
      var inline = CompletionCase.display(opening, "sel", "upper", true);
      equal("ect * FROM ", inline.suffix());
      equal("SELECT * FROM  ·  SQL template", inline.label());
      equal(new CompletionCase.Edit(3, "SELECT * FROM "), CompletionCase.insertion(inline, "sel", inline.suffix(), "upper"));
      equal(new CompletionCase.Edit(3, "SELECT"), CompletionCase.insertion(inline, "sel", "ect", "upper"));
      var popup = CompletionCase.display(opening, "sel", "upper", false);
      equal("ECT * FROM ", popup.suffix());
      equal(new CompletionCase.Edit(3, "SELECT * FROM "), CompletionCase.insertion(popup, "sel", popup.suffix(), "upper"));

      var lower = choice("ECT COUNT(Foo) FROM MixedCase AS X WHERE X.RowName = 'UPPER FROM'",
         "SELECT COUNT(Foo) FROM MixedCase AS X WHERE X.RowName = 'UPPER FROM'  ·  SQL template");
      equal(new CompletionCase.Edit(3, "select count(Foo) from MixedCase as X where X.RowName = 'UPPER FROM'"),
         CompletionCase.insertion(lower, "SEL", lower.suffix(), "lower"));
      var protectedNames = choice(" o.rows, sum FROM \"MixedCase\" WHERE o.row = $$SELECT$$ /* WHERE */",
         "… o.rows, sum FROM \"MixedCase\" WHERE o.row = $$SELECT$$ /* WHERE */  ·  History");
      equal(protectedNames, CompletionCase.display(protectedNames, "select", "lower", true));
      var aliasReplay = choice("ew.Id IS NULL", "View.Id IS NULL  ·  History");
      equal(aliasReplay, CompletionCase.display(aliasReplay, "SELECT * FROM Thing View WHERE Vi", "upper", true));
      equal(new CompletionCase.Edit(0, "ew.Id IS NULL"),
         CompletionCase.insertion(aliasReplay, "SELECT * FROM Thing View WHERE Vi", aliasReplay.suffix(), "upper"));
      var temporal = choice("RENT_DATE", "CURRENT_DATE  ·  SQL");
      equal(new CompletionCase.Edit(3, "current_date"), CompletionCase.insertion(temporal, "SELECT CUR", temporal.suffix(), "lower"));
      var utility = choice("PLAIN SELECT *", "EXPLAIN SELECT *  ·  SQL");
      equal(new CompletionCase.Edit(2, "explain select *"), CompletionCase.insertion(utility, "EX", utility.suffix(), "lower"));
      var column = new CompletionChoices.Choice("ROW", "ROW  ·  Column", null, true);
      equal(column, CompletionCase.display(column, "", "lower", false));
      var literal = choice("'ADMIN'", "'ADMIN'  ·  Value");
      equal(literal, CompletionCase.display(literal, "WHERE login = ", "lower", false));
      System.out.println("Completion keyword case passed");
   }
}
