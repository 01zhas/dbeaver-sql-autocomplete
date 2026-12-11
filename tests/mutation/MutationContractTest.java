package dev.sqlghost;

import java.nio.file.Files;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceInfo;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.eclipse.swt.SWT;

/** Deterministic oracles for mutation sites not covered by the legacy suites. */
public class MutationContractTest {
   public static void main(String[] args) throws Exception {
      switch (args[0]) {
         case "scope" -> validateAliasScope();
         case "ignore-case" -> validateCaseFolding();
         case "boundary" -> validateStatementBoundary();
         case "literal" -> validateLiteralRedaction();
         case "invalidate" -> validateCacheInvalidation();
         case "history-cap" -> validateHistoryLimit();
         case "queue-cap" -> validateQueueLimit();
         case "ghost-keys" -> validateGhostKeys();
         case "quoted-token" -> validateQuotedToken();
         case "utf16-token" -> validateUtf16Token();
         case "learned-alias" -> validateLearnedAliasProvider();
         case "cold-function" -> expectFunction("StarRocks", "3.5.8", "mysql", "tring(");
         case "database-product" -> expectFunction("MySQL", "3.5.8", "starrocks", "");
         case "function-version" -> expectFunction("StarRocks", "3.5.9", "mysql", "");
         case "isolated-function-cache" -> validateFunctionCacheIsolation();
         case "bounded-function-cache" -> validateFunctionCacheBounds();
         case "replay-scope" -> validateReplayScope();
         case "replay-unverified" -> validateUnverifiedColumn();
         default -> throw new IllegalArgumentException(args[0]);
      }
   }

   private static void validateLearnedAliasProvider() {
      var history = new SqlHistory();
      for (int i = 0; i < 2; i++) history.remember("source", "SELECT * FROM Album al");
      String sql = "SELECT * FROM Album ";
      var site = AliasSuggestions.detect(sql, sql.length());
      var aliases = AliasSuggestions.learned(site, history.learnedAliases("source", site.relation()),
         List.of(), List.of("Album"), true);
      if (!List.of("al").equals(aliases)) throw new AssertionError("The verified table must get its learned alias");
   }

   private static void expectFunction(String product, String version, String dialect, String expected) {
      String sql = "SELECT get_json_s";
      if (!expected.equals(DatabaseCapabilities.builtInCompletion(product, version, dialect, sql, sql.length())))
         throw new AssertionError("Cold function completion must honor catalog availability, product, and version");
   }

   private static void validateReplayScope() {
      var history = new HistoryIndex();
      for (int i = 0; i < 2; i++) {
         history.observe(new PredictionHistoryFile.Entry("same", "sqlite", "run-" + i,
            "SELECT * FROM Album al WHERE al.Title = ''", i, HistoryIndex.ObservationType.EXECUTION, "db", "source"), true);
      }
      String sql = "SELECT * FROM Album a WHERE a.";
      var engine = new PredictionEngine(history);
      var context = PredictionEngine.context("same", "sqlite", "target", sql, sql.length(), "editor");
      java.util.function.BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> offered =
         (state, token) -> PredictionEngine.candidates(state, List.of("Title"), List.of(), List.of(), true);
      if (!"Title =".equals(engine.predictTemplate(context, offered, Long.MAX_VALUE, "db", "source").insertionText()))
         throw new AssertionError("Known template must replay when the default schema is confirmed");
      if (!engine.predictTemplate(context, offered, Long.MAX_VALUE, "db", "target").insertionText().isEmpty())
         throw new AssertionError("A same-name relation in a different default schema must not inherit a template");
      // Keywords need no metadata, so only the index's scope keeps another schema's exact statement out.
      var ordered = new HistoryIndex();
      ordered.observe(new PredictionHistoryFile.Entry("same", "sqlite", "run", "SELECT * FROM Album ORDER BY Title", 0,
         HistoryIndex.ObservationType.EXECUTION, "db", "source"), true);
      String partial = "SELECT * FROM Album ORD";
      var typed = PredictionEngine.context("same", "sqlite", "target", partial, partial.length(), "editor");
      var scoped = new PredictionEngine(ordered);
      if (scoped.latestExact(typed, offered, Long.MAX_VALUE, true, "db", "source").insertionText().isEmpty())
         throw new AssertionError("The statement must replay in its own schema");
      if (!scoped.latestExact(typed, offered, Long.MAX_VALUE, true, "db", "target").insertionText().isEmpty())
         throw new AssertionError("A statement from a different default schema must not replay");
   }

