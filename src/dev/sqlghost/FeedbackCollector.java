package dev.sqlghost;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Objects;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Future;

final class FeedbackCollector implements AutoCloseable {
   private record Pending(String connection, String dialect, String catalog, String schema, String sql, List<String> tokens,
         long time, HistoryIndex.ObservationType type, boolean values) {}
   private final HistoryIndex history;
   private final SchemaGraph graph;
   static final int MAX_QUEUED = 256;
   private static final int CONTROL_RESERVE = 32;
   private static final int MAX_PENDING_EDITORS = 128;
   private final LinkedHashMap<String, Pending> pending = new LinkedHashMap<>();
   private final LinkedHashMap<String, Map<UxEvent, Long>> interactionCounts = new LinkedHashMap<>();
   private final Set<String> rebuild = new HashSet<>();
   /**
    * Rows the full journal dropped that the index still counts. They are the oldest and weigh next to nothing, while a
    * rebuild reads the whole journal again, so it waits until there are this many.
    */
   static final int EVICTIONS = RankingConfig.MAX_HISTORY_PER_CONNECTION / 10;
   private final Map<String, Integer> evictions = new HashMap<>();
   private int unpublished;
   private ScheduledFuture<?> evictionPublication;
   enum UxEvent { DISMISSED, IGNORED }

