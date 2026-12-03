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
   private static final String ACTIVE_100K = activeStatement(100_000);
   private static final String ACTIVE_1M = activeStatement(1_000_000);
   private static final String FILLER = "SELECT 1;\n".repeat(10_000);

   private final PredictionEngine engine;
   private final IdentifierIndex metadata;
   private final long now;
   private final String replaySchema;

   PredictionWorkload(int observations, int catalogSize) {
      this(new HistoryIndex(), observations, catalogSize, true);
   }

   PredictionWorkload(HistoryIndex history, int observations, int catalogSize, boolean seed) {
      this(history, observations, catalogSize, seed, null);
   }

   PredictionWorkload(HistoryIndex history, int observations, int catalogSize, boolean seed, String replaySchema) {
      this.replaySchema = replaySchema;
      engine = new PredictionEngine(history);
      if (seed) seedHistory(history, observations, catalogSize);
      now = START_MS + observations;
      var names = new ArrayList<String>(catalogSize);
      names.add(RELATION);
      for (int i = 1; i < catalogSize; i++) names.add("catalog_table_" + i);
      metadata = new IdentifierIndex(names);
   }

   private static void seedHistory(HistoryIndex history, int observations, int catalogSize) {
      for (int i = 0; i < observations; i++) {
         String connection = "qa-" + i / RankingConfig.MAX_HISTORY_PER_CONNECTION;
         String table = i == 0 ? RELATION : "catalog_table_" + i % catalogSize;
         history.observe(connection, "sqlite", "q-" + i, "SELECT * FROM " + table,
            START_MS + i, HistoryIndex.ObservationType.EXECUTION);
      }
      for (int i = 0; i < 2; i++)
         history.observe("template", "sqlite", "template-" + i, "SELECT * FROM Album al WHERE al.Title = ''",
            START_MS + i, HistoryIndex.ObservationType.EXECUTION);

   }

   private static final String NORMALIZED = "SELECT * FROM Album a WHERE a.";
   private static final String FUNCTION = "SELECT get_json_s";

   private static String activeStatement(int length) {
      String prefix = "SELECT 1 /*";
      String tail = "*/ FROM qa_invoice_";
      return prefix + "x".repeat(length - prefix.length() - tail.length()) + tail;
   }

   String longActive(boolean megabyte) {
      String statement = megabyte ? ACTIVE_1M : ACTIVE_100K;
      var context = PredictionEngine.context("qa-0", "sqlite", "main", statement, statement.length(), "benchmark");
      // The current editor analysis window cannot establish a binding in this statement.
      if (context != null) throw new AssertionError("Expected safe refusal outside analysis window");
      return "";
   }

   String normalized() { return normalized(deadline()); }

   String normalized(long deadline) {
      var context = PredictionEngine.context("template", "sqlite", "main", NORMALIZED, NORMALIZED.length(), "benchmark");
      var result = engine.predictTemplate(context, (state, expected) ->
         PredictionEngine.candidates(state, expected.equals("TITLE") ? List.of("Title") : List.of(),
            List.of(), List.of(), true), deadline, null, null).insertionText();
      // Replay keeps the tokens verified before the deadline, so a slow sample may stop after "Title".
      if (!List.of("", "Title", "Title =").contains(result)) throw new AssertionError(result);
      return result;
   }

   String function() {
      String result = DatabaseCapabilities.builtInCompletion("StarRocks", "3.5.8", "mysql", FUNCTION, FUNCTION.length());
      if (!result.isEmpty() && !result.equals("tring(")) throw new AssertionError(result);
      return result;
   }

   String coldMetadata() {
      var context = PredictionEngine.context("qa-cold", "sqlite", "main", SQL, SQL.length(), "benchmark");
      String result = engine.predict(context, state -> List.of(), deadline()).insertionText();
      if (!result.isEmpty()) throw new AssertionError(result);
      return result;
   }

   private static long deadline() {
      return System.nanoTime() + RankingConfig.TIME_BUDGET_MS * 1_000_000L;
   }

   String suggest(boolean exact, boolean longDocument) {
      return suggest(exact, longDocument, deadline());
   }

   String suggest(boolean exact, boolean longDocument, long deadline) {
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
      PredictionEngine.Result result;
      if (exact && replaySchema != null) {
         result = engine.latestExact(context, (state, token) -> rank.apply(state).stream()
            .map(PredictionEngine.Ranked::candidate).toList(), deadline, true, null, replaySchema);
      } else {
         result = exact ? engine.latestExact(context, rank, deadline) : engine.predict(context, rank, deadline);
      }
      String insertion = result.insertionText();
      if (!insertion.isEmpty() && !EXPECTED.equals(insertion)) {
         throw new AssertionError("Unexpected continuation: " + insertion);
      }
      return insertion;
   }
}
