package dev.sqlghost;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.function.LongSupplier;

/**
 * #152: how healthy one datasource's metadata path is, measured from its own lookups. It limits background work only:
 * never authorization, local results or learning.
 *
 * <p>Over the last {@value #WINDOW} lookups (a call of {@link #TIMEOUT} or longer counts as a failure):
 * CRITICAL at 3 failures in a row, half of at least 4 failing, or a median of 2 s; SLOW at a median of 500 ms, one in
 * four failing, or {@value #PRESSURE} lookups queued; FAST at a median under 100 ms with no failure and 5 samples;
 * NORMAL otherwise. Worse levels apply at once; a better one needs {@value #RECOVERY} lookups in a row and moves one
 * step. In CRITICAL one background probe is let through after 5 s, doubling to 60 s while probes fail.
 * A lookup with nothing local to show is never held back.
 * shortcut: thresholds come from the 300 ms / 1 s / 3 s acceptance delays, not from field data; tune them there.
 */
final class DatasourceProfile {
   enum Level { FAST, NORMAL, SLOW, CRITICAL }

   static final int WINDOW = 8, RECOVERY = 3, PRESSURE = 4;
   static final long TIMEOUT = Duration.ofSeconds(5).toNanos();
   static final long MIN_PROBE = Duration.ofSeconds(5).toNanos(), MAX_PROBE = Duration.ofSeconds(60).toNanos();
   private static final long SLOW_LATENCY = Duration.ofMillis(500).toNanos(), CRITICAL_LATENCY = Duration.ofSeconds(2).toNanos(),
      FAST_LATENCY = Duration.ofMillis(100).toNanos();

   private record Sample(long latency, boolean ok) {}

   private final ArrayDeque<Sample> samples = new ArrayDeque<>();
   private final LongSupplier clock;
   private Level level = Level.NORMAL;
   private int better, failures, running;
   private long probe = MIN_PROBE, nextProbe, runningSince;

   /** {@code clock}: monotonic nanoseconds. */
   DatasourceProfile(LongSupplier clock) {
      this.clock = clock;
   }

   synchronized Level level() {
      return level;
   }

   /** Whether a lookup may be sent now. Speculative: the caller already has something local to show. */
   synchronized boolean permits(boolean speculative) {
      if (!speculative) return true; // profiles limit background work only
      long now = clock.getAsLong();
      if (running > 0 && now - runningSince >= TIMEOUT) return false; // a hung call: do not pile up behind it
      if (level == Level.CRITICAL) return running == 0 && now - nextProbe >= 0;
      return level != Level.SLOW;
   }

   synchronized void started() {
      if (running++ == 0) runningSince = clock.getAsLong();
   }

   synchronized void finished(long latency, boolean success, int queued) {
      running = Math.max(0, running - 1);
      boolean ok = success && latency < TIMEOUT;
      failures = ok ? 0 : failures + 1;
      samples.addLast(new Sample(latency, ok));
      if (samples.size() > WINDOW) samples.removeFirst();
      if (level == Level.CRITICAL) {
         // Recovery is judged on probes alone: the window that caused CRITICAL would hold it there.
         boolean good = ok && latency < CRITICAL_LATENCY;
         probe = good ? MIN_PROBE : Math.min(MAX_PROBE, probe * 2);
         nextProbe = clock.getAsLong() + (good ? 0 : probe);
         better = good ? better + 1 : 0;
         if (better >= RECOVERY) {
            level = Level.SLOW;
            better = 0;
            samples.clear();
         }
         return;
      }
      Level measured = measure(queued);
      if (measured.compareTo(level) > 0) {
         level = measured;
         better = 0;
         if (level == Level.CRITICAL) {
            probe = MIN_PROBE;
            nextProbe = clock.getAsLong() + probe;
         }
      } else if (measured.compareTo(level) < 0 && ++better >= RECOVERY) {
         level = Level.values()[level.ordinal() - 1];
         better = 0;
      } else if (measured == level) {
         better = 0;
      }
   }

   private Level measure(int queued) {
      int size = samples.size();
      long failed = samples.stream().filter(sample -> !sample.ok()).count();
      long median = samples.stream().mapToLong(Sample::latency).sorted().skip(size / 2).findFirst().orElse(0);
      if (failures >= 3 || size >= 4 && failed * 2 >= size || median >= CRITICAL_LATENCY) return Level.CRITICAL;
      if (median >= SLOW_LATENCY || size >= 4 && failed * 4 >= size || queued >= PRESSURE) return Level.SLOW;
      return median < FAST_LATENCY && failed == 0 && size >= 5 && queued <= 1 ? Level.FAST : Level.NORMAL;
   }
}
