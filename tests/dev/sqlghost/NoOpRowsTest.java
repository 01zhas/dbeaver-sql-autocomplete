package dev.sqlghost;

import java.util.List;
import dev.sqlghost.CompletionChoices.Choice;

/** #148: a row is a no-op only when its actual edit changes neither the text nor the caret. */
public final class NoOpRowsTest {
   private static Choice row(String suffix, int replace) {
      return new Choice(suffix, suffix + "  ·  Table", null, true, null, 0, null, null, replace);
   }

   private static boolean noOp(Choice row, String prefix, String next) {
      return CompletionChoices.noOp(row, prefix, next, "postgres");
   }

   public static void main(String[] args) {
      String from = "SELECT * FROM ";
      check(noOp(row("orders", 6), from + "orders", ""), "the name typed in full");
      check(noOp(row("orders", 6), from + "orders", " "), "SQL to the right does not matter");
      check(noOp(row("orders", 6), from + "orders", "\n"), "a line end");
      check(noOp(row("ORDERS", 6), from + "ORDERS", ""), "typed case is kept");
      check(!noOp(row("orders", 6), from + "ORDERS", ""), "a changed case is an edit");
      check(!noOp(row("ORDERS", 6), from + "orders", ""), "another case is an edit, though labels or names are equal ignoring case");
      check(!noOp(row("orders_archive", 6), from + "orders", ""), "a longer name");
      check(!noOp(row("orders", 0), from + "orders", ""), "an insertion at the caret");
      check(!noOp(row("orders", 4), from + "orders", ""), "a shorter replaced word");
      check(!noOp(row("orders", 9), "ord", ""), "more replaced than typed");
      check(!noOp(new Choice("", "count(x)", null, false), from, ""), "a signature inserts nothing, by design");
      // Quoting: the typed name needs its quotes, or its auto-closed closing quote needs passing.
      check(!noOp(row("\"Orders\"", 6), from + "orders", ""), "quotes are an edit");
      check(!noOp(row("\"Orders\"", 7), from + "\"orders", "\""), "case inside quotes");
      check(!noOp(row("orders\"", 7), from + "\"orders", "\""), "passing the closing quote moves the caret");
      // Mixed case typed exactly.
      check(noOp(row("Sg148Mixed", 10), from + "Sg148Mixed", ""), "mixed case typed exactly");
      // A call: the caret ends inside the parentheses, or the text gains them.
      check(!noOp(new Choice("count()", "count  ·  Function", null, true, null, 1, null, null, 5), "SELECT count", ""),
         "a function gains parentheses");
      check(!noOp(new Choice("count", "count  ·  Function", null, true, null, 1, null, null, 5), "SELECT count", ""),
         "the caret would move");
      // Rows that are not plain text replacements.
      check(!noOp(row("a b", 3), "a b", ""), "words that are not an identifier");
      var saved = new Choice("orders", "orders  ·  " + CompletionChoices.SAVED, null, true, null, 0, null, null, 6);
      check(!noOp(saved, from + "orders", ""), "a saved name is checked first");
      var rows = List.of(row("orders", 6), row("orders_archive", 6), new Choice("", "f(a int)", null, false));
      var shown = SurfaceSelector.actionable(rows, from + "orders", "", "postgres");
      check(shown.size() == 2 && shown.get(0).suffix().equals("orders_archive"), "actionable " + shown);
      // A cold list that never had a name (metadata still loading) is not a finished one.
      var keyword = new Choice("FROM", "FROM  ·  SQL", null, false);
      for (var cold : List.of(List.<Choice>of(), List.of(keyword)))
         check(!SurfaceSelector.spent(cold, SurfaceSelector.actionable(cold, from, "", "postgres")), "nothing was typed in full " + cold);
      var only = List.of(row("orders", 6));
      check(SurfaceSelector.spent(only, SurfaceSelector.actionable(only, from + "orders", "", "postgres")), "only the typed name was left");
      check(!SurfaceSelector.spent(rows, shown), "a longer name stays");
      System.out.println("NoOpRowsTest passed");
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
