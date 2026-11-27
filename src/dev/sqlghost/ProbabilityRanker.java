package dev.sqlghost;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import dev.sqlghost.PredictionEngine.Candidate;
import dev.sqlghost.PredictionEngine.Origin;
import dev.sqlghost.PredictionEngine.Ranked;
import dev.sqlghost.PredictionEngine.TokenType;
import static dev.sqlghost.RankingConfig.MAX_CANDIDATES;

final class ProbabilityRanker {
   private ProbabilityRanker() {}

   private static final Comparator<Ranked> RANK_ORDER = Comparator.comparingDouble(Ranked::finalScore).reversed()
      .thenComparing(Comparator.comparingLong(Ranked::exactHistoryRecency).reversed())
      .thenComparing(row -> row.candidate().objectId());

   static List<Ranked> bounded(List<Ranked> all) {
      if (all.size() <= MAX_CANDIDATES) return all.stream().sorted(RANK_ORDER).toList();
      var priority = Comparator.comparingInt(ProbabilityRanker::candidateGroup)
         .thenComparing(Comparator.comparingDouble(Ranked::historyProbability).reversed())
         .thenComparing(row -> row.candidate().objectId());
      var kept = new java.util.PriorityQueue<Ranked>(MAX_CANDIDATES, priority.reversed());
      double other = 0;
      for (Ranked candidate : all) {
         if (kept.size() < MAX_CANDIDATES) kept.add(candidate);
         else if (priority.compare(candidate, kept.element()) < 0) {
            other += kept.remove().finalScore();
            kept.add(candidate);
         } else other += candidate.finalScore();
      }
      var result = new ArrayList<>(kept);
      result.add(new Ranked(new Candidate("", "", TokenType.OTHER, "OTHER", "", false, false),
         List.of(), 0, 0, 0, 0, 0, 0, 0, 0, other));
      result.sort(RANK_ORDER);
      return List.copyOf(result);
   }

   private static int candidateGroup(Ranked row) {
      if (row.origins().contains(Origin.TEMPLATE)) return 0;
      if (row.origins().contains(Origin.GRAMMAR)) return 1;
      if (row.origins().contains(Origin.NGRAM)) return 2;
      return row.origins().contains(Origin.GRAPH) ? 3 : 4;
   }

}
