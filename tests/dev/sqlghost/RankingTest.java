package dev.sqlghost;

import java.util.List;

public class RankingTest {
   public static void main(String[] args) {
      var names = List.of("a", "b", "c", "d");
      var history = List.of(new SqlHistory.Suggestion("select ad", "d"));
      var learned = CompletionChoices.combine(names, "", "Column", history, 8);
      if (!learned.get(0).suffix().equals("d")) throw new AssertionError(learned);
      if (learned.stream().filter(choice -> choice.suffix().equals("d")).count() != 1) throw new AssertionError(learned);
      var clean = CompletionChoices.combine(names, "", "Column", List.of(), 8);
      if (!clean.stream().map(CompletionChoices.Choice::suffix).toList().equals(names)) throw new AssertionError(clean);
      var quoted = CompletionChoices.combine(List.of("Name\"", "name\""), "\"", "Column", List.of(), 8);
      if (quoted.size() != 2) throw new AssertionError(quoted);
      var historyOnly = CompletionChoices.combine(List.of(), "", "Column",
         List.of(new SqlHistory.Suggestion("SELECT " + "long_column ".repeat(30), "ct")), 8);
      if (historyOnly.get(0).label().contains("long_column")) throw new AssertionError("Long history label");
      System.out.println("Ranking and deduplication passed");
   }
}
