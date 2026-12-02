package dev.sqlghost;

import java.util.List;
import java.util.Map;

/** User contract: independent preceding statements must not degrade the active one. */
public class ScriptPositionRegressionTest {
   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static String active(String document) {
      int caret = document.length();
      int windowStart = Math.max(0, caret - SqlCompletionContext.WINDOW);
      String window = document.substring(windowStart);
      var bounds = SqlCompletionContext.activeStatement(window, window.length());
      return window.substring(bounds.start(), bounds.end());
   }

   private static void opening(String preceding, String prefix) {
      String sql = active(preceding + prefix);
      var context = PredictionEngine.context("sample", "sqlite", "main", sql, sql.length(), "test");
      check(context != null && context.parser() != null, "missing context for " + prefix);
      var choices = SqlSyntax.openingChoices(context.parser().syntax(), prefix, false, List.of(), Map.of());
      check(choices != null && !choices.isEmpty() && choices.getFirst().suffix().equals("SELECT".substring(prefix.length())),
         "expected SELECT completion for " + prefix + ", got " + choices + " active length=" + sql.length());
   }

   private static void table(String preceding) {
      String sql = active(preceding + "SELECT * FROM Al");
      var context = PredictionEngine.context("sample", "sqlite", "main", sql, sql.length(), "test");
      check(context != null && context.parser().target() != null && context.parser().target().tableSearch(),
         "table context missing: " + sql);
      var names = new IdentifierIndex(List.of("Album", "Artist"));
      var matches = names.matching(context.partialToken(), Long.MAX_VALUE);
      var engine = new PredictionEngine(new HistoryIndex());
      var ranked = engine.distribution(context, PredictionEngine.candidates(context, matches, List.of(), List.of(), true), Map.of(), 1000);
      check(ConfidenceGate.confident(ranked, RankingConfig.MIN_FIRST_PROBABILITY), "table not confident: " + ranked);
      check(ranked.getFirst().candidate().insertionText().equals("bum"), "expected Album continuation: " + ranked);
   }

   public static void main(String[] args) {
      for (int count : new int[]{0, 1, 10, 100, 1000, 10000}) {
         for (String separator : List.of(";\n", "\n\n", "\r\n\r\n")) {
            String previous = ("SELECT * FROM Artist ar" + separator).repeat(count);
            opening(previous, "S");
            opening(previous, "SE");
            opening(previous, "SEL");
            table(previous);
         }
      }
      table("SELECT *\nFROM Artist ar\nWHERE ar.ArtistId = 1\n\n");
      String multiline = active("SELECT *\nFROM Al");
      var multilineContext = PredictionEngine.context("sample", "sqlite", "main", multiline, multiline.length(), "test");
      check(multilineContext != null && multilineContext.parser().target().tableSearch(),
         "single newline must preserve the active statement");
      System.out.println("Script-position prediction contracts passed");
   }
}
