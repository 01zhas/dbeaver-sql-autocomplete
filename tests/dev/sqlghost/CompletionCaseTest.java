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
      // DBeaver "Insert case" for names: the list replaces what is typed, the inline tail follows the setting.
      var client = new CompletionChoices.Choice("ient_id", "client_id  ·  Column", null, true);
      var upper = CompletionCase.display(client, "SELECT cl", "auto", false, "upper");
      equal("CLIENT_ID", upper.suffix()); equal(2, upper.replace()); equal("CLIENT_ID  ·  Column", upper.label());
      equal("IENT_ID", CompletionCase.display(client, "SELECT cl", "auto", true, "upper").suffix());
      var oracle = new CompletionChoices.Choice("IENT_ID", "CLIENT_ID  ·  Column", null, true);
      equal("client_id", CompletionCase.display(oracle, "SELECT CL", "auto", false, "lower").suffix());
      equal(oracle, CompletionCase.display(oracle, "SELECT CL", "auto", false, "auto"));
      var mixed = new CompletionChoices.Choice("ient", "Client  ·  Column", null, true);
      equal(mixed, CompletionCase.display(mixed, "SELECT Cl", "auto", false, "upper"));
      var quoted = new CompletionChoices.Choice("\"ab\"", "\"ab\"  ·  Column", null, true);
      equal(quoted, CompletionCase.display(quoted, "SELECT ", "auto", false, "upper"));
      var table = new CompletionChoices.Choice("EMP", "emp  ·  Table", null, true, null, 0, null, null, 2);
      equal("EMP", CompletionCase.display(table, "em", "auto", false, "upper").suffix());
      System.out.println("Completion keyword case passed");
   }
}
