package dev.sqlghost;

import java.nio.file.Path;
import java.sql.Connection;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * #85/#86 (ADR-001): the persistent metadata index behind one worker thread. Nothing runs at startup or for a datasource
 * that is not opted in; nothing touches SQLite on the caller's thread. An identity is confirmed once per epoch through
 * the request budget (it counts as a metadata request). Names that a live, scoped load returned are proof of existence
 * and permission at that moment; a later verified use of such a name (accepted completion, inspection, or repeated
 * execution) admits it through {@link MetadataAdmission} to the single writer. Reads return SAVED_NAME_ONLY hints:
 * they never prove existence, permission or semantics, and callers must revalidate a selection live before inserting.
 */
final class MetadataIndex implements AutoCloseable {
   static final int MAX_PROOFS = 2_000, MAX_OPEN = 2;
   /** Optional operations (saved-name reads, admissions) waiting for the worker; more are dropped, never queued (#85). */
   static final int MAX_QUEUED = 32;

   /**
    * The identity of the epoch, with every JDBC session checked against it (true: same scope). Sessions of one
    * datasource can differ (a separate metadata connection, SET ROLE in the editor, a reconnect), so names proven or
    * saved names shown on a session count only when that session itself was verified to the same scope. A verdict
    * holds for one server session ({@link MetadataScope#serverSession}): a driver reconnect on the same object
    * (autoReconnect) is a new, unchecked session.
    */
   private record Known(MetadataIndexControl.Ticket ticket, MetadataScope scope, Map<Object, Verdict> sessions) {}

   private record Verdict(boolean same, long serverSession) {}

