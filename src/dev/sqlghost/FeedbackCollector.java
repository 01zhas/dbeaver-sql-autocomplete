package dev.sqlghost;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Future;

final class FeedbackCollector implements AutoCloseable {
   private record Pending(String connection, String dialect, String catalog, String schema, String sql, List<String> tokens,
         long time, HistoryIndex.ObservationType type) {}
   private final HistoryIndex history;
   private final SchemaGraph graph;
   private final Map<String, Pending> pending = new HashMap<>();
   private final Map<String, Map<UxEvent, Long>> interactionCounts = new HashMap<>();
   enum UxEvent { DISMISSED, IGNORED }

   void interaction(String connection, UxEvent event) {
      if (connection != null) enqueue(() -> interactionCounts.computeIfAbsent(connection, ignored -> new HashMap<>())
         .merge(event, 1L, Long::sum));
   }
   private PredictionHistoryFile file;
   private java.util.function.Consumer<Exception> log;
   private boolean dirty;
   private final java.util.Set<String> sessionIds = new java.util.HashSet<>();
   private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
      Thread thread = new Thread(task, "SQL Ghost feedback");
      thread.setDaemon(true);
      return thread;
   });

   FeedbackCollector(HistoryIndex history, SchemaGraph graph) { this.history = history; this.graph = graph; }

   void open(java.nio.file.Path path, java.util.function.Consumer<Exception> report) {
      enqueue(() -> {
         log = report;
         file = new PredictionHistoryFile(path);
         try {
            for (var entry : file.read()) history.observe(entry, false);
         } catch (java.io.IOException error) {
            report.accept(error);
         }
      });
      worker.scheduleWithFixedDelay(this::save, 5, 5, TimeUnit.SECONDS);
   }

   void confirmed(String editorId, String connection, String dialect, String schema, String sql, HistoryIndex.ObservationType type) {
      confirmed(editorId, connection, dialect, null, schema, sql, type);
   }

   void confirmed(String editorId, String connection, String dialect, String catalog, String schema, String sql,
         HistoryIndex.ObservationType type) {
      if (connection == null) return;
      long timestamp = System.currentTimeMillis();
      enqueue(() -> collect(editorId, connection, dialect, catalog, schema, sql, type, timestamp));
   }

   private void collect(String editorId, String connection, String dialect, String catalog, String schema, String sql,
         HistoryIndex.ObservationType type, long timestamp) {
      if (sql.length() > 2 * SqlCompletionContext.WINDOW) return;
      var tokens = HistoryIndex.tokenize(sql).stream().map(HistoryIndex.Lexeme::token).toList();
      if (tokens.isEmpty()) return;
      var event = new Pending(connection, dialect, catalog, schema, sql, tokens, timestamp, type);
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
   }

   void manuallyDelimited(String editorId, String connection, org.jkiss.dbeaver.model.sql.SQLDialect dialect,
         org.jkiss.dbeaver.model.preferences.DBPPreferenceStore preferences, String catalog, String schema, String sql, int separator) {
      enqueue(() -> {
         String masked = org.jkiss.dbeaver.model.sql.SQLUtils.maskDialectLineComments(dialect, sql);
         if (masked.charAt(separator) != ';') return;
         var bounds = SqlCompletionContext.activeStatement(masked, separator);
         if (bounds.end() != separator) return;
         String statement = masked.substring(bounds.start(), separator);
         if (AstConfirmation.completeQuery(statement, dialect, preferences))
            collect(editorId, connection, dialect.getDialectId(), catalog, schema, statement, HistoryIndex.ObservationType.MANUAL_INPUT,
               System.currentTimeMillis());
      });
   }

   private static boolean extendsStatement(Pending before, Pending after) {
      if (!before.connection().equals(after.connection()) || !before.dialect().equals(after.dialect()) || !before.schema().equals(after.schema())) return false;
      if (!java.util.Objects.equals(before.catalog(), after.catalog())) return false;
      var prefix = before.tokens();
      if (prefix.getLast().equals(";")) prefix = prefix.subList(0, prefix.size()-1);
      return prefix.size() <= after.tokens().size() && after.tokens().subList(0, prefix.size()).equals(prefix);
   }

   void finish(String editorId) { enqueue(() -> commit(pending.remove(editorId))); }

   void clear(String connection) {
      enqueue(() -> {
         pending.values().removeIf(item -> item.connection().equals(connection));
         history.clear(connection);
         graph.clear(connection);
         interactionCounts.remove(connection);
         if (file != null) {
            file.clear(connection);
            dirty = true;
            save();
         }
      });
   }

   private void commit(Pending event) {
      if (event == null) return;
      var entry = new PredictionHistoryFile.Entry(event.connection(), event.dialect(), java.util.UUID.randomUUID().toString(),
         HistoryIndex.sanitizedStatement(event.sql()), event.time(), event.type(), event.catalog(), event.schema());
      history.observe(entry, true);
      if (event.type() == HistoryIndex.ObservationType.EXECUTION || event.type() == HistoryIndex.ObservationType.MANUAL_INPUT)
         graph.completed(event.connection(), event.schema(), event.sql());
      if (file != null) {
         sessionIds.add(entry.id());
         var evicted = file.remember(entry);
         for (String connection : evicted) history.replaceConnection(connection, file.connection(connection), sessionIds);
         if (!evicted.isEmpty()) sessionIds.retainAll(file.ids());
         dirty = true;
      }
   }

   private void save() {
      if (!dirty || file == null) return;
      try {
         file.write();
         dirty = false;
      } catch (java.io.IOException error) {
         if (log != null) log.accept(error);
      }
   }

   private void enqueue(Runnable task) {
      try { worker.execute(task); } catch (RejectedExecutionException ignored) { }
   }

   Future<?> barrier() { return worker.submit(() -> {}); }

   Future<?> flush() { return worker.submit(this::save); }

   @Override public void close() {
      enqueue(() -> {
         pending.values().forEach(this::commit);
         pending.clear();
         save();
      });
      worker.shutdown();
   }
}
