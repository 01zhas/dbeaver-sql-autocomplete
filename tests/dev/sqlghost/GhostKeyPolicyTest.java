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
      System.out.println("Ghost and native completion Tab policy passed");
   }
}
