package dev.sqlghost;

import java.util.List;

/** Contracts for the production statement parser and prediction validation path. */
public class MultilinePredictionContractTest {
   private static void expect(String sql, String alias) {
      var statement = SqlCompletionContext.activeStatement(sql, sql.length());
      String active = sql.substring(statement.start(), statement.end());
      int cursor = sql.length() - statement.start();
      var context = PredictionEngine.context("test-db", "postgresql", "public", active, cursor, "fixture");
      if (context == null) throw new AssertionError("No context for " + sql);
      List<CompletionChoices.Choice> choices = CompletionChoices.predicateAliases(context.parser());
      if (choices.size() != 1) throw new AssertionError("Wrong alias scope for " + sql + ": " + choices);
      String expected = alias + ".";
      String actual = PredictionEngine.validatedInsertion(context, choices.getFirst().suffix()).stripLeading();
      if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual + " for " + sql);
   }
   public static void main(String[] args) {
      expect("SELECT * FROM customers c WHERE ", "c");
      expect("SELECT * FROM customers c WHERE\n", "c");
      expect("SELECT * FROM customers c WHERE -- trailing ;\n", "c");
      expect("SELECT * FROM customers c\nWHERE ", "c");
      expect("SELECT\n *\nFROM\n customers c\nWHERE\n", "c");
      expect("SELECT\r\n *\r\nFROM\r\n customers c\r\nWHERE\r\n", "c");
      expect("SELECT * FROM customers c; SELECT * FROM orders o WHERE ", "o");
      expect("SELECT * FROM customers c\n \nSELECT * FROM orders o WHERE ", "o");
      System.out.println("Multiline production prediction contracts passed");
   }
}
