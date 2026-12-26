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
      forgottenAfterEviction();
      newestValues();
      System.out.println("FullJournalTest passed");
   }

   /** Clearing learned values also reaches a row the journal displaced while its index entry still waited. */
   private static void forgottenAfterEviction() throws Exception {
      var directory = Files.createTempDirectory("sql-ghost-values-");
      var path = directory.resolve("prediction-history.tsv");
      var file = new PredictionHistoryFile(path);
      long now = System.currentTimeMillis();
      file.remember(new PredictionHistoryFile.Entry("old", "sqlite", PredictionHistoryFile.LITERAL_ID + "v", "SELECT a FROM t WHERE b = 'kept'",
         now - 2L * FULL * 1000, RUN, "", "s"));
      for (int i = 1; i < 2 * FULL; i++)
         file.remember(new PredictionHistoryFile.Entry(i % 2 == 0 ? "c" : "d", "sqlite", "o" + i, "SELECT a FROM t" + i, now - (2L * FULL - i) * 1000, RUN, "", "s"));
      file.write();
      var index = new HistoryIndex();
      try (var feedback = new FeedbackCollector(index, new SchemaGraph())) {
         feedback.open(path, error -> { throw new AssertionError(error); });
         feedback.published().get();
         feedback.confirmed(null, "c", "sqlite", "", "s", "SELECT b FROM u", RUN);
         feedback.published().get();
         check(!index.latest("old", "sqlite", "", "s", List.of("SELECT"), "", Long.MAX_VALUE).isEmpty(), "the displaced row waits in the index");
         feedback.forgetValues().get();
         check(index.latest("old", "sqlite", "", "s", List.of("SELECT"), "", Long.MAX_VALUE).isEmpty(), "a cleared value is still offered");
      } finally {
         Files.deleteIfExists(path);
         Files.deleteIfExists(directory);
      }
   }

   /** 100 values of one column, one a day: a restart and a rebuild keep the same newest ones as learning them live. */
   private static void newestValues() {
      long day = java.util.concurrent.TimeUnit.DAYS.toMillis(1), now = 1000 * day;
      var rows = new java.util.ArrayList<PredictionHistoryFile.Entry>();
      for (int i = 0; i < 100; i++)
         rows.add(new PredictionHistoryFile.Entry("c", "sqlite", PredictionHistoryFile.LITERAL_ID + i, "SELECT a FROM t WHERE b = 'v" + i + "'",
            now - (100 - i) * day, RUN, "", "s"));
      var site = LiteralValues.extract(rows.getFirst().sql()).getFirst().site();
      HistoryIndex live = new HistoryIndex(), loaded = new HistoryIndex(), rebuilt = new HistoryIndex();
      for (var row : rows) live.observe(row, false);
      loaded.replay(rows, java.util.Set.of());
      rebuilt.replaceConnection("c", rows, java.util.Set.of());
      var expected = live.values("c", "sqlite", "", "s", site, now).stream().map(HistoryIndex.Value::spelling).toList();
      check(expected.size() == 64 && expected.getFirst().contains("v99"), "live: " + expected);
      for (var index : List.of(loaded, rebuilt))
         check(index.values("c", "sqlite", "", "s", site, now).stream().map(HistoryIndex.Value::spelling).toList().equals(expected), "the newest values are kept");
   }

   private static String latest(HistoryIndex index) {
      return String.join(" ", index.latest("c", "sqlite", "", "s", List.of("SELECT"), "", Long.MAX_VALUE).getFirst().spelling());
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
