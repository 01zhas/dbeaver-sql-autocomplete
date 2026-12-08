package dev.sqlghost;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** #152: asking for metadata returns at once; the load, however slow the server, runs on the datasource's worker. */
public class RequestThreadTest {
   public static void main(String[] args) throws Exception {
      var server = new CountDownLatch(1);
      var ready = new CountDownLatch(1);
      try (var cache = new CompletionCache<String>(4, 4, System::nanoTime)) {
         long start = System.nanoTime();
         cache.request("tables", () -> {
            server.await(3, TimeUnit.SECONDS); // bounded: a load on the caller must fail, not hang
            return List.of("orders");
         }, ready::countDown);
         long waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
         check(waited < 2000 && ready.getCount() == 1, "the request waited for the server: " + waited + " ms");
         check(cache.lookup("tables") == null, "answer before the server replied");
         server.countDown();
         check(ready.await(5, TimeUnit.SECONDS) && List.of("orders").equals(cache.lookup("tables")), "late answer lost");
      }
      // A hung server must not let lookups pile up: the queue keeps its bound.
      var hung = new CountDownLatch(1);
      try (var cache = new CompletionCache<String>(32, 2, System::nanoTime)) {
         for (int i = 0; i < 10; i++) cache.request("k" + i, () -> {
            hung.await(5, TimeUnit.SECONDS);
            return List.of();
         }, () -> { });
         check(cache.stats().queued() <= 2 && cache.stats().pending() <= 3, "unbounded queue: " + cache.stats());
         hung.countDown();
      }
      System.out.println("Request thread passed");
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
