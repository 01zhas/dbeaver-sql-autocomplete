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
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

final class CompletionCache<K> implements AutoCloseable {
   static final int MAX_NAMES = 96;
   private static final int MAX_WAITERS = 16;
   /** #85 (ADR): soft TTL starts at 15 min and adapts between 2 and 60 min with the churn a revalidation observes. */
   static final long SUCCESS_TTL = Duration.ofMinutes(15).toNanos(), MIN_TTL = Duration.ofMinutes(2).toNanos(), MAX_TTL = Duration.ofMinutes(60).toNanos();
   private static final long FAILURE_TTL = Duration.ofSeconds(10).toNanos();
   private final Map<K, Entry> cached = new LinkedHashMap<>(16, 0.75F, true);
   private final Map<K, Pending> pending = new LinkedHashMap<>();
   private final ThreadPoolExecutor worker;
   private final int maxEntries;
   private final LongSupplier clock;
   private boolean closed;

   CompletionCache(int maxEntries, int queueSize, LongSupplier clock) {
      this.maxEntries = maxEntries;
      this.clock = clock;
      this.worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS, newestFirst(queueSize), task -> {
         Thread thread = new Thread(task, "SQL Ghost metadata");
         thread.setDaemon(true);
         return thread;
      });
   }

   synchronized List<String> lookup(K key) {
      Entry entry = cached.get(key);
      return entry == null ? null : entry.names();
   }

   /** #154: matching names of any unexpired entry the caller considers the same scope, bounded like one lookup. */
   synchronized List<String> known(java.util.function.Predicate<K> sameScope, java.util.function.Predicate<String> matches) {
      var names = new LinkedHashSet<String>();
      long now = clock.getAsLong();
      for (var entry : cached.entrySet()) { // entrySet, not get(): reading must not reorder the LRU
         if (entry.getValue().names() == null || now - entry.getValue().refreshAfter() >= 0 || !sameScope.test(entry.getKey())) continue;
         for (String name : entry.getValue().names())
            if (matches.test(name) && names.add(name) && names.size() == MAX_NAMES) return List.copyOf(names);
      }
      return List.copyOf(names);
   }

   synchronized Snapshot snapshot(K key) {
      Entry entry = cached.get(key);
      boolean refresh = !closed && (entry == null || clock.getAsLong() - entry.refreshAfter() >= 0);
      return new Snapshot(entry == null ? null : entry.names(), refresh, entry != null && entry.complete() && !refresh);
   }

   synchronized boolean needsRefresh(K key) {
      return snapshot(key).refresh();
   }

   void request(K key, Load load, Runnable ready) {
      requestResult(key, () -> new Loaded(load.get(), false), ready);
   }

   /** #162: the newest lookup is the one at the caret; on a slow server older ones must not run ahead of it. */
   private static BlockingQueue<Runnable> newestFirst(int size) {
      return new java.util.concurrent.LinkedBlockingDeque<>(size) {
         @Override public boolean offer(Runnable task) { return offerFirst(task); }
      };
   }

   void requestResult(K key, LoadResult load, Runnable ready) {
      boolean alreadyReady = false;
      synchronized (this) {
         if (closed) return;
         if (!needsRefresh(key)) {
            alreadyReady = true;
         } else {
            Pending waiting = pending.get(key);
            if (waiting != null) {
               if (waiting.waiters().size() < MAX_WAITERS) waiting.waiters().add(ready);
            } else {
               var expected = new LinkedHashSet<>(List.of(ready));
               var task = new FutureTask<Void>(() -> load(key, load, expected), null);
               pending.put(key, new Pending(task, expected));
               try {
                  worker.execute(task);
               } catch (RejectedExecutionException e) {
                  pending.remove(key);
                  Entry previous = cached.get(key);
                  List<String> names = previous == null ? List.of() : previous.names();
                  cached.put(key, new Entry(names, clock.getAsLong() + FAILURE_TTL, false, previous == null ? SUCCESS_TTL : previous.softTtl()));
                  if (cached.size() > maxEntries) cached.remove(cached.keySet().iterator().next());
                  alreadyReady = true;
               }
            }
         }
      }
      if (alreadyReady) ready.run();
   }

   private void load(K key, LoadResult loader, Set<Runnable> expected) {
      List<String> names = null;
      boolean complete = false;
      try {
         Loaded loaded = loader.get();
         List<String> result = loaded.names();
         names = List.copyOf(result.subList(0, Math.min(result.size(), MAX_NAMES)));
         complete = loaded.complete() && result.size() <= MAX_NAMES;
      } catch (Exception ignored) {
         // Keep the last successful result and retry later.
      }

      List<Runnable> waiters;
      synchronized (this) {
         Pending waiting = pending.get(key);
         if (closed || waiting == null || waiting.waiters() != expected) return;
         pending.remove(key);

         Entry previous = cached.get(key);
         long soft = previous == null ? SUCCESS_TTL : previous.softTtl();
         if (names != null && previous != null && previous.complete() == complete && !previous.names().isEmpty())
            soft = adaptedTtl(soft, previous.names().equals(names));
         long ttl = names == null ? FAILURE_TTL : soft;
         if (names == null) names = previous == null ? List.of() : previous.names();
         cached.put(key, new Entry(names, clock.getAsLong() + ttl, complete, soft));
         if (cached.size() > maxEntries) cached.remove(cached.keySet().iterator().next());
         waiters = new ArrayList<>(waiting.waiters());
      }
      for (Runnable waiter : waiters) waiter.run();
   }

   @Override
   public synchronized void close() {
      closed = true;
      pending.clear();
      cached.clear();
      worker.shutdownNow();
   }

   synchronized void invalidate(java.util.function.Predicate<K> matches) {
      cached.keySet().removeIf(matches);
      pending.entrySet().removeIf(entry -> {
         if (!matches.test(entry.getKey())) return false;
         var task = entry.getValue().task();
         task.cancel(true);
         worker.remove(task);
         return true;
      });
   }

   synchronized Stats stats() {
      return new Stats(cached.size(), pending.size(), worker.getQueue().size(), worker.getPoolSize());
   }

   record Stats(int entries, int pending, int queued, int threads) {}
   private record Pending(FutureTask<Void> task, Set<Runnable> waiters) {}
   record Snapshot(List<String> names, boolean refresh, boolean complete) {}
   record Loaded(List<String> names, boolean complete) {}
   interface LoadResult { Loaded get() throws Exception; }

   private record Entry(List<String> names, long refreshAfter, boolean complete, long softTtl) {}
   /** Unchanged on revalidation: ask less often (x1.5, at most 60 min); changed: ask more often (x0.5, at least 2 min). */
   static long adaptedTtl(long current, boolean unchanged) {
      return unchanged ? Math.min(MAX_TTL, current * 3 / 2) : Math.max(MIN_TTL, current / 2);
   }

   interface Load {
      List<String> get() throws Exception;
   }
}
