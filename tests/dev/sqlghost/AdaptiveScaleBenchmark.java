package dev.sqlghost;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Synthetic catalog and chronological history scale fixture. JDBC and SWT are outside this run. */
public class AdaptiveScaleBenchmark {
   private static final long EPOCH = 1_800_000_000_000L;
   private static final int SAMPLES = 200;

   public static void main(String[] args) {
      for (int observations : new int[]{1_000, 5_000, 10_000}) {
         var index = new HistoryIndex();
         for (int i = 0; i < observations; i++) {
            int connection = i / RankingConfig.MAX_HISTORY_PER_CONNECTION;
            String sql = "SELECT * FROM payments_" + i % 1000;
            index.observe("c" + connection, "sqlite", Integer.toString(i), sql, EPOCH + i * 1000,
               HistoryIndex.ObservationType.EXECUTION);
         }
         var engine = new PredictionEngine(index);
         for (int size : new int[]{1_000, 10_000, 100_000}) measure(engine, observations, size);
      }
   }

   private static void measure(PredictionEngine engine, int observations, int size) {
      var verified = new ArrayList<String>(size);
      for (int i = 0; i < size; i++) verified.add("payments_" + i);
      var names = new IdentifierIndex(verified);
      var fixture = new ArrayList<String>();
      for (int i = 0; i < SAMPLES; i++) {
         int selected = size - 1 - i;
         fixture.add("payments_" + selected);
      }
      long first = System.nanoTime();
      String cold = suggest(engine, names, fixture.getFirst(), observations);
      double coldMs = (System.nanoTime() - first) / 1e6;
      for (String expected : fixture) suggest(engine, names, expected, observations);
      long[] timings = new long[SAMPLES];
      int offered = 0, correct = 0, invalid = 0, saved = 0, flicker = 0;
      String previous = cold;
      for (int i = 0; i < SAMPLES; i++) {
         String expected = fixture.get(i);
         long start = System.nanoTime();
         String continuation = suggest(engine, names, expected, observations);
         timings[i] = System.nanoTime() - start;
         if (!continuation.isEmpty()) {
            offered++;
            String suffix = expected.substring(expected.length()-1);
            if (continuation.equals(suffix)) {
               correct++;
               saved += Math.max(0, continuation.length()-1);
            } else if (!expected.substring(0, expected.length()-1).concat(continuation).startsWith("payments_")) invalid++;
         }
         if (i == 0 && !previous.equals(continuation)) flicker++;
      }
      Arrays.sort(timings);
      long heap = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
      System.out.printf(Locale.ROOT,
         "history=%d metadata=%d cold=%.3fms p50=%.3f p95=%.3f p99=%.3f heap=%d MiB top1=%d/%d next=%d/%d mrr-visible=%.3f coverage=%d/%d invalid=%d/%d savings=%d flicker-repeat=%d/1%n",
         observations, size, coldMs, timings[99]/1e6, timings[189]/1e6, timings[197]/1e6, heap/(1024*1024),
         correct, SAMPLES, correct, SAMPLES, (double)correct/SAMPLES, offered, SAMPLES, invalid, offered, saved, flicker);
   }

   private static String suggest(PredictionEngine engine, IdentifierIndex names, String expected, int observations) {
      long deadline = System.nanoTime() + RankingConfig.TIME_BUDGET_MS * 1_000_000;
      String sql = "SELECT * FROM " + expected.substring(0, expected.length()-1);
      var context = PredictionEngine.context("c0", "sqlite", "main", sql, sql.length(), "benchmark");
      java.util.function.Function<PredictionEngine.SQLContext,List<PredictionEngine.Ranked>> rank = state -> {
         List<String> matching = names.matching(state.partialToken(), deadline);
         if (matching == null) return List.of();
         return engine.distribution(state, PredictionEngine.candidates(state, matching, List.of(), List.of(), true),
            Map.of(), EPOCH + observations * 1000L);
      };
      var exact = engine.latestExact(context, rank, deadline);
      return (exact == PredictionEngine.Result.EMPTY ? engine.predict(context, rank, deadline) : exact).insertionText();
   }
}
