package dev.sqlghost;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/** Opt-in, bounded in-memory events; never stores SQL or identifiers. */
final class PredictionDiagnostics {
   enum Outcome { START, RANKED, BLANK_LINE, INVALID_CONTEXT, METADATA_UNAVAILABLE, DEADLINE_EXCEEDED,
      STALE_CONTEXT, CANCELLED, UI_SUPPRESSED, NO_CANDIDATE, SUCCESS, DELIVERED, PAINTED }
   enum Source { NONE, RULE, EXACT, TEMPLATE, FUNCTION, STATISTICAL }
   record Trace(long id, long revision, Outcome outcome, Source source, int candidateCount,
         double score, double threshold, double lexical, double history, double graph, double markov, long elapsedNanos) {}
   private static final int LIMIT = 128;
   private static final ArrayDeque<Trace> TRACES = new ArrayDeque<>(LIMIT);
   private static final ReentrantLock LOCK = new ReentrantLock();
   private static final AtomicLong IDS = new AtomicLong();
   private static volatile boolean enabled = Boolean.getBoolean("sqlghost.predictionDiagnostics");

   static void enabled(boolean value) { enabled = value; if (!value) clear(); }
   static boolean enabled() { return enabled; }
   static long nextId() { return enabled ? IDS.incrementAndGet() : 0; }
   static void record(long id, long revision, Outcome outcome, Source source, int count, double score, long started) {
      add(id, revision, outcome, source, count, score, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, started);
   }
   static void ranked(long id, long revision, List<PredictionEngine.Ranked> ranked, long started) {
      var top = ranked.isEmpty() ? null : ranked.getFirst();
      add(id, revision, Outcome.RANKED, Source.STATISTICAL, ranked.size(), top == null ? Double.NaN : top.finalScore(),
         RankingConfig.MIN_FIRST_PROBABILITY, top == null ? Double.NaN : top.lexicalScore(),
         top == null ? Double.NaN : top.historyProbability(), top == null ? Double.NaN : top.graphScore(),
         top == null ? Double.NaN : top.markovProbability(), started);
   }
   private static void add(long id, long revision, Outcome outcome, Source source, int count, double score,
         double threshold, double lexical, double history, double graph, double markov, long started) {
      if (id == 0 || !enabled || !LOCK.tryLock()) return;
      try {
         if (TRACES.size() == LIMIT) TRACES.removeFirst();
         TRACES.addLast(new Trace(id, revision, outcome, source, count, score, threshold, lexical, history, graph, markov, System.nanoTime() - started));
      } finally { LOCK.unlock(); }
   }
   static List<Trace> snapshot() {
      LOCK.lock();
      try { return List.copyOf(TRACES); }
      finally { LOCK.unlock(); }
   }
   static void clear() {
      LOCK.lock();
      try { TRACES.clear(); }
      finally { LOCK.unlock(); }
   }
   private PredictionDiagnostics() {}
}
