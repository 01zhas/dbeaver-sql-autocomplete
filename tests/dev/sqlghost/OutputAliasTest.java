package dev.sqlghost;

import java.util.List;

/** #34: SELECT output aliases at ORDER BY name positions, and at GROUP BY where the dialect allows it. */
public class OutputAliasTest {
   private static void expect(String marked, List<String> expected) {
      int caret = marked.indexOf('|');
      var actual = SqlCompletionContext.outputAliases(marked.replace("|", ""), caret);
      if (!actual.equals(expected)) throw new AssertionError(marked + " -> " + actual + ", expected " + expected);
   }

   private static void expectIn(String dialect, String marked, List<String> expected) {
      int caret = marked.indexOf('|');
      var actual = SqlCompletionContext.outputAliases(marked.replace("|", ""), caret, dialect);
      if (!actual.equals(expected)) throw new AssertionError(dialect + ": " + marked + " -> " + actual + ", expected " + expected);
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
      // GROUP BY: only where the dialect resolves output aliases, and never an aggregate or window alias.
      String grouped = "SELECT i.BillingCountry AS country, SUM(i.Total) AS revenue, upper(i.BillingCity) AS city, "
         + "row_number() OVER (ORDER BY i.Total) AS rn FROM Invoice i GROUP BY ";
      for (String dialect : List.of("postgresql", "MySQL", "mariadb", "sqlite", "StarRocks"))
         expectIn(dialect, grouped + "|", List.of("country", "city"));
      expectIn("postgresql", grouped + "country, |", List.of("country", "city"));
      expectIn("postgresql", "SELECT count(*) AS n FROM Invoice GROUP BY |", List.of());
      expectIn("postgresql", "SELECT coalesce(max(Total), 0) AS top FROM Invoice GROUP BY |", List.of());
      for (String dialect : java.util.Arrays.asList("oracle", "sqlserver", "", null)) expectIn(dialect, grouped + "|", List.of());
      expectIn("postgresql", grouped + "country ORDER BY |", List.of("country", "revenue", "city", "rn"));
      var choices = CompletionChoices.outputAliases(List.of("country", "revenue"), "re");
      if (choices.size() != 1 || !choices.getFirst().suffix().equals("venue") || !choices.getFirst().label().equals("revenue  ·  Output alias"))
         throw new AssertionError("Choices: " + choices);
      System.out.println("Output alias scenarios passed");
   }
}
