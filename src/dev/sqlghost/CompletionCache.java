package dev.sqlghost;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.LongSupplier;

final class CompletionCache<K> implements AutoCloseable {
   static final int MAX_NAMES = 96;
   private static final int MAX_WAITERS = 16;
   /** #85 (ADR): soft TTL starts at 15 min and adapts between 2 and 60 min with the churn a revalidation observes. */
   static final long SUCCESS_TTL = Duration.ofMinutes(15).toNanos(), MIN_TTL = Duration.ofMinutes(2).toNanos(), MAX_TTL = Duration.ofMinutes(60).toNanos();
   private static final long FAILURE_TTL = Duration.ofSeconds(10).toNanos();
   /** A lookup still queued after this long is dropped, not sent: its caret is gone. */
   static final long QUEUE_DEADLINE = Duration.ofSeconds(10).toNanos();
   private static final ThreadLocal<java.util.function.BooleanSupplier> SUPERSEDED = new ThreadLocal<>();
   private static final ThreadLocal<JdbcTiming> JDBC = new ThreadLocal<>();
   static final class JdbcTiming {
      long sessionNanos, queryNanos;
   }
   static JdbcTiming timing() { return JDBC.get(); }
   Function<K, String> operation = key -> "lookup";
   /** How many names one key keeps: a whole table list may be far larger than a prefix page. */
   java.util.function.ToIntFunction<K> limit = key -> MAX_NAMES;
   private final Map<K, Entry> cached = new LinkedHashMap<>(16, 0.75F, true);
   // Restoring another script's saved pages must never evict live answers from the active one.
   private final Map<K, Entry> hints = new LinkedHashMap<>(16, 0.75F, true);
   private final Map<K, Pending> pending = new LinkedHashMap<>();
   private final Map<String, Lane> lanes = new java.util.HashMap<>();
   private final Function<K, String> lane;
   private final Function<String, DatasourceProfile> profiles;
   private final int queueSize;
   private final int maxEntries;
   private final LongSupplier clock;
   private boolean closed;
   /** Memory-only write-through under the cache lock, so invalidation cannot race a late save. */
   volatile java.util.function.BiConsumer<K, List<String>> publish;
   /** Told, outside the lock, of every answer a server gave (never of a seed); null: nobody listens. */
   volatile Loaded3<K> loadedListener;

   interface Loaded3<K> { void accept(K key, List<String> names, long millis); }

   CompletionCache(int maxEntries, int queueSize, LongSupplier clock) {
      this(maxEntries, queueSize, clock, key -> "", name -> null);
   }

   /**
    * {@code lane}: the datasource of a key. Each has its own single worker and queue of {@code queueSize}, so a slow or
    * hung one delays nobody else; {@code profiles} gives the profile its lookups are measured in, or null.
    */
   CompletionCache(int maxEntries, int queueSize, LongSupplier clock, Function<K, String> lane,
         Function<String, DatasourceProfile> profiles) {
      this.maxEntries = maxEntries;
      this.queueSize = queueSize;
      this.clock = clock;
      this.lane = lane;
      this.profiles = profiles;
   }

