package dev.sqlghost;

import java.util.List;

/** #139: the list never joins the typed case to the catalog's. */
public class IdentifierCaseTest {
   public static void main(String[] args) {
      singleCaseNameFollowsTheTypedCaseWhereCaseIsIgnored();
      mixedCaseNameKeepsItsSuffixWhereCaseIsIgnored();
      caseSensitiveSlotsReceiveTheCatalogSpelling();
      exactPrefixAndQuotedPrefixAreUntouched();
      System.out.println("IdentifierCaseTest OK");
   }

   private static void assertEquals(Object expected, Object actual) {
      if (!expected.equals(actual)) throw new AssertionError("expected " + expected + " got " + actual);
   }

   private static CompletionChoices.Choice first(String typed, String name, String dialect, boolean table) {
      var ref = new ColumnInspector.Ref(new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("t", false)), table ? null : name);
      var choice = new CompletionChoices.Choice(name.substring(typed.length()), typed + name.substring(typed.length()) + "  ·  Column", null, true, ref);
      return CompletionChoices.consistentCase(List.of(choice), typed, List.of(name), dialect).get(0);
   }

   private static void expect(String suffix, int replace, CompletionChoices.Choice choice) {
      assertEquals(suffix, choice.suffix());
      assertEquals(replace, choice.replace());
   }

   private static void singleCaseNameFollowsTheTypedCaseWhereCaseIsIgnored() {
      for (String dialect : List.of("sqlite", "postgresql", "mysql", "starrocks")) {
         expect("ount", 0, first("am", "AMOUNT", dialect, false));
         expect("OUNT", 0, first("AM", "amount", dialect, false));
         expect("ount", 0, first("am", "amount", dialect, false));
         expect("OUNT", 0, first("Am", "AMOUNT", dialect, false));
      }
      assertEquals("amount  ·  Column", first("am", "AMOUNT", "sqlite", false).label());
   }

   private static void mixedCaseNameKeepsItsSuffixWhereCaseIsIgnored() {
      expect("erId", 0, first("ord", "OrderId", "sqlite", false));
   }

   private static void caseSensitiveSlotsReceiveTheCatalogSpelling() {
      expect("Album", 4, first("albu", "Album", "mysql", true));
      expect("AMOUNT", 2, first("am", "AMOUNT", "oracle", false));
      assertEquals("AMOUNT  ·  Column", first("am", "AMOUNT", "oracle", false).label());
   }

   private static void exactPrefixAndQuotedPrefixAreUntouched() {
      expect("bum", 0, first("Al", "Album", "mysql", true));
      var quoted = List.of(new CompletionChoices.Choice("OUNT\"", "x", null, true));
      assertEquals(quoted, CompletionChoices.consistentCase(quoted, "\"am", List.of("\"amOUNT\""), "sqlite"));
   }
}
