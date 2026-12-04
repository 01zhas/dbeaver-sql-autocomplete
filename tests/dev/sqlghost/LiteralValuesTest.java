package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;

/** Literal values learned from executed SQL are offered only in the same column, operator and scope. */
public class LiteralValuesTest {
   private static final long NOW = 1_800_000_000_000L, DAY = 86_400_000L;
   private static final List<String> failures = new ArrayList<>();
   private static int ids;

   private static void learn(HistoryIndex index, String sql, long timestamp) {
      learn(index, "db", "main", sql, timestamp);
   }

   private static void learn(HistoryIndex index, String connection, String schema, String sql, long timestamp) {
      index.observe(new PredictionHistoryFile.Entry(connection, "sqlite", PredictionHistoryFile.LITERAL_ID + ids++, sql, timestamp,
         HistoryIndex.ObservationType.EXECUTION, "", schema), false);
   }

   private static List<String> offered(HistoryIndex index, String connection, String schema, String marked) {
      int caret = marked.indexOf('|');
      String sql = marked.substring(0, caret) + marked.substring(caret + 1);
      return LiteralValues.suggestions(index, connection, "sqlite", "", schema, sql, caret, NOW).stream()
         .map(LiteralValues.Suggestion::insertion).toList();
   }

   private static void expect(HistoryIndex index, String marked, String... insertions) {
      expectIn(index, "db", "main", marked, insertions);
   }

   private static void expectIn(HistoryIndex index, String connection, String schema, String marked, String... insertions) {
      var actual = offered(index, connection, schema, marked);
      if (!actual.equals(List.of(insertions))) failures.add(marked.replace("\n", "\\n") + " -> " + actual + ", expected " + List.of(insertions));
   }

