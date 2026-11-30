package dev.sqlghost;

import java.util.List;

public class PredictionQualityTest {
   public static void main(String[] args) {
      var history = new HistoryIndex();
      var legacy = new SqlHistory();
      var engine = new PredictionEngine(history);
      long start = System.currentTimeMillis() - BaselineQualityTest.TRAIN.size() * 1000L;
      for (int i = 0; i < BaselineQualityTest.TRAIN.size(); i++) {
         String sql = BaselineQualityTest.TRAIN.get(i);
         legacy.remember("sample", sql);
         history.observe("sample", "sqlite", "training-" + i, sql, start + i * 1000, HistoryIndex.ObservationType.EXECUTION);
      }
      BaselineQualityTest.report("2.0 work in progress (synthetic, headless)", prefix -> {
         long deadline = System.nanoTime() + RankingConfig.TIME_BUDGET_MS * 1_000_000L;
         var analysis = SqlCompletionContext.analyze(prefix, prefix.length(), false);
         if (analysis == null) return "";
         var opening = SqlSyntax.openingChoices(analysis.syntax(), prefix, false, List.of("SHOW"), legacy.statementStarts("sample"));
         if (opening != null) return opening.isEmpty() ? "" : opening.getFirst().suffix();
         var aliases = CompletionChoices.predicateAliases(analysis);
         if (aliases.size() == 1 && prefix.stripTrailing().endsWith("WHERE")) return aliases.getFirst().suffix();
         var context = PredictionEngine.context("sample", "sqlite", "main", prefix, prefix.length(), "benchmark");
         long now = System.currentTimeMillis();
         java.util.function.Function<PredictionEngine.SQLContext,List<PredictionEngine.Ranked>> rank = state -> {
            var candidates = PredictionEngine.candidates(state, List.of(), List.of(), List.of());
            return engine.distribution(state, candidates, java.util.Map.of(), now);
         };
         var exact = engine.latestExact(context, rank, deadline);
         return (exact == PredictionEngine.Result.EMPTY ? engine.predict(context, rank, deadline) : exact).insertionText();
      });
   }
}