   private Lane lane(String name) {
      return lanes.computeIfAbsent(name, ignored -> {
         var worker = new ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS, newestFirst(queueSize), task -> {
            Thread thread = new Thread(task, "SQL Ghost metadata");
            thread.setDaemon(true);
            return thread;
         });
         worker.allowCoreThreadTimeOut(true);
         return new Lane(worker, new AtomicLong());
      });
   }

   /**
    * #162: optional server work of a lane. It starts only after {@code quietMillis} without a new foreground lookup and
    * with nothing running or queued, so the lookup at the caret does not wait behind it.
    * shortcut: once started it is not interrupted.
    */
   void whenIdle(String name, long quietMillis, Runnable task) {
      long seen;
      synchronized (this) {
         if (closed) return;
         seen = lane(name).foreground().get();
      }
      java.util.concurrent.CompletableFuture.delayedExecutor(quietMillis, TimeUnit.MILLISECONDS).execute(() -> {
         synchronized (this) {
            if (closed) return;
            Lane target = lane(name);
            if (target.foreground().get() == seen && target.worker().getActiveCount() == 0 && target.worker().getQueue().isEmpty()) {
               target.worker().execute(task);
               return;
            }
         }
         whenIdle(name, quietMillis, task);
      });
   }

   /** On a worker: a newer foreground lookup of this datasource arrived after the running one started. */
   static boolean superseded() {
      var check = SUPERSEDED.get();
      return check != null && check.getAsBoolean();
   }

   private Entry entry(K key) {
      Entry live = cached.get(key);
      return live != null ? live : hints.get(key);
   }

   synchronized List<String> lookup(K key) {
      Entry entry = cached.get(key);
      return entry == null ? null : entry.names();
   }

   /** #154: matching names of any entry loaded within {@link #MAX_TTL} (stale ones stay usable while they refresh) that the caller considers the same scope, bounded like one lookup. */
   synchronized List<String> known(java.util.function.Predicate<K> sameScope, java.util.function.Predicate<String> matches) {
      var names = new LinkedHashSet<String>();
      long now = clock.getAsLong();
      collect(cached, sameScope, matches, names, now);
      // Disk hints have no live proof. Never mix them into verified prefix matches.
      return List.copyOf(names);
   }

   private void collect(Map<K, Entry> pages, java.util.function.Predicate<K> sameScope,
         java.util.function.Predicate<String> matches, Set<String> names, long now) {
      for (var entry : pages.entrySet()) { // reading must not reorder the LRU
         if (now - entry.getValue().loadedAt() >= MAX_TTL || !sameScope.test(entry.getKey())) continue;
         for (String name : entry.getValue().names())
            if (matches.test(name) && names.add(name) && names.size() == MAX_NAMES) return;
      }
   }

   /**
    * Names saved by an earlier session: usable at once, never complete, and asked for again by the next caller.
    * An entry that already exists (a real answer) is kept.
    */
   synchronized boolean seed(K key, List<String> names) {
      if (closed || names.isEmpty() || cached.containsKey(key) || hints.containsKey(key)) return false;
      long now = clock.getAsLong();
      hints.put(key, new Entry(List.copyOf(names), now, false, SUCCESS_TTL, now));
      if (hints.size() > maxEntries) hints.remove(hints.keySet().iterator().next());
      return true;
   }

   synchronized Snapshot snapshot(K key) {
      Entry entry = entry(key);
      boolean refresh = !closed && (entry == null || clock.getAsLong() - entry.refreshAfter() >= 0);
      return new Snapshot(entry == null ? null : entry.names(), refresh, entry != null && entry.complete() && !refresh, hints.containsKey(key));
   }

   /** A live answer that listed everything: still the best guess after its soft expiry, while it is asked for again. */
   synchronized List<String> wholeList(K key) {
      Entry entry = cached.get(key);
      return entry != null && entry.complete() ? entry.names() : null;
   }

   synchronized boolean needsRefresh(K key) {
      return snapshot(key).refresh();
   }

   void request(K key, Load load, Runnable ready) {
      requestResult(key, () -> new Loaded(load.get(), false), ready);
   }

   /** #162: the newest lookup is the one at the caret; on a slow server older ones must not run ahead of it. */
   private static BlockingQueue<Runnable> newestFirst(int size) {
      return new LinkedBlockingDeque<>(size) {
         @Override public boolean offer(Runnable task) { return offerFirst(task); }
      };
   }

   void requestResult(K key, LoadResult load, Runnable ready) {
      requestResult(key, load, ready, false);
   }

   /** {@code speculative}: runs after every foreground lookup and never displaces one. */
   void requestResult(K key, LoadResult load, Runnable ready, boolean speculative) {
      boolean alreadyReady = false;
      synchronized (this) {
         if (closed) return;
         if (!needsRefresh(key)) {
            alreadyReady = true;
         } else {
            String name = lane.apply(key);
            Lane target = lane(name);
            var queue = (LinkedBlockingDeque<Runnable>) target.worker().getQueue();
            Pending waiting = pending.get(key);
            if (waiting != null) {
               if (waiting.waiters().size() < MAX_WAITERS) waiting.waiters().add(ready);
               // Asked for again: it is the current caret's lookup, so it goes first.
               if (!speculative && queue.remove(waiting.task())) {
                  waiting.queuedAt().set(clock.getAsLong());
                  queue.offerFirst(waiting.task());
               }
            } else {
               if (queue.remainingCapacity() == 0) {
                  if (speculative) return;
                  // The oldest queued lookup makes room. Its waiters are not run: they would only ask again.
                  Runnable oldest = queue.pollLast();
                  pending.values().removeIf(other -> other.task() == oldest);
                  if (oldest != null && LatencyLog.sink != null)
                     LatencyLog.event("queue", LatencyLog.current(), name, 0, "outcome=displaced capacity=" + queueSize);
               }
               var expected = new LinkedHashSet<>(List.of(ready));
               var queuedAt = new AtomicLong(clock.getAsLong());
               long requestId = LatencyLog.current();
               var task = new FutureTask<Void>(() -> load(key, load, expected, name, target, queuedAt, requestId), null);
               pending.put(key, new Pending(task, expected, queuedAt));
               if (!speculative) target.foreground().incrementAndGet();
               target.worker().execute(task);
               if (speculative && queue.remove(task)) queue.offerLast(task);
            }
         }
      }
      if (alreadyReady) ready.run();
   }

   private void load(K key, LoadResult loader, Set<Runnable> expected, String name, Lane target, AtomicLong queuedAt, long requestId) {
      long start = clock.getAsLong();
      long queued = start - queuedAt.get();
      if (queued >= QUEUE_DEADLINE) {
         LatencyLog.event("queue", requestId, name, queued, "kind=" + operation.apply(key) + " outcome=expired");
         synchronized (this) {
            Pending waiting = pending.get(key);
            if (waiting != null && waiting.waiters() == expected) pending.remove(key);
         }
         return;
      }
      List<String> names = null;
      boolean complete = false, partial = false, remote = true;
      DatasourceProfile profile = profiles.apply(name);
      long seen = target.foreground().get();
      SUPERSEDED.set(() -> target.foreground().get() != seen);
      if (profile != null) profile.started();
      var timing = new JdbcTiming();
      JDBC.set(timing);
      String failure = null;
      try {
         Loaded loaded = loader.get();
         List<String> result = loaded.names();
         int cap = limit.applyAsInt(key);
         names = List.copyOf(result.subList(0, Math.min(result.size(), cap)));
         complete = loaded.complete() && result.size() <= cap;
         partial = loaded.partial();
         remote = loaded.remote();
      } catch (Exception error) {
         failure = error.getClass().getSimpleName(); // no driver messages or SQL
      } finally {
         JDBC.remove();
         SUPERSEDED.remove();
         // An answer from memory says nothing about the server.
         if (profile != null) profile.finished(remote ? clock.getAsLong() - start : 0, names != null, target.worker().getQueue().size());
      }

      long loadedAtNanos = clock.getAsLong();
      List<Runnable> waiters;
      List<String> loadedNames;
      synchronized (this) {
         Pending waiting = pending.get(key);
         if (closed || waiting == null || waiting.waiters() != expected) return;
         pending.remove(key);

         Entry previous = cached.get(key);
         Entry hinted = hints.get(key);
         if (names == null && previous == null && hinted != null) {
            // A failed refresh must not destroy what the last session saved: keep it as hints, ask again after a short pause.
            hints.put(key, new Entry(hinted.names(), clock.getAsLong() + FAILURE_TTL, false, hinted.softTtl(), hinted.loadedAt()));
            waiters = new ArrayList<>(waiting.waiters());
            loadedNames = null;
            for (Runnable waiter : waiters) { try { waiter.run(); } catch (RuntimeException ignored) { /* callbacks are optional */ } }
            return;
         }
         if (names != null) hints.remove(key);
         long soft = previous == null ? SUCCESS_TTL : previous.softTtl();
         if (names != null && !partial && previous != null && previous.complete() == complete && !previous.names().isEmpty())
            soft = adaptedTtl(soft, previous.names().equals(names));
         // A partial answer is usable at once and asked for again by the next caller.
         long ttl = names == null ? FAILURE_TTL : partial ? 0 : soft;
         long now = clock.getAsLong();
         long loadedAt = names != null || previous == null ? now : previous.loadedAt();
         loadedNames = names;
         if (partial) {
            // A newer caret may interrupt a refresh before it finds any rows. Keep useful previous hints.
            complete = false;
            if (previous != null && !previous.names().isEmpty()) {
               var merged = new LinkedHashSet<>(names);
               for (var old : previous.names()) {
                  if (merged.size() >= limit.applyAsInt(key)) break;
                  merged.add(old);
               }
               names = List.copyOf(merged);
            }
         }
         if (names == null) { names = previous == null ? List.of() : previous.names(); complete = previous != null && previous.complete(); }
         cached.put(key, new Entry(names, now + ttl, complete, soft, loadedAt));
         if (cached.size() > maxEntries) cached.remove(cached.keySet().iterator().next());
         waiters = new ArrayList<>(waiting.waiters());
         var sink = publish;
         if (sink != null && remote && !partial && loadedNames != null) {
            try { sink.accept(key, loadedNames); }
            catch (RuntimeException error) {
               System.getLogger("SQL Ghost").log(System.Logger.Level.WARNING, "SQL Ghost cache put failed", error);
            }
         }
      }
      long published = clock.getAsLong();
      if (LatencyLog.slow(queued + published - start) || failure != null || partial) {
         LatencyLog.event("metadata", requestId, name, queued + published - start,
            "kind=" + operation.apply(key) + " key=" + Integer.toHexString(key.hashCode())
            + " queueMs=" + LatencyLog.ms(queued) + " loadMs=" + LatencyLog.ms(loadedAtNanos - start)
            + " sessionMs=" + LatencyLog.ms(timing.sessionNanos) + " jdbcMs=" + LatencyLog.ms(timing.queryNanos)
            + " publishMs=" + LatencyLog.ms(published - loadedAtNanos)
            + " waiters=" + waiters.size() + " names=" + names.size()
            + " outcome=" + (failure != null ? failure : partial ? "partial" : remote ? "remote" : "memory"));
      }
      var listener = loadedListener;
      if (listener != null && remote && !partial && loadedNames != null) {
         try { listener.accept(key, loadedNames, TimeUnit.NANOSECONDS.toMillis(clock.getAsLong() - start)); } catch (RuntimeException ignored) { /* persistence is optional */ }
      }
      for (Runnable waiter : waiters) {
         try { waiter.run(); }
         catch (RuntimeException error) {
            System.getLogger("SQL Ghost").log(System.Logger.Level.WARNING, "SQL Ghost metadata callback failed", error);
         }
      }
   }

   @Override
   public synchronized void close() {
      closed = true;
      pending.clear();
      cached.clear();
      hints.clear();
      lanes.values().forEach(each -> each.worker().shutdownNow());
   }

   synchronized void invalidate(java.util.function.Predicate<K> matches) {
      cached.keySet().removeIf(matches);
      hints.keySet().removeIf(matches);
      pending.entrySet().removeIf(entry -> {
         if (!matches.test(entry.getKey())) return false;
         var task = entry.getValue().task();
         task.cancel(true);
         lane(lane.apply(entry.getKey())).worker().remove(task);
         return true;
      });
   }

   synchronized Stats stats() {
      return new Stats(cached.size() + hints.size(), pending.size(), lanes.values().stream().mapToInt(each -> each.worker().getQueue().size()).sum(),
         lanes.values().stream().mapToInt(each -> each.worker().getPoolSize()).sum());
   }

   record Stats(int entries, int pending, int queued, int threads) {}
   private record Pending(FutureTask<Void> task, Set<Runnable> waiters, AtomicLong queuedAt) {}
   private record Lane(ThreadPoolExecutor worker, AtomicLong foreground) {}
   record Snapshot(List<String> names, boolean refresh, boolean complete, boolean saved) {}
   /** {@code partial}: cut short for a newer lookup. {@code remote}: the server was asked. */
   record Loaded(List<String> names, boolean complete, boolean partial, boolean remote) {
      Loaded(List<String> names, boolean complete) {
         this(names, complete, false, true);
      }
   }
   interface LoadResult { Loaded get() throws Exception; }

   private record Entry(List<String> names, long refreshAfter, boolean complete, long softTtl, long loadedAt) {}
   /** Unchanged on revalidation: ask less often (x1.5, at most 60 min); changed: ask more often (x0.5, at least 2 min). */
   static long adaptedTtl(long current, boolean unchanged) {
      return unchanged ? Math.min(MAX_TTL, current * 3 / 2) : Math.max(MIN_TTL, current / 2);
   }

   interface Load {
      List<String> get() throws Exception;
   }
}