   public static void main(String[] args) throws Exception {
      var index = new HistoryIndex();
      learn(index, "SELECT * FROM Album al\nWHERE al.Title = 'Jackson'", NOW);

      // One execution is enough; partial input, auto-closed quote, alias rename and line breaks.
      expect(index, "SELECT * FROM Album al WHERE al.Title = '|", "Jackson'");
      expect(index, "SELECT * FROM Album al WHERE al.Title = '|'", "Jackson");
      expect(index, "SELECT * FROM Album al WHERE al.Title = 'Jac|'", "kson");
      expect(index, "SELECT * FROM Album al WHERE al.Title = 'jac|'", "kson");
      expect(index, "SELECT * FROM Album al WHERE al.Title = |", "'Jackson'");
      expect(index, "select * from Album record\r\nwhere record.Title = '|'", "Jackson");
      expect(index, "SELECT * FROM Album WHERE Title = '|'", "Jackson");
      expect(index, "SELECT * FROM Album al WHERE al.Title = 'Jackson|'");

      // Issue #17: the GIF rehearsal statement, multi-column projection and line breaks, one execution.
      var demo = new HistoryIndex();
      learn(demo, "SELECT c.FirstName, c.LastName\nFROM Customer c\nWHERE c.Country = 'Canada'", NOW);
      expect(demo, "SELECT c.FirstName, c.LastName FROM Customer c WHERE c.Country = |", "'Canada'");
      expect(demo, "SELECT c.FirstName, c.LastName\nFROM Customer c\nWHERE c.Country = '|'", "Canada");
      // Issue #17: block selection and multiple carets get no suggestion of any kind; one plain caret does.
      check(EditorPredictionEligibility.singleCaret(true, true, false, 2, 0), "one caret in a focused editable editor");
      check(!EditorPredictionEligibility.singleCaret(true, true, true, 2, 0), "block selection offers nothing");
      check(!EditorPredictionEligibility.singleCaret(true, true, false, 4, 0), "several carets offer nothing");
      check(!EditorPredictionEligibility.singleCaret(true, true, false, 2, 3), "a selection offers nothing");
      check(!EditorPredictionEligibility.singleCaret(true, false, false, 2, 0), "a read-only editor offers nothing");
      check(!EditorPredictionEligibility.singleCaret(false, true, false, 2, 0), "an unfocused editor offers nothing");

      // Isolation: other table, column, operator, schema and connection get nothing.
      expect(index, "SELECT * FROM Artist ar WHERE ar.Name = '|'");
      expect(index, "SELECT * FROM Artist ar WHERE ar.Title = '|'");
      expect(index, "SELECT * FROM Album al WHERE al.Name = '|'");
      expect(index, "SELECT * FROM Album al WHERE al.Title <> '|'");
      expect(index, "SELECT * FROM Album al WHERE al.Title LIKE '|'");
      expectIn(index, "db", "archive", "SELECT * FROM Album al WHERE al.Title = '|'");
      expectIn(index, "other", "main", "SELECT * FROM Album al WHERE al.Title = '|'");
      expect(index, "SELECT * FROM Album al JOIN Artist ar ON ar.ArtistId = al.ArtistId WHERE ar.Title = '|'");

      // Numbers, dates, NULL and booleans.
      learn(index, "SELECT * FROM Track WHERE AlbumId = 42 AND UnitPrice = 0.99 AND Milliseconds > -5", NOW);
      learn(index, "SELECT * FROM Invoice WHERE InvoiceDate = DATE '2024-01-01' AND BillingDate = '2021-01-31 10:00:00'", NOW);
      learn(index, "SELECT * FROM Track WHERE Composer IS NULL AND Explicit = TRUE AND Bytes IS NOT NULL", NOW);
      expect(index, "SELECT * FROM Track WHERE AlbumId = |", "42");
      expect(index, "SELECT * FROM Track WHERE AlbumId = 4|", "2");
      expect(index, "SELECT * FROM Track WHERE UnitPrice = |", "0.99");
      expect(index, "SELECT * FROM Track WHERE Milliseconds > |", "-5");
      expect(index, "SELECT * FROM Invoice WHERE InvoiceDate = |", "DATE '2024-01-01'");
      expect(index, "SELECT * FROM Invoice WHERE InvoiceDate = DATE '|'", "2024-01-01");
      expect(index, "SELECT * FROM Invoice WHERE BillingDate = '2021|'", "-01-31 10:00:00");
      expect(index, "SELECT * FROM Track WHERE Composer IS |", "NULL");
      expect(index, "SELECT * FROM Track WHERE Composer IS NU|", "LL");
      expect(index, "SELECT * FROM Track WHERE Bytes IS NOT |", "NULL");
      expect(index, "SELECT * FROM Track WHERE Explicit = |", "TRUE");

      // IN / NOT IN, BETWEEN, LIKE / NOT LIKE.
      learn(index, "SELECT * FROM Orders WHERE status IN ('ACTIVE', 'PENDING') AND kind NOT IN (1, 2)", NOW);
      learn(index, "SELECT * FROM Invoice WHERE Total BETWEEN 10 AND 20", NOW);
      learn(index, "SELECT * FROM Artist WHERE Name LIKE 'Jack%' AND Name NOT LIKE '%Band'", NOW);
      expect(index, "SELECT * FROM Orders WHERE status IN (|", "'ACTIVE', 'PENDING')", "'ACTIVE'", "'PENDING'");
      expect(index, "SELECT * FROM Orders WHERE status IN (|)", "'ACTIVE', 'PENDING'", "'ACTIVE'", "'PENDING'");
      expect(index, "SELECT * FROM Orders WHERE status IN ('ACTIVE', |)", "'PENDING'");
      expect(index, "SELECT * FROM Orders WHERE status NOT IN (|");
      expect(index, "SELECT * FROM Orders WHERE kind NOT IN (|", "1, 2)", "1", "2");
      expect(index, "SELECT * FROM Invoice WHERE Total BETWEEN |", "10 AND 20", "10");
      expect(index, "SELECT * FROM Invoice WHERE Total BETWEEN 10 AND |", "20");
      expect(index, "SELECT * FROM Artist WHERE Name LIKE '|'", "Jack%");
      expect(index, "SELECT * FROM Artist WHERE Name NOT LIKE '|'", "%Band");

      // Competing values: frequency, then recency; original case and spelling kept.
      var ranked = new HistoryIndex();
      for (int i = 0; i < 3; i++) learn(ranked, "SELECT * FROM Orders WHERE status = 'ACTIVE'", NOW - i);
      learn(ranked, "SELECT * FROM Orders WHERE status = 'PENDING'", NOW);
      learn(ranked, "SELECT * FROM Orders WHERE status = 'Cancelled'", NOW - 200 * DAY);
      learn(ranked, "SELECT * FROM Orders WHERE status = 'Cancelled'", NOW - 200 * DAY);
      expect(ranked, "SELECT * FROM Orders WHERE status = '|'", "ACTIVE", "PENDING", "Cancelled");
      expect(ranked, "SELECT * FROM Orders WHERE status = 'c|'", "ancelled");

      // Dialect escaping and Unicode are kept as written.
      learn(index, "SELECT * FROM Artist WHERE Name = 'O''Brien' OR Name = 'Жанна Агузарова'", NOW);
      expect(index, "SELECT * FROM Artist WHERE Name = 'O|'", "''Brien");
      expect(index, "SELECT * FROM Artist WHERE Name = 'Жа|", "нна Агузарова'");

      // Right context: no closing duplicate, and no value that breaks an existing clause.
      expect(index, "SELECT * FROM Album al WHERE al.Title = '|'\nORDER BY Title", "Jackson");
      expect(index, "SELECT * FROM Orders WHERE status IN (|)\nAND kind = 1", "'ACTIVE', 'PENDING'", "'ACTIVE'", "'PENDING'");

      // Secrets and rows stored without values (pre-3.0 journal, learning off) are never values.
      var safe = new HistoryIndex();
      learn(safe, "ALTER USER bob PASSWORD 'secret'", NOW);
      learn(safe, "SELECT * FROM Account WHERE password = 'hunter2'", NOW);
      safe.observe(new PredictionHistoryFile.Entry("db", "sqlite", "legacy", HistoryIndex.sanitizedStatement(
         "SELECT * FROM Album WHERE Title = 'Jackson'"), NOW, HistoryIndex.ObservationType.EXECUTION, "", "main"), false);
      expect(safe, "SELECT * FROM Account WHERE password = '|'");
      expect(safe, "SELECT * FROM Album WHERE Title = '|'");
      check(LiteralValues.sensitive("CREATE USER x IDENTIFIED BY 'p'"), "credential statement must be sensitive");

      // Unterminated strings (text typed up to the caret) are never values; an open string can be closed for acceptance.
      check(LiteralValues.extract("SELECT * FROM Album WHERE Title = 'Jac").isEmpty(), "unterminated string learned");
      check(LiteralValues.extract("SELECT * FROM Artist WHERE Name = 'O''").isEmpty(), "open escaped string learned");
      check(LiteralValues.closeOpenString("SELECT 1 WHERE a = 'O''Brien").equals("SELECT 1 WHERE a = 'O''Brien'"), "close open string");
      check(LiteralValues.closeOpenString("SELECT 1 WHERE a = 'x'").equals("SELECT 1 WHERE a = 'x'"), "closed string unchanged");

      // Persistence: values survive a journal round trip; only marked rows restore values.
      var journal = java.nio.file.Files.createTempFile("sqlghost-values", ".tsv");
      try {
         var file = new PredictionHistoryFile(journal);
         file.remember(new PredictionHistoryFile.Entry("db", "sqlite", PredictionHistoryFile.LITERAL_ID + "a",
            "SELECT * FROM Album WHERE Title = 'Jackson'", NOW, HistoryIndex.ObservationType.EXECUTION, "", "main"));
         file.write();
         var restored = new HistoryIndex();
         for (var entry : new PredictionHistoryFile(journal).read()) restored.observe(entry, false);
         expect(restored, "SELECT * FROM Album WHERE Title = '|'", "Jackson");
      } finally {
         java.nio.file.Files.deleteIfExists(journal);
      }

      // Bounded memory and latency.
      var bounded = new HistoryIndex();
      for (int i = 0; i < 5_000; i++) learn(bounded, "SELECT * FROM Orders WHERE code = 'C" + i + "'", NOW + i);
      int kept = offered(bounded, "db", "main", "SELECT * FROM Orders WHERE code = '|'").size();
      check(kept == LiteralValues.MAX_SUGGESTIONS, "suggestions must be capped: " + kept);
      check(bounded.values("db", "sqlite", "", "main", new LiteralValues.Site("orders", "code", "=", LiteralValues.SINGLE), NOW).size()
         <= HistoryIndex.MAX_VALUES_PER_SITE, "values per site must be bounded");
      long started = System.nanoTime();
      for (int i = 0; i < 1_000; i++) offered(bounded, "db", "main", "SELECT * FROM Orders WHERE code = 'C49|'");
      double perCall = (System.nanoTime() - started) / 1_000 / 1e6;
      check(perCall < 5, "value lookup too slow: " + perCall + " ms");

      literalReplay();

      if (!failures.isEmpty()) throw new AssertionError(failures.size() + " literal value failures:\n" + String.join("\n", failures));
      System.out.printf("Literal value completion passed (%.3f ms per lookup)%n", perCall);
   }

