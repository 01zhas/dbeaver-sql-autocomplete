package dev.sqlghost;

import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;

/** On-demand JDBC column inspection. Values are kept only in memory. */
final class ColumnInspector implements AutoCloseable {
   /** A column, or the relation itself when {@code column} is null. */
   /** {@code foldable}: the column was typed unquoted, so the database's identifier case rules apply (#30). */
   record Ref(SqlCompletionContext.Relation relation, String column, boolean foldable) {
      Ref(SqlCompletionContext.Relation relation, String column) { this(relation, column, false); }
      boolean table() { return column == null; }
   }
   record Info(String text, int type, String typeName) {
      Info(String text, int type) { this(text, type, ""); }
   }
   /** {@code label}: a list row's table lookup, which reads the table's type and description only (#178). */
   private record Key(DBCExecutionContext context, Object defaults, Ref ref, boolean label) {}
   private record Examples(long at, int rows, int timeout, String text) {}
   /** {@code complete}: every table fact behind {@code info} was read; otherwise the entry expires early (#103). */
   record CachedInfo(long at, Info info, boolean complete) {}
   /** The cached info while it is fresh: 10 minutes when complete, 30 seconds when a table fact failed to load. */
   static Info fresh(CachedInfo cached, long now) {
      if (cached == null) return null;
      return now - cached.at() < TimeUnit.SECONDS.toNanos(cached.complete() ? 600 : 30) ? cached.info() : null;
   }
   /** #103: a table's primary key, imported keys, indexes and partition key; null where the driver reported nothing usable. */
   record TableFacts(List<String> primaryKey, List<String[]> importedKeys, List<Index> indexes, List<String> partitionKey) {
      TableFacts(List<String> primaryKey, List<String[]> importedKeys, List<Index> indexes) { this(primaryKey, importedKeys, indexes, List.of()); }
      boolean complete() { return primaryKey != null && importedKeys != null && indexes != null && partitionKey != null; }
   }
   /** Where {@link #read(DatabaseMetaData, Ref, FactsSource)} gets a table's facts: read directly, or from a cache. */
   interface FactsSource {
      TableFacts get(DatabaseMetaData md, String catalog, String schema, String table, String foundTable) throws SQLException;
   }
   record FactsKey(DBCExecutionContext context, Object defaults, String catalog, String schema, String table, String foundTable) {}
   record CachedFacts(long at, TableFacts facts) {}
   /** Table-level facts shared by every column of a table, so a new column of a known table costs one query (#103). */
   private final Map<FactsKey, CachedFacts> facts = Collections.synchronizedMap(new LinkedHashMap<>(16, .75f, true) {
      protected boolean removeEldestEntry(Map.Entry<FactsKey, CachedFacts> e) { return size() > 64; }
   });
   /** #162: the columns of a table, read once; each single-column read costs the driver two or three round trips. */
   private final Map<FactsKey, CachedColumns> columns = Collections.synchronizedMap(new LinkedHashMap<>(16, .75f, true) {
      protected boolean removeEldestEntry(Map.Entry<FactsKey, CachedColumns> e) { return size() > 16; }
   });
   record CachedColumns(long at, List<Map<String, String>> rows) {}
   private static final String[] COLUMN_FIELDS = {"TABLE_NAME", "COLUMN_NAME", "TABLE_SCHEM", "TABLE_CAT", "TYPE_NAME",
      "COLUMN_SIZE", "DECIMAL_DIGITS", "DATA_TYPE", "NULLABLE", "COLUMN_DEF", "REMARKS"};
   private static final int MAX_CACHED_COLUMNS = 2_000;
   /** Where {@link #read} gets column rows: one column from the driver, or the table's cached columns. */
   interface ColumnSource {
      List<Map<String, String>> get(DatabaseMetaData md, String catalog, String schema, String table, String column) throws SQLException;
   }
   private final ExecutorService worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
      new ArrayBlockingQueue<>(16), r -> { Thread t = new Thread(r, "SQL Ghost column details"); t.setDaemon(true); return t; },
      new ThreadPoolExecutor.AbortPolicy());
   private final Map<Key, CachedInfo> infos = Collections.synchronizedMap(new LinkedHashMap<>(32, .75f, true) {
      protected boolean removeEldestEntry(Map.Entry<Key, CachedInfo> e) { return size() > 128; }
   });
   private final Map<Key, Examples> examples = Collections.synchronizedMap(new LinkedHashMap<>(32, .75f, true) {
      protected boolean removeEldestEntry(Map.Entry<Key, Examples> e) { return size() > 64; }
   });

   private final Map<Key, List<Consumer<Info>>> pendingInfo = new HashMap<>();
   /** Liveness of each pending batch's requesters; a batch that nobody wants any more is skipped by the worker (#7). */
   private final Map<List<Consumer<Info>>, List<java.util.function.BooleanSupplier>> wanted = new java.util.IdentityHashMap<>();

   /** Bumped by {@link #invalidate}: a lookup started before a DDL statement delivers its result but is not cached. */
   private volatile long ddl;

   /** #176: a statement changed the catalog, so what was read from this datasource may be wrong. */
   void invalidate(String connection) {
      java.util.function.Predicate<DBCExecutionContext> changed = context -> context.getDataSource() != null
         && connection.equals(context.getDataSource().getContainer().getId());
      synchronized (pendingInfo) {
         ddl++;
         infos.keySet().removeIf(key -> changed.test(key.context()));
         examples.keySet().removeIf(key -> changed.test(key.context()));
         facts.keySet().removeIf(key -> changed.test(key.context()));
         columns.keySet().removeIf(key -> changed.test(key.context()));
      }
   }

   Info cachedInfo(DBCExecutionContext context, Ref ref) {
      if (context == null || !context.isConnected()) return null;
      Info full = fresh(infos.get(key(context, ref)), System.nanoTime());
      return full != null || !ref.table() ? full : fresh(infos.get(key(context, ref, true)), System.nanoTime());
   }

   void inspect(DBCExecutionContext context, Ref ref, Consumer<Info> done) {
      inspect(context, ref, done, () -> true);
   }

   /**
    * As {@link #inspect(DBCExecutionContext, Ref, Consumer)}; when the worker reaches the request and no requester is
    * {@code stillWanted} any more (another row was selected, the list closed), it opens no session and calls nobody.
    */
   void inspect(DBCExecutionContext context, Ref ref, Consumer<Info> done, java.util.function.BooleanSupplier stillWanted) {
      request(context, ref, false, done, stillWanted);
   }

   /** What a list row shows: for a column everything, for a table one {@code getTables} call (#178). */
   void inspectLabel(DBCExecutionContext context, Ref ref, Consumer<Info> done, java.util.function.BooleanSupplier stillWanted) {
      request(context, ref, ref.table(), done, stillWanted);
   }

   private void request(DBCExecutionContext context, Ref ref, boolean label, Consumer<Info> done, java.util.function.BooleanSupplier stillWanted) {
      if (context == null || !context.isConnected()) { done.accept(new Info("Connection unavailable", Types.OTHER)); return; }
      Key key = key(context, ref, label);
      List<Consumer<Info>> batch;
      synchronized (pendingInfo) {
         Info cached = fresh(infos.get(key), System.nanoTime());
         if (cached != null) { done.accept(cached); return; }
         List<Consumer<Info>> waiting = pendingInfo.get(key);
         if (waiting != null) {
            if (waiting.size() < 16) { waiting.add(done); wanted.get(waiting).add(stillWanted); }
            return;
         }
         batch = new ArrayList<>(List.of(done));
         pendingInfo.put(key, batch);
         wanted.put(batch, new ArrayList<>(List.of(stillWanted)));
      }
      try {
         worker.execute(() -> {
            synchronized (pendingInfo) {
               var requesters = wanted.get(batch);
               if (pendingInfo.get(key) == batch && requesters != null && requesters.stream().noneMatch(java.util.function.BooleanSupplier::getAsBoolean)) {
                  pendingInfo.remove(key);
                  wanted.remove(batch);
                  return;
               }
            }
            Info result;
            boolean[] complete = {true};
            long started = ddl;
            try (DBCSession session = open(context)) {
               FactsSource shared = cachedFacts(context);
               result = session instanceof JDBCSession jdbc ? label ? readTable(jdbc.getMetaData(), ref.relation(), false) : read(jdbc.getMetaData(), ref, (md, c, sc, t, ft) -> {
                  TableFacts f = shared.get(md, c, sc, t, ft);
                  if (f == null || !f.complete()) complete[0] = false;
                  return f;
               }, cachedColumns(context)) : new Info("JDBC metadata unavailable", Types.OTHER);
               synchronized (pendingInfo) {
                  if (pendingInfo.get(key) == batch && started == ddl) infos.put(key, new CachedInfo(System.nanoTime(), result, complete[0]));
               }
            } catch (Exception e) { result = new Info("Could not load column details: " + message(e), Types.OTHER); }
            finishInfo(key, batch, result);
         });
      } catch (RejectedExecutionException e) {
         finishInfo(key, batch, new Info("Too many requests. Try again.", Types.OTHER));
      }
   }
   private void finishInfo(Key key, List<Consumer<Info>> batch, Info result) {
      List<Consumer<Info>> waiting;
      synchronized (pendingInfo) {
         waiting = pendingInfo.get(key) == batch ? pendingInfo.remove(key) : null;
         wanted.remove(batch);
      }
      if (waiting != null) for (Consumer<Info> consumer : waiting) consumer.accept(result);
   }

   static final class SampleRequest {
      private volatile boolean cancelled;
      private volatile Statement statement;
      void cancel() {
         cancelled = true;
         Statement current = statement;
         if (current != null) {
            Thread canceller = new Thread(() -> { try { current.cancel(); } catch (SQLException ignored) { } }, "SQL Ghost cancel examples");
            canceller.setDaemon(true);
            canceller.start();
         }
      }
      void attach(Statement current) throws SQLException {
         statement = current;
         if (cancelled) throw new SQLException("Cancelled");
      }
   }

   SampleRequest examples(DBCExecutionContext context, Ref ref, int type, int limit, int timeout, Consumer<String> done) {
      SampleRequest request = new SampleRequest();
      if (context == null || !context.isConnected()) { done.accept("Connection unavailable"); return request; }
      Key key = key(context, ref);
      Examples cached = examples.get(key);
      if (cached != null && cached.rows() == limit && cached.timeout() == timeout && System.nanoTime() - cached.at() < TimeUnit.MINUTES.toNanos(5)) { done.accept(cached.text()); return request; }
      try {
         worker.execute(() -> {
            if (request.cancelled) return;
            String result;
            try (DBCSession session = open(context)) {
               if (request.cancelled) return;
               result = session instanceof JDBCSession jdbc ? sample(jdbc.getMetaData(), ref, type, limit, timeout, request) : "JDBC connection unavailable";
               synchronized (pendingInfo) {
                  if (!request.cancelled && context.isConnected()) examples.put(key, new Examples(System.nanoTime(), limit, timeout, result));
               }
            } catch (Exception e) { result = "Could not load examples: " + message(e); }
            if (!request.cancelled) done.accept(result);
         });
      } catch (RejectedExecutionException e) { done.accept("Too many requests. Try again."); }
      return request;
   }
   void clearInfo(DBCExecutionContext context, Ref ref) {
      if (context == null) return;
      synchronized (pendingInfo) {
         Key key = key(context, ref);
         infos.remove(key);
         infos.remove(key(context, ref, true));
         pendingInfo.remove(key);
         var shared = MetadataSuggestions.shared(context);
         facts.keySet().removeIf(cached -> cached.context() == shared); // "Refresh details" re-reads the table's keys too
         columns.keySet().removeIf(cached -> cached.context() == shared);
      }
   }
   /** True when an examples result is a status message rather than database values. */
   static boolean sampleMessage(String result) {
      return result.equals("No rows") || result.equals("Connection unavailable") || result.equals("JDBC connection unavailable")
         || result.equals("Too many requests. Try again.") || result.equals("Examples unavailable for this data type")
         || result.startsWith("Could not load examples: ");
   }
   void clearExamples(DBCExecutionContext context, Ref ref) { if (context != null) examples.remove(key(context, ref)); }
   private static Key key(DBCExecutionContext context, Ref ref) { return key(context, ref, false); }
   private static Key key(DBCExecutionContext context, Ref ref, boolean label) {
      var defaults = context.getContextDefaults();
      return new Key(MetadataSuggestions.shared(context), defaults == null ? null : defaults.getCachedDefault(), ref, label);
   }
   private static DBCSession open(DBCExecutionContext context) throws Exception {
      return context.openSession(new VoidProgressMonitor(), DBCExecutionPurpose.META, "SQL Ghost column details");
   }
   private ColumnSource cachedColumns(DBCExecutionContext context) {
      var defaults = context.getContextDefaults();
      Object cachedDefault = defaults == null ? null : defaults.getCachedDefault();
      return (md, catalog, schema, table, column) ->
         sharedColumns(columns, new FactsKey(MetadataSuggestions.shared(context), cachedDefault, catalog, schema, table, null), System::nanoTime, md, column);
   }
   /**
    * The table's columns from the cache (10 minutes), filled by one read of the whole table. A column that is not among
    * them (added since) is asked for by name.
    */
   static List<Map<String, String>> sharedColumns(Map<FactsKey, CachedColumns> cache, FactsKey key,
         java.util.function.LongSupplier clock, DatabaseMetaData md, String column) throws SQLException {
      var cached = cache.get(key);
      if (cached == null || clock.getAsLong() - cached.at() >= TimeUnit.SECONDS.toNanos(600)) {
         cached = new CachedColumns(clock.getAsLong(), columnRows(md, key.catalog(), key.schema(), key.table(), null));
         cache.put(key, cached);
      }
      if (cached.rows().stream().anyMatch(row -> column.equalsIgnoreCase(row.get("COLUMN_NAME")))) return cached.rows();
      return columnRows(md, key.catalog(), key.schema(), key.table(), column);
   }
   private static List<Map<String, String>> columnRows(DatabaseMetaData md, String catalog, String schema, String table, String column) throws SQLException {
      String escape = md.getSearchStringEscape();
      var found = new ArrayList<Map<String, String>>();
      try (ResultSet rows = md.getColumns(catalog, schema == null ? null : JdbcNames.literalPattern(schema, escape),
            JdbcNames.literalPattern(table, escape), column == null ? null : JdbcNames.literalPattern(column, escape))) {
         while (found.size() < MAX_CACHED_COLUMNS && rows.next()) {
            var row = new HashMap<String, String>();
            for (String field : COLUMN_FIELDS) row.put(field, rows.getString(field));
            found.add(row);
         }
      }
      return found;
   }
   private static int number(Map<String, String> row, String field) {
      String value = row.get(field);
      return value == null ? 0 : Integer.parseInt(value);
   }
   private FactsSource cachedFacts(DBCExecutionContext context) {
      var defaults = context.getContextDefaults();
      Object cachedDefault = defaults == null ? null : defaults.getCachedDefault();
      return (md, catalog, schema, table, foundTable) ->
         sharedFacts(facts, new FactsKey(MetadataSuggestions.shared(context), cachedDefault, catalog, schema, table, foundTable), System::nanoTime,
            () -> tableFacts(md, catalog, schema, table, foundTable));
   }
   /** A complete record lives 10 minutes; one with a failed section only 30 seconds, so a transient failure recovers (#103). */
   static TableFacts sharedFacts(Map<FactsKey, CachedFacts> facts, FactsKey key, java.util.function.LongSupplier clock, java.util.function.Supplier<TableFacts> load) {
      var cached = facts.get(key);
      long ttl = cached == null ? 0 : TimeUnit.SECONDS.toNanos(cached.facts().complete() ? 600 : 30);
      if (cached != null && clock.getAsLong() - cached.at() < ttl) return cached.facts();
      var loaded = load.get();
      facts.put(key, new CachedFacts(clock.getAsLong(), loaded));
      return loaded;
   }
   static Info read(DatabaseMetaData md, Ref ref) throws SQLException {
      return read(md, ref, ColumnInspector::tableFacts);
   }
   static Info read(DatabaseMetaData md, Ref ref, FactsSource source) throws SQLException {
      return read(md, ref, source, ColumnInspector::columnRows);
   }
   static Info read(DatabaseMetaData md, Ref ref, FactsSource source, ColumnSource columnSource) throws SQLException {
      if (ref.table()) return readTable(md, ref.relation(), true);
      var rel = ref.relation();
      String catalog = rel.catalog() == null ? safeCatalog(md) : identifier(md, rel.catalog());
      String schema = rel.schema() == null ? safeSchema(md) : identifier(md, rel.schema());
      if (!md.supportsSchemasInTableDefinitions() && md.supportsCatalogsInTableDefinitions() && rel.schema() != null && rel.catalog() == null) {
         catalog = schema;
         schema = null;
      }
      String table = identifier(md, rel.table());
      String column = ref.foldable() ? identifier(md, new SqlCompletionContext.Name(ref.column(), false)) : ref.column();
      String escape = md.getSearchStringEscape();
      String tablePattern = JdbcNames.literalPattern(table, escape), colPattern = JdbcNames.literalPattern(column, escape);
      if (tablePattern == null || colPattern == null) return new Info("Column details unavailable", Types.OTHER);
      {
         for (var row : columnSource.get(md, catalog, schema, table, column)) {
            String foundTable = row.get("TABLE_NAME");
            String foundColumn = row.get("COLUMN_NAME");
            String foundSchema = row.get("TABLE_SCHEM");
            String foundCatalog = row.get("TABLE_CAT");
            if (foundTable == null || foundColumn == null) continue;
            if (rel.table().quoted() ? !table.equals(foundTable) : !table.equalsIgnoreCase(foundTable)) continue;
            if (ref.foldable() ? !column.equalsIgnoreCase(foundColumn) : !column.equals(foundColumn)) continue;
            if (schema != null && foundSchema != null && !schema.equals(foundSchema)) continue;
            if (catalog != null && foundCatalog != null && !catalog.equals(foundCatalog)) continue;
            String type = row.get("TYPE_NAME");
            int size = number(row, "COLUMN_SIZE"), scale = number(row, "DECIMAL_DIGITS"), sqlType = number(row, "DATA_TYPE");
            String nullable = switch (number(row, "NULLABLE")) { case DatabaseMetaData.columnNoNulls -> "No"; case DatabaseMetaData.columnNullable -> "Yes"; default -> "Unknown"; };
            StringBuilder qualified = new StringBuilder();
            String displayCatalog = foundCatalog == null || foundCatalog.isBlank() ? catalog : foundCatalog;
            String displaySchema = foundSchema == null || foundSchema.isBlank() ? schema : foundSchema;
            if (displayCatalog != null && !displayCatalog.isBlank()) qualified.append(displayCatalog).append('.');
            if (displaySchema != null && !displaySchema.isBlank()) qualified.append(displaySchema).append('.');
            qualified.append(foundTable).append('.').append(foundColumn);
            StringBuilder text = new StringBuilder("Column: ").append(qualified).append("\nType: ").append(type == null ? "Unknown" : type);
            if (size > 0 && size < 1000000) text.append("  (size ").append(size).append(scale > 0 ? ", scale " + scale : "").append(")");
            text.append("\nNULL: ").append(nullable);
            String def = row.get("COLUMN_DEF"), remarks = row.get("REMARKS");
            if (def != null && !def.isBlank()) text.append("\nDefault: ").append(def);
            if (remarks != null && !remarks.isBlank())
               text.append("\nDescription: ").append(String.join(" ", remarks.lines().toList()));
            var known = source.get(md, catalog, schema, table, foundTable);
            if (known.primaryKey() != null && known.primaryKey().stream().anyMatch(column::equalsIgnoreCase)) text.append("\nPrimary key");
            appendForeignKeys(known, column, text);
            appendIndexes(known, foundColumn, text);
            appendPartitionKey(known, foundColumn, text);
            return new Info(text.toString(), sqlType, type == null ? "" : type);
         }
      }
      return new Info("No metadata available for " + column, Types.OTHER);
   }
   /**
    * Verified relation metadata: qualified name, type and description; with {@code details} also column count, primary
    * key and referenced tables. A list row skips those: the driver's getColumns repeats the getTables statement (#178).
    */
   /** The "Table: ..." text of a getTables row; shared by the single lookup and the list-wide one. */
   private static StringBuilder tableText(String found, String foundSchema, String foundCatalog, String type, String remarks,
         String catalog, String schema) {
      StringBuilder qualified = new StringBuilder();
      String displayCatalog = foundCatalog == null || foundCatalog.isBlank() ? catalog : foundCatalog;
      String displaySchema = foundSchema == null || foundSchema.isBlank() ? schema : foundSchema;
      if (displayCatalog != null && !displayCatalog.isBlank()) qualified.append(displayCatalog).append('.');
      if (displaySchema != null && !displaySchema.isBlank()) qualified.append(displaySchema).append('.');
      qualified.append(found);
      StringBuilder text = new StringBuilder("Table: ").append(qualified);
      if (type != null && !type.isBlank()) text.append("\nType: ").append(type);
      if (remarks != null && !remarks.isBlank()) text.append("\nDescription: ").append(String.join(" ", remarks.lines().toList()));
      return text;
   }

   private static final int LABEL_BATCH_ROWS = 500;

   /**
    * The labels of a list's table rows in one getTables per schema: over a slow link the one-by-one lookups of
    * {@link #inspectLabel} cost two round trips per row. Rows it does not find stay for the single lookups. Calls
    * {@code done} on the worker when finished, whether or not anything was read.
    */
   void inspectLabels(DBCExecutionContext context, List<Ref> refs, Runnable done, java.util.function.BooleanSupplier stillWanted) {
      if (context == null || !context.isConnected() || refs.size() < 2) { done.run(); return; }
      try {
         worker.execute(() -> {
            try {
               if (stillWanted.getAsBoolean()) {
                  long started = ddl;
                  try (DBCSession session = open(context)) {
                     if (session instanceof JDBCSession jdbc) readLabels(context, jdbc.getMetaData(), refs, started);
                  }
               }
            } catch (Exception | LinkageError ignored) {
               // Optional: the single lookups follow.
            }
            done.run();
         });
      } catch (RejectedExecutionException busy) {
         done.run();
      }
   }

   void readLabels(DBCExecutionContext context, DatabaseMetaData md, List<Ref> refs, long started) throws SQLException {
      var groups = new LinkedHashMap<List<SqlCompletionContext.Name>, List<Ref>>();
      for (Ref ref : refs) {
         if (!ref.table()) continue;
         var rel = ref.relation();
         groups.computeIfAbsent(Arrays.asList(rel.catalog(), rel.schema()), key -> new ArrayList<>()).add(ref);
      }
      String escape = md.getSearchStringEscape();
      for (var group : groups.values()) {
         var first = group.getFirst().relation();
         String catalog = first.catalog() == null ? safeCatalog(md) : identifier(md, first.catalog());
         String schema = first.schema() == null ? safeSchema(md) : identifier(md, first.schema());
         if (!md.supportsSchemasInTableDefinitions() && md.supportsCatalogsInTableDefinitions() && first.schema() != null && first.catalog() == null) {
            catalog = schema;
            schema = null;
         }
         String prefix = null;
         for (Ref ref : group) {
            String name = identifier(md, ref.relation().table());
            prefix = prefix == null ? name : prefix.substring(0, commonPrefix(prefix, name));
         }
         if (prefix == null || prefix.isEmpty()) continue; // a bare % would list the whole schema
         String pattern = JdbcNames.literalPattern(prefix, escape);
         if (pattern == null) continue;
         var found = new HashMap<String, String[]>();
         try (ResultSet rows = md.getTables(catalog, schema == null ? null : JdbcNames.literalPattern(schema, escape), pattern + "%", null)) {
            while (rows.next() && found.size() < LABEL_BATCH_ROWS) {
               String name = rows.getString("TABLE_NAME"), foundSchema = rows.getString("TABLE_SCHEM"), foundCatalog = rows.getString("TABLE_CAT");
               if (name == null || schema != null && foundSchema != null && !schema.equals(foundSchema)
                     || catalog != null && foundCatalog != null && !catalog.equals(foundCatalog)) continue;
               found.putIfAbsent(name, new String[] {foundSchema, foundCatalog, rows.getString("TABLE_TYPE"), rows.getString("REMARKS")});
            }
         }
         for (Ref ref : group) {
            String table = identifier(md, ref.relation().table());
            String[] row = found.get(table);
            if (row == null && !ref.relation().table().quoted())
               for (var entry : found.entrySet()) if (entry.getKey().equalsIgnoreCase(table)) { row = entry.getValue(); table = entry.getKey(); break; }
            if (row == null) continue;
            String type = row[2];
            var info = new Info(tableText(table, row[0], row[1], type, row[3], catalog, schema).toString(), Types.OTHER, type == null ? "" : type);
            synchronized (pendingInfo) {
               if (started == ddl) infos.put(key(context, ref, true), new CachedInfo(System.nanoTime(), info, true));
            }
         }
      }
   }

   private static int commonPrefix(String a, String b) {
      int n = Math.min(a.length(), b.length()), i = 0;
      while (i < n && a.charAt(i) == b.charAt(i)) i++;
      return i;
   }

   static Info readTable(DatabaseMetaData md, SqlCompletionContext.Relation rel, boolean details) throws SQLException {
      String catalog = rel.catalog() == null ? safeCatalog(md) : identifier(md, rel.catalog());
      String schema = rel.schema() == null ? safeSchema(md) : identifier(md, rel.schema());
      if (!md.supportsSchemasInTableDefinitions() && md.supportsCatalogsInTableDefinitions() && rel.schema() != null && rel.catalog() == null) {
         catalog = schema;
         schema = null;
      }
      String table = identifier(md, rel.table());
      String escape = md.getSearchStringEscape();
      String tablePattern = JdbcNames.literalPattern(table, escape);
      if (tablePattern == null) return new Info("Table details unavailable", Types.OTHER);
      String schemaPattern = schema == null ? null : JdbcNames.literalPattern(schema, escape);
      try (ResultSet rows = md.getTables(catalog, schemaPattern, tablePattern, null)) {
         while (rows.next()) {
            String found = rows.getString("TABLE_NAME");
            if (found == null || (rel.table().quoted() ? !table.equals(found) : !table.equalsIgnoreCase(found))) continue;
            String foundSchema = rows.getString("TABLE_SCHEM"), foundCatalog = rows.getString("TABLE_CAT");
            if (schema != null && foundSchema != null && !schema.equals(foundSchema)) continue;
            if (catalog != null && foundCatalog != null && !catalog.equals(foundCatalog)) continue;
            String type = rows.getString("TABLE_TYPE"), remarks = rows.getString("REMARKS");
            StringBuilder text = tableText(found, foundSchema, foundCatalog, type, remarks, catalog, schema);
            if (!details) return new Info(text.toString(), Types.OTHER, type == null ? "" : type);
            String lookupCatalog = foundCatalog == null ? catalog : foundCatalog, lookupSchema = foundSchema == null ? schema : foundSchema;
            try (ResultSet columns = md.getColumns(lookupCatalog, lookupSchema == null ? null : JdbcNames.literalPattern(lookupSchema, escape),
                  JdbcNames.literalPattern(found, escape), null)) {
               int count = 0;
               while (columns.next() && count < 10_000) if (found.equals(columns.getString("TABLE_NAME"))) count++;
               if (count > 0) text.append("\nColumns: ").append(count);
            } catch (SQLException ignored) { /* Optional metadata. */ }
            try (ResultSet keys = md.getPrimaryKeys(lookupCatalog, lookupSchema, found)) {
               var parts = new TreeMap<Integer, String>();
               while (keys.next()) parts.put(keys.getInt("KEY_SEQ"), keys.getString("COLUMN_NAME"));
               if (!parts.isEmpty()) text.append("\nPrimary key columns: ").append(String.join(", ", parts.values()));
            } catch (SQLException ignored) { /* Some drivers do not expose key metadata. */ }
            try (ResultSet keys = md.getImportedKeys(lookupCatalog, lookupSchema, found)) {
               var references = new LinkedHashSet<String>();
               while (keys.next() && references.size() < 8) references.add(keys.getString("PKTABLE_NAME"));
               if (!references.isEmpty()) text.append("\nReferences: ").append(String.join(", ", references));
            } catch (SQLException ignored) { /* Some drivers do not expose key metadata. */ }
            return new Info(text.toString(), Types.OTHER, type == null ? "" : type);
         }
      }
      return new Info("No metadata available for " + table, Types.OTHER);
   }

   record Index(String name, boolean unique, short kind, java.util.TreeMap<Integer, String> columns, boolean partial) {}

   /**
    * #32: indexes reported by the driver that contain {@code column}, with its position, uniqueness and kind. Partial
    * and expression indexes are marked. Nothing is shown when the driver reports none or fails: unknown metadata
    * must not read as "unindexed". Read from catalog metadata only (approximate statistics, no row values).
    */
   /** A table's primary key, imported keys and indexes, each null when the driver failed (#103: once per table). */
   static TableFacts tableFacts(DatabaseMetaData md, String catalog, String schema, String table, String foundTable) {
      List<String> primaryKey = null;
      try (ResultSet keys = md.getPrimaryKeys(catalog, schema, table)) {
         primaryKey = new ArrayList<>();
         while (keys.next()) primaryKey.add(keys.getString("COLUMN_NAME"));
      } catch (SQLException ignored) { /* Some drivers do not expose key metadata. */ }
      return new TableFacts(primaryKey, importedKeys(md, catalog, schema, table), indexes(md, catalog, schema, foundTable),
         partitionKey(md, catalog, schema, foundTable));
   }

   /**
    * #140: the partition key columns, in key order, from the engine's own catalog; null for an expression part. Empty when
    * the table is not partitioned or the engine has no such catalog here (SQLite, others); null when reading failed.
    * Never inferred from an index or a distribution key.
    */
   static List<String> partitionKey(DatabaseMetaData md, String catalog, String schema, String table) {
      try {
         String product = md.getDatabaseProductName();
         if ("PostgreSQL".equalsIgnoreCase(product)) {
            if (md.getDatabaseMajorVersion() < 10) return List.of();
            return strings(md, "SELECT a.attname FROM pg_catalog.pg_partitioned_table p JOIN pg_catalog.pg_class c ON c.oid = p.partrelid "
               + "JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace CROSS JOIN LATERAL unnest(p.partattrs) WITH ORDINALITY k(num, ord) "
               + "LEFT JOIN pg_catalog.pg_attribute a ON a.attrelid = c.oid AND a.attnum = k.num "
               + "WHERE n.nspname = COALESCE(?, current_schema()) AND c.relname = ? ORDER BY k.ord", schema, table);
         }
         if (!"MySQL".equalsIgnoreCase(product) && !"MariaDB".equalsIgnoreCase(product)) return List.of();
         String database = schema != null ? schema : catalog;
         List<String> declared;
         try { // StarRocks speaks the MySQL protocol and reports the key here; MySQL has no such view.
            declared = strings(md, "SELECT PARTITION_KEY FROM information_schema.tables_config "
               + "WHERE TABLE_SCHEMA = COALESCE(?, DATABASE()) AND TABLE_NAME = ? LIMIT 1", database, table);
         } catch (SQLException notStarRocks) {
            declared = strings(md, "SELECT PARTITION_EXPRESSION FROM information_schema.PARTITIONS "
               + "WHERE TABLE_SCHEMA = COALESCE(?, DATABASE()) AND TABLE_NAME = ? AND PARTITION_NAME IS NOT NULL LIMIT 1", database, table);
         }
         return declared.isEmpty() ? List.of() : partitionColumns(declared.get(0));
      } catch (SQLException | RuntimeException e) {
         return null;
      }
   }

   /** The plain column names of a declared key such as {@code `region`,`dt`}; an expression part is null. */
   static List<String> partitionColumns(String declared) {
      var columns = new ArrayList<String>();
      if (declared == null || declared.isBlank()) return columns;
      for (String part : declared.split(",")) {
         String name = part.strip();
         if (name.length() > 1 && name.startsWith("`") && name.endsWith("`")) name = name.substring(1, name.length() - 1);
         columns.add(name.matches("[\\p{L}_][\\p{L}\\p{N}_$]*") ? name : null);
      }
      return columns;
   }

   private static List<String> strings(DatabaseMetaData md, String sql, String schema, String table) throws SQLException {
      try (var query = md.getConnection().prepareStatement(sql)) {
         query.setString(1, schema);
         query.setString(2, table);
         query.setQueryTimeout(3);
         try (ResultSet rows = query.executeQuery()) {
            var values = new ArrayList<String>();
            while (rows.next() && values.size() < 32) values.add(rows.getString(1));
            return values;
         }
      }
   }

   static void appendPartitionKey(TableFacts table, String column, StringBuilder text) {
      var key = table.partitionKey();
      if (key == null) return;
      for (int i = 0; i < key.size(); i++) {
         if (!column.equalsIgnoreCase(key.get(i))) continue;
         text.append("\nPartition key").append(key.size() == 1 ? "" : " (position " + (i + 1) + " of " + key.size() + ")");
         return;
      }
   }

   static void appendIndexes(TableFacts table, String column, StringBuilder text) {
      if (table.indexes() == null) return;
      var lines = new ArrayList<String>();
      for (var index : table.indexes()) {
         int position = 0, ordinal = 0;
         boolean expression = false;
         for (String part : index.columns().values()) {
            ordinal++;
            if (part == null) expression = true;
            else if (position == 0 && part.equalsIgnoreCase(column)) position = ordinal;
         }
         if (position == 0) continue;
         var notes = new ArrayList<String>();
         notes.add(index.columns().size() == 1 ? "single column" : (position == 1 ? "leading" : "position " + position) + " of " + index.columns().size());
         if (index.unique()) notes.add("unique");
         if (index.kind() == DatabaseMetaData.tableIndexHashed) notes.add("hashed");
         else if (index.kind() == DatabaseMetaData.tableIndexClustered) notes.add("clustered");
         if (index.partial()) notes.add("partial: applies only where its condition holds");
         if (expression) notes.add("contains expressions");
         lines.add((position == 1 ? 0 : 1) + "\nIndex " + index.name() + " (" + String.join(", ", notes) + ")");
      }
      lines.stream().sorted().limit(4).forEach(line -> text.append(line.substring(1)));
   }

   private static List<Index> indexes(DatabaseMetaData md, String catalog, String schema, String table) {
      var indexes = new LinkedHashMap<String, Index>();
      try (ResultSet rows = md.getIndexInfo(catalog, schema, table, false, true)) {
         while (rows.next()) {
            String name = rows.getString("INDEX_NAME");
            short kind = rows.getShort("TYPE");
            if (name == null || kind == DatabaseMetaData.tableIndexStatistic) continue;
            String filter = rows.getString("FILTER_CONDITION");
            boolean unique = !rows.getBoolean("NON_UNIQUE");
            var index = indexes.computeIfAbsent(name, key -> new Index(key, unique, kind, new java.util.TreeMap<>(), false));
            if (filter != null && !filter.isBlank() && !index.partial())
               indexes.put(name, index = new Index(name, index.unique(), kind, index.columns(), true));
            index.columns().put((int) rows.getShort("ORDINAL_POSITION"), rows.getString("COLUMN_NAME"));
         }
         if ("SQLite".equalsIgnoreCase(md.getDatabaseProductName()) && !indexes.isEmpty()) {
            // The SQLite driver does not report partial indexes as filtered; its pragma does.
            try (var query = md.getConnection().prepareStatement("SELECT name, partial FROM pragma_index_list(?)")) {
               query.setString(1, table);
               try (ResultSet pragma = query.executeQuery()) {
                  while (pragma.next()) {
                     var index = pragma.getInt(2) == 0 ? null : indexes.get(pragma.getString(1));
                     if (index != null) indexes.put(index.name(), new Index(index.name(), index.unique(), index.kind(), index.columns(), true));
                  }
               }
            }
         }
      } catch (SQLException | RuntimeException e) {
         return null;
      }
      return List.copyOf(indexes.values());
   }

   /** #32: the details report an index whose first column is this column (usable for an equality or range on it alone). */
   static boolean leadingIndex(String details) {
      return details.lines().anyMatch(line -> line.startsWith("Index ") && (line.contains("(single column") || line.contains("(leading of"))
         && !line.contains("partial") && !line.contains("contains expressions"));
   }

   private static void appendForeignKeys(TableFacts table, String column, StringBuilder text) {
      if (table.importedKeys() == null) return;
      for (String[] key : table.importedKeys()) if (column.equalsIgnoreCase(key[0]))
         text.append("\nForeign key → ").append(key[1]).append(key[2] == null ? "" : "." + key[2]);
   }

   /** Imported keys as {referencing column, referenced table, referenced column}; null when the driver failed. */
   private static List<String[]> importedKeys(DatabaseMetaData md, String catalog, String schema, String table) {
      var result = new ArrayList<String[]>();
      try {
         if ("SQLite".equalsIgnoreCase(md.getDatabaseProductName())) {
            try (var q = md.getConnection().prepareStatement("SELECT \"table\", \"from\", \"to\" FROM pragma_foreign_key_list(?, ?)")) {
               q.setString(1, table); q.setString(2, schema == null ? "main" : schema);
               try (ResultSet keys = q.executeQuery()) {
                  while (keys.next()) result.add(new String[] {keys.getString(2), keys.getString(1), keys.getString(3)});
               }
            }
         } else try (ResultSet keys = md.getImportedKeys(catalog, schema, table)) {
            while (keys.next()) result.add(new String[] {keys.getString("FKCOLUMN_NAME"), keys.getString("PKTABLE_NAME"), keys.getString("PKCOLUMN_NAME")});
         }
      } catch (SQLException ignored) { return null; /* Some drivers do not expose key metadata. */ }
      return result;
   }
   static String sample(DatabaseMetaData md, Ref ref, int type) throws SQLException {
      return sample(md, ref, type, 5, 3);
   }
   static String sample(DatabaseMetaData md, Ref ref, int type, int requestedLimit, int requestedTimeout) throws SQLException {
      return sample(md, ref, type, requestedLimit, requestedTimeout, null);
   }
   private static String sample(DatabaseMetaData md, Ref ref, int type, int requestedLimit, int requestedTimeout, SampleRequest request) throws SQLException {
      int limit = Math.max(1, Math.min(20, requestedLimit));
      int timeout = Math.max(1, Math.min(15, requestedTimeout));
      if (Set.of(Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY, Types.BLOB, Types.CLOB, Types.NCLOB, Types.SQLXML, Types.ARRAY, Types.STRUCT).contains(type)) return "Examples unavailable for this data type";
      String quote = md.getIdentifierQuoteString();
      if (quote == null || quote.isBlank()) throw new SQLException("Identifier quoting unavailable");
      var rel = ref.relation();
      List<String> parts = new ArrayList<>();
      if (rel.catalog() != null && md.supportsCatalogsInTableDefinitions()) parts.add(quoted(quote, identifier(md, rel.catalog())));
      if (rel.schema() != null) parts.add(quoted(quote, identifier(md, rel.schema())));
      parts.add(quoted(quote, identifier(md, rel.table())));
      String sql = "SELECT " + quoted(quote, ref.column()) + " FROM " + String.join(".", parts);
      try (Statement statement = md.getConnection().createStatement()) {
         if (request != null) request.attach(statement);
         statement.setMaxRows(limit);
         statement.setMaxFieldSize(512);
         statement.setQueryTimeout(timeout);
         try (ResultSet rows = statement.executeQuery(sql)) {
            int actualType = rows.getMetaData().getColumnType(1);
            if (Set.of(Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY, Types.BLOB, Types.CLOB, Types.NCLOB, Types.SQLXML, Types.ARRAY, Types.STRUCT, Types.OTHER).contains(actualType)) return "Examples unavailable for this data type";
            List<String> values = new ArrayList<>(), originals = new ArrayList<>();
            while (values.size() < limit && rows.next()) {
               String value = rows.getString(1);
               originals.add(value);
               if (value != null) value = value.replace(SUMMARY, ' ');
               if (value == null) value = "NULL (SQL)";
               else if (value.isEmpty()) value = "'' (empty string)";
               else if (value.equals("NULL")) value = "'NULL' (text)";
               else { value = value.replace("\r", " ").replace("\n", " "); if (value.length() > 160) value = value.substring(0, 160) + "…"; }
               values.add(value);
            }
            if (values.isEmpty()) return "No rows";
            String summary = TEXT_TYPES.contains(actualType) ? caseSummary(originals, 512) : "";
            return (summary.isEmpty() ? "" : SUMMARY + summary + "\n") + String.join("\n", values);
         }
      }
   }
   /** Marks the first line of an examples result as the case summary rather than a value (#11). */
   static final char SUMMARY = '\u0001';
   private static final Set<Integer> TEXT_TYPES = Set.of(Types.CHAR, Types.VARCHAR, Types.LONGVARCHAR, Types.NCHAR,
      Types.NVARCHAR, Types.LONGNVARCHAR);

   /**
    * Letter case observed in the loaded examples, e.g. "Examples: 2 uppercase, 1 lowercase"; empty when no example has
    * cased letters. Values at the driver's field size limit may be truncated and are not classified.
    */
   static String caseSummary(List<String> values, int fieldLimit) {
      int upper = 0, lower = 0, mixed = 0, skipped = 0;
      for (String value : values) {
         if (value == null) continue;
         if (value.length() >= fieldLimit) { skipped++; continue; }
         boolean hasUpper = false, hasLower = false;
         for (int i = 0; i < value.length(); ) {
            int c = value.codePointAt(i);
            hasUpper |= Character.isUpperCase(c) || Character.isTitleCase(c);
            hasLower |= Character.isLowerCase(c);
            i += Character.charCount(c);
         }
         if (hasUpper && hasLower) mixed++;
         else if (hasUpper) upper++;
         else if (hasLower) lower++;
      }
      var parts = new ArrayList<String>();
      if (upper > 0) parts.add(upper + " uppercase");
      if (lower > 0) parts.add(lower + " lowercase");
      if (mixed > 0) parts.add(mixed + " mixed case");
      if (parts.isEmpty()) return "";
      if (skipped > 0) parts.add(skipped + " long, not checked");
      return "Examples: " + String.join(", ", parts);
   }

   /** Splits an examples result into its case summary (may be empty) and the value lines. */
   static String[] summaryAndValues(String result) {
      if (result.isEmpty() || result.charAt(0) != SUMMARY) return new String[]{"", result};
      int end = result.indexOf('\n');
      return end < 0 ? new String[]{result.substring(1), ""} : new String[]{result.substring(1, end), result.substring(end + 1)};
   }

   private static String safeCatalog(DatabaseMetaData md) throws SQLException {
      try { return md.getConnection().getCatalog(); } catch (SQLException | AbstractMethodError e) { return null; }
   }
   private static String safeSchema(DatabaseMetaData md) throws SQLException {
      try { return md.getConnection().getSchema(); } catch (SQLException | AbstractMethodError e) { return null; }
   }
   private static String identifier(DatabaseMetaData md, SqlCompletionContext.Name name) throws SQLException {
      if (name.quoted()) return name.text();
      if (md.storesLowerCaseIdentifiers()) return name.text().toLowerCase(Locale.ROOT);
      if (md.storesUpperCaseIdentifiers()) return name.text().toUpperCase(Locale.ROOT);
      return name.text();
   }
   private static String quoted(String quote, String name) { return quote + name.replace(quote, quote + quote) + quote; }
   private static String message(Exception e) { String m = e.getMessage(); return m == null ? e.getClass().getSimpleName() : m.replace('\n', ' '); }
   void release(DBCExecutionContext context) {
      synchronized (pendingInfo) {
         pendingInfo.entrySet().removeIf(entry -> {
            if (entry.getKey().context() != context) return false;
            wanted.remove(entry.getValue());
            return true;
         });
         infos.keySet().removeIf(key -> key.context() == context);
         facts.keySet().removeIf(key -> key.context() == context);
         columns.keySet().removeIf(key -> key.context() == context);
         examples.keySet().removeIf(key -> key.context() == context);
      }
   }

   public void close() {
      worker.shutdownNow();
      synchronized (pendingInfo) {
         pendingInfo.clear();
         wanted.clear();
         infos.clear();
         facts.clear();
         columns.clear();
         examples.clear();
      }
   }
}