   private final MetadataIndexControl control;
   private final MetadataBudget budget;
   private final LongSupplier clock;
   private final MetadataAdmission admission = new MetadataAdmission();
   private final Map<String, Known> identities = new ConcurrentHashMap<>();
   private final Map<String, Set<MetadataStore.Name>> proofs = new ConcurrentHashMap<>();
   private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
      Thread thread = new Thread(runnable, "SQL Ghost metadata index");
      thread.setDaemon(true);
      return thread;
   });
   /** Open shards, worker thread only; the least recently used one is closed beyond {@value #MAX_OPEN}. */
   private final java.util.concurrent.atomic.AtomicInteger queued = new java.util.concurrent.atomic.AtomicInteger();
   private final Map<Path, MetadataStore> open = new LinkedHashMap<>(4, 0.75F, true);
   /** Drops the datasource's in-memory pages, so the next lookup is live and can prove names (set by the bundle). */
   volatile java.util.function.Consumer<String> livePagesChanged = ignored -> { };

   MetadataIndex(MetadataIndexControl control, MetadataBudget budget, LongSupplier clock) {
      this.control = control;
      this.budget = budget;
      this.clock = clock;
   }

   /** Opt in or out; opting out closes the datasource's shards on the worker before they are deleted. */
   CompletableFuture<Void> optIn(String datasource, boolean enabled) {
      if (enabled) {
         control.optIn(datasource, true);
         livePagesChanged.accept(datasource);
         return CompletableFuture.completedFuture(null);
      }
      forget(datasource);
      return CompletableFuture.runAsync(() -> {
         closeAll();
         control.optIn(datasource, false);
      }, worker);
   }

   /** The request budget shared by identity confirmation and saved-name checks. */
   MetadataBudget budget() {
      return budget;
   }

   /** True when the datasource is opted in (one preference read; no other work). */
   boolean enabled(String datasource) {
      return control.optedIn(datasource);
   }

   /**
    * The verified scope of the connection a metadata worker already holds, or null (index off, budget denied, identity
    * unknown). Must not run on the UI thread. {@code active}: an editor of the datasource is in use.
    */
   MetadataScope identify(String datasource, String dialect, Connection connection, boolean active) {
      // No server session id (unknown driver): a reconnect could not be told apart, so no identity (fail closed).
      if (connection == null || MetadataScope.serverSession(connection) < 0) return null;
      return identify(datasource, active, connection, () -> MetadataScope.verify(datasource, dialect, connection));
   }

   MetadataScope identify(String datasource, boolean active, Supplier<MetadataScope> verify) {
      return identify(datasource, active, null, verify);
   }

   /** {@code session}: the JDBC connection {@code verify} reads; null only in tests (one session). */
   MetadataScope identify(String datasource, boolean active, Object session, Supplier<MetadataScope> verify) {
      if (!control.optedIn(datasource)) return null;
      var ticket = control.ticket(datasource);
      long serverSession = MetadataScope.serverSession(session);
      Known known = identities.get(datasource);
      if (known != null && known.ticket().equals(ticket)) {
         Verdict verdict = verdict(known, session);
         if (verdict != null) return verdict.same() ? known.scope() : null; // a disagreeing session is not asked again
      }
      var permit = budget.acquire(datasource, true, active);
      if (permit == null) return null;
      MetadataScope scope = null;
      try {
         scope = verify.get();
      } finally {
         budget.finish(permit, scope != null);
      }
      if (scope == null || !scope.datasource().equals(datasource) || !control.current(ticket)) return null;
      Known first = new Known(ticket, scope, java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>()));
      known = identities.merge(datasource, first, (old, mine) -> old.ticket().equals(ticket) || control.current(old.ticket()) ? old : mine);
      if (!known.ticket().equals(ticket)) return null; // the epoch moved while this session was being verified
      boolean same = known.scope().equals(scope);
      known.sessions().put(session, new Verdict(same, serverSession));
      return same ? scope : null;
   }

   /** The epoch to take before a live load whose names may become proof (no I/O). */
   MetadataIndexControl.Ticket epoch(String datasource) {
      return control.ticket(datasource);
   }

   /**
    * Kept for callers without a session: does nothing. A proof must name the epoch taken before the load and the JDBC
    * session that returned it ({@link #loaded(MetadataIndexControl.Ticket, Object, Collection)}).
    */
   void loaded(String datasource, Collection<MetadataStore.Name> names) {
   }

   /**
    * Names a live, authoritative load just returned. They become proof only when no invalidation happened since
    * {@code epoch} was taken (before the load) and {@code session} was verified to the epoch's scope. No request is made.
    */
   void loaded(MetadataIndexControl.Ticket epoch, Object session, Collection<MetadataStore.Name> names) {
      String datasource = epoch == null ? null : epoch.datasource();
      Known known = current(datasource);
      if (known == null || !known.ticket().equals(epoch) || names.isEmpty()) return;
      Verdict verdict = verdict(known, session);
      if (verdict == null || !verdict.same()) return;
      Set<MetadataStore.Name> set = proofs.computeIfAbsent(datasource, ignored -> java.util.Collections.synchronizedSet(
         java.util.Collections.newSetFromMap(new LinkedHashMap<>(16, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<MetadataStore.Name, Boolean> eldest) {
               return size() > MAX_PROOFS;
            }
         })));
      for (var name : names) if (!MetadataStore.temporary(name.schema())) set.add(name);
   }

   /** A use of a name; admitted on the worker when it was live-proven and the admission rule agrees. */
   CompletableFuture<Boolean> used(String datasource, MetadataStore.Name name, MetadataAdmission.Event event, long turn) {
      Known known = current(datasource);
      Set<MetadataStore.Name> proven = proofs.get(datasource);
      boolean proof = known != null && proven != null && proven.contains(name);
      long now = clock.getAsLong();
      if (!admission.observe(name, event, proof, turn, now)) return CompletableFuture.completedFuture(false);
      return optional(() -> {
         MetadataStore store = store(known);
         return store != null && control.current(known.ticket()) && store.admit(List.of(name), now);
      }, false);
   }

   /**
    * #85: an optional operation on the worker. At most {@value #MAX_QUEUED} wait at once; beyond that (or after close) the
    * caller gets the no-hint fallback immediately, so a stalled disk cannot grow a queue, and lifecycle commands
    * (opt-out, reset, close) keep their place at the head of a short line. Never runs on the caller's thread.
    */
   private <T> CompletableFuture<T> optional(Supplier<T> task, T fallback) {
      if (queued.incrementAndGet() > MAX_QUEUED) {
         queued.decrementAndGet();
         return CompletableFuture.completedFuture(fallback);
      }
      try {
         return CompletableFuture.supplyAsync(() -> {
            queued.decrementAndGet();
            return task.get();
         }, worker);
      } catch (java.util.concurrent.RejectedExecutionException closed) {
         queued.decrementAndGet();
         return CompletableFuture.completedFuture(fallback);
      }
   }

   /** Test hook: runs a task on the worker (to hold it) without counting as optional work. */
   CompletableFuture<Void> onWorker(Runnable task) {
      return CompletableFuture.runAsync(task, worker);
   }

   /** Saved names in one exact scope, read on the worker; completes with null when the index has nothing to offer. */
   CompletableFuture<MetadataStore.Result> saved(String datasource, String catalog, String schema, String parent,
         MetadataStore.Kind kind, String query) {
      return saved(datasource, null, catalog, schema, parent, kind, query);
   }

   /** As above, but only while the datasource's identity is still {@code expected} (null: any current identity). */
   CompletableFuture<MetadataStore.Result> saved(String datasource, MetadataScope expected, String catalog, String schema,
         String parent, MetadataStore.Kind kind, String query) {
      Known known = current(datasource);
      if (known == null || expected != null && !known.scope().equals(expected)) return CompletableFuture.completedFuture(null);
      return optional(() -> {
         MetadataStore store = store(known);
         if (store == null || !control.current(known.ticket())) return null;
         try {
            return store.lookup(catalog, schema, parent, kind, query);
         } catch (java.sql.SQLException failed) {
            return null;
         }
      }, null);
   }

   /** A known identity change (reconnect, role, catalog or search_path switch): re-identify before any further use. */
   void invalidate(String datasource) {
      control.invalidate(datasource);
      forget(datasource);
   }

   /** #165: counts deletions, so a page of names read before one is never served after it. */
   private volatile long deletions;

   long deletions() {
      return deletions;
   }

   /** Per-connection clear: closes its shards on the worker, then deletes them. */
   CompletableFuture<Void> reset(String datasource) {
      deletions++;
      forget(datasource);
      return CompletableFuture.runAsync(() -> {
         closeAll();
         control.reset(datasource);
      }, worker);
   }

   /** Global reset. */
   CompletableFuture<Void> resetAll() {
      deletions++;
      identities.clear();
      proofs.clear();
      admission.clear();
      return CompletableFuture.runAsync(() -> {
         closeAll();
         control.resetAll();
      }, worker);
   }

   @Override
   public void close() {
      worker.execute(this::closeAll);
      worker.shutdown();
      try {
         worker.awaitTermination(2, TimeUnit.SECONDS);
      } catch (InterruptedException interrupted) {
         Thread.currentThread().interrupt();
      }
   }

   /** True when the datasource has a verified identity for its current epoch (saved names can be read). */
   boolean identified(String datasource) {
      return current(datasource) != null;
   }

   /**
    * True when {@code session} (the editor's JDBC connection) was verified to the datasource's identity in this epoch;
    * false when unverified or verified to another scope (then saved names of the identity are not for this session).
    */
   boolean identified(String datasource, Object session) {
      return scope(datasource, session) != null;
   }

   /** The identity {@code session} was verified to in this epoch, or null. No I/O (safe on the UI thread). */
   MetadataScope scope(String datasource, Object session) {
      Known known = current(datasource);
      Verdict verdict = known == null || session == null ? null : verdict(known, session);
      return verdict != null && verdict.same() ? known.scope() : null;
   }

   /** True when {@code session} was already checked in this epoch (agreeing or not): no further identity request. */
   boolean checked(String datasource, Object session) {
      Known known = current(datasource);
      return known != null && session != null && verdict(known, session) != null;
   }

   /** The session's verdict, if it still holds for the same server session. */
   private static Verdict verdict(Known known, Object session) {
      Verdict verdict = known.sessions().get(session);
      return verdict != null && verdict.serverSession() == MetadataScope.serverSession(session) ? verdict : null;
   }

   private Known current(String datasource) {
      Known known = datasource == null ? null : identities.get(datasource);
      return known != null && control.current(known.ticket()) ? known : null;
   }

   private void forget(String datasource) {
      identities.remove(datasource);
      proofs.remove(datasource);
   }

   /** Worker thread only. */
   private MetadataStore store(Known known) {
      Path file = control.shard(known.ticket(), known.scope());
      if (file == null) return null;
      MetadataStore store = open.remove(file);
      if (store != null && java.nio.file.Files.exists(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
         open.put(file, store);
         return store;
      }
      if (store != null) store.close(); // deleted underneath (reset elsewhere): never write to an unlinked file
      store = MetadataStore.open(file);
      if (store == null) return null;
      open.put(file, store);
      while (open.size() > MAX_OPEN) {
         var eldest = open.entrySet().iterator().next();
         eldest.getValue().close();
         open.remove(eldest.getKey());
      }
      return store;
   }

   private void closeAll() {
      open.values().forEach(MetadataStore::close);
      open.clear();
   }
}
