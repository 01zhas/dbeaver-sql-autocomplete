package dev.sqlghost;

public class EditorPredictionEligibilityTest {
   private static void check(String text, String prefix, boolean expected) {
      boolean result = EditorPredictionEligibility.mayPredict(prefix, text, text.length());
      if (result != expected) throw new AssertionError("Eligibility for " + text.replace("\n", "\\n").replace("\r", "\\r"));
   }
   public static void main(String[] args) {
      check("SELECT * FROM customers WHERE\n", "", true);
      check("SELECT * FROM customers WHERE\r\n    ", "    ", true);
      check("SELECT * FROM customers WHERE\n \n  ", "  ", false);
      check("SELECT 1;\n", "", true);
      check("SELECT * FROM customers c WHERE -- trailing ;\n", "", true);
      check("\n", "", false);
      check("select", "select", true);
      for (String line : new String[]{"\n", "\r\n", "\r", "\u0085", "\u2028", "\u2029"}) {
         check("SELECT * FROM customers WHERE" + line + "\u00a0\u200b", "\u00a0\u200b", true);
         check("SELECT * FROM customers WHERE" + line + "\u200b\ufeff\u2060" + line + "\t", "\t", false);
      }
      String invisibleWhere = "SELECT * FROM customers c WHERE\u2028\u00a0\u200b\ufeff\u2060";
      if (!EditorPredictionEligibility.endsWithWhere(invisibleWhere, invisibleWhere.length()))
         throw new AssertionError("WHERE followed by logical whitespace");
      String notWhere = "SELECT somewhere\u00a0";
      if (EditorPredictionEligibility.endsWithWhere(notWhere, notWhere.length()))
         throw new AssertionError("Identifier is not a WHERE keyword");
      String newline = "SELECT * FROM customers c WHERE\n    ";
      var context = PredictionEngine.context("db", "postgresql", "public", newline, newline.length(), "fixture");
      if (context == null || context.parser() == null) throw new AssertionError("Missing multiline prediction context");
      var opening = SqlSyntax.openingChoices(context.parser().syntax(), "    ", false, java.util.List.of(), java.util.Map.of());
      if (opening != null) throw new AssertionError("Blank expression line must reach alias prediction: " + opening);
      var choices = CompletionChoices.predicateAliases(context.parser());
      if (choices.size() != 1 || !"c.".equals(choices.getFirst().suffix())) throw new AssertionError("Multiline alias continuation: " + choices);
      if (!"c.".equals(PredictionEngine.validatedInsertion(context, choices.getFirst().suffix()))) throw new AssertionError("Multiline continuation must be safe");
      // #68: schema discovery needs a deliberate request; an automatic list with a short prefix uses cached names only.
      if (EditorPredictionEligibility.schemaDiscovery(true, "") || EditorPredictionEligibility.schemaDiscovery(true, "re")
         || EditorPredictionEligibility.schemaDiscovery(true, "\"re") || !EditorPredictionEligibility.schemaDiscovery(true, "rep")
         || !EditorPredictionEligibility.schemaDiscovery(false, "") || !EditorPredictionEligibility.schemaDiscovery(false, "r"))
         throw new AssertionError("Schema discovery must be deliberate");
      System.out.println("Multiline prediction eligibility passed");
   }
}
