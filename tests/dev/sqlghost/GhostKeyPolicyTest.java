package dev.sqlghost;

import org.eclipse.swt.SWT;

public class GhostKeyPolicyTest {
   public static void main(String[] args) {
      var nativeTab = GhostKeyAcceptance.action(SWT.TAB, 0, true, false, true, true, true);
      if (nativeTab != GhostKeyAcceptance.Action.DISMISS_STALE)
         throw new AssertionError("Native completion must receive Tab: " + nativeTab);
      var ghostTab = GhostKeyAcceptance.action(SWT.TAB, 0, true, false, true, true, false);
      if (ghostTab != GhostKeyAcceptance.Action.ACCEPT_ALL) throw new AssertionError("Ghost Tab regressed");
      var next = GhostKeyAcceptance.action(SWT.ARROW_RIGHT, 0, true, false, true, true, true);
      if (next != GhostKeyAcceptance.Action.ACCEPT_NEXT_TOKEN) throw new AssertionError("Right Arrow regressed");
      var noPreview = GhostKeyAcceptance.action(SWT.TAB, 0, true, false, false, true, true);
      if (noPreview != GhostKeyAcceptance.Action.PASS_THROUGH) throw new AssertionError("Native Tab without ghost");
      var cancelPending = GhostKeyAcceptance.action(SWT.ESC, 0, true, false, false, false, false, true);
      if (cancelPending != GhostKeyAcceptance.Action.DISMISS) throw new AssertionError("Escape must cancel a pending automatic picker");
      var nativeEscape = GhostKeyAcceptance.action(SWT.ESC, 0, true, false, false, false, true, true);
      if (nativeEscape != GhostKeyAcceptance.Action.PASS_THROUGH) throw new AssertionError("Escape must reach native completion");
      var nativeEscapeWithGhost = GhostKeyAcceptance.action(SWT.ESC, 0, true, false, true, true, true, true);
      if (nativeEscapeWithGhost != GhostKeyAcceptance.Action.DISMISS_STALE)
         throw new AssertionError("Native completion must receive Escape and clear ghost text");
      // #120, #146: beside the list, a learned continuation first, else the first row's completion of a typed name.
      var learned = new CompletionChoices.Choice(" WHERE x = 1", "x  ·  History", new SqlHistory.Suggestion("a", " WHERE x = 1"), false);
      var name = new CompletionChoices.Choice("report", "report  ·  Table", null, true);
      var other = new CompletionChoices.Choice("y", "reply  ·  Table", null, true);
      var keyword = new CompletionChoices.Choice("ERE", "WHERE  ·  SQL", null, false);
      if (CompletionChoices.inlineBesideList(java.util.List.of(name, learned), true) != learned
            || CompletionChoices.inlineBesideList(java.util.List.of(name, other), true) != name
            || CompletionChoices.inlineBesideList(java.util.List.of(name), false) != null
            || CompletionChoices.inlineBesideList(java.util.List.of(keyword, name), true) != null
            || CompletionChoices.inlineBesideList(java.util.List.of(), true) != null)
         throw new AssertionError("Inline continuation beside the list");
      var before = new GhostTextAddIn.Context("connection", 4, "a.T", true, 10, "mysql", "catalog-a", "schema");
      var after = new GhostTextAddIn.Context("connection", 4, "a.T", true, 10, "mysql", "catalog-b", "schema");
      if (PredictionEngine.current(1, 1, before, after, null))
         throw new AssertionError("A result from another catalog must be stale");
      var typed = new GhostTextAddIn.Context("connection", 5, "a.Ti", true, 11, "mysql", "catalog-a", "schema");
      if (PredictionEngine.current(1, 2, before, typed, null) || PredictionEngine.current(2, 2, before, typed, null))
         throw new AssertionError("A delayed result from before rapid typing must be stale");
      // Issue #13: after Right Arrow accepted " WHERE", the alias rule offers only " c." and used to replace
      // the verified rest of the replay (" c.Country = 'Canada'").
      String where = "SELECT c.FirstName, c.LastName FROM Customer c WHERE";
      var rule = CompletionChoices.predicateAliases(SqlCompletionContext.analyzeStatement(where, where.length(), false));
      if (rule.isEmpty() || !rule.getFirst().suffix().equals(" c."))
         throw new AssertionError("The competing alias rule changed: " + rule);
      var accepted = new GhostTextAddIn.Context("connection", 53, "WHERE", true, 11, "sqlite", null, "main");
      if (!GhostTextAddIn.keepsRemainder(accepted, accepted, false))
         throw new AssertionError("The rest of a partially accepted suggestion must survive the refresh");
      if (GhostTextAddIn.keepsRemainder(accepted, accepted, true))
         throw new AssertionError("An explicit list request must not be answered with the remainder");
      var edited = new GhostTextAddIn.Context("connection", 53, "WHERE", true, 12, "sqlite", null, "main");
      var moved = new GhostTextAddIn.Context("connection", 40, "c", true, 11, "sqlite", null, "main");
      if (GhostTextAddIn.keepsRemainder(accepted, edited, false) || GhostTextAddIn.keepsRemainder(accepted, moved, false)
            || GhostTextAddIn.keepsRemainder(null, accepted, false))
         throw new AssertionError("Any edit or caret move must drop the remainder");
      System.out.println("Ghost and native completion Tab policy passed");
   }
}
