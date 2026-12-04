package dev.sqlghost;

import java.util.List;

/** Standalone parameter info: verified signature, active argument, overloads and the call's position. */
public class ParameterInfoTest {
   private static DatabaseCapabilities.FunctionInfo starRocks(String marked) {
      int caret = marked.indexOf('|');
      String sql = marked.substring(0, caret) + marked.substring(caret + 1);
      var call = SqlCompletionContext.functionCall(sql, caret);
      return call == null ? null : new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "", List.of(), List.of(), false).arguments(call);
   }

   private static String active(ParameterInfoPopup.Content content) {
      return content.activeStart() < 0 ? "" : content.text().substring(content.activeStart(), content.activeEnd());
   }

   public static void main(String[] args) {
      var first = starRocks("SELECT get_json_string(|");
      check(first != null && first.overloads().size() == 2, "verified StarRocks overloads: " + first);
      var content = ParameterInfoPopup.format(first, 0);
      check(content.text().startsWith("‹ 1/2 ›  get_json_string("), "overload counter and name: " + content.text());
      check(content.text().contains(") → "), "return type: " + content.text());
      check(!active(content).isEmpty() && content.text().indexOf(active(content)) > content.text().indexOf('('),
         "first argument active: " + content);

      var second = ParameterInfoPopup.format(starRocks("SELECT get_json_string(payload, |"), 0);
      check(content.activeStart() < second.activeStart(), "comma moves the active argument: " + second);
      var wrapped = ParameterInfoPopup.format(first, 2);
      check(wrapped.text().startsWith("‹ 1/2 ›"), "overload navigation wraps around: " + wrapped.text());
      check(ParameterInfoPopup.format(first, -1).text().startsWith("‹ 2/2 ›"), "previous overload wraps to the last");

      // Quoted commas and nested calls do not move the argument of the outer call.
      var quoted = starRocks("SELECT get_json_string('a,b', concat('x', 'y'), |");
      check(quoted == null, "no overload accepts a third argument: " + quoted);
      check(starRocks("SELECT get_json_string(concat('a,b', |") == null || !starRocks("SELECT get_json_string(concat('a,b', |")
         .overloads().getFirst().name().equals("get_json_string"), "nested call owns the caret");
      check(starRocks("SELECT get_json_string(x) |") == null, "closed call shows nothing");

      // Reported (non-structured) signatures: split at top-level commas only; variadic stays active.
      var reported = new DatabaseCapabilities.Descriptor("fixture", "round", "", DatabaseCapabilities.Kind.SCALAR_FUNCTION,
         "numeric, integer", "numeric", DatabaseCapabilities.Source.NATIVE, DatabaseCapabilities.Verification.VERIFIED, "");
      var round = ParameterInfoPopup.format(new DatabaseCapabilities.FunctionInfo(List.of(reported), 1), 0);
      check(round.text().equals("round(numeric, integer) → numeric") && active(round).equals("integer"), "reported signature: " + round);
      var decimal = new DatabaseCapabilities.Descriptor("fixture", "cast_to", "", DatabaseCapabilities.Kind.SCALAR_FUNCTION,
         "decimal(10, 2), text", "text", DatabaseCapabilities.Source.NATIVE, DatabaseCapabilities.Verification.VERIFIED, "");
      var parenthesized = ParameterInfoPopup.format(new DatabaseCapabilities.FunctionInfo(List.of(decimal), 1), 0);
      check(active(parenthesized).equals("text"), "type parentheses are not argument separators: " + parenthesized);
      var unknown = new DatabaseCapabilities.Descriptor("fixture", "opaque", "", DatabaseCapabilities.Kind.SCALAR_FUNCTION,
         "?", "", DatabaseCapabilities.Source.JDBC, DatabaseCapabilities.Verification.VERIFIED, "");
      check(ParameterInfoPopup.format(new DatabaseCapabilities.FunctionInfo(List.of(unknown), 0), 0).text().equals("opaque(…)"),
         "unknown arguments are not invented");
      var concat = new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "", List.of(), List.of(), false)
         .arguments(new SqlCompletionContext.FunctionCall("concat", 4));
      if (concat != null) {
         var variadic = ParameterInfoPopup.format(concat, 0);
         check(variadic.activeStart() >= 0, "variadic last argument stays active: " + variadic);
      }

      // Issue #16: preselect the first overload whose arity takes the typed arguments; count-only metadata keeps its text.
      var two = native_("substr", "2 arguments"); var three = native_("substr", "3 arguments");
      var counted = List.of(two, three);
      check(ParameterInfoPopup.preferred(new DatabaseCapabilities.FunctionInfo(counted, 0)) == 0, "tie keeps declared order");
      check(ParameterInfoPopup.preferred(new DatabaseCapabilities.FunctionInfo(counted, 1)) == 0, "two arguments fit substr(2)");
      check(ParameterInfoPopup.preferred(new DatabaseCapabilities.FunctionInfo(counted, 2)) == 1, "third argument selects substr(3)");
      check(ParameterInfoPopup.preferred(new DatabaseCapabilities.FunctionInfo(counted, 5)) == 0, "nothing fits: first overload");
      check(ParameterInfoPopup.preferred(new DatabaseCapabilities.FunctionInfo(counted, -1)) == 0, "no call position: first overload");
      check(ParameterInfoPopup.format(new DatabaseCapabilities.FunctionInfo(counted, 2), 1).text().equals("‹ 2/2 ›  substr(3 arguments)"),
         "count-only metadata is not turned into names: " + ParameterInfoPopup.format(new DatabaseCapabilities.FunctionInfo(counted, 2), 1).text());
      var listed = List.of(native_("round", "numeric"), native_("round", "numeric, integer"));
      check(ParameterInfoPopup.preferred(new DatabaseCapabilities.FunctionInfo(listed, 1)) == 1, "reported list arity");
      check(ParameterInfoPopup.preferred(new DatabaseCapabilities.FunctionInfo(List.of(unknown, three), 2)) == 1, "unknown arity never wins");
      var variadicConcat = structured("concat", new DatabaseCapabilities.Argument("str", "varchar", 0, false, false),
         new DatabaseCapabilities.Argument("more", "varchar", 1, false, true));
      var pair = structured("concat", new DatabaseCapabilities.Argument("a", "varchar", 0, false, false),
         new DatabaseCapabilities.Argument("b", "varchar", 1, false, false));
      check(ParameterInfoPopup.preferred(new DatabaseCapabilities.FunctionInfo(List.of(pair, variadicConcat), 1)) == 0, "fixed pair first");
      check(ParameterInfoPopup.preferred(new DatabaseCapabilities.FunctionInfo(List.of(pair, variadicConcat), 4)) == 1, "variadic takes more");
      check(ParameterInfoPopup.accepts(new DatabaseCapabilities.FunctionInfo(List.of(pair, variadicConcat), 2), 1)
         && !ParameterInfoPopup.accepts(new DatabaseCapabilities.FunctionInfo(List.of(pair, variadicConcat), 2), 0), "comma rules out the pair");
      var none = native_("now", "");
      check(ParameterInfoPopup.preferred(new DatabaseCapabilities.FunctionInfo(List.of(two, none), 0)) == 0
         && ParameterInfoPopup.accepts(new DatabaseCapabilities.FunctionInfo(List.of(none), 0), 0), "zero-argument call at its first slot");

      // Issue #3: Alt+Up / Alt+Down switch overloads only for a visible multi-overload hint with native assist closed.
      int ALT = org.eclipse.swt.SWT.ALT, UP = org.eclipse.swt.SWT.ARROW_UP, DOWN = org.eclipse.swt.SWT.ARROW_DOWN;
      check(ParameterInfoPopup.keyboardStep(UP, ALT, 2, false) == -1 && ParameterInfoPopup.keyboardStep(DOWN, ALT, 2, false) == 1,
         "Alt+Up / Alt+Down step overloads");
      check(ParameterInfoPopup.keyboardStep(DOWN, ALT, 1, false) == 0, "single overload keeps Move Lines");
      check(ParameterInfoPopup.keyboardStep(DOWN, ALT, 0, false) == 0, "hidden hint keeps Move Lines");
      check(ParameterInfoPopup.keyboardStep(DOWN, ALT, 2, true) == 0, "native assist keeps its keys");
      check(ParameterInfoPopup.keyboardStep(DOWN, 0, 2, false) == 0, "plain arrows move the caret");
      check(ParameterInfoPopup.keyboardStep(DOWN, ALT | org.eclipse.swt.SWT.SHIFT, 2, false) == 0, "Alt+Shift+Down untouched");
      check(ParameterInfoPopup.keyboardStep(DOWN, org.eclipse.swt.SWT.MOD1, 2, false) == 0, "Mod1+Down untouched");
      check(ParameterInfoPopup.keyboardStep(org.eclipse.swt.SWT.ARROW_LEFT, ALT, 2, false) == 0, "Alt+Left untouched");
      check(ParameterInfoPopup.format(first, -1 + 1).text().startsWith("‹ 1/2 ›")
         && ParameterInfoPopup.format(first, 0 + ParameterInfoPopup.keyboardStep(DOWN, ALT, 2, false)).text().startsWith("‹ 2/2 ›"),
         "a step renders the other signature");

      String sql = "SELECT a, get_json_string(concat('a,b', 'c'), ";
      check(SqlCompletionContext.functionCallStart(sql, sql.length()) == sql.indexOf("get_json_string"), "call name offset");
      check(SqlCompletionContext.functionCallStart("SELECT 1", 8) == -1, "no call");
      System.out.println("Parameter info passed");
   }

   private static DatabaseCapabilities.Descriptor native_(String name, String arguments) {
      return new DatabaseCapabilities.Descriptor("fixture", name, "", DatabaseCapabilities.Kind.SCALAR_FUNCTION,
         arguments, "", DatabaseCapabilities.Source.JDBC, DatabaseCapabilities.Verification.VERIFIED, "");
   }

   private static DatabaseCapabilities.Descriptor structured(String name, DatabaseCapabilities.Argument... arguments) {
      return new DatabaseCapabilities.Descriptor("fixture", name, "", DatabaseCapabilities.Kind.SCALAR_FUNCTION, "", "varchar",
         DatabaseCapabilities.Source.KNOWLEDGE_PACK, DatabaseCapabilities.Verification.VERIFIED, "",
         new DatabaseCapabilities.FunctionSignature(List.of(arguments), "varchar", DatabaseCapabilities.Kind.SCALAR_FUNCTION,
            DatabaseCapabilities.SignatureCompleteness.COMPLETE));
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }
}
