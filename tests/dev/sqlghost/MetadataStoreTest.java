package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * #84 (ADR-001): the bounded SQLite working-set shard and its admission policy. Needs SQLite JDBC on the class path
 * (the bundled lib/sqlite-jdbc). Synthetic names only.
 */
public class MetadataStoreTest {
   private static final List<String> failures = new ArrayList<>();
   private static final long T0 = 1_800_000_000_000L, DAY = 86_400_000L;

   private static void check(boolean condition, String message) {
      if (!condition) failures.add(message);
   }

   private static MetadataStore.Name table(String schema, String name) {
      return new MetadataStore.Name("shop", schema, null, MetadataStore.Kind.TABLE, name);
   }

   public static void main(String[] args) throws Exception {
      if (args.length == 2 && args[0].equals("crash")) {
         crashChild(Path.of(args[1]));
         return;
      }
      Path temp = Files.createTempDirectory("sqlghost-store-test");
      try {
         admission();
         lookups(temp.resolve("lookups.db"));
         caps(temp.resolve("caps.db"));
         restarts(temp.resolve("restarts.db"));
         crash(temp.resolve("crash.db"));
         concurrent(temp.resolve("concurrent.db"));
         full(temp.resolve("full.db"));
         corrupt(temp);
         performance(temp.resolve("performance.db"));
      } finally {
         try (var files = Files.walk(temp)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
         }
      }
      if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
      System.out.println("Metadata working-set store passed");
   }

   private static void admission() {
      var policy = new MetadataAdmission();
      var orders = table("sales", "orders");
      check(!policy.observe(orders, MetadataAdmission.Event.ACCEPTED, false, 1, T0), "an unverified name was admitted");
      check(!policy.observe(table("pg_temp_3", "scratch"), MetadataAdmission.Event.ACCEPTED, true, 1, T0), "a temporary relation was admitted");
      check(policy.observe(orders, MetadataAdmission.Event.ACCEPTED, true, 1, T0), "an accepted verified completion was not admitted");
      check(policy.observe(orders, MetadataAdmission.Event.INSPECTED, true, 1, T0), "an explicit inspection was not admitted");
      var customer = table("sales", "customer");
      check(!policy.observe(customer, MetadataAdmission.Event.EXECUTED, true, 7, T0), "one execution admitted a name");
      check(!policy.observe(customer, MetadataAdmission.Event.EXECUTED, true, 7, T0 + 1000), "continued typing counted as a second turn");
      check(policy.observe(customer, MetadataAdmission.Event.EXECUTED, true, 8, T0 + 2000), "two turns within 24 h did not admit");
      var late = table("sales", "late");
      policy.observe(late, MetadataAdmission.Event.EXECUTED, true, 1, T0);
      check(!policy.observe(late, MetadataAdmission.Event.EXECUTED, true, 2, T0 + DAY + 1), "turns more than 24 h apart admitted");
      for (int i = 0; i < 1000; i++) policy.observe(table("s", "t" + i), MetadataAdmission.Event.EXECUTED, true, i, T0);
      check(policy.pending() == MetadataAdmission.MAX_PENDING, "pending signals unbounded: " + policy.pending());
   }

