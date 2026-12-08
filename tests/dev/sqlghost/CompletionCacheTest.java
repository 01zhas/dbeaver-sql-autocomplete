package dev.sqlghost;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class CompletionCacheTest {
   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static void await(CountDownLatch latch) throws InterruptedException {
      check(latch.await(5, TimeUnit.SECONDS), "Timed out waiting for metadata task");
   }

   public static void main(String[] args) throws Exception {
      long min = Duration.ofMinutes(1).toNanos();
      if (CompletionCache.adaptedTtl(15 * min, true) != 22 * min + min / 2
            || CompletionCache.adaptedTtl(50 * min, true) != 60 * min
            || CompletionCache.adaptedTtl(15 * min, false) != 7 * min + min / 2
            || CompletionCache.adaptedTtl(3 * min, false) != 2 * min)
         throw new AssertionError("Adaptive TTL must stay within 2-60 minutes");
      AtomicLong clock = new AtomicLong();
      AtomicInteger calls = new AtomicInteger();
      try (var cache = new CompletionCache<String>(2, 2, clock::get)) {
         CountDownLatch started = new CountDownLatch(1);
         CountDownLatch finish = new CountDownLatch(1);
         CountDownLatch callbacks = new CountDownLatch(2);
         CompletionCache.Load slow = () -> {
            calls.incrementAndGet();
            started.countDown();
            await(finish);
            return List.of("customer_id", "customer_name");
         };
         cache.request("connection-a/table", slow, callbacks::countDown);
         await(started);
         cache.request("connection-a/table", slow, callbacks::countDown);
         check(cache.lookup("connection-a/table") == null, "Initial lookup should not block");
         var syntax = SqlSyntax.choices(new SqlSyntax.Site("sel", SqlSyntax.Slot.START), List.of(), false);
         check(!syntax.isEmpty(), "SQL completion should work while metadata is loading");
         finish.countDown();
         await(callbacks);
         check(calls.get() == 1, "Concurrent callers must share a request");
         check(cache.lookup("connection-a/table").contains("customer_name"), "Loaded metadata missing");
         check(!cache.needsRefresh("connection-a/table"), "Fresh result should be reused");
         CountDownLatch raced = new CountDownLatch(1);
         cache.request("connection-a/table", slow, raced::countDown);
         await(raced);
         check(calls.get() == 1, "A completed lookup must notify the caller without another load");
         check(cache.lookup("connection-b/table") == null, "Different connections must remain separate");

         clock.addAndGet(Duration.ofMinutes(16).toNanos());
         check(cache.needsRefresh("connection-a/table"), "Expired data should refresh");
         check(cache.lookup("connection-a/table").contains("customer_id"), "Expired data must remain available");
         CountDownLatch refreshStarted = new CountDownLatch(1);
         CountDownLatch finishRefresh = new CountDownLatch(1);
         CountDownLatch refreshed = new CountDownLatch(1);
         cache.request("connection-a/table", () -> {
            refreshStarted.countDown();
            await(finishRefresh);
            return List.of("new_column");
         }, refreshed::countDown);
         await(refreshStarted);
         check(cache.lookup("connection-a/table").contains("customer_id"), "Refresh must not hide cached values");
         finishRefresh.countDown();
         await(refreshed);
         check(cache.lookup("connection-a/table").equals(List.of("new_column")), "Refresh result not installed");

         clock.addAndGet(Duration.ofMinutes(16).toNanos());
         CountDownLatch failed = new CountDownLatch(1);
         cache.request("connection-a/table", () -> { throw new Exception("offline"); }, failed::countDown);
         await(failed);
         check(cache.lookup("connection-a/table").equals(List.of("new_column")), "Failure must retain last successful result");
         check(!cache.needsRefresh("connection-a/table"), "Failure should back off");
         clock.addAndGet(Duration.ofSeconds(11).toNanos());
         check(cache.needsRefresh("connection-a/table"), "Failure should be retried");
      }
      try (var cache = new CompletionCache<String>(4, 1, clock::get)) {
         CountDownLatch started = new CountDownLatch(1);
         CountDownLatch release = new CountDownLatch(1);
         CompletionCache.Load blocked = () -> {
            started.countDown();
            await(release);
            return List.of("name");
         };
         cache.request("first", blocked, () -> {});
         await(started);
         cache.request("second", blocked, () -> { throw new AssertionError("a displaced lookup must not run"); });
         CountDownLatch newest = new CountDownLatch(1);
         cache.request("third", () -> List.of("name"), newest::countDown);
         check(cache.needsRefresh("second"), "The oldest queued lookup makes room and can be asked again");
         release.countDown();
         await(newest);
      }
      try (var cache = new CompletionCache<String>(2, 1, clock::get)) {
         CountDownLatch running = new CountDownLatch(1);
         CountDownLatch release = new CountDownLatch(1);
         CountDownLatch ready = new CountDownLatch(1);
         AtomicInteger staleLoads = new AtomicInteger();
         cache.request("running", () -> {
            running.countDown();
            await(release);
            return List.of("old");
         }, () -> {});
         await(running);
         cache.request("old-connection", () -> {
            staleLoads.incrementAndGet();
            return List.of("stale");
         }, () -> {});
         cache.invalidate("old-connection"::equals);
         cache.request("new-connection", () -> List.of("fresh"), ready::countDown);
         release.countDown();
         await(ready);
         check(List.of("fresh").equals(cache.lookup("new-connection")),
            "Invalidated queued loads must release capacity for the new connection");
         check(staleLoads.get() == 0, "Invalidated queued load must not call the provider");
         cache.close();
         check(cache.lookup("new-connection") == null, "Close must release cached snapshots");
      }
      try (var cache = new CompletionCache<String>(2, 1, clock::get)) {
         CountDownLatch running = new CountDownLatch(1);
         CountDownLatch cancelled = new CountDownLatch(1);
         cache.request("closing-editor", () -> {
            running.countDown();
            try {
               new CountDownLatch(1).await();
            } catch (InterruptedException expected) {
               cancelled.countDown();
            }
            return List.of("stale");
         }, () -> { throw new AssertionError("Disposed editor received metadata"); });
         await(running);
         cache.invalidate("closing-editor"::equals);
         await(cancelled);
         CountDownLatch next = new CountDownLatch(1);
         cache.request("next-editor", () -> List.of("fresh"), next::countDown);
         await(next);
         check(cache.lookup("closing-editor") == null, "Disposed editor must stay out of the cache");
      }
      // #154: names of one scope are found across lookups; another scope stays separate.
      try (var cache = new CompletionCache<String>(4, 4, clock::get)) {
         var loaded = new java.util.concurrent.CountDownLatch(3);
         cache.request("a:re", () -> java.util.List.of("report", "region"), loaded::countDown);
         cache.request("a:*rhub", () -> java.util.List.of("cred_rhub", "report"), loaded::countDown);
         cache.request("b:re", () -> java.util.List.of("other"), loaded::countDown);
         if (!loaded.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("loads did not finish");
         java.util.function.Predicate<String> scopeA = key -> key.startsWith("a:");
         if (!cache.known(scopeA, name -> true).equals(java.util.List.of("report", "region", "cred_rhub")))
            throw new AssertionError("known names of scope a: " + cache.known(scopeA, name -> true));
         if (!cache.known(scopeA, name -> name.contains("rhub")).equals(java.util.List.of("cred_rhub")))
            throw new AssertionError("known names are filtered");
         clock.addAndGet(CompletionCache.MAX_TTL + 1);
         if (!cache.known(scopeA, name -> true).isEmpty()) throw new AssertionError("expired names must not be served");
      }
      System.out.println("Nonblocking metadata cache scenarios passed");
   }
}
