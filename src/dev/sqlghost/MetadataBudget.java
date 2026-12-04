package dev.sqlghost;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * #85 (ADR-001): the database-load budget for metadata requests the persistent index causes. Per datasource: at most
 * {@value #AUTOMATIC_PER_MINUTE} automatic requests in any rolling minute, {@value #MANUAL_PER_MINUTE} manual retries
 * in a separate allowance, one request in flight; at most {@value #GLOBAL_IN_FLIGHT} in flight overall. After a failure
 * the datasource backs off exponentially from 10 s to 300 s with jitter; a success resets it. Nothing is ever sent for
 * an inactive datasource. Each request is bounded to {@value #TIMEOUT_SECONDS} s, {@value #MAX_ROWS} rows (96 + one
 * sentinel), {@value #MAX_NAME_BYTES} bytes per name, {@value #MAX_REQUEST_BYTES} decoded bytes per request and
 * {@value #MAX_MINUTE_BYTES} per minute and connection.
 */
final class MetadataBudget {
   static final int AUTOMATIC_PER_MINUTE = 12, MANUAL_PER_MINUTE = 2, GLOBAL_IN_FLIGHT = 3;
   static final int TIMEOUT_SECONDS = 2, MAX_ROWS = 97, MAX_NAME_BYTES = 512;
   static final int MAX_REQUEST_BYTES = 64 << 10, MAX_MINUTE_BYTES = 512 << 10;
   static final long MINUTE = 60_000L, MIN_BACKOFF = 10_000L, MAX_BACKOFF = 300_000L;

   enum Denial { INACTIVE, IN_FLIGHT, GLOBAL_IN_FLIGHT, RATE, BACKOFF, PAYLOAD }

   /** A granted request; give it back with {@link #finish}. */
   static final class Permit {
      final String datasource;
      final boolean automatic;
      private int bytes;
      private boolean finished;

      private Permit(String datasource, boolean automatic) {
         this.datasource = datasource;
         this.automatic = automatic;
      }
   }

   private static final class State {
      final Deque<Long> automatic = new ArrayDeque<>(), manual = new ArrayDeque<>();
      final Deque<long[]> bytes = new ArrayDeque<>();
      int inFlight;
      long backoffUntil, backoff;
   }

   private final Map<String, State> states = new HashMap<>();
   private final LongSupplier clock;
   private final java.util.function.LongUnaryOperator jitter;
   private int inFlight;
   private Denial last;

   MetadataBudget(LongSupplier clock, java.util.function.LongUnaryOperator jitter) {
      this.clock = clock;
      this.jitter = jitter;
   }

   /** Monotonic milliseconds; each backoff gets up to 20 % random extra, never beyond {@value #MAX_BACKOFF} ms. */
   static MetadataBudget production() {
      return new MetadataBudget(() -> System.nanoTime() / 1_000_000L, MetadataBudget::jitter);
   }

   static long jitter(long backoff) {
      return Math.min(MAX_BACKOFF, backoff + java.util.concurrent.ThreadLocalRandom.current().nextLong(backoff / 5 + 1));
   }

   /** A permit, or null with {@link #lastDenial()} telling why. {@code active}: an editor of the datasource is in use. */
   synchronized Permit acquire(String datasource, boolean automatic, boolean active) {
      long now = clock.getAsLong();
      State state = states.computeIfAbsent(datasource, ignored -> new State());
      Deque<Long> window = automatic ? state.automatic : state.manual;
      while (!window.isEmpty() && now - window.peekFirst() >= MINUTE) window.removeFirst();
      while (!state.bytes.isEmpty() && now - state.bytes.peekFirst()[0] >= MINUTE) state.bytes.removeFirst();
      Denial denial = !active ? Denial.INACTIVE
         : state.inFlight > 0 ? Denial.IN_FLIGHT
         : inFlight >= GLOBAL_IN_FLIGHT ? Denial.GLOBAL_IN_FLIGHT
         : automatic && now < state.backoffUntil ? Denial.BACKOFF
         : window.size() >= (automatic ? AUTOMATIC_PER_MINUTE : MANUAL_PER_MINUTE) ? Denial.RATE
         : minuteBytes(state) > MAX_MINUTE_BYTES - MAX_NAME_BYTES ? Denial.PAYLOAD : null; // no room for one more name
      last = denial;
      if (denial != null) return null;
      window.addLast(now);
      state.inFlight++;
      inFlight++;
      return new Permit(datasource, automatic);
   }

   synchronized Denial lastDenial() {
      return last;
   }

   /**
    * Counts one returned name; false when it must not be used and reading must stop (name over {@value
    * #MAX_NAME_BYTES} bytes, or the request or minute payload budget exhausted).
    */
   synchronized boolean account(Permit permit, String name) {
      if (permit.finished) return false;
      int size = name == null ? 0 : name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
      if (size > MAX_NAME_BYTES) return false;
      State state = states.get(permit.datasource);
      if (permit.bytes + size > MAX_REQUEST_BYTES || minuteBytes(state) + size > MAX_MINUTE_BYTES) return false;
      permit.bytes += size;
      state.bytes.addLast(new long[] {clock.getAsLong(), size});
      return true;
   }

   /** Returns the permit. A failure or timeout starts or doubles the backoff; a success resets it. */
   synchronized void finish(Permit permit, boolean success) {
      if (permit.finished) return;
      permit.finished = true;
      State state = states.get(permit.datasource);
      state.inFlight--;
      inFlight--;
      if (success) {
         state.backoff = 0;
         state.backoffUntil = 0;
      } else {
         state.backoff = state.backoff == 0 ? MIN_BACKOFF : Math.min(MAX_BACKOFF, state.backoff * 2);
         state.backoffUntil = clock.getAsLong() + jitter.applyAsLong(state.backoff);
      }
   }

   /** Applies the per-request bounds to a JDBC statement before it runs. */
   static void bound(java.sql.Statement statement) throws java.sql.SQLException {
      statement.setQueryTimeout(TIMEOUT_SECONDS);
      statement.setMaxRows(MAX_ROWS);
      statement.setFetchSize(MAX_ROWS);
   }

   private static long minuteBytes(State state) {
      long total = 0;
      for (long[] entry : state.bytes) total += entry[1];
      return total;
   }
}
