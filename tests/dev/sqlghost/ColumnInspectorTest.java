package dev.sqlghost;

import java.sql.*;

public class ColumnInspectorTest {
   private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
   private static void test(Connection db) throws Exception {
      try (Statement s = db.createStatement()) {
         s.execute("CREATE TABLE sg_column_demo (code VARCHAR(20) NOT NULL, n INTEGER)");
         s.execute("INSERT INTO sg_column_demo VALUES ('UPPER', 1), ('lower', 2), ('MiXeD', 3)");
         String relationStart = "SELECT * FROM ";
         var tableTarget = SqlCompletionContext.analyze(relationStart, relationStart.length(), false).target();
         check(tableTarget != null && tableTarget.tableSearch(), "Table completion starts after FROM");
         String schema = db.getMetaData().supportsSchemasInTableDefinitions() ? db.getSchema() : null;
         check(JdbcNames.read(db.getMetaData(), db.getCatalog(), schema, tableTarget, "").contains("sg_column_demo"),
            "Empty-prefix metadata lookup should include tables");
         var relation = new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("sg_column_demo", false));
         var ref = new ColumnInspector.Ref(relation, "code");
         var info = ColumnInspector.read(db.getMetaData(), ref);
         DatabaseMetaData actualMetadata = db.getMetaData();
         Connection noSchema = (Connection) java.lang.reflect.Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
            if (method.getName().equals("getSchema")) throw new SQLFeatureNotSupportedException("getSchema");
            try { return method.invoke(db, args); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
         });
         DatabaseMetaData noSchemaMetadata = (DatabaseMetaData) java.lang.reflect.Proxy.newProxyInstance(DatabaseMetaData.class.getClassLoader(), new Class<?>[]{DatabaseMetaData.class}, (proxy, method, args) -> {
            if (method.getName().equals("getConnection")) return noSchema;
            try { return method.invoke(actualMetadata, args); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
         });
         check(ColumnInspector.read(noSchemaMetadata, ref).text().contains("code"), "Driver without getSchema support");
         check(info.text().lines().anyMatch(line -> line.startsWith("Column: ") && line.endsWith("sg_column_demo.code"))
            && info.text().contains("NULL: No") && !info.text().contains("Description: "), "Details: " + info.text());
         for (int i = 0; i < 8; i++) s.execute("INSERT INTO sg_column_demo VALUES ('EXTRA', 4)");
         String samples = ColumnInspector.sample(db.getMetaData(), ref, info.type());
         check(samples.contains("UPPER") && samples.contains("lower") && samples.contains("MiXeD"), "Examples preserve case: " + samples);
         var split = ColumnInspector.summaryAndValues(samples);
         check(split[0].startsWith("Examples: ") && split[0].contains("mixed case"), "Case summary (#11): " + split[0]);
         check(split[1].split("\\n", -1).length <= 5, "At most five rows: " + samples);
         s.execute("CREATE TABLE sg_parent_demo (id INTEGER PRIMARY KEY, name TEXT)");
         s.execute("CREATE TABLE sg_child_demo (id INTEGER, parent_id INTEGER REFERENCES sg_parent_demo(id), note TEXT, PRIMARY KEY (id))");
         s.execute("CREATE VIEW sg_view_demo AS SELECT id FROM sg_parent_demo");
         var table = ColumnInspector.read(db.getMetaData(), new ColumnInspector.Ref(
            new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("SG_CHILD_DEMO", false)), null));
         check(table.text().lines().anyMatch(line -> line.startsWith("Table: ") && line.endsWith("sg_child_demo"))
            && table.text().contains("Columns: 3") && table.text().contains("Primary key columns: id")
            && table.text().contains("References: sg_parent_demo") && table.typeName().equalsIgnoreCase("TABLE"), "Table details: " + table.text());
         // #178: a list row reads the table itself only; getColumns would repeat the driver's table statement.
         var calls = new java.util.ArrayList<String>();
         DatabaseMetaData counted = (DatabaseMetaData) java.lang.reflect.Proxy.newProxyInstance(DatabaseMetaData.class.getClassLoader(), new Class<?>[]{DatabaseMetaData.class}, (proxy, method, args) -> {
            if (java.util.Set.of("getTables", "getColumns", "getPrimaryKeys", "getImportedKeys").contains(method.getName())) calls.add(method.getName());
            try { return method.invoke(actualMetadata, args); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
         });
         var label = ColumnInspector.readTable(counted, new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("sg_child_demo", false)), false);
         check(calls.equals(java.util.List.of("getTables")) && label.typeName().equalsIgnoreCase("TABLE"), "Row label lookup: " + calls + " " + label.typeName());
         // A list's table rows are labelled by one getTables, each from its own row (type included).
         calls.clear();
         var labelContext = proxy(org.jkiss.dbeaver.model.exec.DBCExecutionContext.class, m -> m.equals("isConnected") ? true : null);
         var rowRefs = java.util.List.of("sg_child_demo", "sg_parent_demo", "sg_view_demo", "sg_missing_demo").stream()
            .map(name -> new ColumnInspector.Ref(new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name(name, false)), null)).toList();
         try (var batch = new ColumnInspector()) {
            batch.readLabels(labelContext, counted, rowRefs, 0);
            check(calls.equals(java.util.List.of("getTables")), "One request for the list's labels: " + calls);
         }
         try (var batch = new ColumnInspector()) {
            batch.readLabels(labelContext, counted, rowRefs, 0);
            var infos = new java.util.ArrayList<ColumnInspector.Info>();
            for (var rr : rowRefs) {
               var field = ColumnInspector.class.getDeclaredField("infos");
               field.setAccessible(true);
               ((java.util.Map<?, ?>) field.get(batch)).forEach((key, cached) -> {
                  if (key.toString().contains(rr.relation().table().text())) infos.add(((ColumnInspector.CachedInfo) cached).info());
               });
            }
            check(infos.size() == 3 && infos.get(0).typeName().equalsIgnoreCase("TABLE") && infos.get(2).typeName().equalsIgnoreCase("VIEW"),
               "Row labels: " + infos);
         }
         // #103: one table's keys and indexes are read once and rendered per column, exactly as a direct read does.
         s.execute("CREATE INDEX sg_child_note_demo ON sg_child_demo (note, parent_id)");
         var loads = new java.util.HashMap<String, Integer>();
         var shared = new java.util.HashMap<String, ColumnInspector.TableFacts>();
         ColumnInspector.FactsSource memo = (md, catalog, schemaName, name, found) -> {
            loads.merge(found, 1, Integer::sum);
            return shared.computeIfAbsent(found, ignored -> ColumnInspector.tableFacts(md, catalog, schemaName, name, found));
         };
         var child = new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("sg_child_demo", false));
         for (String column : new String[] {"id", "parent_id", "note"}) {
            var direct = ColumnInspector.read(db.getMetaData(), new ColumnInspector.Ref(child, column));
            var cached = ColumnInspector.read(db.getMetaData(), new ColumnInspector.Ref(child, column), memo);
            check(direct.text().equals(cached.text()), "Shared table facts render like a direct read: " + direct.text() + " vs " + cached.text());
         }
         check(shared.size() == 1 && loads.values().stream().allMatch(n -> n == 3), "Facts requested per column, loaded per table: " + loads);
         var parentDetails = ColumnInspector.read(db.getMetaData(), new ColumnInspector.Ref(child, "parent_id"), memo).text();
         check(parentDetails.contains("Foreign key → sg_parent_demo") && parentDetails.contains("Index sg_child_note_demo (position 2 of 2)"),
            "Key and index lines from shared facts: " + parentDetails);
         check(ColumnInspector.read(db.getMetaData(), new ColumnInspector.Ref(child, "id"), memo).text().contains("Primary key"), "Primary key from shared facts");
         var view = ColumnInspector.read(db.getMetaData(), new ColumnInspector.Ref(
            new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("sg_view_demo", false)), null));
         check(view.typeName().equalsIgnoreCase("VIEW") && view.text().contains("Columns: 1"), "View details: " + view.text());
         var missing = ColumnInspector.read(db.getMetaData(), new ColumnInspector.Ref(
            new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("sg_missing_demo", false)), null));
         check(missing.text().startsWith("No metadata available"), "Unknown relations are not invented: " + missing.text());
         s.execute("DROP VIEW sg_view_demo");
         s.execute("DROP TABLE sg_child_demo");
         s.execute("DROP TABLE sg_parent_demo");
         s.execute("DROP TABLE sg_column_demo");
      }
   }
   private static void testSchemas(Connection db) throws Exception {
      String id = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 10);
      String first = "sg_a_" + id, second = "sg_b_" + id;
      try (Statement s = db.createStatement()) {
         s.execute("CREATE SCHEMA " + first);
         try {
            s.execute("CREATE SCHEMA " + second);
            s.execute("CREATE TABLE " + first + ".orders (status VARCHAR(30))");
            s.execute("CREATE TABLE " + second + ".orders (status INTEGER)");
            s.execute("CREATE TABLE " + first + ".\"Orders\" (\"Status\" BIGINT)");
            s.execute("COMMENT ON COLUMN " + first + ".orders.status IS 'first schema description'");
            s.execute("INSERT INTO " + first + ".orders VALUES ('ACTIVE')");
            s.execute("INSERT INTO " + second + ".orders VALUES (42)");
            var left = new SqlCompletionContext.Relation(null, new SqlCompletionContext.Name(first, false), new SqlCompletionContext.Name("orders", false));
            var right = new SqlCompletionContext.Relation(null, new SqlCompletionContext.Name(second, false), new SqlCompletionContext.Name("orders", false));
            var leftRef = new ColumnInspector.Ref(left, "status");
            var rightRef = new ColumnInspector.Ref(right, "status");
            var l = ColumnInspector.read(db.getMetaData(), leftRef);
            var r = ColumnInspector.read(db.getMetaData(), rightRef);
            check(l.text().lines().anyMatch(line -> line.startsWith("Column: ") && line.endsWith(first + ".orders.status"))
               && l.text().contains("Description: first schema description"), "First schema: " + l.text());
            check(r.text().contains(second + ".orders") && !r.text().contains("first schema description"), "Second schema: " + r.text());
            var active = ColumnInspector.summaryAndValues(ColumnInspector.sample(db.getMetaData(), leftRef, l.type()));
            check(active[1].equals("ACTIVE") && active[0].equals("Examples: 1 uppercase"), "First schema values: " + java.util.List.of(active));
            check(ColumnInspector.sample(db.getMetaData(), rightRef, r.type()).equals("42"), "Second schema values, numbers have no summary");
            var quoted = new SqlCompletionContext.Relation(null, new SqlCompletionContext.Name(first, false), new SqlCompletionContext.Name("Orders", true));
            var quotedInfo = ColumnInspector.read(db.getMetaData(), new ColumnInspector.Ref(quoted, "Status"));
            check(quotedInfo.type() == Types.BIGINT, "Quoted identifiers must match case: " + quotedInfo.text());
         } finally {
            try { s.execute("DROP SCHEMA IF EXISTS " + second + " CASCADE"); }
            finally { s.execute("DROP SCHEMA IF EXISTS " + first + " CASCADE"); }
         }
      }
   }
   private static void testCancellation(Connection db) throws Exception {
      var request = new ColumnInspector.SampleRequest();
      var started = new java.util.concurrent.CountDownLatch(1);
      var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
      try (Statement statement = db.createStatement()) {
         var result = pool.submit(() -> {
            request.attach(statement);
            started.countDown();
            try { statement.executeQuery("SELECT pg_sleep(15)"); return false; }
            catch (SQLException expected) { return true; }
         });
         check(started.await(5, java.util.concurrent.TimeUnit.SECONDS), "Query did not start");
         Thread.sleep(300);
         request.cancel();
         check(result.get(5, java.util.concurrent.TimeUnit.SECONDS), "Cancellation should interrupt query");
      } finally { pool.shutdownNow(); }
   }
   /** Issue #11: letter case observed in loaded examples, from the original values only. */
   static void caseSummary() {
      var cs = (java.util.function.Function<java.util.List<String>, String>) values -> ColumnInspector.caseSummary(values, 512);
      check(cs.apply(java.util.Arrays.asList("DE", "FR", "us", null)).equals("Examples: 2 uppercase, 1 lowercase"), "owner example");
      check(cs.apply(java.util.List.of("Germany", "france")).equals("Examples: 1 lowercase, 1 mixed case"), "mixed-case string");
      check(cs.apply(java.util.List.of("ÄRGER", "straße", "Ǆemal")).equals("Examples: 1 uppercase, 1 lowercase, 1 mixed case"), "Unicode and title case");
      check(cs.apply(java.util.List.of("ВЕРХ", "низ")).equals("Examples: 1 uppercase, 1 lowercase"), "Cyrillic");
      check(cs.apply(java.util.List.of("123", "", "北京", "-")).isEmpty(), "no cased letters, no summary");
      check(cs.apply(java.util.Arrays.asList((String) null)).isEmpty(), "NULL only, no summary");
      check(cs.apply(java.util.List.of("A1-B2", "x".repeat(512))).equals("Examples: 1 uppercase, 1 long, not checked"), "possibly truncated values are not classified");
      check(cs.apply(java.util.List.of("x".repeat(600))).isEmpty(), "only truncated values, no summary");
      check(ColumnInspector.summaryAndValues("ACTIVE")[1].equals("ACTIVE") && ColumnInspector.summaryAndValues("ACTIVE")[0].isEmpty(), "no marker");
      var split = ColumnInspector.summaryAndValues(ColumnInspector.SUMMARY + "Examples: 1 uppercase\nDE");
      check(split[0].equals("Examples: 1 uppercase") && split[1].equals("DE"), "marker split");
   }

   private static String details(Connection db, String table, String column) throws SQLException {
      return ColumnInspector.read(db.getMetaData(), new ColumnInspector.Ref(
         new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name(table, false)), column)).text();
   }

   private static java.util.List<String> indexLines(String text) {
      return text.lines().filter(line -> line.startsWith("Index ")).toList();
   }

   /** #32: index evidence per column; never inferred from a foreign key, never "unindexed" from missing metadata. */
   private static void indexes(Connection db) throws Exception {
      try (Statement s = db.createStatement()) {
         s.execute("CREATE TABLE customers (id INTEGER PRIMARY KEY, email TEXT, region TEXT)");
         s.execute("CREATE UNIQUE INDEX customers_email ON customers (email)");
         s.execute("CREATE TABLE orders (id INTEGER PRIMARY KEY, customer_id INTEGER REFERENCES customers(id), "
            + "billing_id INTEGER REFERENCES customers(id), created_at TEXT, status TEXT, note TEXT)");
         s.execute("CREATE INDEX orders_customer_created ON orders (customer_id, created_at)");
         s.execute("CREATE INDEX orders_open ON orders (status) WHERE status <> 'closed'");
         s.execute("CREATE INDEX orders_lower_note ON orders (lower(note), created_at)");
      }
      var customer = indexLines(details(db, "orders", "customer_id"));
      check(customer.equals(java.util.List.of("Index orders_customer_created (leading of 2)")), "composite leading: " + customer);
      var created = indexLines(details(db, "orders", "created_at"));
      check(created.equals(java.util.List.of("Index orders_customer_created (position 2 of 2)",
         "Index orders_lower_note (position 2 of 2, contains expressions)")), "second position and expression: " + created);
      check(indexLines(details(db, "customers", "email")).equals(java.util.List.of("Index customers_email (single column, unique)")), "unique");
      var status = indexLines(details(db, "orders", "status"));
      check(status.equals(java.util.List.of("Index orders_open (single column, partial: applies only where its condition holds)")), "partial: " + status);
      // An FK without a referencing index shows the FK only; an unindexed column shows nothing rather than "unindexed".
      String billing = details(db, "orders", "billing_id");
      check(billing.contains("Foreign key → customers.id") && indexLines(billing).isEmpty() && !billing.toLowerCase().contains("unindexed")
         && !billing.toLowerCase().contains("no index"), "FK without index: " + billing);
      check(indexLines(details(db, "customers", "region")).isEmpty(), "unindexed column");
      // #30: an unquoted column typed in another case resolves by the identifier rules; a quoted one stays exact.
      var orders = new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("orders", false));
      var folded = ColumnInspector.read(db.getMetaData(), new ColumnInspector.Ref(orders, "CREATED_AT", true));
      check(folded.text().contains("orders.created_at") && folded.text().contains("Index orders_customer_created"), "folded: " + folded.text());
      check(ColumnInspector.read(db.getMetaData(), new ColumnInspector.Ref(orders, "CREATED_AT", false)).text().startsWith("No metadata"),
         "quoted name stays exact");
      String typed = "SELECT * FROM orders o WHERE o.CREATED_AT >= ";
      var compared = LiteralValues.comparedColumn(typed, typed.length());
      check(compared != null && compared.foldable() && compared.column().equals("CREATED_AT"), "unquoted comparison is foldable: " + compared);
      String quotedTyped = "SELECT * FROM orders o WHERE o.\"CREATED_AT\" >= ";
      check(!LiteralValues.comparedColumn(quotedTyped, quotedTyped.length()).foldable(), "quoted comparison is exact");
      // A driver that fails getIndexInfo keeps the remaining details.
      DatabaseMetaData actual = db.getMetaData();
      DatabaseMetaData failing = (DatabaseMetaData) java.lang.reflect.Proxy.newProxyInstance(DatabaseMetaData.class.getClassLoader(),
         new Class<?>[]{DatabaseMetaData.class}, (proxy, method, args) -> {
            if (method.getName().equals("getIndexInfo")) throw new SQLException("permission denied");
            try { return method.invoke(actual, args); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
         });
      String denied = ColumnInspector.read(failing, new ColumnInspector.Ref(
         new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("orders", false)), "customer_id")).text();
      check(denied.contains("Foreign key → customers.id") && indexLines(denied).isEmpty(), "missing privilege: " + denied);
   }

   /** #140: only plain declared columns are claimed as partition key parts; SQLite has no partitioning. */
   private static void partitions(Connection db) throws Exception {
      check(ColumnInspector.partitionColumns("`region`, dt").equals(java.util.List.of("region", "dt")), "declared columns");
      check(ColumnInspector.partitionColumns("to_days(`d`)").equals(java.util.Collections.singletonList(null)), "expression");
      check(ColumnInspector.partitionColumns("").isEmpty(), "unpartitioned");
      check(ColumnInspector.partitionKey(db.getMetaData(), null, null, "orders").isEmpty(), "SQLite");
      var text = new StringBuilder();
      ColumnInspector.appendPartitionKey(new ColumnInspector.TableFacts(null, null, null, java.util.Arrays.asList(null, "dt")), "DT", text);
      check(text.toString().equals("\nPartition key (position 2 of 2)"), text.toString());
   }

   /** #103: a table record with a failed section is retried after 30 s; a complete one is kept for 10 minutes. */
   private static void factsRecovery() {
      var cache = new java.util.HashMap<ColumnInspector.FactsKey, ColumnInspector.CachedFacts>();
      var key = new ColumnInspector.FactsKey(null, null, "c", "s", "t", "t");
      long[] now = {1};
      int[] loads = {0};
      java.util.function.Supplier<ColumnInspector.TableFacts> flaky = () ->
         new ColumnInspector.TableFacts(java.util.List.of("id"), java.util.List.of(), ++loads[0] == 1 ? null : java.util.List.of());
      java.util.function.LongSupplier clock = () -> now[0];
      ColumnInspector.sharedFacts(cache, key, clock, flaky);
      now[0] += java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
      check(ColumnInspector.sharedFacts(cache, key, clock, flaky).indexes() == null && loads[0] == 1, "No retry inside the 30 s backoff");
      now[0] += java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
      check(ColumnInspector.sharedFacts(cache, key, clock, flaky).indexes() != null && loads[0] == 2, "Failed section recovers after the backoff");
      now[0] += java.util.concurrent.TimeUnit.MINUTES.toNanos(9);
      ColumnInspector.sharedFacts(cache, key, clock, flaky);
      check(loads[0] == 2, "A complete record is not reloaded within 10 minutes");
   }
   /** #103 (Codex P1): a rendered info built from incomplete facts expires after 30 s, a complete one after 10 minutes. */
   private static void infoExpiry() {
      var info = new ColumnInspector.Info("x", 0);
      long s = java.util.concurrent.TimeUnit.SECONDS.toNanos(1);
      var partial = new ColumnInspector.CachedInfo(0, info, false);
      var full = new ColumnInspector.CachedInfo(0, info, true);
      check(ColumnInspector.fresh(partial, 29 * s) == info && ColumnInspector.fresh(partial, 31 * s) == null, "Incomplete info expires at 30 s");
      check(ColumnInspector.fresh(full, 31 * s) == info && ColumnInspector.fresh(full, 601 * s) == null, "Complete info lives 10 minutes");
   }
   private static <T> T proxy(Class<T> type, java.util.function.Function<String, Object> answer) {
      return type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) ->
         method.getName().equals("equals") ? self == args[0] : method.getName().equals("hashCode") ? System.identityHashCode(self)
            : answer.apply(method.getName())));
   }
   /** #176: what was read before a DDL statement is not shown after it; other datasources keep theirs. */
   private static void ddlInvalidates() throws Exception {
      var container = proxy(org.jkiss.dbeaver.model.DBPDataSourceContainer.class, m -> m.equals("getId") ? "db" : null);
      var source = proxy(org.jkiss.dbeaver.model.DBPDataSource.class, m -> m.equals("getContainer") ? container : null);
      var session = proxy(org.jkiss.dbeaver.model.exec.DBCSession.class, m -> null);
      var context = proxy(org.jkiss.dbeaver.model.exec.DBCExecutionContext.class, m -> switch (m) {
         case "isConnected" -> true;
         case "getDataSource" -> source;
         case "openSession" -> session;
         default -> null;
      });
      var ref = new ColumnInspector.Ref(new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("t", false)), "c");
      try (var inspector = new ColumnInspector()) {
         var done = new java.util.concurrent.CountDownLatch(1);
         inspector.inspect(context, ref, info -> done.countDown());
         check(done.await(5, java.util.concurrent.TimeUnit.SECONDS) && inspector.cachedInfo(context, ref) != null, "Result is cached");
         inspector.invalidate("other");
         check(inspector.cachedInfo(context, ref) != null, "Another datasource's DDL keeps the cache");
         inspector.invalidate("db");
         check(inspector.cachedInfo(context, ref) == null, "DDL on this datasource drops the cache");
      }
   }
   public static void main(String[] args) throws Exception {
      ddlInvalidates();
      caseSummary();
      factsRecovery();
      infoExpiry();
      try (var db = DriverManager.getConnection("jdbc:sqlite::memory:")) { test(db); }
      try (var db = DriverManager.getConnection("jdbc:sqlite::memory:")) { indexes(db); partitions(db); }
      if (args.length > 0) try (var db = DriverManager.getConnection(args[0], "agent", "")) { test(db); testSchemas(db); testCancellation(db); }
      System.out.println("Column details and examples passed");
   }
}
