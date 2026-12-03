package dev.sqlghost;

import java.util.List;

/** #34: SELECT output aliases are offered at ORDER BY name positions only. */
public class OutputAliasTest {
   private static void expect(String marked, List<String> expected) {
      int caret = marked.indexOf('|');
      var actual = SqlCompletionContext.outputAliases(marked.replace("|", ""), caret);
      if (!actual.equals(expected)) throw new AssertionError(marked + " -> " + actual + ", expected " + expected);
   }

   public static void main(String[] args) {
      String select = "SELECT i.BillingCountry AS country, SUM(i.Total) AS revenue, COUNT(*) n FROM Invoice i GROUP BY i.BillingCountry ";
      expect(select + "ORDER BY |", List.of("country", "revenue"));
      expect(select + "ORDER BY r|", List.of("country", "revenue"));
      expect(select + "ORDER BY revenue DESC, |", List.of("country", "revenue"));
      expect("SELECT a.Title AS \"Album title\" FROM Album a\nORDER BY |", List.of("\"Album title\""));
      // Nested SELECT: only the scope holding the caret.
      expect("SELECT x.t AS outer_name FROM (SELECT Title AS inner_name FROM Album ORDER BY |", List.of("inner_name"));
      expect("SELECT x.t AS outer_name FROM (SELECT Title AS inner_name FROM Album) x ORDER BY |", List.of("outer_name"));
      // Not a name position or not ORDER BY.
      for (String negative : List.of(select + "ORDER BY i.|", select + "ORDER BY revenue |", select.replace("GROUP BY i.BillingCountry ", "") + "WHERE |",
            select.replace("GROUP BY i.BillingCountry ", "GROUP BY |"), "SELECT Total AS t FROM Invoice HAVING |",
            "SELECT Title AS t FROM Album UNION SELECT Name AS t FROM Artist ORDER BY |", select + "ORDER BY revenue LIMIT |",
            "SELECT Title AS t FROM Album -- ORDER BY |", "SELECT Title AS t FROM Album WHERE Title = 'ORDER BY |"))
         expect(negative, List.of());
      var choices = CompletionChoices.outputAliases(List.of("country", "revenue"), "re");
      if (choices.size() != 1 || !choices.getFirst().suffix().equals("venue") || !choices.getFirst().label().equals("revenue  ·  Output alias"))
         throw new AssertionError("Choices: " + choices);
      System.out.println("Output alias scenarios passed");
   }
}