   /** #50: exact history continues through a literal only with the single learned value for that comparison. */
   private static String replayed(HistoryIndex index, boolean values, String sql) {
      var engine = new PredictionEngine(index);
      engine.replayValues = () -> values;
      var context = PredictionEngine.scopedContext("db", "sqlite", "", "main", sql, sql.length(), "replay");
      java.util.function.BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> offered = (state, expected) ->
         PredictionEngine.candidates(state, List.of("Country", "Email", "SupportRepId"), List.of(), List.of(), true);
      return engine.latestExact(context, offered, Long.MAX_VALUE, true, "", "main").insertionText();
   }

   private static void literalReplay() {
      long now = System.currentTimeMillis();
      String typed = "SELECT * FROM Customer c WHERE ";
      var one = new HistoryIndex();
      for (int i = 0; i < 2; i++) learn(one, "SELECT * FROM Customer c WHERE c.Country = 'Canada' ORDER BY c.Email", now);
      String through = replayed(one, true, typed);
      check(through.contains("'Canada' ORDER BY c.Email"), "single learned value must continue the replay: " + through);
      String off = replayed(one, false, typed);
      check(!off.contains("'") && off.endsWith("="), "value learning off must stop at the literal: " + off);
      check(!replayed(one, true, typed + "c.Country = 'C").contains("ORDER"), "a typed partial literal never replays past it");

      var two = new HistoryIndex();
      learn(two, "SELECT * FROM Customer c WHERE c.Country = 'Canada' ORDER BY c.Email", now);
      learn(two, "SELECT * FROM Customer c WHERE c.Country = 'Brazil' ORDER BY c.Email", now);
      String contested = replayed(two, true, typed);
      check(!contested.contains("'") && contested.endsWith("="), "two learned values must stop at the literal: " + contested);

      var number = new HistoryIndex();
      learn(number, "SELECT * FROM Customer c WHERE c.SupportRepId = 3 ORDER BY c.Email", now);
      String numeric = replayed(number, true, typed);
      check(numeric.contains("= 3 ORDER BY c.Email"), "single learned number must continue the replay: " + numeric);

      // A sanitized-only history (no learned value, e.g. a sensitive statement) still stops at the placeholder.
      var none = new HistoryIndex();
      none.observe("db", "sqlite", "plain", "SELECT * FROM Customer c WHERE c.Country = 'Canada' ORDER BY c.Email", now,
         HistoryIndex.ObservationType.EXECUTION);
      String plain = replayed(none, true, typed);
      check(!plain.contains("'"), "no learned value must stop at the literal: " + plain);
   }

   private static void check(boolean condition, String message) {
      if (!condition) failures.add(message);
   }
}
