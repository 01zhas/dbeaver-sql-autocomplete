package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class ReleaseAcceptanceTest {
   private static final String PREFIX = "SELECT * FROM records r WHERE r.flag IS ";
   private static final long TIME = 2_000_000L;

   @ParameterizedTest
   @ValueSource(strings = {"und", "en-US", "tr-TR"})
   @DisplayName("ADM-OPENING")
   void openingKeepsTypedCaseAndStagesSelect(String locale) {
      Locale saved = Locale.getDefault();
      try {
         Locale.setDefault(Locale.forLanguageTag(locale));
         assertFirstOpening("S", "ELECT");
         assertFirstOpening("sel", "ect");
         assertFirstOpening("SeL", "ECT");
         assertFirstOpening("SELECT", " * FROM ");
         assertFirstOpening("SELECT *", " FROM ");
         assertTrue(opening(" ").isEmpty());
         assertNull(opening("SELECT * FROM "));
      } finally {
         Locale.setDefault(saved);
      }
   }

   @Test
   @DisplayName("ADM-HISTORY")
   void confirmedHistoryImprovesCompletionAndStaysInItsConnection() {
      var history = new HistoryIndex();
      var a = PredictionProbe.context(PREFIX, PREFIX.length(), "A");
      var b = PredictionProbe.context(PREFIX, PREFIX.length(), "B");
      assertEquals("", predict(history, a), "Default evidence cannot guess a predicate");
      for (int i = 0; i < 8; i++) {
         history.observe("A", "postgresql", "A" + i, PREFIX + "NULL", TIME, HistoryIndex.ObservationType.EXECUTION);
         history.observe("B", "postgresql", "B" + i, PREFIX + "TRUE", TIME, HistoryIndex.ObservationType.EXECUTION);
      }
      assertEquals("NULL", predict(history, a));
      assertEquals("TRUE", predict(history, b));
      history.clear("A");
      assertEquals("", predict(history, a), "Clear removes influence from every index");
      assertEquals("TRUE", predict(history, b));
   }

   @Test
   @DisplayName("ADM-AMBIGUOUS")
   void ambiguousOrUnavailableObjectsAreNotInvented() {
      String query = "SELECT * FROM reco";
      var context = PredictionProbe.context(query, query.length(), "A");
      var history = new HistoryIndex();
      assertEquals("", predict(history, context));
      assertEquals("", PredictionProbe.predict(history, context, List.of("records", "recordings"), TIME));
      assertEquals("rds", PredictionProbe.predict(history, context, List.of("records", "customers"), TIME),
         "The same probe must predict when a metadata match is unambiguous");
      history.observe("A", "postgresql", "run", "SELECT * FROM records", TIME, HistoryIndex.ObservationType.EXECUTION);
      assertEquals("", predict(history, context), "History must not restore a removed/unavailable identifier");
   }

   @Test
   @DisplayName("ADM-RIGHT-TEXT")
   void learnedReplayDoesNotDuplicateExistingTokenOrRecoverLiteral() {
      var history = new HistoryIndex();
      String privateMarker = "SQLGHOST_QA_PRIVATE_literal";
      history.observe("A", "postgresql", "run", PREFIX + "NULL", TIME, HistoryIndex.ObservationType.EXECUTION);
      history.observe("A", "postgresql", "literal", "SELECT * FROM records r WHERE r.name = '" + privateMarker + "'", TIME,
         HistoryIndex.ObservationType.EXECUTION);
      String source = "SELECT '😃 statement before';\r\n" + PREFIX + "NULL;\r\nSELECT 2";
      int cursor = source.indexOf(PREFIX) + PREFIX.length();
      var context = PredictionProbe.context(source, cursor, "A");
      String suffix = predict(history, context);
      assertEquals("", suffix);
      String document = source.substring(0, cursor) + suffix + source.substring(cursor);
      assertEquals(source, document);
      assertEquals("NULL;\r\nSELECT 2", document.substring(cursor + suffix.length()));
      String prefix = "SELECT * FROM records r WHERE r.name = ";
      var expression = PredictionProbe.context(prefix, prefix.length(), "A");
      assertFalse(predict(history, expression).contains(privateMarker));
      assertEquals("NULL", predict(history, PredictionProbe.context(PREFIX, PREFIX.length(), "A")),
         "Probe can replay safe SQL in the same history");
   }

   @Test
   @DisplayName("ADM-LIFECYCLE")
   void obsoleteSnapshotsAndDismissedSuggestionsCannotBeAccepted() {
      record Snapshot(String editor, int cursor, long revision, String connection) {}
      var request = new Snapshot("editor", 2, 10, "A");
      assertTrue(PredictionEngine.current(57, 57, request, request, null));
      assertFalse(PredictionEngine.current(56, 57, request, request, null));
      assertFalse(PredictionEngine.current(57, 57, request, new Snapshot("editor", 5, 10, "A"), null));
      assertFalse(PredictionEngine.current(57, 57, request, new Snapshot("another editor", 2, 10, "A"), null));
      assertFalse(PredictionEngine.current(57, 57, request, new Snapshot("editor", 2, 11, "A"), null));
      assertFalse(PredictionEngine.current(57, 57, request, new Snapshot("editor", 2, 10, "B"), null));
      assertFalse(PredictionEngine.current(57, 57, request, request, request));
   }

   @Test
   @DisplayName("ADM-PERSIST-CORRUPT")
   void compatibleRowsSurviveCorruptRowsAndProcessRestart(@TempDir Path workspace) throws Exception {
      Path path = workspace.resolve("prediction.tsv");
      var history = new PredictionHistoryFile(path);
      history.remember(row("A", 1));
      history.remember(row("B", 2));
      history.write();
      String data = Files.readString(path).replaceFirst("\\R", "\ninvalid\t@@@@\tbroken\tNaN\tEXECUTION\t@@@@\n");
      Files.writeString(path, data);

      var restarted = new PredictionHistoryFile(path);
      assertEquals(List.of(row("A", 1), row("B", 2)), restarted.read());
      restarted.clear("A");
      restarted.write();
      assertEquals(List.of(row("B", 2)), new PredictionHistoryFile(path).read());
   }

   @Test
   @DisplayName("ADM-PERSIST-UTF8")
   void truncatedUtf8AtEndDoesNotPreventRecoveryOfValidRows(@TempDir Path workspace) throws Exception {
      Path path = workspace.resolve("prediction.tsv");
      var history = new PredictionHistoryFile(path);
      history.remember(row("A", 1));
      history.remember(row("B", 2));
      history.write();
      Files.write(path, new byte[] {(byte) 0xc3}, StandardOpenOption.APPEND);

      assertEquals(List.of(row("A", 1), row("B", 2)), new PredictionHistoryFile(path).read());
   }

   @ParameterizedTest
   @ValueSource(ints = {0, 1, 100, 499, 500, 501, 1000, 4999, 5000, 5001, 9999, 10000, 10001, 100000})
   @DisplayName("ADM-HISTORY-LIMITS")
   void historyEvictsOldestAcrossIndividualAndGlobalLimits(int observations, @TempDir Path workspace) {
      var journal = new PredictionHistoryFile(workspace.resolve("prediction.tsv"));
      for (int i = 0; i < observations; i++) {
         journal.remember(row(observations <= 5001 ? "A" : "ABC".substring(i % 3, i % 3 + 1), i));
      }
      var ids = journal.ids();
      int expected = Math.min(observations, observations <= 5001 ? 5_000 : 10_000);
      assertEquals(expected, ids.size());
      if (observations != 0) assertTrue(ids.contains("row-" + (observations - 1)));
      if (observations > expected) assertFalse(ids.contains("row-0"));
   }

   @Test
   @DisplayName("ADM-LIKE-CURSOR")
   void likeTemplateKeepsRightTextAndPlacesCaretBetweenWildcards() {
      String prefix = "select * from customers c where c.name li";
      String right = " AND c.enabled";
      int cursor = prefix.length();
      String source = prefix + right;
      var context = SqlCompletionContext.analyze(source, cursor, true);
      assertNotNull(context);
      var choice = SqlSyntax.likeTemplate(context.syntax(), prefix);
      assertNotNull(choice);
      String actual = source.substring(0, cursor) + choice.suffix() + source.substring(cursor);
      int newCaret = cursor + choice.suffix().length() - choice.cursorBack();
      assertEquals("select * from customers c where c.name like '%%' AND c.enabled", actual);
      assertEquals("select * from customers c where c.name like '%", actual.substring(0, newCaret));
      assertEquals("%' AND c.enabled", actual.substring(newCaret));
   }

   @ParameterizedTest
   @ValueSource(ints = {0, 1, 2, 511, 512, 513, 4095, 4096, 4097, 8191, 8192, 8193, 65535, 65536, 65537, 100000, 1000000})
   @DisplayName("ADM-SQL-LIMITS")
   void boundarySizedDocumentsProduceOnlyAnInScopeResultOrASafeRefusal(int size) {
      String query = "SELECT a.ver FROM audited a";
      String document = SqlScenarios.padded(query, size, "\r\n");
      assertEquals(size, document.length());
      int cursor = document.lastIndexOf("ver") + 3;
      if (size < query.length()) {
         assertDoesNotThrow(() -> SqlCompletionContext.analyze(document, document.length()));
         return;
      }
      var context = SqlCompletionContext.analyze(document, cursor);
      if (context != null && context.target() != null) {
         assertEquals("audited", context.target().relation().table().key());
      }
      if (size < 8192) assertNotNull(context == null ? null : context.target(),
         "References inside the supported SQL size must resolve");
   }

   private static PredictionHistoryFile.Entry row(String connection, int index) {
      return new PredictionHistoryFile.Entry(connection, "postgresql", "row-" + index, "SELECT 1", TIME + index,
         HistoryIndex.ObservationType.EXECUTION);
   }

   private static String predict(HistoryIndex history, PredictionEngine.SQLContext context) {
      return PredictionProbe.predict(history, context, List.of(), TIME);
   }

   private static void assertFirstOpening(String sql, String suffix) {
      var choices = opening(sql);
      assertNotNull(choices);
      assertFalse(choices.isEmpty());
      assertEquals(suffix, choices.getFirst().suffix(), sql);
   }

   private static List<CompletionChoices.Choice> opening(String sql) {
      var context = SqlCompletionContext.analyze(sql, sql.length());
      return SqlSyntax.openingChoices(context == null ? null : context.syntax(), sql, false, List.of(), Map.of());
   }
}