   void interaction(String connection, UxEvent event) {
      if (connection != null) enqueue(() -> {
         interactionCounts.computeIfAbsent(connection, ignored -> new HashMap<>()).merge(event, 1L, Long::sum);
         if (interactionCounts.size() > MAX_PENDING_EDITORS) interactionCounts.pollFirstEntry();
      }, MAX_QUEUED / 2);
   }
   private PredictionHistoryFile file = new PredictionHistoryFile(null);
   /** Literal-value learning; on by default, switched from the preference page. */
   volatile boolean learnValues = true;
   /** Observation time; replaceable only by tests that simulate days of use (#64). */
   volatile java.util.function.LongSupplier clock = System::currentTimeMillis;
   private volatile java.util.function.Consumer<Exception> log;
   private long rejected;
   private boolean reportedOverload;
   private boolean dirty;
   private final java.util.Set<String> sessionIds = new HashSet<>();
   private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1, task -> {
      Thread thread = new Thread(task, "SQL Ghost feedback");
      thread.setDaemon(true);
      return thread;
   });

   FeedbackCollector(HistoryIndex history, SchemaGraph graph) { this.history = history; this.graph = graph; }

   void open(java.nio.file.Path path, java.util.function.Consumer<Exception> report) {
      log = report;
      worker.setRemoveOnCancelPolicy(true);
      publish(() -> {
         file = new PredictionHistoryFile(path);
         try {
            var entries = file.read();
            // Newest first: the habits of the last days are readable at once, and what the index's ceilings leave out is the oldest.
            for (var entry : entries.reversed()) history.observe(entry, false);
            for (var entry : entries) {
               // A row without a recorded schema cannot place its unqualified tables.
               if (entry.schema() != null) joins(entry.connection(), entry.dialect(), entry.catalog(), entry.schema(), entry.sql(), entry.type());
            }
         } catch (java.io.IOException error) {
            report.accept(error);
         }
      }, MAX_QUEUED);
      worker.scheduleWithFixedDelay(this::save, 5, 5, TimeUnit.SECONDS);
   }

   boolean confirmed(String editorId, String connection, String dialect, String schema, String sql, HistoryIndex.ObservationType type) {
      return confirmed(editorId, connection, dialect, null, schema, sql, type);
   }

   boolean confirmed(String editorId, String connection, String dialect, String catalog, String schema, String sql,
         HistoryIndex.ObservationType type) {
      if (connection == null || sql == null || sql.length() > 2 * SqlCompletionContext.WINDOW) return false;
      long timestamp = clock.getAsLong();
      // Value learning as it was when the statement ran: switching it on later must not learn this statement's values.
      boolean values = learnValues;
      String principal = Principals.tag(connection, dialect); // as it was when this was observed
      if (Principals.unknown(principal)) return false;
      Runnable task = () -> collect(editorId, connection, principal, catalog, schema, sql, type, timestamp, values);
      return type == HistoryIndex.ObservationType.EXECUTION ? publish(task, MAX_QUEUED) : enqueue(task, MAX_QUEUED);
   }

   private void collect(String editorId, String connection, String dialect, String catalog, String schema, String sql,
         HistoryIndex.ObservationType type, long timestamp, boolean values) {
      if (connection == null || sql.length() > 2 * SqlCompletionContext.WINDOW) return;
      var tokens = HistoryIndex.tokenize(sql).stream().map(HistoryIndex.Lexeme::token).toList();
      if (tokens.isEmpty()) return;
      var event = new Pending(connection, dialect, catalog, schema, sql, tokens, timestamp, type, values);
      if (type == HistoryIndex.ObservationType.EXECUTION) {
         var matches = pending.entrySet().stream().filter(entry -> extendsStatement(entry.getValue(), event)).toList();
         matches.forEach(entry -> pending.remove(entry.getKey()));
         commit(event);
         return;
      }
      var previous = pending.get(editorId);
      if (previous == null || extendsStatement(previous, event)) {
         if (previous == null || previous.type().weight <= event.type().weight) pending.put(editorId, event);
      } else {
         commit(previous);
         pending.put(editorId, event);
      }
      if (pending.size() > MAX_PENDING_EDITORS) commit(pending.pollFirstEntry().getValue());
   }

   boolean manuallyDelimited(String editorId, String connection, org.jkiss.dbeaver.model.sql.SQLDialect dialect,
         org.jkiss.dbeaver.model.preferences.DBPPreferenceStore preferences, String catalog, String schema, String sql, int separator) {
      boolean values = learnValues;
      String principal = Principals.tag(connection, dialect.getDialectId());
      if (Principals.unknown(principal)) return false;
      return enqueue(() -> {
         String masked = org.jkiss.dbeaver.model.sql.SQLUtils.maskDialectLineComments(dialect, sql);
         if (masked.charAt(separator) != ';') return;
         var bounds = SqlCompletionContext.activeStatement(masked, separator);
         if (bounds.end() != separator) return;
         String statement = masked.substring(bounds.start(), separator);
         if (AstConfirmation.completeQuery(statement, dialect, preferences))
            collect(editorId, connection, principal, catalog, schema, statement, HistoryIndex.ObservationType.MANUAL_INPUT,
               clock.getAsLong(), values);
      }, MAX_QUEUED);
   }

   private static boolean extendsStatement(Pending before, Pending after) {
      if (!before.connection().equals(after.connection()) || !Objects.equals(before.dialect(), after.dialect()) || !Objects.equals(before.schema(), after.schema())) return false;
      if (!Objects.equals(before.catalog(), after.catalog())) return false;
      var prefix = before.tokens();
      if (prefix.getLast().equals(";")) prefix = prefix.subList(0, prefix.size()-1);
      return prefix.size() <= after.tokens().size() && after.tokens().subList(0, prefix.size()).equals(prefix);
   }

   void finish(String editorId) { enqueue(() -> commit(pending.remove(editorId)), MAX_QUEUED + CONTROL_RESERVE); }

   boolean clear(String connection) {
      return publish(() -> {
         pending.values().removeIf(item -> item.connection().equals(connection));
         history.clear(connection);
         rebuild.remove(connection);
         evictions.remove(connection);
         graph.clear(connection);
         interactionCounts.remove(connection);
         for (var entry : file.connection(connection)) sessionIds.remove(entry.id());
         file.clear(connection);
         dirty = true;
         save();
      }, MAX_QUEUED + CONTROL_RESERVE);
   }

   /** Switches literal-value learning; switching it off also removes every stored value. */
   void setLearnValues(boolean enabled) {
      learnValues = enabled;
      if (!enabled) forgetValues();
   }

   /**
    * Rewrites journal rows without their literal values and rebuilds the affected connections. Completes after the
    * journal is written; fails when it could not be written or the request was rejected. Value learning is unchanged.
    */
   java.util.concurrent.CompletableFuture<Void> forgetValues() {
      var done = new java.util.concurrent.CompletableFuture<Void>();
      if (!enqueue(() -> {
         for (String connection : file.connections()) {
            var rows = file.connection(connection);
            if (rows.stream().noneMatch(PredictionHistoryFile.Entry::literals)) continue;
            file.clear(connection);
            for (var row : rows) {
               var kept = !row.literals() ? row : new PredictionHistoryFile.Entry(row.connection(), row.dialect(),
                  row.id().substring(PredictionHistoryFile.LITERAL_ID.length()), HistoryIndex.sanitizedStatement(row.sql()),
                  row.timestamp(), row.type(), row.catalog(), row.schema());
               if (sessionIds.remove(row.id())) sessionIds.add(kept.id());
               file.remember(kept);
            }
            rebuild.add(connection);
         }
         rebuild.addAll(evictions.keySet()); // a displaced row can hold a value the journal no longer shows
         dirty = true;
         save();
         if (dirty) done.completeExceptionally(new java.io.IOException("The prediction history could not be written"));
         else done.complete(null);
      }, MAX_QUEUED + CONTROL_RESERVE)) done.completeExceptionally(new java.io.IOException("The history worker is not accepting requests"));
      return done;
   }

   private void commit(Pending event) {
      if (event == null) return;
      boolean values = event.values() && learnValues && event.sql().length() <= 2 * SqlCompletionContext.WINDOW && !LiteralValues.sensitive(event.sql());
      // An accepted value before an auto-closed quote ends the prefix inside the string; learn the completed value.
      String sql = values && event.type() == HistoryIndex.ObservationType.ACCEPTANCE ? LiteralValues.closeOpenString(event.sql()) : event.sql();
      var entry = new PredictionHistoryFile.Entry(event.connection(), event.dialect(),
         (values ? PredictionHistoryFile.LITERAL_ID : "") + java.util.UUID.randomUUID(),
         values ? sql : HistoryIndex.sanitizedStatement(event.sql()), event.time(), event.type(), event.catalog(), event.schema());
      sessionIds.add(entry.id());
      for (var evicted : file.remember(entry)) {
         sessionIds.remove(evicted.id());
         if (evictions.merge(evicted.connection(), 1, Integer::sum) >= EVICTIONS) rebuild.add(evicted.connection());
      }
      // An execution is readable at once, also while a full journal waits to rebuild; the rebuild then replaces it.
      if (rebuild.isEmpty() || event.type() == HistoryIndex.ObservationType.EXECUTION) history.observe(entry, true);
      if (!rebuild.isEmpty()) {
         rebuild.add(entry.connection());
         unpublished++;
         if (unpublished >= MAX_QUEUED) publishEvictions();
         else scheduleEvictions();
      }
      joins(event.connection(), event.dialect(), event.catalog(), event.schema(), event.sql(), event.type());
      dirty = true;
   }

   private void joins(String connection, String dialect, String catalog, String schema, String sql, HistoryIndex.ObservationType type) {
      if (type == HistoryIndex.ObservationType.EXECUTION || type == HistoryIndex.ObservationType.MANUAL_INPUT) {
         String principal = Principals.suffixOf(dialect); // the stored key is the dialect and then the principal
         String rules = dialect == null ? null : dialect.substring(0, dialect.length() - principal.length());
         graph.completed(SchemaGraph.scope(connection, catalog, rules), principal, schema, sql);
      }
   }

   private synchronized void scheduleEvictions() {
      if (!worker.isShutdown() && evictionPublication == null)
         evictionPublication = worker.schedule(this::publishEvictions, 250, TimeUnit.MILLISECONDS);
   }

   private void publishEvictions() {
      if (evictionPublication != null) {
         evictionPublication.cancel(false);
         evictionPublication = null;
      }
      for (String connection : rebuild) {
         evictions.remove(connection);
         history.replaceConnection(connection, file.connection(connection), sessionIds);
      }
      rebuild.clear();
      unpublished = 0;
   }

   private void save() {
      publishEvictions();
      if (!dirty) return;
      try {
         file.write();
         dirty = false;
      } catch (java.io.IOException error) {
         if (log != null) log.accept(error);
      }
   }

   private synchronized boolean enqueue(Runnable task, int limit) {
      if (worker.isShutdown()) return false;
      if (worker.getQueue().size() >= limit) {
         rejected++;
         if (limit >= MAX_QUEUED && !reportedOverload && log != null) {
            reportedOverload = true;
            log.accept(new RejectedExecutionException("SQL Ghost learning queue is full"));
         }
         return false;
      }
      if (worker.getQueue().size() < MAX_QUEUED / 2) reportedOverload = false;
      worker.execute(task);
      return true;
   }

   private volatile java.util.concurrent.CompletableFuture<Void> published = java.util.concurrent.CompletableFuture.completedFuture(null);

   /** Enqueues a change that readers must be able to wait for. The single FIFO worker makes the latest cover all earlier. */
   private synchronized boolean publish(Runnable task, int limit) {
      var done = new java.util.concurrent.CompletableFuture<Void>();
      if (!enqueue(() -> {
         try { task.run(); }
         finally { done.complete(null); }
      }, limit)) return false;
      published = done;
      return true;
   }

   /** Completes when every journal load, execution and clear accepted before this call is in memory. */
   java.util.concurrent.CompletableFuture<Void> published() { return published.copy(); }

   record Stats(int queued, long rejected) {}
   synchronized Stats stats() { return new Stats(worker.getQueue().size(), rejected); }

   Future<?> barrier() { return worker.submit(this::publishEvictions); }

   /** Settles everything at once: also the displaced rows that normally wait for {@link #EVICTIONS}. */
   Future<?> flush() {
      return worker.submit(() -> {
         rebuild.addAll(evictions.keySet());
         save();
      });
   }

   boolean awaitClosed(long timeout, TimeUnit unit) throws InterruptedException { return worker.awaitTermination(timeout, unit); }

   @Override public synchronized void close() {
      if (worker.isShutdown()) return;
      worker.execute(() -> {
         pending.values().forEach(this::commit);
         pending.clear();
         interactionCounts.clear();
         save();
      });
      worker.shutdown();
   }
}
