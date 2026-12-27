package dev.sqlghost;

import java.lang.reflect.Proxy;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** #152: local-first metadata against a delayed and an unavailable datasource, and profile transitions. */
public class MetadataEngineTest {
   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static long ms(long value) {
      return Duration.ofMillis(value).toNanos();
   }

   private static void await(CountDownLatch latch) throws InterruptedException {
      check(latch.await(10, TimeUnit.SECONDS), "timed out");
   }

   /** A case-keeping driver with case-sensitive LIKE (StarRocks); {@code delay} < 0: unavailable. */
   private static DatabaseMetaData server(long delay, String... tables) {
      return (DatabaseMetaData) Proxy.newProxyInstance(MetadataEngineTest.class.getClassLoader(), new Class<?>[] {DatabaseMetaData.class},
         (proxy, method, args) -> switch (method.getName()) {
            case "getDatabaseProductName" -> "Fake";
            case "getSearchStringEscape" -> "\\";
            case "getIdentifierQuoteString" -> "`";
            case "supportsSchemasInTableDefinitions", "supportsCatalogsInTableDefinitions",
                 "storesUpperCaseIdentifiers", "storesLowerCaseIdentifiers" -> false;
            case "getTables" -> {
               if (delay < 0) throw new SQLException("unavailable");
               Thread.sleep(delay);
               String like = ((String) args[2]).replace("\\", "").replace("%", ".*");
               yield rows(java.util.Arrays.stream(tables).filter(name -> name.matches(like)).toList());
            }
            default -> throw new UnsupportedOperationException(method.getName());
         });
   }

   private static ResultSet rows(List<String> names) {
      var index = new int[] {-1};
      return (ResultSet) Proxy.newProxyInstance(MetadataEngineTest.class.getClassLoader(), new Class<?>[] {ResultSet.class},
         (proxy, method, args) -> switch (method.getName()) {
            case "next" -> ++index[0] < names.size();
            case "getString" -> "TABLE_NAME".equals(args[0]) ? names.get(index[0]) : null;
            default -> null;
         });
   }

   private static SqlCompletionContext.Target tables(String prefix) {
      return new SqlCompletionContext.Target(null, null, prefix, null);
   }

   private static void load(MetadataSuggestions metadata, String connection, String bucket, DatabaseMetaData server, CountDownLatch done) {
      metadata.cache.requestResult(new MetadataSuggestions.Lookup(connection, 1, null, null, null, null, bucket, false),
         () -> JdbcNames.load(server, null, null, tables(bucket), bucket), done::countDown);
   }

   public static void main(String[] args) throws Exception {
      releaseDropsColumns();
      newScriptSharesMetadata();
      wholeListing();
      bigSchemaTyping();
      failedRefreshKeepsList();
      slowNetworkSessions();
      savedListsSurvive();
      savedColumns();
      mixedCasePrefix();
      savedBetweenSessions();
      localFirst();
      queue();
      superseded();
      optionalWork();
      columnReads();
      profile();
      starParts();
      System.out.println("Local-first metadata engine scenarios passed; requests " + JdbcNames.requests());
   }

