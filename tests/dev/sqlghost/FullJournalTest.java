package dev.sqlghost;

import java.nio.file.Files;
import java.util.List;

/**
 * A connection whose journal is full (5000 statements) is what a daily user has. Every further execution displaces the
 * oldest row, and reading the whole journal again for each of them kept a core busy for seconds after every query.
 */
public final class FullJournalTest {
   private static final int FULL = RankingConfig.MAX_HISTORY_PER_CONNECTION;
   private static final HistoryIndex.ObservationType RUN = HistoryIndex.ObservationType.EXECUTION;

   public static void main(String[] args) throws Exception {
      var directory = Files.createTempDirectory("sql-ghost-journal-");
      var path = directory.resolve("prediction-history.tsv");
      var file = new PredictionHistoryFile(path);
      long now = System.currentTimeMillis();
      for (int i = 0; i < FULL; i++)
         file.remember(new PredictionHistoryFile.Entry("c", "sqlite", "o" + i, "SELECT a FROM t" + i, now - (FULL - i) * 1000L, RUN, "", "s"));
      file.write();

      var index = new HistoryIndex();
      try (var feedback = new FeedbackCollector(index, new SchemaGraph())) {
         var clock = new java.util.concurrent.atomic.AtomicLong(now);
         feedback.clock = clock::incrementAndGet;
         feedback.open(path, error -> { throw new AssertionError(error); });
         feedback.published().get();
         check(index.stats().observations() == FULL, "the journal is loaded: " + index.stats());

         for (int i = 0; i < 20; i++) feedback.confirmed(null, "c", "sqlite", "", "s", "SELECT b FROM u" + i, RUN);
         feedback.published().get();
         // Longer than the delay after which a rebuild is published.
         Thread.sleep(600);
         feedback.barrier().get();
         check(index.stats().observations() == FULL + 20, "a few executions must not rebuild the index: " + index.stats());
         check(latest(index).equals("SELECT b FROM u19"), "a new execution is readable at once: " + latest(index));

         for (int i = 20; i <= FeedbackCollector.EVICTIONS; i++) {
            feedback.confirmed(null, "c", "sqlite", "", "s", "SELECT b FROM u" + i, RUN);
            if (i % 50 == 0) feedback.published().get();
         }
         feedback.published().get();
         Thread.sleep(600);
         feedback.barrier().get();
         check(index.stats().observations() <= FULL + 1, "displaced rows leave the index in the end: " + index.stats());
         check(latest(index).equals("SELECT b FROM u" + FeedbackCollector.EVICTIONS), "the rebuilt index keeps the newest: " + latest(index));
      } finally {
         Files.deleteIfExists(path);
         Files.deleteIfExists(directory);
      }
      System.out.println("FullJournalTest passed");
   }

   private static String latest(HistoryIndex index) {
      return String.join(" ", index.latest("c", "sqlite", "", "s", List.of("SELECT"), "", Long.MAX_VALUE).getFirst().spelling());
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
