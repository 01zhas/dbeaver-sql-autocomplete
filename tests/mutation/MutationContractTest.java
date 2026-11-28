package dev.sqlghost;

import java.nio.file.Files;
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
         default -> throw new IllegalArgumentException(args[0]);
      }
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
