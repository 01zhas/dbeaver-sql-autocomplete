package dev.sqlghost;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Timings only. No SQL, typed prefixes, object names, JDBC URLs or driver exception messages. */
final class LatencyLog {
   private LatencyLog() {}
   static volatile Consumer<String> sink;
   private static final long LIMIT_MS = Math.max(0, Long.getLong("sqlghost.slowMs", 100L));
   private static final long THRESHOLD = TimeUnit.MILLISECONDS.toNanos(LIMIT_MS);
   private static final AtomicLong IDS = new AtomicLong();
   private static final ThreadLocal<Long> REQUEST = new ThreadLocal<>();
   private static long window = System.nanoTime();
   private static int emitted, dropped;

   static long next() { return IDS.incrementAndGet(); }
   static long current() {
      Long id = REQUEST.get();
      return id == null ? 0 : id;
   }

   static void within(long id, Runnable task) {
      Long previous = REQUEST.get();
      REQUEST.set(id);
      try { task.run(); }
      finally {
         if (previous == null) REQUEST.remove();
         else REQUEST.set(previous);
      }
   }

   static long ms(long nanos) { return TimeUnit.NANOSECONDS.toMillis(nanos); }
   static boolean slow(long nanos) { return sink != null && nanos >= THRESHOLD; }

   static void event(String stage, long id, String datasource, long elapsed, String details) {
      var output = sink;
      if (output == null) return;
      int skipped = 0;
      synchronized (LatencyLog.class) {
         long now = System.nanoTime();
         if (now - window >= TimeUnit.MINUTES.toNanos(1)) {
            window = now;
            emitted = 0;
            skipped = dropped;
            dropped = 0;
         }
         if (++emitted > (LIMIT_MS == 0 ? 1200 : 120)) { dropped++; return; }
      }
      // The opaque token correlates disk, queue and UI timings without printing the connection string.
      String db = datasource == null ? "" : " db=" + Integer.toHexString(datasource.hashCode());
      try {
         output.accept("SQL Ghost latency stage=" + stage + " request=" + id + db + " totalMs=" + ms(elapsed)
            + " " + details + (skipped == 0 ? "" : " suppressed=" + skipped));
      } catch (RuntimeException ignored) { /* diagnostics must not break completion */ }
   }
}
