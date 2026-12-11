package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.qm.QMExecutionHandler;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class LearningPipelineTest {
   private static final String SQL = "SELECT * FROM Album al WHERE al.Title = 'Private value'";
   @TempDir Path workspace;

   @Test void learn001_firstSuccessfulExecutionCreatesOneObservation() throws Exception {
      try (var pipeline = new Pipeline()) {
         pipeline.execute(SQL);
         pipeline.await();
         assertEquals(1, pipeline.modelObservations("connection-a"));
      }
   }

   @Test void learn002_repeatedIndependentExecutionIncreasesFrequency() throws Exception {
      try (var pipeline = new Pipeline()) {
         pipeline.execute(SQL);
         pipeline.execute(SQL);
         pipeline.await();
         assertEquals(2, pipeline.count("connection-a", SQL));
      }
   }

   @Test void learn003_acceptanceThenExecutionCountsOnce() throws Exception {
      try (var pipeline = new Pipeline()) {
         pipeline.collector.confirmed("editor", "connection-a", "sqlite", "catalog", "main", SQL,
            HistoryIndex.ObservationType.ACCEPTANCE);
         pipeline.execute(SQL);
         pipeline.await();
         assertEquals(1, pipeline.modelObservations("connection-a"));
      }
   }

   @Test void missingDefaultSchemaStillDeduplicatesAcceptanceAndExecution() throws Exception {
      try (var pipeline = new Pipeline()) {
         pipeline.collector.confirmed("editor", "connection-a", "sqlite", null, SQL,
            HistoryIndex.ObservationType.ACCEPTANCE);
         pipeline.collector.confirmed(null, "connection-a", "sqlite", null, SQL,
            HistoryIndex.ObservationType.EXECUTION);
         pipeline.await();
         assertEquals(1, pipeline.count("connection-a", null, null, SQL));
         pipeline.collector.finish("editor");
         pipeline.await();
         assertEquals(1, pipeline.history.stats().observations());
      }
   }

   @Test void collectorBoundsTheQueueAndPreservesEveryAdmittedExecution() throws Exception {
      Path parentFile = Files.createFile(workspace.resolve("not-a-directory"));
      var writing = new java.util.concurrent.CountDownLatch(1);
      var resume = new java.util.concurrent.CountDownLatch(1);
      var model = new HistoryIndex();
      try (var collector = new FeedbackCollector(model, new SchemaGraph())) {
         collector.open(parentFile.resolve("history.tsv"), failure -> {
            if (failure instanceof java.io.IOException) {
               writing.countDown();
               try { resume.await(10, TimeUnit.SECONDS); }
               catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            }
         });
         assertTrue(collector.confirmed(null, "connection-a", "sqlite", null, SQL, HistoryIndex.ObservationType.EXECUTION));
         var flush = collector.flush();
         try {
            assertTrue(writing.await(5, TimeUnit.SECONDS));
            int admitted = 0;
            for (int i = 0; i < FeedbackCollector.MAX_QUEUED * 2; i++) {
               if (collector.confirmed(null, "connection-a", "sqlite", null, SQL, HistoryIndex.ObservationType.EXECUTION)) admitted++;
            }
            assertTrue(admitted > 0 && admitted <= FeedbackCollector.MAX_QUEUED);
            assertEquals(FeedbackCollector.MAX_QUEUED * 2 - admitted, collector.stats().rejected());
            resume.countDown();
            flush.get(5, TimeUnit.SECONDS);
            collector.barrier().get(15, TimeUnit.SECONDS);
            assertEquals(1 + admitted, model.stats().observations());
         } finally {
            resume.countDown();
         }
         collector.close();
         assertTrue(collector.awaitClosed(15, TimeUnit.SECONDS));
      }
   }

   @Test void graphReleasesOldCatalogsDuringDatasourceChurn() {
      var graph = new SchemaGraph();
      for (int i = 0; i < 65; i++) graph.foreignKey("connection-" + i, "child", "parent");
      assertTrue(graph.snapshotGraph("connection-0").edgeSet().isEmpty());
      assertEquals(1, graph.snapshotGraph("connection-64").edgeSet().size());
   }

   @Test void learn004_sameQueryInEditorsDoesNotCreateDuplicateObservations() throws Exception {
      try (var pipeline = new Pipeline()) {
         pipeline.collector.confirmed("editor-a", "connection-a", "sqlite", "catalog", "main", SQL,
            HistoryIndex.ObservationType.ACCEPTANCE);
         pipeline.collector.confirmed("editor-b", "connection-a", "sqlite", "catalog", "main", SQL,
            HistoryIndex.ObservationType.ACCEPTANCE);
         pipeline.execute(SQL);
         pipeline.collector.finish("editor-a");
         pipeline.collector.finish("editor-b");
         pipeline.await();
         assertEquals(1, pipeline.modelObservations("connection-a"));
      }
   }

   @Test void learn006_dismissalAndIgnoredSuggestionDoNotTrainSqlModel() throws Exception {
      try (var pipeline = new Pipeline()) {
         pipeline.collector.interaction("connection-a", FeedbackCollector.UxEvent.DISMISSED);
         pipeline.collector.interaction("connection-a", FeedbackCollector.UxEvent.IGNORED);
         pipeline.await();
         assertEquals(0, pipeline.count("connection-a", SQL));
      }
   }

   @Test void acceptedPatternsLearnGraduallyAndStayInTheirConnection() {
      String prefix = "SELECT * FROM Album a WHERE a.Title IS ";
      String accepted = prefix + "NULL";
      long now = 10_000_000L;
      var choices = List.of(
         new PredictionEngine.Candidate("NULL", "NULL", PredictionEngine.TokenType.KEYWORD, "NULL", "", false, false),
         new PredictionEngine.Candidate("NOT", "NOT", PredictionEngine.TokenType.KEYWORD, "NOT", "", false, false));
      for (int observations : new int[]{0, 1, 2, 5, 10, 50, 100}) {
         var history = new HistoryIndex();
         for (int i = 0; i < observations; i++)
            history.observe("connection-a", "sqlite", "accepted-" + i, accepted, now, HistoryIndex.ObservationType.ACCEPTANCE);
         var engine = new PredictionEngine(history);
         var context = PredictionEngine.context("connection-a", "sqlite", "main", prefix, prefix.length(), "editor");
         var ranked = engine.distribution(context, choices, java.util.Map.of(), now);
         if (observations <= 2) assertFalse(ConfidenceGate.confident(ranked, .65), "Weak signals must not force a suggestion");
         if (observations >= 5) {
            assertEquals("NULL", ranked.getFirst().candidate().token());
            assertTrue(ConfidenceGate.confident(ranked, .65), "Repeated acceptance should affect ranking");
         }
         var other = PredictionEngine.context("connection-b", "sqlite", "main", prefix, prefix.length(), "editor");
         assertFalse(ConfidenceGate.confident(engine.distribution(other, choices, java.util.Map.of(), now), .65),
            "Acceptance from a different connection must not train this context");
      }
      var changing = new HistoryIndex();
      for (int i = 0; i < 10; i++)
         changing.observe("connection-a", "sqlite", "old-" + i, accepted, now, HistoryIndex.ObservationType.ACCEPTANCE);
      for (int i = 0; i < 50; i++)
         changing.observe("connection-a", "sqlite", "new-" + i, prefix + "NOT NULL", now + 1_000,
            HistoryIndex.ObservationType.ACCEPTANCE);
      var context = PredictionEngine.context("connection-a", "sqlite", "main", prefix, prefix.length(), "editor");
      var ranked = new PredictionEngine(changing).distribution(context, choices, java.util.Map.of(), now + 1_000);
      assertEquals("NOT", ranked.getFirst().candidate().token(), "A changed habit must be able to replace an older preference");
      for (int i = 50; i < 100; i++)
         changing.observe("connection-a", "sqlite", "new-" + i, prefix + "NOT NULL", now + 1_000,
            HistoryIndex.ObservationType.ACCEPTANCE);
      ranked = new PredictionEngine(changing).distribution(context, choices, java.util.Map.of(), now + 1_000);
      assertEquals("NOT", ranked.getFirst().candidate().token());
      assertTrue(ConfidenceGate.confident(ranked, .65));
   }

   /** A habit that changed over time wins quickly; two equally recent habits stay ambiguous until one clearly dominates. */
   @Test void changedHabitOvertakesOlderOneButSimultaneousConflictAbstains() {
      String prefix = "SELECT * FROM Album a WHERE a.Title IS ";
      long now = 1_800_000_000_000L, day = 86_400_000L;
      var choices = List.of(
         new PredictionEngine.Candidate("NULL", "NULL", PredictionEngine.TokenType.KEYWORD, "NULL", "", false, false),
         new PredictionEngine.Candidate("NOT", "NOT", PredictionEngine.TokenType.KEYWORD, "NOT", "", false, false));
      var context = PredictionEngine.context("connection-a", "sqlite", "main", prefix, prefix.length(), "editor");
      for (long age : new long[]{1, 7, 30}) {
         var history = new HistoryIndex();
         for (int i = 0; i < 10; i++) history.observe("connection-a", "sqlite", "old-" + i, prefix + "NULL", now - age * day,
            HistoryIndex.ObservationType.ACCEPTANCE);
         for (int i = 0; i < 20; i++) history.observe("connection-a", "sqlite", "new-" + i, prefix + "NOT NULL", now,
            HistoryIndex.ObservationType.ACCEPTANCE);
         var ranked = new PredictionEngine(history).distribution(context, choices, java.util.Map.of(), now);
         assertEquals("NOT", ranked.getFirst().candidate().token());
         assertTrue(ConfidenceGate.confident(ranked, .65), "a habit changed " + age + " day(s) ago must be offered");
      }
      for (int newer : new int[]{20, 40, 50}) {
         var history = new HistoryIndex();
         for (int i = 0; i < 10; i++) history.observe("connection-a", "sqlite", "old-" + i, prefix + "NULL", now,
            HistoryIndex.ObservationType.ACCEPTANCE);
         for (int i = 0; i < newer; i++) history.observe("connection-a", "sqlite", "new-" + i, prefix + "NOT NULL", now,
            HistoryIndex.ObservationType.ACCEPTANCE);
         assertFalse(ConfidenceGate.confident(new PredictionEngine(history).distribution(context, choices, java.util.Map.of(), now), .65),
            "equally recent conflicting habits (" + newer + " vs 10) stay ambiguous");
      }
   }

   @Test void learn005_failedExecutionCallbackDoesNotTrain() throws Exception {
      String connection = "failed-" + UUID.randomUUID();
      notifyExecution(connection, SQL, new java.sql.SQLException("expected test failure"));
      assertEquals(0, HistoryCapture.INDEX.latest(connection, "sqlite", "", "", tokens(SQL), "", Long.MAX_VALUE).size());
   }

   /** #187: outside a running platform GhostPreferences.STORE is in memory, so the production handler reads the real key. */
   @Test void learn007_disabledHistoryPreferencePreventsCapture() throws Exception {
      boolean previous = GhostPreferences.STORE.getBoolean(GhostPreferences.RECORD);
      String connection = "disabled-" + UUID.randomUUID();
      String sql = "SELECT * FROM album al JOIN artist ar ON al.artist_id = ar.id WHERE al.title = 'zq187value'";
      // Observed joins show only between tables that metadata has verified.
      HistoryCapture.GRAPH.verifyTables(SchemaGraph.scope(connection, "", "sqlite"), "", List.of("album", "artist"));
      try {
         GhostPreferences.STORE.setValue(GhostPreferences.RECORD, false);
         notifyExecution(connection, sql, null);
         assertEquals(List.of(0, 0, 0, 0, 0), captured(connection, sql), "history lines, journal, index, joins, literals");
         // The same callback with recording on fills every one of these stores, so the zeros above mean something.
         GhostPreferences.STORE.setValue(GhostPreferences.RECORD, true);
         notifyExecution(connection, sql, null);
         assertTrue(captured(connection, sql).stream().allMatch(count -> count > 0), "recording on: " + captured(connection, sql));
      } finally {
         GhostPreferences.STORE.setValue(GhostPreferences.RECORD, previous);
         HistoryCapture.clearHistory(connection);
      }
   }

   /** What one connection holds in each learned store: line history (learned-sql.tsv), journal, index, joins, values. */
   private static List<Integer> captured(String connection, String sql) throws Exception {
      var file = FeedbackCollector.class.getDeclaredField("file");
      file.setAccessible(true);
      var journal = (PredictionHistoryFile) file.get(HistoryCapture.FEEDBACK);
      String typed = sql.substring(0, sql.indexOf('\'') + 1);
      return List.of(
         (int) HistoryCapture.HISTORY.snapshot().stream().filter(line -> line.connection().startsWith(connection)).count(),
         journal.connection(connection).size(),
         HistoryCapture.INDEX.latest(connection, "sqlite", "", "", tokens(sql), "", Long.MAX_VALUE).size(),
         HistoryCapture.KNOWLEDGE.relations(new KnowledgeEngine.Scope(connection, "sqlite", "", "")).edgeSet().size(),
         LiteralValues.suggestions(HistoryCapture.INDEX, connection, "sqlite", "", "", typed, typed.length(),
            System.currentTimeMillis()).size());
   }

   @Test void learn008_observationIsVisibleAfterQueueWithoutPersistence(@TempDir Path directory) throws Exception {
      Path journal = directory.resolve("prediction.tsv");
      try (var pipeline = new Pipeline(journal)) {
         pipeline.execute(SQL);
         pipeline.await();
         assertEquals(1, pipeline.count("connection-a", SQL));
         assertFalse(Files.exists(journal));
      }
   }

   @Test void learn009_restartRestoresExactHistoryAndNormalizedTemplates(@TempDir Path directory) throws Exception {
      Path journal = directory.resolve("prediction.tsv");
      try (var first = new Pipeline(journal)) {
         first.execute(SQL);
         first.execute(SQL);
         first.collector.flush().get(5, TimeUnit.SECONDS);
      }
      var restored = new HistoryIndex();
      try (var second = new Pipeline(restored, journal)) {
         second.await();
         assertEquals(2, second.count("connection-a", SQL));
         assertEquals(1, second.history.latestTemplates("connection-a", "sqlite", "catalog", "main", List.of(), "", Long.MAX_VALUE)
            .stream().filter(record -> record.observations() == 2).count());
      }
   }

   @Test void literalValuesPersistLocallyAndAreForgottenWhenDisabled(@TempDir Path directory) throws Exception {
      Path journal = directory.resolve("values.tsv");
      String valued = "SELECT * FROM Album WHERE Title = 'Jackson'", typed = "SELECT * FROM Album WHERE Title = '";
      try (var first = new Pipeline(journal)) {
         first.execute(valued);
         first.collector.flush().get(5, TimeUnit.SECONDS);
         assertEquals(List.of("Jackson'"), values(first.history, typed));
      }
      var restored = new HistoryIndex();
      try (var second = new Pipeline(restored, journal)) {
         second.await();
         assertEquals(List.of("Jackson'"), values(restored, typed), "values survive a restart");
         second.collector.setLearnValues(false);
         second.collector.flush().get(5, TimeUnit.SECONDS);
         assertEquals(List.of(), values(restored, typed), "disabling learning forgets stored values");
         assertEquals(1, second.count("connection-a", valued), "structure stays learned");
         second.execute("SELECT * FROM Album WHERE Title = 'Thriller'");
         second.collector.flush().get(5, TimeUnit.SECONDS);
         assertEquals(List.of(), values(restored, typed), "nothing is learned while disabled");
      }
      var reopened = new HistoryIndex();
      try (var third = new Pipeline(reopened, journal)) {
         third.await();
         assertEquals(List.of(), values(reopened, typed), "forgotten values do not come back after a restart");
         assertEquals(2, new PredictionHistoryFile(journal).read().size());
         assertTrue(new PredictionHistoryFile(journal).read().stream()
            .noneMatch(row -> row.literals() || row.sql().contains("Jackson") || row.sql().contains("Thriller")));
      }
   }

   @Test void acceptedValuesRankHigherAndAreLearnedComplete() throws Exception {
      String typed = "SELECT * FROM Album WHERE Title = '";
      try (var pipeline = new Pipeline()) {
         pipeline.execute("SELECT * FROM Album WHERE Title = 'Thriller'");
         pipeline.execute("SELECT * FROM Album WHERE Title = 'Jackson'");
         pipeline.collector.flush().get(5, TimeUnit.SECONDS);
         assertEquals(List.of("Jackson'", "Thriller'"), values(pipeline.history, typed), "recency breaks equal frequency");
         // Accepting before an auto-closed quote reports the prefix ending inside the string.
         pipeline.collector.confirmed("editor", "connection-a", "sqlite", "catalog", "main", typed + "Thri",
            HistoryIndex.ObservationType.PARTIAL_ACCEPTANCE);
         pipeline.collector.confirmed("editor", "connection-a", "sqlite", "catalog", "main", typed + "Thriller",
            HistoryIndex.ObservationType.ACCEPTANCE);
         pipeline.collector.finish("editor");
         pipeline.collector.flush().get(5, TimeUnit.SECONDS);
         assertEquals(List.of("Thriller'", "Jackson'"), values(pipeline.history, typed), "acceptance raises the value, partial text is not a value");
         pipeline.collector.confirmed("other", "connection-a", "sqlite", "catalog", "main", typed + "Bad",
            HistoryIndex.ObservationType.PARTIAL_ACCEPTANCE);
         pipeline.collector.finish("other");
         pipeline.collector.flush().get(5, TimeUnit.SECONDS);
         assertEquals(List.of("Thriller'", "Jackson'"), values(pipeline.history, typed), "an open string from partial acceptance is not a value");
      }
   }

   private static List<String> values(HistoryIndex history, String sql) {
      return LiteralValues.suggestions(history, "connection-a", "sqlite", "catalog", "main", sql, sql.length(),
         System.currentTimeMillis()).stream().map(LiteralValues.Suggestion::insertion).toList();
   }

   @Test void learn010_clearRemovesOnlySelectedConnection() throws Exception {
      try (var pipeline = new Pipeline()) {
         pipeline.collector.confirmed(null, "connection-a", "sqlite", "catalog", "main", SQL,
            HistoryIndex.ObservationType.EXECUTION);
         pipeline.collector.confirmed(null, "connection-b", "sqlite", "catalog", "main", SQL,
            HistoryIndex.ObservationType.EXECUTION);
         pipeline.graph.foreignKey("connection-a", "child", "parent");
         pipeline.graph.foreignKey("connection-b", "otherChild", "otherParent");
         pipeline.collector.clear("connection-a");
         pipeline.await();
         var stats = pipeline.history.stats();
         assertEquals(1, stats.observations());
         assertEquals(1, stats.exactStatements());
         assertEquals(1, stats.templateStatements());
         assertTrue(pipeline.graph.snapshotGraph("connection-a").edgeSet().isEmpty());
         assertEquals(1, pipeline.graph.snapshotGraph("connection-b").edgeSet().size());
         assertEquals(0, pipeline.count("connection-a", SQL));
         assertEquals(1, pipeline.count("connection-b", SQL));
      }
   }

   @Test void evictedObservationIsRemovedFromTheIndex(@TempDir Path directory) throws Exception {
      Path journal = directory.resolve("bounded.tsv");
      var file = new PredictionHistoryFile(journal);
      int limit = RankingConfig.MAX_HISTORY_PER_CONNECTION;
      for (int i = 0; i < limit; i++) {
         file.remember(new PredictionHistoryFile.Entry("connection-a", "sqlite", "observation-" + i,
            i == 0 ? "SELECT * FROM evicted_table" : SQL, i + 1, HistoryIndex.ObservationType.EXECUTION));
      }
      file.write();
      try (var pipeline = new Pipeline(journal)) {
         pipeline.collector.barrier().get(20, TimeUnit.SECONDS);
         assertEquals(1, pipeline.count("connection-a", null, null, "SELECT * FROM evicted_table"));
         pipeline.execute(SQL);
         pipeline.collector.flush().get(20, TimeUnit.SECONDS);
         assertEquals(limit, pipeline.history.stats().observations());
         assertEquals(0, pipeline.count("connection-a", null, null, "SELECT * FROM evicted_table"));
         assertEquals(limit, pipeline.count("connection-a", null, null, SQL) + pipeline.count("connection-a", SQL));
         var evidence = pipeline.history.lookup("connection-a", "sqlite", null, null,
            HistoryIndex.site("SELECT * FROM ", 14), List.of("SELECT", "*", "FROM"),
            List.of("SELECT", "*", "FROM"), List.of("EVICTED_TABLE"), List.of("EVICTED_TABLE"), System.currentTimeMillis());
         assertEquals(0, evidence.exact().raw()[0]);
         assertEquals(0, evidence.template().raw()[0]);
         assertTrue(evidence.ngrams().stream().allMatch(row -> row.raw()[0] == 0));
         assertEquals(limit, new PredictionHistoryFile(journal).read().size());
      }
   }

   @Test void learn011_catalogAndSchemaSurviveRestart(@TempDir Path directory) throws Exception {
      Path journal = directory.resolve("prediction.tsv");
      try (var first = new Pipeline(journal)) {
         first.execute(SQL);
         first.collector.flush().get(5, TimeUnit.SECONDS);
      }
      var file = new PredictionHistoryFile(journal);
      assertEquals("catalog", file.read().getFirst().catalog());
      assertEquals("main", file.read().getFirst().schema());
      try (var restarted = new Pipeline(new HistoryIndex(), journal)) {
         restarted.await();
         var entries = restarted.history.latest("connection-a", "sqlite", "catalog", "main", tokens(SQL), "", Long.MAX_VALUE);
         assertEquals("catalog", entries.getFirst().catalog());
         assertEquals("main", entries.getFirst().schema());
      }
   }

   /** Issue #10: a one-shot values-only clear keeps structure, aliases and future value learning. */
   @Test void clearingLearnedValuesKeepsOtherLearningAndFutureValues(@TempDir Path directory) throws Exception {
      Path journal = directory.resolve("values.tsv");
      String valued = "SELECT * FROM Album al WHERE al.Title = 'Jackson'", typed = "SELECT * FROM Album al WHERE al.Title = '";
      var restored = new HistoryIndex();
      try (var pipeline = new Pipeline(restored, journal)) {
         pipeline.execute(valued);
         pipeline.collector.flush().get(5, TimeUnit.SECONDS);
         assertEquals(List.of("Jackson'"), values(restored, typed));
         pipeline.collector.forgetValues().get(5, TimeUnit.SECONDS);
         assertEquals(List.of(), values(restored, typed), "cleared values are gone at once");
         assertEquals(1, pipeline.count("connection-a", valued), "structure stays learned");
         assertTrue(pipeline.collector.learnValues, "value learning stays as configured");
         pipeline.execute("SELECT * FROM Album al WHERE al.Title = 'Thriller'");
         pipeline.collector.flush().get(5, TimeUnit.SECONDS);
         assertEquals(List.of("Thriller'"), values(restored, typed), "new values are learned after clearing");
      }
      var reopened = new HistoryIndex();
      try (var pipeline = new Pipeline(reopened, journal)) {
         pipeline.await();
         assertEquals(List.of("Thriller'"), values(reopened, typed), "cleared values stay gone after a restart");
         assertFalse(Files.readString(journal).contains("Jackson"));
      }
   }

   @Test void clearingLearnedValuesReportsAFailedWrite(@TempDir Path directory) throws Exception {
      Path folder = Files.createDirectories(directory.resolve("history")), journal = folder.resolve("values.tsv");
      var errors = new java.util.concurrent.CopyOnWriteArrayList<Throwable>();
      var collector = new FeedbackCollector(new HistoryIndex(), new SchemaGraph());
      collector.open(journal, errors::add);
      try {
         collector.confirmed(null, "connection-a", "sqlite", "catalog", "main", "SELECT * FROM Album WHERE Title = 'Jackson'",
            HistoryIndex.ObservationType.EXECUTION);
         collector.flush().get(5, TimeUnit.SECONDS);
         var writable = Files.getPosixFilePermissions(folder);
         Files.setPosixFilePermissions(folder, java.nio.file.attribute.PosixFilePermissions.fromString("r-xr-xr-x"));
         try {
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
               () -> collector.forgetValues().get(5, TimeUnit.SECONDS));
            assertInstanceOf(java.io.IOException.class, failure.getCause());
            assertFalse(errors.isEmpty(), "the write error is logged");
         } finally {
            Files.setPosixFilePermissions(folder, writable);
         }
      } finally {
         collector.close();
         // The final save runs after close() returns; let it finish before @TempDir cleanup.
         assertTrue(collector.awaitClosed(15, TimeUnit.SECONDS));
      }
   }

   @Test void learn012_sensitiveLiteralIsAbsentFromPredictionJournal(@TempDir Path directory) throws Exception {
      Path journal = directory.resolve("prediction.tsv");
      // 3.0 stores values locally by default (owner requirement); with value learning off the 2.x guarantee holds unchanged.
      try (var pipeline = new Pipeline(journal)) {
         pipeline.collector.learnValues = false;
         pipeline.execute(SQL);
         pipeline.collector.flush().get(5, TimeUnit.SECONDS);
      }
      assertFalse(Files.readString(journal).contains("Private value"));
      assertFalse(new PredictionHistoryFile(journal).read().getFirst().sql().contains("Private value"));
   }

   @Test void credentialLiteralIsAbsentEvenWhileLearningValues(@TempDir Path directory) throws Exception {
      Path journal = directory.resolve("prediction.tsv");
      try (var pipeline = new Pipeline(journal)) {
         pipeline.execute("ALTER USER reporter PASSWORD 'Private value'");
         pipeline.execute("SELECT * FROM Account WHERE api_key = 'Private value'");
         pipeline.collector.flush().get(5, TimeUnit.SECONDS);
      }
      assertFalse(Files.readString(journal).contains("Private value"));
      assertTrue(new PredictionHistoryFile(journal).read().stream()
         .noneMatch(row -> row.literals() || row.sql().contains("Private value")));
   }

   private static List<String> tokens(String sql) {
      return HistoryIndex.tokenize(HistoryIndex.sanitizedStatement(sql)).stream().map(HistoryIndex.Lexeme::token).toList();
   }

   @Test void samplePreviewQueriesAreNeverLearned() throws Exception {
      String connection = "preview-" + UUID.randomUUID();
      notifyExecution(connection, SQL, null, DBCExecutionPurpose.META);
      assertEquals(0, HistoryCapture.INDEX.latest(connection, "sqlite", "", "", tokens(SQL), "", Long.MAX_VALUE).size());
      assertTrue(HistoryCapture.HISTORY.statementStarts(SqlHistory.scope(connection, "sqlite", "", "")).isEmpty(), "sample preview must not train statement starts");
   }

   private static void notifyExecution(String connection, String sql, Throwable error) throws Exception {
      notifyExecution(connection, sql, error, DBCExecutionPurpose.USER);
   }

   private static void notifyExecution(String connection, String sql, Throwable error, DBCExecutionPurpose purpose) throws Exception {
      var capture = new HistoryCapture();
      var field = HistoryCapture.class.getDeclaredField("handler");
      field.setAccessible(true);
      var handler = (QMExecutionHandler) field.get(capture);
      SQLDialect dialect = proxy(SQLDialect.class, method -> method.equals("getDialectId") ? "sqlite" : null);
      DBPDataSourceContainer container = proxy(DBPDataSourceContainer.class,
         method -> method.equals("getId") ? connection : null);
      DBPDataSource dataSource = proxy(DBPDataSource.class, method -> switch (method) {
         case "getContainer" -> container;
         case "getSQLDialect" -> dialect;
         default -> null;
      });
      DBCSession session = proxy(DBCSession.class, method -> switch (method) {
         case "getPurpose" -> purpose;
         case "getDataSource" -> dataSource;
         case "getExecutionContext" -> null;
         default -> null;
      });
      DBCStatement statement = proxy(DBCStatement.class, method -> switch (method) {
         case "getSession" -> session;
         case "getQueryString" -> sql;
         default -> null;
      });
      var callback = QMExecutionHandler.class.getMethod("handleStatementExecuteEnd", DBCStatement.class,
         long.class, Throwable.class);
      try {
         Proxy.getInvocationHandler(handler).invoke(handler, callback, new Object[] {statement, 0L, error});
      } catch (Throwable failure) {
         if (failure instanceof Exception exception) throw exception;
         throw new AssertionError(failure);
      }
      HistoryCapture.FEEDBACK.barrier().get(5, TimeUnit.SECONDS);
   }

   @SuppressWarnings("unchecked")
   private static <T> T proxy(Class<T> type, java.util.function.Function<String,Object> value) {
      return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
         if (method.getName().equals("toString")) return type.getSimpleName() + " test proxy";
         if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
         if (method.getName().equals("equals")) return proxy == args[0];
         Object result = value.apply(method.getName());
         if (result != null || !method.getReturnType().isPrimitive()) return result;
         if (method.getReturnType() == boolean.class) return false;
         if (method.getReturnType() == char.class) return '\0';
         return 0;
      });
   }

   private final class Pipeline implements AutoCloseable {
      final HistoryIndex history;
      final FeedbackCollector collector;
      final SchemaGraph graph = new SchemaGraph();

      Pipeline() { this(new HistoryIndex(), workspace.resolve("prediction.tsv")); }
      Pipeline(Path journal) { this(new HistoryIndex(), journal); }
      Pipeline(HistoryIndex history, Path journal) {
         this.history = history;
         collector = new FeedbackCollector(history, graph);
         if (journal != null) collector.open(journal, error -> fail(error));
      }
      void execute(String sql) {
         collector.confirmed(null, "connection-a", "sqlite", "catalog", "main", sql,
            HistoryIndex.ObservationType.EXECUTION);
      }
      void await() throws Exception { collector.barrier().get(5, TimeUnit.SECONDS); }
      long count(String connection, String sql) { return count(connection, "catalog", "main", sql); }
      long count(String connection, String catalog, String schema, String sql) {
         return history.latest(connection, "sqlite", catalog, schema, tokens(sql), "", Long.MAX_VALUE).stream()
            .mapToLong(HistoryIndex.HistoryRecord::observations).sum();
      }
      long modelObservations(String connection) {
         var evidence = history.lookup(connection, "sqlite", "catalog", "main", HistoryIndex.site("", 0), List.of(), List.of(),
            List.of("SELECT"), List.of("SELECT"), System.currentTimeMillis());
         return evidence.ngrams().getFirst().raw()[0];
      }
      @Override public void close() throws Exception {
         collector.flush().get(5, TimeUnit.SECONDS);
         collector.close();
         if (!collector.awaitClosed(15, TimeUnit.SECONDS)) throw new java.io.IOException("feedback worker did not stop");
      }
   }
}