   private static void lookups(Path file) throws Exception {
      try (var store = MetadataStore.open(file)) {
         check(store != null, "store did not open");
         long t = T0;
         List<String> names = List.of("orders", "Orders", "order_items", "customer_orders", "Ölçek", "日本語テーブル", "日本", "𝔘nicode", "zz");
         for (String name : names) store.admit(List.of(table("sales", name)), t++);
         store.admit(List.of(table("pg_temp_9", "orders_tmp"), table("archive", "orders")), t++);
         store.admit(List.of(new MetadataStore.Name("shop", "sales", "orders", MetadataStore.Kind.COLUMN, "order_id")), t++);
         var exact = store.lookup("shop", "sales", null, MetadataStore.Kind.TABLE, "orders");
         check(exact.names().size() >= 2 && exact.names().subList(0, 2).containsAll(List.of("orders", "Orders")),
            "exact matches (both quoted spellings) must come first: " + exact.names());
         check(exact.names().containsAll(List.of("order_items", "customer_orders")) || exact.names().contains("customer_orders"),
            "substring match missing: " + exact.names());
         var prefix = store.lookup("shop", "sales", null, MetadataStore.Kind.TABLE, "ord");
         check(prefix.names().indexOf("order_items") < prefix.names().indexOf("customer_orders"), "prefix must rank before substring: " + prefix.names());
         check(store.lookup("shop", "sales", null, MetadataStore.Kind.TABLE, "日本").names().equals(List.of("日本", "日本語テーブル")), "Unicode prefix");
         check(store.lookup("shop", "sales", null, MetadataStore.Kind.TABLE, "𝔘").names().equals(List.of("𝔘nicode")), "surrogate prefix");
         check(store.lookup("shop", "sales", null, MetadataStore.Kind.TABLE, "ölç").names().equals(List.of("Ölçek")), "case folding of non-ASCII");
         check(!store.lookup("shop", "archive", null, MetadataStore.Kind.TABLE, "ord").names().contains("order_items"), "scope leakage between schemas");
         check(store.lookup("shop", "pg_temp_9", null, MetadataStore.Kind.TABLE, "").names().isEmpty(), "a temporary schema was stored");
         check(store.lookup("other", "sales", null, MetadataStore.Kind.TABLE, "ord").names().isEmpty(), "scope leakage between catalogs");
         check(store.lookup("shop", "sales", null, MetadataStore.Kind.COLUMN, "order").names().isEmpty(), "columns leaked outside their parent");
         check(store.lookup("shop", "sales", "orders", MetadataStore.Kind.COLUMN, "order").names().equals(List.of("order_id")), "column under its parent");
         store.forget("shop", "sales", null, MetadataStore.Kind.TABLE, "zz");
         check(store.lookup("shop", "sales", null, MetadataStore.Kind.TABLE, "zz").names().isEmpty(), "forget kept the name");
      }
      check(Arrays.equals(MetadataStore.successor(new byte[] {0x61, (byte) 0xFF}), new byte[] {0x62}), "successor with a trailing 0xFF");
      check(MetadataStore.successor(new byte[] {(byte) 0xFF, (byte) 0xFF}) == null, "no successor must be reported");
      check(MetadataStore.successor(new byte[0]) == null, "empty prefix has no upper bound");
   }

   private static void caps(Path file) throws Exception {
      try (var store = MetadataStore.open(file)) {
         List<MetadataStore.Name> batch = new ArrayList<>();
         for (int i = 0; i < 2_100; i++) batch.add(table("big", "t" + i));
         check(store.admit(batch, T0), "big batch refused");
         var all = store.lookup("shop", "big", null, MetadataStore.Kind.TABLE, "t");
         check(store.count() <= MetadataStore.MAX_PER_SCOPE && store.count() >= MetadataStore.MAX_PER_SCOPE * 80 / 100,
            "per-scope cap not enforced to the low-water mark: " + store.count());
         check(all.truncated() && all.names().size() == MetadataStore.RESULTS, "result cap/sentinel");
         for (int s = 0; s < 4; s++) {
            batch.clear();
            for (int i = 0; i < 1_500; i++) batch.add(table("s" + s, "t" + i));
            store.admit(batch, T0 + 1 + s);
         }
         check(store.count() <= MetadataStore.MAX_NAMES, "shard cap not enforced: " + store.count());
         check(!store.lookup("shop", "s3", null, MetadataStore.Kind.TABLE, "t1").names().isEmpty(), "eviction removed the most recent names");
         store.admit(List.of(table("fresh", "recent")), T0 + 31 * DAY);
         check(store.count() == 1, "names unused for 30 days did not expire: " + store.count());
      }
   }

   private static void restarts(Path file) throws Exception {
      for (int i = 0; i < 10; i++) {
         try (var store = MetadataStore.open(file)) {
            check(store != null && store.count() == i, "restart " + i + " lost names");
            store.admit(List.of(table("sales", "r" + i)), T0 + i);
         }
      }
   }

   private static void crashChild(Path file) throws Exception {
      try (var store = MetadataStore.open(file)) {
         store.admit(List.of(table("sales", "committed")), T0);
      }
      Connection raw = DriverManager.getConnection("jdbc:sqlite:" + file);
      raw.setAutoCommit(false);
      try (Statement sql = raw.createStatement()) {
         sql.executeUpdate("INSERT INTO object (scope, kind, name, search, used) SELECT scope, kind, 'uncommitted', x'00', used FROM object");
      }
      Runtime.getRuntime().halt(0); // a killed process: the transaction never commits
   }

