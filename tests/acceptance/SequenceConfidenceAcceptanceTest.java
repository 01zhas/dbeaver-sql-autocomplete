package dev.sqlghost;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SequenceConfidenceAcceptanceTest {
   @Test
   @DisplayName("Confirmed token probabilities do not decay by multiplying the sentence length")
   void longConfidentSequenceKeepsItsVerifiedTokens() {
      String input = "SELECT * FROM records WHERE ";
      var engine = new PredictionEngine(new HistoryIndex());
      var context = PredictionEngine.context("sequence", "postgresql", "public", input, input.length(), "editor");
      var result = engine.predict(context, state -> {
         int emitted = state.tokens().size() - context.tokens().size();
         if (emitted >= 7) return List.of();
         String next = emitted % 2 == 0 ? "TRUE" : "AND";
         return List.of(ranked(next, .9, 0, 4), ranked("FALSE", .1, 0, 4));
      }, Long.MAX_VALUE);
      assertEquals("TRUE AND TRUE AND TRUE AND TRUE", result.insertionText());
      assertEquals(.9, result.score(), 1e-9);
   }

   private static PredictionEngine.Ranked ranked(String text, double probability, double template, long count) {
      var candidate = new PredictionEngine.Candidate(text, text, PredictionEngine.TokenType.KEYWORD, text, "", false, false);
      var origins = template > 0 ? List.of(PredictionEngine.Origin.TEMPLATE) : List.of(PredictionEngine.Origin.NGRAM);
      return new PredictionEngine.Ranked(candidate, origins, 1, 0, template, 0, probability, 0, count, 0, probability);
   }
}
