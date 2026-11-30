package dev.sqlghost;

import java.lang.reflect.InvocationTargetException;
import org.eclipse.swt.SWT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KeyboardAcceptanceTest {
   @Test
   @DisplayName("KEY-001")
   void tabAcceptsAllOfTheVisiblePreview() throws Exception {
      assertEquals("ACCEPT_ALL", action(SWT.TAB, 0, true, false, true, true));
   }

   @Test
   @DisplayName("KEY-002")
   void rightArrowAcceptsOneSqlToken() throws Exception {
      assertEquals("ACCEPT_NEXT_TOKEN", action(SWT.ARROW_RIGHT, 0, true, false, true, true));
      assertEquals("Album", fragment("SELECT * FROM ", "Album al WHERE"));
   }

   @Test
   @DisplayName("KEY-003")
   void partiallyTypedIdentifierKeepsItsPrefix() throws Exception {
      assertEquals("tring", fragment("SELECT get_json_s", "tring("));
      assertEquals("omer_id", fragment("SELECT cust", "omer_id, name"));
      assertEquals("omer Name\"", fragment("SELECT \"Cust", "omer Name\" FROM"));
   }

   @Test
   @DisplayName("KEY-004")
   void repeatedRightArrowLeavesTheRestOfThePreview() throws Exception {
      String left = "SELECT * FROM ";
      String right = "\nSELECT 1;";
      String preview = "Album al WHERE";
      String first = fragment(left, preview);
      assertEquals("SELECT * FROM Album\nSELECT 1;", left + first + right);
      left += first;
      preview = preview.substring(first.length());
      String next = fragment(left, preview);
      assertEquals(" al", next);
      left += next;
      preview = preview.substring(next.length());
      assertEquals(" WHERE", preview);
      assertEquals("SELECT * FROM Album al WHERE\nSELECT 1;", left + preview + right);
      assertEquals(28, (left + preview).length());
   }

   @Test
   @DisplayName("KEY-005")
   void clauseKeywordsAndUnderscoresFollowSqlBoundaries() throws Exception {
      assertEquals(" GROUP", fragment("SELECT 1", " GROUP BY"));
      assertEquals(" BY", fragment("SELECT 1 GROUP", " BY"));
      assertEquals(" customer_id", fragment("SELECT", " customer_id, name"));
   }

   @Test
   @DisplayName("KEY-007")
   void quotedIdentifiersIncludeSpacesAndEscapes() throws Exception {
      assertEquals(" \"Customer Name\"", fragment("SELECT", " \"Customer Name\" FROM"));
      assertEquals(" `Order Details`", fragment("SELECT", " `Order Details` FROM"));
      assertEquals(" \"Customer \"\"Name\"\"\"", fragment("SELECT", " \"Customer \"\"Name\"\"\" FROM"));
   }

   @Test
   @DisplayName("KEY-008")
   void multiCharacterOperatorsAreAtomic() throws Exception {
      assertEquals(" >=", fragment("WHERE amount", " >= 10"));
      assertEquals(">>", fragment("SELECT payload-", ">>'name'"));
      assertEquals("::", fragment("SELECT payload", "::TEXT"));
   }

   @Test
   @DisplayName("KEY-009")
   void unicodeOffsetsDoNotSplitSurrogatePairs() throws Exception {
      assertEquals("𐐀_name", fragment("SELECT ", "𐐀_name FROM"));
      assertEquals("𐐀名", fragment("SELECT ", "𐐀名 FROM"));
      assertEquals("", fragment("SELECT \uD801", "\uDC00name FROM"));
   }

   @Test
   @DisplayName("KEY-010")
   void whitespaceBelongsToFollowingSqlToken() throws Exception {
      assertEquals(" \r\n\tWHERE", fragment("SELECT 1", " \r\n\tWHERE  predicate"));
      assertEquals("\r\n\t", fragment("SELECT 1", "\r\n\t"));
   }

   @Test
   @DisplayName("KEY-011")
   void editorReceivesNormalKeysWhenGhostCannotBeAccepted() throws Exception {
      assertEquals("PASS_THROUGH", action(SWT.ARROW_RIGHT, 0, true, false, false, true));
      assertEquals("PASS_THROUGH", action(SWT.TAB, 0, false, false, true, true));
      assertEquals("PASS_THROUGH", action(SWT.ARROW_RIGHT, 0, true, true, true, true));
      assertEquals("PASS_THROUGH", action(SWT.ARROW_RIGHT, SWT.CTRL, true, false, true, true));
      assertEquals("PASS_THROUGH", action(SWT.ARROW_RIGHT, SWT.SHIFT, true, false, true, true));
   }

   @Test
   @DisplayName("KEY-012")
   void stalePreviewCannotBeAccepted() throws Exception {
      assertEquals("DISMISS_STALE", action(SWT.TAB, 0, true, false, true, false));
      assertEquals("DISMISS", action(SWT.ESC, 0, true, false, true, true));
   }

   private static String fragment(String left, String suffix) throws Exception {
      try {
         return invoke("nextTokenFragment", new Class<?>[] {String.class, String.class}, left, suffix);
      } catch (ClassNotFoundException absentInPreview) {
         // Preview accepts partial suggestions through this existing token helper.
         return SqlHistory.firstToken(suffix);
      }
   }

   private static String action(int key, int modifiers, boolean writable, boolean popup, boolean preview, boolean current) throws Exception {
      return invoke("action", new Class<?>[] {int.class, int.class, boolean.class, boolean.class, boolean.class, boolean.class},
         key, modifiers, writable, popup, preview, current);
   }

   private static String invoke(String method, Class<?>[] signature, Object... args) throws Exception {
      var target = Class.forName("dev.sqlghost.GhostKeyAcceptance").getDeclaredMethod(method, signature);
      target.setAccessible(true);
      try {
         return target.invoke(null, args).toString();
      } catch (InvocationTargetException ex) {
         throw new AssertionError(ex.getCause());
      }
   }
}