   private static void crash(Path file) throws Exception {
      Process child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp",
         System.getProperty("java.class.path"), MetadataStoreTest.class.getName(), "crash", file.toString()).inheritIO().start();
      check(child.waitFor() == 0, "crash child failed");
      try (var store = MetadataStore.open(file)) {
         var names = store.lookup("shop", "sales", null, MetadataStore.Kind.TABLE, "").names();
         check(names.equals(List.of("committed")), "after a killed writer: " + names);
      }
   }

   private static void concurrent(Path file) throws Exception {
      try (var writer = MetadataStore.open(file); var reader = MetadataStore.open(file)) {
         writer.admit(List.of(table("sales", "seed")), T0);
         AtomicInteger errors = new AtomicInteger();
         Thread write = new Thread(() -> {
            for (int i = 0; i < 200; i++) if (!writer.admit(List.of(table("sales", "w" + i)), T0 + i)) errors.incrementAndGet();
         });
         write.start();
         int last = 0;
         while (write.isAlive()) {
            try {
               int seen = reader.lookup("shop", "sales", null, MetadataStore.Kind.TABLE, "").names().size();
               if (seen < last) errors.incrementAndGet();
               last = seen;
            } catch (Exception e) {
               errors.incrementAndGet();
            }
         }
         write.join();
         check(errors.get() == 0, "concurrent read/write errors: " + errors.get());
      }
   }

   private static void full(Path file) throws Exception {
      try (var store = MetadataStore.open(file)) {
         store.admit(List.of(table("sales", "kept")), T0);
      }
      try (var store = MetadataStore.open(file)) {
         store.limitPages(Files.size(file) / 4096); // SQLITE_FULL on the next growth, as a full disk
         List<MetadataStore.Name> batch = new ArrayList<>();
         for (int i = 0; i < 1_000; i++) batch.add(table("sales", "x".repeat(200) + i));
         int before = store.count();
         check(!store.admit(batch, T0 + 1), "a batch that hit SQLITE_FULL reported success");
         check(store.count() == before, "a failed batch changed the shard");
         check(store.lookup("shop", "sales", null, MetadataStore.Kind.TABLE, "kept").names().equals(List.of("kept")), "earlier names lost");
      }
      try (var store = MetadataStore.open(file)) {
         check(store != null && store.count() == 1, "the shard was damaged by SQLITE_FULL");
      }
   }

   private static void corrupt(Path temp) throws Exception {
      Path garbage = temp.resolve("garbage.db");
      Files.write(garbage, "this is not a database file, but something else entirely".repeat(200).getBytes());
      try (var store = MetadataStore.open(garbage)) {
         check(store != null && store.count() == 0, "a corrupt shard was not replaced by an empty one");
      }
      check(Files.exists(temp.resolve("garbage.db.corrupt")), "the corrupt shard was not quarantined");
      Path future = temp.resolve("future.db");
      try (var store = MetadataStore.open(future)) {
         store.admit(List.of(table("sales", "old")), T0);
      }
      try (Connection raw = DriverManager.getConnection("jdbc:sqlite:" + future); Statement sql = raw.createStatement()) {
         sql.execute("PRAGMA user_version = 7");
      }
      try (var store = MetadataStore.open(future)) {
         check(store != null && store.count() == 0, "an unknown format was read");
      }
      check(Files.exists(temp.resolve("future.db.corrupt")), "the unknown format was not quarantined");
      Path link = temp.resolve("link.db");
      Files.createSymbolicLink(link, temp.resolve("restarts.db"));
      check(MetadataStore.open(link) == null, "a symbolic link was opened");
   }

   private static void performance(Path file) throws Exception {
      try (var store = MetadataStore.open(file)) {
         List<MetadataStore.Name> batch = new ArrayList<>();
         for (int i = 0; i < 1_999; i++) batch.add(table("wide", String.format("fact_%04d_%s", i, Integer.toString(i * 7919, 36))));
         store.admit(batch, T0);
         for (int s = 0; s < 3; s++) {
            batch.clear();
            for (int i = 0; i < 950; i++) batch.add(table("other" + s, "t" + i));
            store.admit(batch, T0 + 1);
         }
         double exact = p95(() -> store.lookup("shop", "wide", null, MetadataStore.Kind.TABLE, "fact_1234_" + Integer.toString(1234 * 7919, 36)));
         double prefix = p95(() -> store.lookup("shop", "wide", null, MetadataStore.Kind.TABLE, "fact_12"));
         double substring = p95(() -> store.lookup("shop", "wide", null, MetadataStore.Kind.TABLE, "zz9"));
         System.out.printf("Metadata store P95 (%d names, 1,999 in the scope): exact %.2f ms, prefix %.2f ms, substring %.2f ms%n",
            store.count(), exact, prefix, substring);
         check(exact <= 5 && prefix <= 5, "exact/prefix P95 above 5 ms");
         check(substring <= 10, "substring P95 above 10 ms");
      }
   }

   private interface Lookup {
      Object run() throws Exception;
   }

   private static double p95(Lookup lookup) throws Exception {
      for (int i = 0; i < 40; i++) lookup.run();
      double[] times = new double[200];
      for (int i = 0; i < times.length; i++) {
         long start = System.nanoTime();
         lookup.run();
         times[i] = (System.nanoTime() - start) / 1e6;
      }
      Arrays.sort(times);
      return times[(int) Math.ceil(times.length * 0.95) - 1];
   }
}
