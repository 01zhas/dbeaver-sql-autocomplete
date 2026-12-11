package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.eclipse.jface.preference.PreferenceStore;

/** #85/#86 (ADR-001): the index service: opt-in gate, identity through the budget, proof-based admission, epochs, reset. */
public class MetadataIndexTest {
   /** A JDBC connection whose driver exposes its server session, like pgjdbc. */
   public interface PidConnection extends java.sql.Connection {
      int getBackendPID();
   }

   private static final List<String> failures = new ArrayList<>();
   private static final MetadataStore.Kind TABLE = MetadataStore.Kind.TABLE;

   private static void check(boolean condition, String message) {
      if (!condition) failures.add(message);
   }

   private static MetadataScope scope(String datasource, String role) {
      return new MetadataScope(datasource, MetadataScope.POSTGRESQL, "170004@10.0.0.5:5432", "shop", "alice", role, "\"$user\", public");
   }

   private static MetadataStore.Name table(String schema, String name) {
      return new MetadataStore.Name("shop", schema, null, TABLE, name);
   }

   private static <T> T get(java.util.concurrent.CompletableFuture<T> future) throws Exception {
      return future.get(10, TimeUnit.SECONDS);
   }

   public static void main(String[] args) throws Exception {
      Path root = Files.createTempDirectory("sqlghost-index-service");
      AtomicLong now = new AtomicLong(1_000_000);
      var control = new MetadataIndexControl(new PreferenceStore(), root);
      var budget = new MetadataBudget(now::get, backoff -> backoff);
      var index = new MetadataIndex(control, budget, now::get);
      AtomicInteger identityRequests = new AtomicInteger();
      try {
         // Opted out: no identity request, no store, nothing saved.
         control.optIn("pg", false);
         check(index.identify("pg", true, () -> { identityRequests.incrementAndGet(); return scope("pg", "alice"); }) == null,
            "identified a datasource that is not opted in");
         check(identityRequests.get() == 0, "identity request without opt-in");
         index.loaded(index.epoch("pg"), null, List.of(table("public", "orders")));
         check(!get(index.used("pg", table("public", "orders"), MetadataAdmission.Event.ACCEPTED, 1)), "admitted without opt-in");
         check(get(index.saved("pg", "shop", "public", null, TABLE, "ord")) == null, "read without opt-in");

         control.optIn("pg", true);
         // Inactive datasource: denied before any request.
         check(index.identify("pg", false, () -> { identityRequests.incrementAndGet(); return scope("pg", "alice"); }) == null
            && identityRequests.get() == 0, "identity request for an inactive datasource");
         check(index.identify("pg", true, () -> { identityRequests.incrementAndGet(); return scope("pg", "alice"); }) != null,
            "opted-in identity");
         index.identify("pg", true, () -> { identityRequests.incrementAndGet(); return scope("pg", "alice"); });
         check(identityRequests.get() == 1, "identity must be confirmed once per epoch: " + identityRequests.get());
         check(index.identify("other", true, () -> scope("pg", "alice")) == null, "an identity of another datasource");

         // Admission needs live proof.
         check(!get(index.used("pg", table("public", "orders"), MetadataAdmission.Event.ACCEPTED, 1)), "admitted without live proof");
         index.loaded(index.epoch("pg"), null, List.of(table("public", "orders"), table("pg_temp_3", "scratch")));
         check(get(index.used("pg", table("public", "orders"), MetadataAdmission.Event.ACCEPTED, 1)), "accepted proven name not admitted");
         check(!get(index.used("pg", table("pg_temp_3", "scratch"), MetadataAdmission.Event.ACCEPTED, 1)), "temporary relation admitted");
         index.loaded(index.epoch("pg"), null, List.of(table("public", "order_items")));
         check(!get(index.used("pg", table("public", "order_items"), MetadataAdmission.Event.EXECUTED, 1)), "one execution admitted");
         check(!get(index.used("pg", table("public", "order_items"), MetadataAdmission.Event.EXECUTED, 1)), "same turn admitted");
         check(get(index.used("pg", table("public", "order_items"), MetadataAdmission.Event.EXECUTED, 2)), "second turn not admitted");
         var saved = get(index.saved("pg", "shop", "public", null, TABLE, "ord"));
         check(saved != null && saved.names().equals(List.of("orders", "order_items")), "saved: " + saved);
         check(get(index.saved("pg", "shop", "sales", null, TABLE, "ord")).names().isEmpty(), "scope leak");

         // A role switch (new epoch) hides the old identity's names until re-identified, and they stay apart after.
         index.invalidate("pg");
         check(get(index.saved("pg", "shop", "public", null, TABLE, "ord")) == null, "stale identity readable after invalidate");
         check(index.identify("pg", true, () -> { identityRequests.incrementAndGet(); return scope("pg", "auditor"); }) != null,
            "re-identify after invalidate");
         check(identityRequests.get() == 2, "re-identification must request once: " + identityRequests.get());
         check(get(index.saved("pg", "shop", "public", null, TABLE, "ord")).names().isEmpty(), "another role sees saved names");
         check(!get(index.used("pg", table("public", "orders"), MetadataAdmission.Event.ACCEPTED, 3)), "old proof survived the epoch");

         // Budget: identity confirmation counts; a failed confirmation backs off.
         index.invalidate("pg");
         now.addAndGet(MetadataBudget.MINUTE);
         check(index.identify("pg", true, () -> null) == null, "failed verification identified");
         check(index.identify("pg", true, () -> scope("pg", "alice")) == null
            && budget.lastDenial() == MetadataBudget.Denial.BACKOFF, "no backoff after a failed identity: " + budget.lastDenial());
         now.addAndGet(MetadataBudget.MIN_BACKOFF);
         check(index.identify("pg", true, () -> scope("pg", "alice")) != null, "identity after backoff");
         check(get(index.saved("pg", "shop", "public", null, TABLE, "ord")).names().size() == 2, "names lost across epochs");

         // Sessions of one datasource: a second JDBC session is verified itself; one with another scope (a separate
         // metadata connection, SET ROLE in the editor, a reconnect) proves and reads nothing, and is not asked again.
         index.invalidate("pg");
         now.addAndGet(MetadataBudget.MINUTE);
         Object editor = new Object(), metadata = new Object();
         check(index.identify("pg", true, editor, () -> scope("pg", "auditor")) != null, "editor session identity");
         check(index.identified("pg", editor) && !index.identified("pg", metadata) && !index.checked("pg", metadata),
            "an unverified session counts as identified");
         int asked = identityRequests.get();
         check(index.identify("pg", true, metadata, () -> { identityRequests.incrementAndGet(); return scope("pg", "alice"); }) == null,
            "a session with another role took the epoch's identity");
         check(index.identify("pg", true, metadata, () -> { identityRequests.incrementAndGet(); return scope("pg", "alice"); }) == null
            && identityRequests.get() == asked + 1 && index.checked("pg", metadata) && !index.identified("pg", metadata),
            "a disagreeing session must be checked once and stay unidentified");
         check(index.identify("pg", true, editor, () -> scope("pg", "alice")) != null && index.identified("pg", editor),
            "the first session lost its identity");
         check(index.identify("pg", true, new Object(), () -> scope("pg", "auditor")) != null, "an agreeing session was refused");

         // A proof is bound to the epoch taken before its load and to a session verified to the scope.
         index.invalidate("pg");
         now.addAndGet(MetadataBudget.MINUTE);
         var stale = index.epoch("pg");
         check(index.identify("pg", true, editor, () -> scope("pg", "alice")) != null, "identify for proof binding");
         index.invalidate("pg"); // SET ROLE while the load ran
         check(index.identify("pg", true, editor, () -> scope("pg", "auditor")) != null, "re-identify for proof binding");
         index.loaded(stale, editor, List.of(table("public", "stale_epoch")));
         check(!get(index.used("pg", table("public", "stale_epoch"), MetadataAdmission.Event.ACCEPTED, 9)), "a load from an old epoch became proof");
         var current = index.epoch("pg");
         check(index.identify("pg", true, metadata, () -> scope("pg", "alice")) == null, "the other session disagrees");
         index.loaded(current, metadata, List.of(table("public", "other_role")));
         check(!get(index.used("pg", table("public", "other_role"), MetadataAdmission.Event.ACCEPTED, 9)), "a disagreeing session's load became proof");
         index.loaded(current, new Object(), List.of(table("public", "unchecked")));
         check(!get(index.used("pg", table("public", "unchecked"), MetadataAdmission.Event.ACCEPTED, 9)), "an unverified session's load became proof");
         index.loaded("pg", List.of(table("public", "no_session")));
         check(!get(index.used("pg", table("public", "no_session"), MetadataAdmission.Event.ACCEPTED, 9)), "a load without a session became proof");
         index.loaded(current, editor, List.of(table("public", "bound")));
         check(get(index.used("pg", table("public", "bound"), MetadataAdmission.Event.ACCEPTED, 9)), "a bound proof was refused");
         // Saved names are read only while the identity is the one the reader was verified to.
         check(get(index.saved("pg", scope("pg", "alice"), "shop", "public", null, TABLE, "bou")) == null, "saved names for another identity");
         check(get(index.saved("pg", scope("pg", "auditor"), "shop", "public", null, TABLE, "bou")).names().equals(List.of("bound")), "saved names for the identity");

         // A driver reconnect on the same object (autoReconnect) is a new server session: its verdict is gone.
         long[] pid = {41};
         Object reconnecting = java.lang.reflect.Proxy.newProxyInstance(PidConnection.class.getClassLoader(), new Class<?>[] {PidConnection.class},
            (proxy, method, arguments) -> switch (method.getName()) {
               case "getBackendPID" -> (int) pid[0];
               case "hashCode" -> System.identityHashCode(proxy);
               case "equals" -> proxy == arguments[0];
               default -> null;
            });
         check(MetadataScope.serverSession(reconnecting) == 41, "server session id not read");
         check(index.identify("pg", true, reconnecting, () -> scope("pg", "auditor")) != null && index.identified("pg", reconnecting), "pid session identity");
         pid[0] = 42;
         check(!index.identified("pg", reconnecting) && !index.checked("pg", reconnecting), "a reconnected session kept its verdict");
         int reverified = identityRequests.get();
         check(index.identify("pg", true, reconnecting, () -> { identityRequests.incrementAndGet(); return scope("pg", "auditor"); }) != null
            && identityRequests.get() == reverified + 1, "a reconnected session was not verified again");
         check(MetadataScope.serverSession(new Object()) < 0 && index.identify("pg", "postgresql", null, true) == null, "no server session, no identity");

         // Per-connection reset deletes the shards; opting out resets too.
         get(index.reset("pg"));
         try (var files = Files.list(control.directory())) {
            var left = files.map(Path::getFileName).toList();
            check(left.isEmpty(), "reset left files: " + left);
         }
         check(index.identify("pg", true, () -> scope("pg", "alice")) != null, "identify after reset");
         check(get(index.saved("pg", "shop", "public", null, TABLE, "ord")).names().isEmpty(), "names survived reset");
         control.optIn("pg", false);
         check(get(index.saved("pg", "shop", "public", null, TABLE, "ord")) == null, "read after opt-out");
         // Opting back in starts a new epoch: the identity must be confirmed again, not reused.
         control.optIn("pg", true);
         now.addAndGet(MetadataBudget.MINUTE);
         int before = identityRequests.get();
         check(index.identify("pg", true, () -> { identityRequests.incrementAndGet(); return scope("pg", "alice"); }) != null
            && identityRequests.get() == before + 1, "identity reused across an opt-out");

         // Opting out through the control directly (shard deleted while open) must not keep writing to the deleted file.
         control.optIn("pg", true);
         check(index.identify("pg", true, () -> scope("pg", "alice")) != null, "identify before external reset");
         index.loaded(index.epoch("pg"), null, List.of(table("public", "ghost")));
         check(get(index.used("pg", table("public", "ghost"), MetadataAdmission.Event.ACCEPTED, 1)), "admit before external reset");
         control.reset("pg");
         index.identify("pg", true, () -> scope("pg", "alice"));
         index.loaded(index.epoch("pg"), null, List.of(table("public", "after")));
         check(get(index.used("pg", table("public", "after"), MetadataAdmission.Event.ACCEPTED, 1)), "admit after external reset");
         var reopened = get(index.saved("pg", "shop", "public", null, TABLE, ""));
         check(reopened != null && reopened.names().equals(List.of("after")), "wrote to a deleted shard: " + reopened);
         get(index.optIn("pg", false));
         try (var files = Files.list(control.directory())) {
            var left = files.map(Path::getFileName).toList();
            check(left.isEmpty(), "opt-out left files: " + left);
         }

         // At most two shards open: a third identity closes the least recently used one.
         for (String ds : List.of("a", "b", "c")) {
            control.optIn(ds, true);
            index.identify(ds, true, () -> scope(ds, "alice"));
            index.loaded(index.epoch(ds), null, List.of(table("public", "t_" + ds)));
            check(get(index.used(ds, table("public", "t_" + ds), MetadataAdmission.Event.ACCEPTED, 1)), "admit in " + ds);
         }
         for (String ds : List.of("a", "b", "c")) {
            var r = get(index.saved(ds, "shop", "public", null, TABLE, "t_"));
            check(r != null && r.names().equals(List.of("t_" + ds)), "reopened shard " + ds + ": " + r);
         }
         get(index.resetAll());
         check(get(index.saved("a", "shop", "public", null, TABLE, "t_")) == null, "global reset kept an identity");

         // #85: a stalled worker holds at most MAX_QUEUED optional operations; the rest fall back at once, reset still runs.
         control.optIn("q", true);
         check(index.identify("q", true, () -> scope("q", "alice")) != null, "identify for the queue check");
         var hold = new java.util.concurrent.CountDownLatch(1);
         var held = index.onWorker(() -> { try { hold.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
         var reads = new ArrayList<java.util.concurrent.CompletableFuture<MetadataStore.Result>>();
         for (int i = 0; i < 4_096; i++) reads.add(index.saved("q", "shop", "public", null, TABLE, "p" + i));
         long pending = reads.stream().filter(f -> !f.isDone()).count();
         check(pending == MetadataIndex.MAX_QUEUED, "queued optional reads: " + pending);
         check(reads.stream().filter(java.util.concurrent.CompletableFuture::isDone).allMatch(f -> f.getNow(new MetadataStore.Result(List.of(), false)) == null),
            "a dropped read must complete with the no-hint fallback");
         var reset = index.reset("q");
         hold.countDown();
         get(held);
         get(reset);
         for (var read : reads) get(read);
         // One read, awaited: a completed future of any kind (including stale names) must not satisfy this check.
         check(get(index.saved("q", "shop", "public", null, TABLE, "p")) == null, "reads after reset must find the reset identity gone");

         // Production jitter: within [b, 1.2 b], never over the cap.
         for (long b : new long[] {10_000, 160_000, 300_000})
            for (int i = 0; i < 1000; i++) {
               long j = MetadataBudget.jitter(b);
               check(j >= b && j <= Math.min(MetadataBudget.MAX_BACKOFF, b + b / 5), "jitter " + b + " -> " + j);
            }
      } finally {
         index.close();
         try (var files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
         }
      }
      if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
      System.out.println("Metadata index service passed");
   }
}
