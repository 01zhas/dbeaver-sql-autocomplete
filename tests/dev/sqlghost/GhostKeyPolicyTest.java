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
      if (!RecommendationOrchestrator.keepsRemainder(accepted, accepted, false))
         throw new AssertionError("The rest of a partially accepted suggestion must survive the refresh");
      if (RecommendationOrchestrator.keepsRemainder(accepted, accepted, true))
         throw new AssertionError("An explicit list request must not be answered with the remainder");
      var edited = new GhostTextAddIn.Context("connection", 53, "WHERE", true, 12, "sqlite", null, "main");
      var moved = new GhostTextAddIn.Context("connection", 40, "c", true, 11, "sqlite", null, "main");
      if (RecommendationOrchestrator.keepsRemainder(accepted, edited, false) || RecommendationOrchestrator.keepsRemainder(accepted, moved, false)
            || RecommendationOrchestrator.keepsRemainder(null, accepted, false))
         throw new AssertionError("Any edit or caret move must drop the remainder");
      System.out.println("Ghost and native completion Tab policy passed");
   }
}
