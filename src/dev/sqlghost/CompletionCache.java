package dev.sqlghost;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

final class CompletionCache<K> implements AutoCloseable {
   static final int MAX_NAMES = 96;
   private static final int MAX_WAITERS = 16;
   private static final long SUCCESS_TTL = Duration.ofMinutes(10).toNanos();
   private static final long FAILURE_TTL = Duration.ofSeconds(10).toNanos();
   private final Map<K, Entry> cached = new LinkedHashMap<>(16, 0.75F, true);
   private final Map<K, Set<Runnable>> pending = new LinkedHashMap<>();
   private final ThreadPoolExecutor worker;
   private final int maxEntries;
   private final LongSupplier clock;
   private boolean closed;

   CompletionCache(int maxEntries, int queueSize, LongSupplier clock) {
      this.maxEntries = maxEntries;
      this.clock = clock;
      this.worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(queueSize), task -> {
         Thread thread = new Thread(task, "SQL Ghost metadata");
         thread.setDaemon(true);
         return thread;
      });
   }

   synchronized List<String> lookup(K key) {
      Entry entry = cached.get(key);
      return entry == null ? null : entry.names();
   }

   synchronized Snapshot snapshot(K key) {
      Entry entry = cached.get(key);
      boolean refresh = !closed && (entry == null || clock.getAsLong() - entry.refreshAfter() >= 0);
      return new Snapshot(entry == null ? null : entry.names(), refresh);
   }

   synchronized boolean needsRefresh(K key) {
      return snapshot(key).refresh();
   }

   void request(K key, Load load, Runnable ready) {
      boolean alreadyReady = false;
      synchronized (this) {
         if (closed) return;
         if (!needsRefresh(key)) {
            alreadyReady = true;
         } else {
            Set<Runnable> waiters = pending.get(key);
            if (waiters != null) {
               if (waiters.size() < MAX_WAITERS) waiters.add(ready);
            } else {
               pending.put(key, new LinkedHashSet<>(List.of(ready)));
               try {
                  worker.execute(() -> load(key, load));
               } catch (RejectedExecutionException e) {
                  pending.remove(key);
                  Entry previous = cached.get(key);
                  List<String> names = previous == null ? List.of() : previous.names();
                  cached.put(key, new Entry(names, clock.getAsLong() + FAILURE_TTL));
                  if (cached.size() > maxEntries) cached.remove(cached.keySet().iterator().next());
                  alreadyReady = true;
               }
            }
         }
      }
      if (alreadyReady) ready.run();
   }

   private void load(K key, Load loader) {
      List<String> names = null;
      try {
         List<String> result = loader.get();
         names = List.copyOf(result.subList(0, Math.min(result.size(), MAX_NAMES)));
      } catch (Exception ignored) {
         // Keep the last successful result and retry later.
      }

      List<Runnable> waiters;
      synchronized (this) {
         Set<Runnable> waiting = pending.remove(key);
         if (closed || waiting == null) return;

         Entry previous = cached.get(key);
         long ttl = names == null ? FAILURE_TTL : SUCCESS_TTL;
         if (names == null) names = previous == null ? List.of() : previous.names();
         cached.put(key, new Entry(names, clock.getAsLong() + ttl));
         if (cached.size() > maxEntries) cached.remove(cached.keySet().iterator().next());
         waiters = new ArrayList<>(waiting);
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

   record Snapshot(List<String> names, boolean refresh) {}

   private record Entry(List<String> names, long refreshAfter) {}

   interface Load {
      List<String> get() throws Exception;
   }
}