   private static void validateUnverifiedColumn() {
      var history = new HistoryIndex();
      history.observe(new PredictionHistoryFile.Entry("same", "sqlite", "run", "SELECT * FROM Album WHERE Title = 'a'", 0,
         HistoryIndex.ObservationType.EXECUTION, "db", "source"), true);
      String sql = "SELECT * FROM Album WHERE ";
      var context = PredictionEngine.context("same", "sqlite", "source", sql, sql.length(), "editor");
      for (boolean verified : new boolean[] {true, false}) {
         String offer = new PredictionEngine(history).latestExact(context, (state, token) -> state.parser().target() == null
            ? List.of() : List.of(new PredictionEngine.Candidate("Title", "tle", PredictionEngine.TokenType.COLUMN,
               "Album.Title", "metadata", false, verified)), Long.MAX_VALUE, true, "db", "source").insertionText();
         if (offer.startsWith("Title") != verified)
            throw new AssertionError("Only a verified column may replay: verified=" + verified + " offered '" + offer + "'");
      }
   }

   private static void validateFunctionCacheIsolation() throws Exception {
      try (var first = DriverManager.getConnection("jdbc:sqlite::memory:");
            var other = DriverManager.getConnection("jdbc:sqlite::memory:")) {
         registerMetadataOnlyFunction(first, "zx_one");
         registerMetadataOnlyFunction(other, "zx_two");
         var firstView = awaitCatalog("first", sqliteContext(first, new AtomicInteger()));
         var otherView = awaitCatalog("other", sqliteContext(other, new AtomicInteger()));
         String sql = "SELECT zx_";
         var context = PredictionEngine.context("test", "sqlite", "", sql, sql.length(), "editor");
         if (!"one(".equals(firstView.best(context, Long.MAX_VALUE))) throw new IllegalStateException("First catalog fixture failed");
         if (!"two(".equals(otherView.best(context, Long.MAX_VALUE))) throw new AssertionError("A UDF leaked from another connection");
      }
   }

   private static void validateFunctionCacheBounds() throws Exception {
      try (var db = DriverManager.getConnection("jdbc:sqlite::memory:")) {
         registerMetadataOnlyFunction(db, "zx_probe");
         var loads = new AtomicInteger();
         var context = sqliteContext(db, loads);
         for (int i = 0; i < 65; i++) awaitCatalog("cache-" + i, context);
         int before = loads.get();
         awaitCatalog("cache-0", context);
         if (loads.get() != before + 1) throw new AssertionError("Capability cache did not evict its oldest snapshot");
      }
   }

   private static void registerMetadataOnlyFunction(Connection connection, String name) throws Exception {
      org.sqlite.Function.create(connection, name, new org.sqlite.Function() {
         @Override protected void xFunc() { throw new AssertionError("Completion must never execute a UDF"); }
      });
   }

