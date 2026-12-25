package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Races at the boundary between disk hints, JDBC answers and editors. */
public final class LookupCacheTest {
   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }

   private static void await(CountDownLatch latch) throws InterruptedException {
      check(latch.await(5, TimeUnit.SECONDS), "timed out");
   }

   private static LookupStore.Entry row(String schema, String prefix, String... names) {
      return new LookupStore.Entry(null, schema, null, false, prefix, List.of(names));
   }

   public static void main(String[] args) throws Exception {
      Path dir = Files.createTempDirectory("ghost-cache-test");
      try {
         restore(dir);
         warmAcrossEditors(dir);
         priorityAndPartial();
         timings();
      } finally {
         try (var files = Files.list(dir)) { for (var file : files.toList()) Files.delete(file); }
         Files.delete(dir);
      }
      columnQuota(Files.createTempDirectory("sqlghost-quota"));
      System.out.println("LookupCacheTest passed");
   }

   /** Column lists have their own quota: hundreds of them never push out a table list. */
   private static void columnQuota(Path dir) throws Exception {
      try (var store = new LookupStore(dir)) {
         store.put("db", row(null, "ta", "table_a"));
         for (int i = 0; i < 300; i++)
            store.put("db", new LookupStore.Entry(null, null, null, false, "\u0004c\u0005s\u0005t" + i + "\u0004", List.of("id", "x" + i)));
         store.preload("db");
         var all = store.readLoaded("db", () -> {});
         check(all != null && all.stream().anyMatch(e -> e.bucket().equals("ta")), "a table list was pushed out by columns");
         check(all.stream().filter(e -> e.bucket().startsWith("\u0004")).count() <= 96, "too many column entries");
      }
   }

   private static void restore(Path dir) throws Exception {
      var before = row(null, "pa", "past");
      var after = row(null, "pa", "payment");
      var other = row("null", "pa", "partition");
      try (var store = new LookupStore(dir)) {
         store.put("db", before);
         store.put("db", other);
         store.put("db", row(null, "xx", "xx_old"));
         store.put("invalidated", before);
      }
      AtomicInteger calls = new AtomicInteger();
      var notified = new CountDownLatch(1);
      Runnable ready = () -> { calls.incrementAndGet(); notified.countDown(); };
      try (var store = new LookupStore(dir)) {
         // Hold the publication lock until all foreground operations are in place.
         synchronized (store) {
            for (int i = 0; i < 20; ++i) {
               store.preload("db");
               check(store.readLoaded("db", ready) == null, "read blocked or published before load");
            }
            store.put("db", after);
            store.put("db", row(null, "xx"));
            check(after.equals(store.find("db", after.id(), ready)), "live answer hidden by pending disk read");
            store.preload("invalidated");
            store.forget("invalidated");
         }
         await(notified);
         check(store.read("db").equals(List.of(other, after)), "read overwrote edits, or null and literal null collided");
         check(store.readLoaded("db", null) == store.readLoaded("db", null), "unchanged snapshots were copied");
      }
      check(calls.get() == 1, "one editor received redundant refresh notifications");
      try (var store = new LookupStore(dir)) {
         check(store.read("db").equals(List.of(other, after)), "close lost pending changes");
         check(store.read("invalidated").isEmpty(), "a late read resurrected invalidated metadata");
      }
   }

   private static void warmAcrossEditors(Path dir) throws Exception {
      try (var store = new LookupStore(dir); var m = new MetadataSuggestions()) {
         m.store = store;
         var scope = new MetadataSuggestions.Scope("multi", 25, null, null);
         var target = new SqlCompletionContext.Target(null, null, "pa", null);
         store.read("multi");
         check(m.cached(scope, target).names().isEmpty(), "new store not empty");
         store.put("multi", row(null, "or", "\"Order \"\"Notes\"\"\""));
         var orders = new SqlCompletionContext.Target(null, null, "ord", null);
         check(m.cached(scope, orders).saved().equals(List.of("Order \"Notes\"")), "quoted hint was not decoded");
         store.put("multi", row(null, "pa", "payment"));
         check(m.cached(scope, target).saved().equals(List.of("payment")), "missed another editor's later answer");
         var done = new CountDownLatch(1);
         var one = new MetadataSuggestions.Lookup("multi", 25, null, null, null, null, "p", false);
         m.cache.requestResult(one, () -> new CompletionCache.Loaded(List.of("payment", "post"), true), done::countDown);
         await(done);
         var longer = new SqlCompletionContext.Target(null, null, "po", null);
         var result = m.cached(scope, longer);
         check(!result.complete() && result.names().equals(List.of("post")), "short-prefix hints must allow case discovery");
         check(!m.cached(scope, new SqlCompletionContext.Target(null, null, "pz", null)).complete(), "case-sensitive miss treated as proof");
         m.clear("multi");
         check(m.cached(scope, target).names().isEmpty(), "DDL did not clear hints and live pages");
      }
   }

   private static void priorityAndPartial() throws Exception {
      try (var cache = new CompletionCache<String>(2, 4, System::nanoTime)) {
         var loaded = new CountDownLatch(1);
         cache.requestResult("live", () -> new CompletionCache.Loaded(List.of("current"), true), loaded::countDown);
         await(loaded);
         for (int i = 0; i < 256; ++i) cache.seed("seed-" + i, List.of("old"));
         check(cache.snapshot("live").complete(), "bulk seeding evicted a live answer");
         check(cache.stats().entries() <= 4, "unbounded hints");
         cache.seed("partial", List.of("old"));
         var done = new CountDownLatch(1);
         cache.requestResult("partial", () -> new CompletionCache.Loaded(List.of("new"), false, true, true), done::countDown);
         await(done);
         var page = cache.snapshot("partial");
         check(page.refresh() && !page.complete() && page.names().equals(List.of("new")), "partial promoted disk hints");
      }
   }

   private static void timings() throws Exception {
      var lines = new CopyOnWriteArrayList<String>();
      var clock = new AtomicLong();
      try (var cache = new CompletionCache<String>(4, 4, clock::get, key -> "private-url", ignored -> null)) {
         LatencyLog.sink = lines::add;
         var started = new CountDownLatch(1);
         var release = new CountDownLatch(1);
         var done = new CountDownLatch(1);
         cache.request("first", () -> { started.countDown(); await(release); return List.of(); }, () -> {});
         await(started);
         LatencyLog.within(77, () -> cache.request("secret-key", () -> {
            clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(240));
            throw new java.sql.SQLException("private-sql");
         }, done::countDown));
         clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(170));
         release.countDown();
         await(done);
         check(lines.stream().anyMatch(s -> s.contains("request=77") && s.contains("queueMs=170")
               && s.contains("loadMs=240") && s.contains("outcome=SQLException")), "timings missing: " + lines);
         check(lines.stream().noneMatch(s -> s.contains("private") || s.contains("secret")), "diagnostic leaked user data");
         check(LatencyLog.current() == 0, "request leaked into another task");
      } finally {
         LatencyLog.sink = null;
      }
   }
}