   /** A derived table of `*` plus explicit columns offers the columns of every part, once each. */
   private static void starParts() throws Exception {
      try (var metadata = new MetadataSuggestions()) {
         var table = new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("users", false));
         var alias = new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("s", false));
         var parts = List.of(new SqlCompletionContext.Source("u", table, List.of("id", "name")),
            new SqlCompletionContext.Source("o", table, List.of("id", "total")),
            new SqlCompletionContext.Source("s", alias, List.of("x")));
         var found = metadata.find("ds", null, new SqlCompletionContext.Target(table, null, "", null, parts), null, null);
         check(found.names().equals(List.of("id", "name", "total", "x")) && found.complete() && found.loadIfNeeded() == null,
            "parts: " + found);
      }
   }

   private static void mixedCasePrefix() throws Exception {
      try (var metadata = new MetadataSuggestions()) {
         var scope = new MetadataSuggestions.Scope("ds", 1, null, null);
         var driver = server(0, "payment", "PAYROLL");
         var first = new CountDownLatch(1);
         load(metadata, "ds", "p", driver, first);
         await(first);
         var hints = metadata.cached(scope, tables("PA"));
         check(!hints.complete() && hints.names().contains("payment"), "p cannot prove all PA spellings: " + hints);
         var next = new CountDownLatch(1);
         metadata.cache.requestResult(new MetadataSuggestions.Lookup("ds", 1, null, null, null, null, "pa", false),
            () -> JdbcNames.load(driver, null, null, tables("PA"), "pa"), next::countDown);
         await(next);
         check(metadata.cached(scope, tables("PA")).names().stream().anyMatch(n -> n.contains("PAYROLL")),
            "upper-case match hidden by a shorter prefix");
      }
   }

   private static void localFirst() throws Exception {
      try (var metadata = new MetadataSuggestions()) {
         var scope = new MetadataSuggestions.Scope("ds", 1, null, null);
         var warm = new CountDownLatch(1);
         load(metadata, "ds", "pa", server(0, "payment", "pay_item"), warm);
         await(warm);
         for (long delay : new long[] {300, 1000, 3000, -1}) {
            var done = new CountDownLatch(1);
            load(metadata, "ds", "paym" + delay, server(delay), done);
            long start = System.nanoTime();
            var names = metadata.cached(scope, tables("paym")).names();
            check(System.nanoTime() - start < ms(100), "local answer waited for the server at " + delay);
            check(names.contains("payment"), "local names lost while a lookup is pending: " + names);
            check(!metadata.cached(scope, tables("zz")).complete(), "unknown must not read as absent");
            await(done);
         }
         // A failed lookup of the typed text keeps what other lookups verified.
         var failed = new CountDownLatch(1);
         load(metadata, "ds", "pay_", server(-1), failed);
         await(failed);
         check(metadata.cached(scope, tables("pay_")).names().contains("pay_item"), "failure cleared verified names");
         check(metadata.cached(new MetadataSuggestions.Scope("other", 1, null, null), tables("pa")).names().isEmpty()
               && metadata.cached(new MetadataSuggestions.Scope("ds", 2, null, null), tables("pa")).names().isEmpty()
               && metadata.cached(new MetadataSuggestions.Scope("ds", 1, null, "s2"), tables("pa")).names().isEmpty(),
            "names crossed a scope");
         // A complete listing answers any search of the scope.
         var listed = new CountDownLatch(1);
         load(metadata, "ds", "", server(0, "payment", "refund"), listed);
         await(listed);
         var result = metadata.cached(scope, tables("ref"));
         check(result.names().equals(List.of("refund")) && result.complete() && result.loadIfNeeded() == null, "listing: " + result);
         // Another datasource does not wait behind a hung one.
         var hung = new CountDownLatch(1);
         load(metadata, "hung", "a", server(3000), hung);
         var other = new CountDownLatch(1);
         load(metadata, "ds2", "a", server(0), other);
         check(other.await(1, TimeUnit.SECONDS), "a slow datasource delayed another");
         await(hung);
         check(JdbcNames.requests().get("otherCase") > 0 && JdbcNames.requests().get("tables") > JdbcNames.requests().get("otherCase"),
            "request accounting: " + JdbcNames.requests());
      }
   }

   private static void queue() throws Exception {
      var clock = new AtomicLong();
      var order = new java.util.concurrent.CopyOnWriteArrayList<String>();
      try (var cache = new CompletionCache<String>(16, 3, clock::get)) {
         var running = new CountDownLatch(1);
         var release = new CountDownLatch(1);
         cache.request("running", () -> {
            running.countDown();
            await(release);
            return List.of();
         }, () -> {});
         await(running);
         java.util.function.BiConsumer<String, Boolean> ask = (key, speculative) -> cache.requestResult(key, () -> {
            order.add(key);
            return new CompletionCache.Loaded(List.of(), true);
         }, () -> {}, speculative);
         ask.accept("old", false);
         ask.accept("listing", false);
         ask.accept("fragment", true);
         ask.accept("newest", false); // full: the tail (speculative) goes, never the newest
         ask.accept("listing", false); // asked again: first
         release.countDown();
         for (int i = 0; i < 200 && order.size() < 3; i++) Thread.sleep(10);
         check(order.equals(List.of("listing", "newest", "old")), "order: " + order);

         var blocked = new CountDownLatch(1);
         var go = new CountDownLatch(1);
         cache.request("blocker", () -> {
            blocked.countDown();
            await(go);
            return List.of();
         }, () -> {});
         await(blocked);
         ask.accept("expired", false);
         clock.addAndGet(CompletionCache.QUEUE_DEADLINE);
         go.countDown();
         for (int i = 0; i < 200 && cache.stats().pending() > 0; i++) Thread.sleep(10);
         check(!order.contains("expired") && cache.needsRefresh("expired"), "a lookup past its deadline was sent");
      }
   }

   /** #162: the other-case request gives way to a newer lookup and is asked again later. */
   private static void superseded() throws Exception {
      try (var cache = new CompletionCache<String>(8, 4, System::nanoTime)) {
         var done = new CountDownLatch(2);
         var started = new CountDownLatch(1);
         var queued = new CountDownLatch(1);
         long before = JdbcNames.requests().getOrDefault("otherCase", 0L);
         cache.requestResult("zz", () -> {
            started.countDown();
            await(queued);
            return JdbcNames.load(server(0), null, null, tables("zz"), "zz");
         }, done::countDown);
         await(started);
         cache.request("next", () -> List.of(), done::countDown);
         queued.countDown();
         await(done);
         check(JdbcNames.requests().getOrDefault("otherCase", 0L) == before, "other case sent ahead of the newer lookup");
         check(cache.needsRefresh("zz") && !cache.snapshot("zz").complete(), "a partial answer must be asked again");
      }
   }

   /** #162: optional server work (the index identity check) never gets ahead of the lookup at the caret. */
   private static void optionalWork() throws Exception {
      try (var cache = new CompletionCache<String>(8, 4, System::nanoTime)) {
         var order = new java.util.concurrent.CopyOnWriteArrayList<String>();
         var done = new CountDownLatch(3);
         cache.request("first", () -> {
            cache.whenIdle("", 100, () -> {
               order.add("identity");
               done.countDown();
            });
            Thread.sleep(300); // 300 ms per reply
            order.add("first");
            return List.of();
         }, done::countDown);
         cache.request("caret", () -> {
            order.add("caret");
            return List.of();
         }, done::countDown);
         await(done);
         check(order.equals(List.of("first", "caret", "identity")), "order: " + order);
      }
   }

   /** #162: inspecting several columns of one table reads its columns once. */
   private static void columnReads() throws Exception {
      var asked = new java.util.ArrayList<Object>();
      var md = (DatabaseMetaData) Proxy.newProxyInstance(MetadataEngineTest.class.getClassLoader(), new Class<?>[] {DatabaseMetaData.class},
         (proxy, method, args) -> switch (method.getName()) {
            case "getSearchStringEscape" -> "\\";
            case "getColumns" -> {
               asked.add(args[3]);
               String[] columns = args[3] == null ? new String[] {"id", "name"} : new String[] {"added"};
               var index = new int[] {-1};
               yield Proxy.newProxyInstance(MetadataEngineTest.class.getClassLoader(), new Class<?>[] {ResultSet.class},
                  (rows, call, values) -> switch (call.getName()) {
                     case "next" -> ++index[0] < columns.length;
                     case "getString" -> "COLUMN_NAME".equals(values[0]) ? columns[index[0]] : null;
                     default -> null;
                  });
            }
            default -> null;
         });
      var cache = new java.util.HashMap<ColumnInspector.FactsKey, ColumnInspector.CachedColumns>();
      var key = new ColumnInspector.FactsKey(null, null, "c", null, "t", null);
      for (String column : new String[] {"id", "name", "id"}) ColumnInspector.sharedColumns(cache, key, () -> 0, md, column);
      check(asked.equals(java.util.Collections.singletonList(null)), "column requests: " + asked);
      ColumnInspector.sharedColumns(cache, key, () -> 0, md, "added");
      check(asked.size() == 2 && "added".equals(asked.get(1)), "a column added later is asked for: " + asked);
   }

   private static org.jkiss.dbeaver.model.exec.DBCExecutionContext context(long id, Object[] owner) {
      return (org.jkiss.dbeaver.model.exec.DBCExecutionContext) Proxy.newProxyInstance(MetadataEngineTest.class.getClassLoader(),
         new Class<?>[] {org.jkiss.dbeaver.model.exec.DBCExecutionContext.class}, (proxy, method, args) -> switch (method.getName()) {
            case "getContextId" -> id;
            case "isConnected" -> true;
            case "getOwnerInstance" -> owner[0];
            case "hashCode" -> (int) id;
            case "equals" -> proxy == args[0];
            default -> null;
         });
   }

   /** Names a datasource answered are saved, come back as stale entries in a new session, and are forgotten on a structure change. */
   private static void savedBetweenSessions() throws Exception {
      var dir = java.nio.file.Files.createTempDirectory("sqlghost-lookups");
      var scope = new MetadataSuggestions.Scope("ds", 7, null, null);
      try (var first = new MetadataSuggestions()) {
         first.store = new LookupStore(dir);
         var done = new CountDownLatch(1);
         first.cache.requestResult(new MetadataSuggestions.Lookup("ds", 7, null, null, null, null, "pa", false),
            () -> JdbcNames.load(server(0, "payment", "pay_item"), null, null, tables("pa"), "pa"), done::countDown);
         await(done);
         first.contextClosed("ds", 42);
         check(first.cached(scope, tables("pa")).names().contains("payment"), "closing a script evicted the shared lookup");
         first.contextClosed("ds", 7);
         var anotherScript = new MetadataSuggestions.Scope("ds", 81, null, null);
         check(first.cached(anotherScript, tables("pa")).saved().contains("payment"), "another script started empty");
         first.store.put("ds", new LookupStore.Entry(null, null, null, false, "zz", List.of()));
         first.store.close();
      }
      try (var second = new MetadataSuggestions()) {
         second.store = new LookupStore(dir);
         scope = new MetadataSuggestions.Scope("ds", 903, null, null);
         second.preload("ds");
         check(second.cached(new MetadataSuggestions.Scope("other", 9, null, null), tables("pa")).names().isEmpty(),
            "names crossed a datasource");
         for (int wait = 0; wait < 200 && second.cached(scope, tables("pa")).saved().isEmpty(); wait++) Thread.sleep(25);
         var names = second.cached(scope, tables("pa")).saved();
         check(names.contains("payment") && names.contains("pay_item"), "saved names after a restart: " + names);
         check(second.cached(scope, tables("pa")).names().isEmpty(), "unverified name promoted");
         check(!second.cached(scope, tables("pa")).complete(), "saved names must not read as complete");
         second.seed(new MetadataSuggestions.Scope("ds", 8, null, "s2"));
         check(second.cached(new MetadataSuggestions.Scope("ds", 8, null, "s2"), tables("pa")).names().isEmpty(), "names crossed a schema");
         second.clear("ds");
         second.store.close();
      }
      try (var third = new MetadataSuggestions()) {
         third.store = new LookupStore(dir);
         check(third.store.read("ds").isEmpty(), "structure change must delete disk cache");
         third.seed(scope);
         check(third.cached(scope, tables("pa")).names().isEmpty(), "names kept after the datasource changed");
         third.store.close();
      }
   }

   /** A new script opens its own context; its metadata lookups run on the datasource's default one, so they share its cache. */
   /** A schema with thousands of tables: one listing answers every typed prefix in memory, also after a restart. */
   private static void wholeListing() throws Exception {
      var dir = java.nio.file.Files.createTempDirectory("sqlghost-listing");
      String[] all = java.util.stream.IntStream.rangeClosed(1, 3000).mapToObj(i -> "tbl_" + i).toArray(String[]::new);
      var scope = new MetadataSuggestions.Scope("ds", 1, null, null);
      try (var first = new MetadataSuggestions()) {
         first.store = new LookupStore(dir);
         var done = new CountDownLatch(1);
         load(first, "ds", "", server(0, all), done);
         await(done);
         long before = JdbcNames.requests().getOrDefault("tables", 0L);
         long start = System.nanoTime();
         for (String typed : List.of("t", "tb", "tbl_", "tbl_1", "tbl_12", "tbl_123")) {
            var found = first.cached(scope, tables(typed));
            check(!found.names().isEmpty() && found.complete() == (found.names().size() < CompletionCache.MAX_NAMES),
               "the table list must answer '" + typed + "' locally: " + found.names().size() + " " + found.complete());
         }
         check(first.cached(scope, tables("tbl_2999")).names().equals(List.of("tbl_2999")), "a name beyond the first page");
         check(first.cached(scope, tables("tbl_")).names().size() == CompletionCache.MAX_NAMES
            && !first.cached(scope, tables("tbl_")).complete(), "a list longer than one page is cut and not complete");
         check(JdbcNames.requests().getOrDefault("tables", 0L) == before, "typing asked the server again");
         check(System.nanoTime() - start < ms(200), "local answers took " + (System.nanoTime() - start) / 1_000_000 + " ms");
         first.store.close();
      }
      try (var second = new MetadataSuggestions()) {
         second.store = new LookupStore(dir);
         var another = new MetadataSuggestions.Scope("ds", 99, null, null);
         second.preload("ds");
         for (int wait = 0; wait < 200 && second.cached(another, tables("tbl_299")).saved().isEmpty(); wait++) Thread.sleep(25);
         var saved = second.cached(another, tables("tbl_299")).saved();
         check(saved.size() == 11 && saved.contains("tbl_2999"), "the saved table list after a restart: " + saved.size());
         check(second.cached(another, tables("tbl_299")).names().isEmpty(), "saved names read as verified");
         second.store.close();
      }
   }

   /** Typing in a schema of 20 000 tables: every keystroke is answered from memory, worst case and 95th percentile measured. */
   private static void bigSchemaTyping() throws Exception {
      String[] all = java.util.stream.IntStream.rangeClosed(1, JdbcNames.LISTING).mapToObj(i -> "orders_" + i).toArray(String[]::new);
      var scope = new MetadataSuggestions.Scope("big", 1, null, null);
      try (var metadata = new MetadataSuggestions()) {
         var done = new CountDownLatch(1);
         load(metadata, "big", "", server(0, all), done);
         await(done);
         String text = "orders_12345";
         long[] nanos = new long[text.length() * 50];
         for (int round = 0; round < 50; round++) {
            for (int length = 1; length <= text.length(); length++) {
               long start = System.nanoTime();
               var found = metadata.cached(scope, tables(text.substring(0, length)));
               nanos[round * text.length() + length - 1] = System.nanoTime() - start;
               check(!found.names().isEmpty(), "no names for '" + text.substring(0, length) + "'");
            }
         }
         java.util.Arrays.sort(nanos);
         long worst = nanos[nanos.length - 1], p95 = nanos[(int) (nanos.length * .95)];
         check(worst < ms(250) && p95 < ms(25), "typing answers: worst " + worst / 1_000_000 + " ms, p95 " + p95 / 1_000_000 + " ms");
         // Structure changes drop the list and the saved copy.
         metadata.clear("big");
         check(metadata.cached(scope, tables("orders_1")).names().isEmpty(), "the list survived a structure change");
         // Another schema is its own list.
         check(metadata.cached(new MetadataSuggestions.Scope("big", 1, null, "other"), tables("orders_1")).names().isEmpty(), "schemas share a list");
      }
   }

   /**
    * A slow network (200 ms per request), seen as a user: typing, a new script, a second database, USE/SET/DDL and a
    * restart. Every step after the first list is answered from memory (no request) and in milliseconds.
    */
   private static void slowNetworkSessions() throws Exception {
      var dir = java.nio.file.Files.createTempDirectory("sqlghost-slow");
      String[] first = java.util.stream.IntStream.rangeClosed(1, 3000).mapToObj(i -> "acc_t" + i).toArray(String[]::new);
      String[] second = java.util.stream.IntStream.rangeClosed(1, 800).mapToObj(i -> "sales_t" + i).toArray(String[]::new);
      var inA = new MetadataSuggestions.Scope("ds-acc", 1, null, null);
      var inB = new MetadataSuggestions.Scope("ds-sales", 1, null, null);
      try (var metadata = new MetadataSuggestions()) {
         metadata.store = new LookupStore(dir);
         for (var schema : List.of("acc", "sales")) { // two databases of one server, as two connections here
            var done = new CountDownLatch(1);
            long start = System.nanoTime();
            var names = schema.equals("acc") ? first : second;
            metadata.cache.requestResult(new MetadataSuggestions.Lookup("ds-" + schema, 1, null, null, null, null, "", false),
               () -> JdbcNames.load(server(200, names), null, null, tables(""), ""), done::countDown);
            await(done);
            check(System.nanoTime() - start >= ms(200), "the stand's network delay is not applied");
         }
         long requests = JdbcNames.requests().getOrDefault("tables", 0L);
         long worst = 0;
         // Letter by letter, in both databases, as in two scripts of one connection.
         for (var typed : List.of("acc_t1234", "sales_t12")) {
            var scope = typed.startsWith("acc") ? inA : inB;
            for (int length = 1; length <= typed.length(); length++) {
               long start = System.nanoTime();
               var found = metadata.cached(scope, tables(typed.substring(0, length)));
               worst = Math.max(worst, System.nanoTime() - start);
               check(!found.names().isEmpty(), "no names for '" + typed.substring(0, length) + "'");
            }
         }
         check(JdbcNames.requests().getOrDefault("tables", 0L) == requests, "typing asked the server again");
         check(worst < ms(50), "an answer took " + worst / 1_000_000 + " ms");
         check(metadata.cached(inB, tables("acc")).names().isEmpty(), "a table of one database offered in the other");
         // USE and a plain SET keep the lists; DDL, role and session changes drop them.
         for (var kept : List.of("USE sales", "SET query_timeout = 30", "SET @x = 1"))
            check(HistoryCapture.keepsNames(kept.split(" ")[0], kept), kept + " must keep the saved lists");
         for (var dropped : List.of("SET ROLE admin", "SET SESSION AUTHORIZATION x", "SET search_path = a", "CREATE TABLE t (a int)"))
            check(!HistoryCapture.keepsNames(dropped.split(" ")[0], dropped), dropped + " must drop the saved lists");
         // DDL of a table keeps the saved lists as stale hints; a role or schema change drops them.
         for (var table : List.of("CREATE TABLE t (a int)", "create or replace view v as select 1", "DROP TABLE t", "ALTER TABLE t ADD c int"))
            check(HistoryCapture.keepsSavedLists(table.split(" ")[0].toUpperCase(), table), table + " must keep the saved lists");
         for (var other : List.of("CREATE DATABASE d", "DROP SCHEMA s", "SET ROLE admin", "GRANT SELECT ON t TO u", "CREATE USER u"))
            check(!HistoryCapture.keepsSavedLists(other.split(" ")[0].toUpperCase(), other), other + " must drop the saved lists");
         metadata.clear("ds-acc", true);
         metadata.store.close();
      }
      // The saved lists are on disk and, after a DDL clear that keeps them, in a restart
      try (var after = new MetadataSuggestions()) {
         after.store = new LookupStore(dir);
         after.preload("ds-acc");
         var fresh = new MetadataSuggestions.Scope("ds-acc", 5, null, null);
         for (int wait = 0; wait < 200 && after.cached(fresh, tables("acc_t12")).saved().isEmpty(); wait++) Thread.sleep(25);
         check(after.cached(fresh, tables("acc_t12")).saved().size() > 10, "a DDL cleared the saved lists");
         after.store.close();
      }
      // After a restart the saved lists answer at once, as hints, and nothing is asked until the user types.
      try (var restarted = new MetadataSuggestions()) {
         restarted.store = new LookupStore(dir);
         long requests = JdbcNames.requests().getOrDefault("tables", 0L);
         var another = new MetadataSuggestions.Scope("ds-acc", 77, null, null);
         restarted.preload("ds-acc");
         for (int wait = 0; wait < 200 && restarted.cached(another, tables("acc_t12")).saved().isEmpty(); wait++) Thread.sleep(25);
         long start = System.nanoTime();
         check(restarted.cached(another, tables("acc_t12")).saved().size() > 10, "no saved names after a restart");
         check(System.nanoTime() - start < ms(50), "saved names took " + (System.nanoTime() - start) / 1_000_000 + " ms");
         check(JdbcNames.requests().getOrDefault("tables", 0L) == requests, "the restart asked the server");
         restarted.clear("ds-acc"); // a role change: what was saved for the other principal is gone
         restarted.store.close();
      }
      try (var wiped = new MetadataSuggestions()) {
         wiped.store = new LookupStore(dir);
         wiped.preload("ds-acc");
         Thread.sleep(300);
         check(wiped.cached(new MetadataSuggestions.Scope("ds-acc", 6, null, null), tables("acc_t12")).saved().isEmpty(), "a role change kept the saved lists");
         wiped.store.close();
      }
   }


   /**
    * The saved table lists are what makes a slow datasource answer after a restart. Every event of a user's day is listed
    * here with what it may do to them; a new way to lose them must be added to this table, not found by a user.
    */
   private static void savedListsSurvive() throws Exception {
      // Statements: which ones delete the saved lists (another principal or schema, or something unknown ran).
      for (var keeps : List.of("USE sales", "SET query_timeout = 30", "SET @x = 1", "SELECT 1", "INSERT INTO t VALUES (1)", "SHOW TABLES",
            "TRUNCATE TABLE t", "CREATE TABLE t (a int)", "create table if not exists a.b (x int) distributed by hash(x)",
            "CREATE OR REPLACE VIEW v AS SELECT 1", "CREATE TEMPORARY TABLE x (a int)", "DROP TABLE t", "DROP VIEW IF EXISTS v",
            "ALTER TABLE t ADD COLUMN c int", "/* note */ CREATE TABLE t (a int)", "CREATE MATERIALIZED VIEW m AS SELECT 1"))
         check(!HistoryCapture.wipesSavedLists(HistoryCapture.firstWord(keeps), keeps), keeps + " deleted the saved lists");
      for (var wipes : List.of("SET ROLE admin", "SET SESSION AUTHORIZATION x", "SET search_path = a", "GRANT SELECT ON t TO u",
            "REVOKE SELECT ON t FROM u", "CREATE DATABASE d", "DROP SCHEMA s", "CALL p()", "DO $$ begin end $$", "EXECUTE AS u"))
         check(HistoryCapture.wipesSavedLists(HistoryCapture.firstWord(wipes), wipes), wipes + " kept the saved lists of another principal");

      // Life of the store: open and close without use, a crash-like close, damaged rows, another format.
      var dir = java.nio.file.Files.createTempDirectory("sqlghost-survive");
      var names = java.util.stream.IntStream.rangeClosed(1, 40).mapToObj(i -> "t" + i).toList();
      var list = new LookupStore.Entry("db", null, null, false, "", names);
      var other = new LookupStore.Entry("db", null, null, false, "\u0004db\u0005\u0005orders\u0004", List.of("id", "amount"));
      try (var first = new LookupStore(dir)) {
         first.put("ds", list);
         first.put("ds", other);
      }
      var file = java.nio.file.Files.list(dir).findFirst().orElseThrow();
      byte[] saved = java.nio.file.Files.readAllBytes(file);
      for (int round = 0; round < 3; round++) { // restarts that do nothing, one that closes before the read ended
         try (var idle = new LookupStore(dir)) {
            if (round == 1) idle.read("ds");
            else idle.preload("ds");
         }
         check(java.util.Arrays.equals(saved, java.nio.file.Files.readAllBytes(file)), "an idle restart changed the saved file (round " + round + ")");
      }
      // A damaged row costs that row only.
      java.nio.file.Files.writeString(file, new String(saved, java.nio.charset.StandardCharsets.UTF_8) + "garbage\tonly\n");
      try (var damaged = new LookupStore(dir)) {
         check(damaged.read("ds").size() == 2, "a damaged row lost the other lists");
      }
      // Another format is kept aside, not overwritten by the next save.
      java.nio.file.Files.writeString(file, "v9\tds\nfuture\n");
      try (var future = new LookupStore(dir, (message, error) -> { })) {
         check(future.read("ds").isEmpty(), "an unknown format was read");
         future.put("ds", list);
      }
      check(java.nio.file.Files.exists(file.resolveSibling(file.getFileName() + ".unreadable")), "an unreadable file was overwritten");
      try (var again = new LookupStore(dir)) {
         check(again.read("ds").size() == 1, "the new lists were not saved after an unreadable file");
      }
   }

   /** Columns of a relation are saved like table lists: shown at once after a restart, then replaced by what the server says. */
   private static void savedColumns() throws Exception {
      var dir = java.nio.file.Files.createTempDirectory("sqlghost-columns");
      var relation = new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("orders", false));
      var target = new SqlCompletionContext.Target(relation, null, "", null);
      var scope = new MetadataSuggestions.Scope("ds", 1, null, null);
      var key = new MetadataSuggestions.Lookup("ds", 1, null, null, relation, null, "", false);
      try (var first = new MetadataSuggestions()) {
         first.store = new LookupStore(dir);
         var done = new CountDownLatch(1);
         first.cache.requestResult(key, () -> new CompletionCache.Loaded(List.of("id", "amount", "status"), true), done::countDown);
         await(done);
         first.store.close();
      }
      try (var second = new MetadataSuggestions()) {
         second.store = new LookupStore(dir);
         second.preload("ds");
         var other = new MetadataSuggestions.Scope("ds", 9, null, null);
         for (int wait = 0; wait < 200 && second.cached(other, target).saved().isEmpty(); wait++) Thread.sleep(25);
         var found = second.cached(other, target);
         check(found.saved().containsAll(List.of("id", "amount", "status")), "saved columns after a restart: " + found.saved());
         check(found.names().isEmpty(), "saved columns read as verified");
         // The server dropped a column since: the live answer replaces the saved one.
         var live = new MetadataSuggestions.Lookup("ds", 9, null, null, relation, null, "", false);
         var done = new CountDownLatch(1);
         second.cache.requestResult(live, () -> new CompletionCache.Loaded(List.of("id", "amount"), true), done::countDown);
         await(done);
         var after = second.cached(other, target);
         check(after.names().equals(List.of("id", "amount")) && after.saved().isEmpty(), "a dropped column stayed: " + after);
         // A structure change deletes them with the table lists.
         second.clear("ds");
         check(second.cached(other, target).saved().isEmpty() && second.cached(other, target).names().isEmpty(), "columns survived a structure change");
         second.store.close();
      }
   }

   /** A refresh that fails (timeout, lost connection) must not wipe the saved or the verified list. */
   private static void failedRefreshKeepsList() throws Exception {
      try (var metadata = new MetadataSuggestions()) {
         var key = new MetadataSuggestions.Lookup("ds", 1, null, null, null, null, "", false);
         metadata.cache.seed(key, List.of("orders", "payments"));
         var failed = new CountDownLatch(1);
         metadata.cache.requestResult(key, () -> { throw new SQLException("timeout"); }, failed::countDown);
         await(failed);
         var held = metadata.cache.snapshot(key);
         check(held.saved() && held.names() != null && held.names().contains("orders"), "a failed refresh wiped the saved list: " + held);
         var live = new MetadataSuggestions.Lookup("ds", 1, null, null, null, null, "o", false);
         var done = new CountDownLatch(1);
         metadata.cache.requestResult(live, () -> new CompletionCache.Loaded(List.of("orders"), true), done::countDown);
         await(done);
         var again = new CountDownLatch(1);
         metadata.cache.requestResult(live, () -> { throw new SQLException("timeout"); }, again::countDown, false);
         check(metadata.cache.snapshot(live).complete(), "a fresh complete page stays complete");
      }
   }

   private static void newScriptSharesMetadata() {
      var owner = new Object[1];
      var main = context(1, owner);
      owner[0] = Proxy.newProxyInstance(MetadataEngineTest.class.getClassLoader(),
         new Class<?>[] {org.jkiss.dbeaver.model.struct.DBSInstance.class},
         (proxy, method, args) -> "getDefaultContext".equals(method.getName()) ? main : null);
      check(MetadataSuggestions.sourceId(main) == 1 && MetadataSuggestions.sourceId(context(2, owner)) == 1
            && MetadataSuggestions.sourceId(context(3, owner)) == 1, "scripts of a datasource must share metadata");
      check(MetadataSuggestions.sourceId(context(4, new Object[1])) == 4, "a context without an owner keeps its own id");
   }

   /** #175 review: a closed context keeps no cached columns, like its other cached metadata. */
   @SuppressWarnings("unchecked")
   private static void releaseDropsColumns() throws Exception {
      var context = (org.jkiss.dbeaver.model.exec.DBCExecutionContext) Proxy.newProxyInstance(MetadataEngineTest.class.getClassLoader(),
         new Class<?>[] {org.jkiss.dbeaver.model.exec.DBCExecutionContext.class}, (proxy, method, args) -> switch (method.getName()) {
            case "hashCode" -> 1;
            case "equals" -> proxy == args[0];
            default -> null;
         });
      try (var inspector = new ColumnInspector()) {
         var field = ColumnInspector.class.getDeclaredField("columns");
         field.setAccessible(true);
         var columns = (java.util.Map<ColumnInspector.FactsKey, ColumnInspector.CachedColumns>) field.get(inspector);
         columns.put(new ColumnInspector.FactsKey(context, null, "c", null, "t", null), new ColumnInspector.CachedColumns(0, java.util.List.of()));
         inspector.release(context);
         check(columns.isEmpty(), "columns kept after release: " + columns.size());
      }
   }

   private static void profile() {
      var clock = new AtomicLong();
      var profile = new DatasourceProfile(clock::get);
      for (int i = 0; i < 7; i++) done(profile, ms(20), true);
      check(profile.level() == DatasourceProfile.Level.FAST, "fast: " + profile.level());
      for (int i = 0; i < 5; i++) done(profile, ms(1000), true);
      check(profile.level() == DatasourceProfile.Level.SLOW, "slow: " + profile.level());
      check(profile.permits(false) && !profile.permits(true), "SLOW drops speculative work only");
      done(profile, ms(20), true);
      check(profile.level() == DatasourceProfile.Level.SLOW, "one good call must not flip the level");
      for (int i = 0; i < 7; i++) done(profile, ms(300), true);
      check(profile.level() == DatasourceProfile.Level.NORMAL, "normal: " + profile.level());
      for (int i = 0; i < 3; i++) done(profile, ms(10), false);
      check(profile.level() == DatasourceProfile.Level.CRITICAL && !profile.permits(true), "critical backs off background work");
      check(profile.permits(false), "a lookup the user waits for is never held back");
      clock.addAndGet(DatasourceProfile.MIN_PROBE);
      check(profile.permits(true), "recovery probe");
      done(profile, ms(10), false);
      clock.addAndGet(DatasourceProfile.MIN_PROBE);
      check(!profile.permits(true), "a failed probe doubles the wait");
      clock.addAndGet(DatasourceProfile.MIN_PROBE);
      for (int i = 0; i < 3; i++) {
         check(profile.permits(true), "probe " + i);
         done(profile, ms(300), true);
      }
      check(profile.level() == DatasourceProfile.Level.SLOW, "recovered one step: " + profile.level());
      profile.started();
      clock.addAndGet(DatasourceProfile.TIMEOUT);
      check(!profile.permits(true) && profile.permits(false), "only background work waits for a hung call");
   }

   private static void done(DatasourceProfile profile, long latency, boolean success) {
      profile.started();
      profile.finished(latency, success, 0);
   }
}
