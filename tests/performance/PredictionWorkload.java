package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Headless workload. It uses production ranking with preloaded metadata. */
final class PredictionWorkload {
   private static final long START_MS = 1_800_000_000_000L;
   private static final String RELATION = "qa_invoice_summary";
   private static final String EXPECTED = "summary";
   private static final String SQL = "SELECT * FROM qa_invoice_";
   private static final String FILLER = "SELECT 1;\n".repeat(10_000);

   private final HistoryIndex history = new HistoryIndex();
   private final PredictionEngine engine = new PredictionEngine(history);
   private final IdentifierIndex metadata;
   private final long now;

   PredictionWorkload(int observations, int catalogSize) {
      for (int i = 0; i < observations; i++) {
         String connection = "qa-" + i / RankingConfig.MAX_HISTORY_PER_CONNECTION;
         String table = i == 0 ? RELATION : "catalog_table_" + i % catalogSize;
         history.observe(connection, "sqlite", "q-" + i, "SELECT * FROM " + table,
            START_MS + i, HistoryIndex.ObservationType.EXECUTION);
      }
      now = START_MS + observations;
      var names = new ArrayList<String>(catalogSize);
      names.add(RELATION);
      for (int i = 1; i < catalogSize; i++) names.add("catalog_table_" + i);
      metadata = new IdentifierIndex(names);
   }

   String suggest(boolean exact, boolean longDocument) {
      long deadline = System.nanoTime() + RankingConfig.TIME_BUDGET_MS * 1_000_000L;
      String statement = SQL;
      if (longDocument) {
         String document = FILLER + SQL;
         var active = SqlCompletionContext.activeStatement(document, document.length());
         statement = document.substring(active.start(), active.end()).stripLeading();
      }
      var context = PredictionEngine.context("qa-0", "sqlite", "main", statement, statement.length(), "benchmark");
      Function<PredictionEngine.SQLContext,List<PredictionEngine.Ranked>> rank = state -> {
         var names = metadata.matching(state.partialToken(), deadline);
         if (names == null) return List.of();
         var offered = PredictionEngine.candidates(state, names, List.of(), List.of(), true);
         return engine.distribution(state, offered, Map.of(), now);
      };
      var result = exact ? engine.latestExact(context, rank, deadline) : engine.predict(context, rank, deadline);
      String insertion = result.insertionText();
      if (!insertion.isEmpty() && !EXPECTED.equals(insertion)) {
         throw new AssertionError("Unexpected continuation: " + insertion);
      }
      return insertion;
   }
}
