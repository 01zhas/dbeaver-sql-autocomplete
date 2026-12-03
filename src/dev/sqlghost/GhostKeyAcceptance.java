package dev.sqlghost;

import java.util.regex.Pattern;
import org.eclipse.swt.SWT;

final class GhostKeyAcceptance {
   enum Action { PASS_THROUGH, DISMISS_STALE, DISMISS, ACCEPT_ALL, ACCEPT_NEXT_TOKEN }

   private static final Pattern ACCEPTANCE_TOKEN = Pattern.compile(SqlCompletionContext.TOKEN.pattern().replace(
      "|\\S", "|[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?"
         + "|!~~\\*|!~~|~~\\*|!~\\*|->>|#>>|<=>|::|>=|<=|!=|<>|->|#>|\\|\\||&&|<<|>>|:=|=>|@>|<@|\\?\\||\\?&|~~|~\\*|!~|\\S"));

   private GhostKeyAcceptance() {}

   static Action action(int key, int modifiers, boolean writable, boolean popupFocused, boolean hasPreview, boolean current) {
      return action(key, modifiers, writable, popupFocused, hasPreview, current, false);
   }

   static Action action(int key, int modifiers, boolean writable, boolean popupFocused, boolean hasPreview, boolean current,
         boolean nativeCompletionActive) {
      return action(key, modifiers, writable, popupFocused, hasPreview, current, nativeCompletionActive, false);
   }

   static Action action(int key, int modifiers, boolean writable, boolean popupFocused, boolean hasPreview, boolean current,
         boolean nativeCompletionActive, boolean pendingPicker) {
      if (!writable || popupFocused || modifiers != 0) return Action.PASS_THROUGH;
      if (!hasPreview) return key == SWT.ESC && pendingPicker && !nativeCompletionActive ? Action.DISMISS : Action.PASS_THROUGH;
      if (nativeCompletionActive && (key == SWT.TAB || key == SWT.ESC)) return Action.DISMISS_STALE;
      if (!current) return Action.DISMISS_STALE;
      return switch (key) {
         case SWT.TAB -> Action.ACCEPT_ALL;
         case SWT.ARROW_RIGHT -> Action.ACCEPT_NEXT_TOKEN;
         case SWT.ESC -> Action.DISMISS;
         default -> Action.PASS_THROUGH;
      };
   }

   static String nextTokenFragment(String left, String suffix) {
      if (suffix.isEmpty() || Character.isLowSurrogate(suffix.charAt(0))) return "";
      int boundary = left.length();
      var matcher = ACCEPTANCE_TOKEN.matcher(left + suffix);
      while (matcher.find()) {
         if (matcher.end() > boundary) return suffix.substring(0, matcher.end() - boundary);
      }
      return suffix;
   }
}
