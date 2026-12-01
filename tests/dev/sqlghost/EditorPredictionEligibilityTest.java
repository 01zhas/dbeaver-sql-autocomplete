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
      check("SELECT 1;\n", "", false);
      check("\n", "", false);
      check("select", "select", true);
      System.out.println("Multiline prediction eligibility passed");
   }
}
