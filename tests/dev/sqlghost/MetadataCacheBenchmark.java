package dev.sqlghost;

import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

/** Local microbenchmark, not an end-to-end editor latency assertion. Run with test.sh fast MetadataCacheBenchmark. */
public class MetadataCacheBenchmark {
   static final MetadataSuggestions.Scope SCOPE = new MetadataSuggestions.Scope("db", 7, null, "main");
   static volatile int sink;

   static MetadataSuggestions.Lookup key(String bucket) {
      return new MetadataSuggestions.Lookup("db", 7, null, "main", null, null, bucket, false);
   }

   static void measure(MetadataSuggestions m, String prefix, String label) {
      var target = new SqlCompletionContext.Target(null, null, prefix, null);
      long[] ns = new long[5000];
      for (int i = -3000; i < ns.length; i++) {
         long start = System.nanoTime();
         sink = m.cached(SCOPE, target).names().size();
         if (i >= 0) ns[i] = System.nanoTime() - start;
      }
      Arrays.sort(ns);
      System.out.printf(Locale.ROOT, "%s names=%d p50=%.2f us p95=%.2f us p99=%.2f us%n", label, sink,
         ns[2500] / 1e3, ns[4750] / 1e3, ns[4950] / 1e3);
   }

   public static void main(String[] args) throws Exception {
      try (var m = new MetadataSuggestions()) {
         MetadataSuggestions.trace = line -> {};
         for (int n = 0; n < 128; n++) {
            String bucket = "" + (char)('a' + n/26) + (char)('a' + n%26);
            String root = bucket.toUpperCase(Locale.ROOT) + "_CUSTOMER_";
            m.cache.seed(key(bucket), IntStream.range(0, 96).mapToObj(i -> root + i).toList());
         }
         measure(m, "zz", "absent prefix");
         measure(m, "ex_customer_75", "narrow prefix");
         measure(m, "aa", "saved page");
         var done = new CountDownLatch(1);
         m.cache.requestResult(key("pa"), () -> new CompletionCache.Loaded(List.of("payment"), true), done::countDown);
         if (!done.await(5, TimeUnit.SECONDS)) throw new AssertionError();
         measure(m, "paym", "fresh hit");
      } finally {
         MetadataSuggestions.trace = null;
      }
      var dir = Files.createTempDirectory("ghost-benchmark");
      var store = new LookupStore(dir);
      store.put("db", new LookupStore.Entry(null, "main", null, false, "pa", List.of("payment")));
      long start = System.nanoTime();
      store.close();
      System.out.printf(Locale.ROOT, "pending save on close %.2f ms%n", (System.nanoTime()-start) / 1e6);
      try (var files = Files.list(dir)) { for (var file : files.toList()) Files.delete(file); }
      Files.delete(dir);
   }
}
