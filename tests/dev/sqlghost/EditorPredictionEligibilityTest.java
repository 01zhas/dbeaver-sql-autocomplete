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
      String newline = "SELECT * FROM customers c WHERE\n    ";
      var context = PredictionEngine.context("db", "postgresql", "public", newline, newline.length(), "fixture");
      if (context == null || context.parser() == null) throw new AssertionError("Missing multiline prediction context");
      var opening = SqlSyntax.openingChoices(context.parser().syntax(), "    ", false, java.util.List.of(), java.util.Map.of());
      if (opening != null) throw new AssertionError("Blank expression line must reach alias prediction: " + opening);
      var choices = CompletionChoices.predicateAliases(context.parser());
      if (choices.size() != 1 || !"c.".equals(choices.getFirst().suffix())) throw new AssertionError("Multiline alias continuation: " + choices);
      if (!"c.".equals(PredictionEngine.validatedInsertion(context, choices.getFirst().suffix()))) throw new AssertionError("Multiline continuation must be safe");
      System.out.println("Multiline prediction eligibility passed");
   }
}