   private static DatabaseCapabilities.Snapshot awaitCatalog(String id, DBCExecutionContext context) throws Exception {
      var ready = new CountDownLatch(1);
      var snapshot = DatabaseCapabilities.snapshot(id, context, "sqlite", List.of(), "zx_", ready::countDown);
      if (snapshot.complete()) return snapshot;
      if (!ready.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Catalog loading timed out");
      var loaded = DatabaseCapabilities.snapshot(id, context, "sqlite", List.of(), "zx_", () -> {});
      if (!loaded.complete()) throw new IllegalStateException("SQLite catalog fixture was incomplete");
      return loaded;
   }

   private static DBCExecutionContext sqliteContext(Connection db, AtomicInteger opens) {
      var info = proxy(DBPDataSourceInfo.class, (method, args) -> switch (method) {
         case "getDatabaseProductName" -> "SQLite";
         case "getDatabaseProductVersion" -> "qa";
         default -> null;
      });
      // DBeaver's connection recovery reads the container's preferences; no retries here.
      var preferences = proxy(org.jkiss.dbeaver.model.preferences.DBPPreferenceStore.class,
         (method, args) -> method.equals("getBoolean") ? false : method.equals("getInt") ? 0 : null);
      var container = proxy(org.jkiss.dbeaver.model.DBPDataSourceContainer.class,
         (method, args) -> method.equals("getPreferenceStore") ? preferences : null);
      var source = proxy(DBPDataSource.class, (method, args) -> method.equals("getInfo") ? info
         : method.equals("getContainer") ? container : null);
      var session = proxy(JDBCSession.class, (method, args) -> {
         if (!method.equals("prepareStatement")) return null;
         var statement = db.prepareStatement((String) args[0]);
         return proxy(JDBCPreparedStatement.class, (name, values) -> {
            Class<?>[] types = switch (name) {
               case "setMaxRows", "setQueryTimeout" -> new Class<?>[]{int.class};
               default -> new Class<?>[0];
            };
            try { return PreparedStatement.class.getMethod(name, types).invoke(statement, values); }
            catch (InvocationTargetException failure) { throw failure.getCause(); }
         });
      });
      return proxy(DBCExecutionContext.class, (method, args) -> switch (method) {
         case "getDataSource" -> source;
         case "getContextId" -> 1L;
         case "isConnected" -> true;
         case "openSession" -> { opens.incrementAndGet(); yield session; }
         default -> null;
      });
   }

   private interface JdbcCall { Object call(String name, Object[] arguments) throws Throwable; }

   private static <T> T proxy(Class<T> type, JdbcCall call) {
      return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
         (instance, method, values) -> call.call(method.getName(), values)));
   }

   private static void validateGhostKeys() {
      if (GhostKeyAcceptance.action(SWT.ARROW_RIGHT, 0, true, false, true, true)
            != GhostKeyAcceptance.Action.ACCEPT_NEXT_TOKEN ||
          GhostKeyAcceptance.action(SWT.TAB, 0, true, false, true, true)
            != GhostKeyAcceptance.Action.ACCEPT_ALL) {
         throw new AssertionError("Right Arrow and Tab must select distinct acceptance actions");
      }
   }

   private static void validateQuotedToken() {
      if (!"\"Customer Name\"".equals(GhostKeyAcceptance.nextTokenFragment("SELECT ", "\"Customer Name\" FROM t"))) {
         throw new AssertionError("A quoted identifier is one SQL token");
      }
   }

   private static void validateUtf16Token() {
      if (!GhostKeyAcceptance.nextTokenFragment("SELECT \ud83d", "\ude80 FROM t").isEmpty()) {
         throw new AssertionError("A caret between surrogate halves must not accept Ghost Text");
      }
   }

   private static void validateQueueLimit() throws Exception {
      var release = new CountDownLatch(1);
      try (var cache = new CompletionCache<String>(4, 1, () -> 0L)) {
         var active = new CountDownLatch(1);
         cache.request("active", () -> {
            active.countDown();
            release.await();
            return List.of("active");
         }, () -> {});
         if (!active.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("No active loader");
         cache.request("queued", () -> List.of("queued"), () -> {});
         var callbacks = new AtomicInteger();
         cache.request("overflow", () -> List.of("overflow"), callbacks::incrementAndGet);
         if (callbacks.get() != 1 || cache.needsRefresh("overflow")) {
            throw new AssertionError("Saturated queue must reject the third request and set retry backoff");
         }
      } finally {
         release.countDown();
      }
   }

   private static void validateAliasScope() {
      String sql = "SELECT * FROM customers c WHERE ";
      var context = PredictionEngine.context("c", "PostgreSQL", "public", sql, sql.length(), "editor");
      var inside = new PredictionEngine.Candidate("c", "c.", PredictionEngine.TokenType.ALIAS, "c", "", false, false);
      var outside = new PredictionEngine.Candidate("foreign", "foreign.", PredictionEngine.TokenType.ALIAS, "foreign", "", false, false);
      var engine = new PredictionEngine(new HistoryIndex());
      var ranked = engine.distribution(context, List.of(inside, outside), java.util.Map.of(), 0L);
      if (ranked.size() != 1 || !ranked.getFirst().candidate().equals(inside)) {
         throw new AssertionError("Ranker must retain current binding and reject out-of-scope alias");
      }
   }

   private static void validateCaseFolding() {
      String sql = "SELECT * FROM Cus";
      var context = PredictionEngine.context("c", "PostgreSQL", "public", sql, sql.length(), "editor");
      var candidates = PredictionEngine.candidates(context, List.of("customers"), List.of(), List.of(), true);
      if (candidates.stream().noneMatch(candidate -> candidate.token().equals("customers"))) {
         throw new AssertionError("Unquoted mixed-case prefix must match customers");
      }
   }

   private static void validateStatementBoundary() {
      String prior = "SELECT ';' AS marker;";
      String current = " SELECT b.name FROM second b";
      var statement = SqlCompletionContext.activeStatement(prior + current, prior.length() + 10);
      if (statement.start() != prior.length() || statement.end() != (prior + current).length()) {
         throw new AssertionError("Current statement starts after separator outside the quoted literal");
      }
   }

   private static void validateLiteralRedaction() {
      String secret = "mut_test_fake_abc";
      var tokens = HistoryIndex.tokenize("SELECT '" + secret + "'");
      if (tokens.stream().anyMatch(word -> word.token().contains(secret)) ||
            tokens.stream().noneMatch(word -> word.token().equals("STRING"))) {
         throw new AssertionError("Historical literal was not replaced by its redacted token");
      }
   }

   private static void validateCacheInvalidation() throws Exception {
      try (var cache = new CompletionCache<String>(2, 2, () -> 0L)) {
         var loaded = new CountDownLatch(1);
         cache.request("same", () -> List.of("old"), loaded::countDown);
         if (!loaded.await(5, TimeUnit.SECONDS)) throw new AssertionError("Initial load did not finish");

         cache.invalidate("same"::equals);
         if (cache.lookup("same") != null) throw new AssertionError("Invalidated schema is still visible");
         var refreshed = new CountDownLatch(1);
         var calls = new AtomicInteger();
         cache.request("same", () -> {
            calls.incrementAndGet();
            return List.of("new");
         }, refreshed::countDown);
         if (!refreshed.await(5, TimeUnit.SECONDS) || calls.get() != 1 ||
               !List.of("new").equals(cache.lookup("same"))) {
            throw new AssertionError("Invalidated schema must be reloaded");
         }
      }
   }

   private static void validateHistoryLimit() throws Exception {
      var directory = Files.createTempDirectory("sqlghost-mutation-history");
      try {
         var history = new PredictionHistoryFile(directory.resolve("history.tsv"));
         for (int i = 0; i < 5001; i++) {
            history.remember(new PredictionHistoryFile.Entry("a", "SQLite", "a" + i, "select 1", i,
                  HistoryIndex.ObservationType.EXECUTION));
         }
         if (history.connection("a").size() != 5000 ||
               !history.connection("a").getFirst().id().equals("a1")) {
            throw new AssertionError("Per-connection history must evict oldest observation at 5001");
         }
         for (int i = 0; i < 5000; i++) {
            history.remember(new PredictionHistoryFile.Entry("b", "SQLite", "b" + i, "select 2", i,
                  HistoryIndex.ObservationType.EXECUTION));
         }
         history.remember(new PredictionHistoryFile.Entry("c", "SQLite", "c0", "select 3", 0L,
               HistoryIndex.ObservationType.EXECUTION));
         if (history.ids().size() != 10000 || history.ids().contains("a1") || !history.ids().contains("c0")) {
            throw new AssertionError("Global history must evict oldest observation at 10001");
         }
      } finally {
         Files.delete(directory);
      }
   }
}
