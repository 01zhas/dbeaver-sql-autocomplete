package dev.sqlghost;

import java.util.List;
import dev.sqlghost.PredictionEngine.Ranked;
import dev.sqlghost.PredictionEngine.TokenType;
import static dev.sqlghost.RankingConfig.MIN_CONTEXT_OBSERVATIONS;

final class ConfidenceGate {
   private ConfidenceGate() {}

   static boolean confident(List<Ranked> ranked, double threshold) {
      if (ranked.isEmpty()) return false;
      Ranked top = ranked.getFirst();
      if (top.candidate().tokenType() == TokenType.OTHER) return false;
      boolean evidence = top.candidate().deterministic() || top.candidate().uniqueVerified()
         || top.rawContextObservations() >= MIN_CONTEXT_OBSERVATIONS;
      return PredictionMath.confident(ranked.stream().mapToDouble(Ranked::finalScore).toArray(), evidence, threshold);
   }

}
