package dev.sqlghost;

import java.util.List;

/** #152: a column typed in a select list before its FROM comes from recently queried relations. */
public final class UndeclaredSourcesTest {
   public static void main(String[] args) {
      var index = new HistoryIndex();
      index.observe("c", "generic", "1", "SELECT id FROM shop.parcels", 1_000, HistoryIndex.ObservationType.EXECUTION);
      index.observe("c", "generic", "2", "SELECT p.id FROM shop.couriers AS p", 2_000, HistoryIndex.ObservationType.EXECUTION);
      var executed = index.latest("c", "generic", List.of("SELECT"), "", Long.MAX_VALUE);

      var sources = SqlCompletionContext.undeclaredSources("SELECT we", 9, executed);
      check(sources != null && sources.prefix().equals("we"), "A typed select-list word has sources");
      check(sources.sources().stream().map(s -> s.relation().table().text()).toList().equals(List.of("couriers", "parcels")),
         "Newest relation first");
      var rows = CompletionChoices.sourceColumns(sources, List.of(List.of("weight", "name"), List.of("weight")), 10);
      check(rows.size() == 1 && rows.getFirst().suffix().equals("ight") && rows.getFirst().replace() == 0,
         "A shared name is one row, inserted bare");

      check(SqlCompletionContext.undeclaredSources("SELECT id, we", 13, executed) != null, "After a comma");
      for (String sql : List.of("SELECT ", "SELECT id we", "SELECT x.we", "SELECT * we", "SELECT we FROM other", "UPDATE we"))
         check(SqlCompletionContext.undeclaredSources(sql, sql.indexOf(" FROM") < 0 ? sql.length() : sql.indexOf(" FROM"),
            executed) == null, "No sources: " + sql);
      check(SqlCompletionContext.undeclaredSources("SELECT we", 9, List.of()) == null, "Nothing executed, nothing offered");
      System.out.println("UndeclaredSourcesTest passed");
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }
}
