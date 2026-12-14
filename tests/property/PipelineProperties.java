package dev.sqlghost;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.jqwik.api.ForAll;
import net.jqwik.api.Label;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Assertions;

/**
 * Generated variants through the production Ghost Text pipeline (the golden runner's path). Seeds are fixed so a
 * failure reproduces; jqwik shrinks the {@code long} seed and reports it.
 */
class PipelineProperties {
   private record Case(String history, String marked) {}

   private static final Map<String, List<String>> SCHEMA = new LinkedHashMap<>();
   static {
      SCHEMA.put("main.Album", List.of("AlbumId", "Title", "ArtistId"));
      SCHEMA.put("main.Artist", List.of("ArtistId", "Name"));
      SCHEMA.put("main.Track", List.of("TrackId", "Name", "AlbumId", "GenreId", "Milliseconds", "UnitPrice"));
      SCHEMA.put("main.Genre", List.of("GenreId", "Name"));
      SCHEMA.put("main.Customer", List.of("CustomerId", "FirstName", "LastName", "Country"));
      SCHEMA.put("main.Invoice", List.of("InvoiceId", "CustomerId", "InvoiceDate", "Total"));
      SCHEMA.put("main.InvoiceLine", List.of("InvoiceLineId", "InvoiceId", "TrackId", "UnitPrice", "Quantity"));
   }

   private static final List<Case> CASES = List.of(
      new Case("SELECT * FROM Album al WHERE al.Title = 'x'", "SELECT * FROM Album al|"),
      new Case("SELECT * FROM Album al WHERE al.Title = 'x'", "SELECT * FROM Album al WHERE al.T|"),
      new Case("SELECT * FROM Album al JOIN Artist ar ON ar.ArtistId = al.ArtistId", "SELECT * FROM Album al JOIN Artist ar|"),
      new Case("SELECT * FROM Invoice i JOIN InvoiceLine il ON il.InvoiceId = i.InvoiceId", "SELECT * FROM Invoice i JOIN InvoiceLine il ON il.|"),
      new Case("SELECT * FROM Album al", "SELECT * FROM Al|"),
      new Case(null, "SELECT * FROM Track t WHERE t.Milli|"),
      new Case(null, "SELECT * FROM Customer c WHERE c.Coun|"),
      new Case(null, "SELECT * FROM Track t JOIN Album a ON a.AlbumId = t.Album|"),
      new Case(null, "SEL|"),
      new Case(null, "SELECT * FROM Album al WHERE b.Tit|"),
      new Case(null, "SELECT * FROM Album al WHERE al.Nope|"));

   private static final List<String> PRIORS = List.of("SELECT * FROM Artist al", "SELECT 1", "UPDATE Track SET UnitPrice = 1",
      "SELECT * FROM Genre g WHERE g.Name = 'a;b'", "-- note\nSELECT 2", "SELECT * FROM Album x WHERE x.Title = 'y'",
      "DELETE FROM Genre", "SELECT *\nFROM Customer c\nWHERE c.Country = 'n'", "WITH q AS (SELECT 1) SELECT * FROM q");
   private static final List<String> SEPARATORS = List.of(";\n", "; ", ";\n\n", "\n\n", "\r\n\r\n", "\n \t\n", ";\r\n", "\n \n");

   private static List<GoldenScenarioAcceptanceTest.Event> history(String sql, int times) {
      return sql == null ? List.of() : List.of(new GoldenScenarioAcceptanceTest.Event(HistoryIndex.ObservationType.EXECUTION,
         times, "a", null, "main", sql));
   }

   private static String predict(String marked, List<GoldenScenarioAcceptanceTest.Event> history, Map<String, List<String>> schema) {
      try {
         return GoldenScenarioAcceptanceTest.insertion(GoldenScenarioAcceptanceTest.scenario("p", "sqlite", "a", "main", marked, true,
            schema, history));
      } catch (Exception error) {
         throw new AssertionError(error);
      }
   }

   private static String predict(String marked, Case base) { return predict(marked, history(base.history(), 2), SCHEMA); }

   @Property(tries = 1500, seed = "30001")
   @Label("PROP-INDEPENDENT-POSITION earlier independent statements do not change the prediction")
   void independentEarlierStatementsDoNotMatter(@ForAll long seed) {
      var random = new Random(seed);
      var base = CASES.get(random.nextInt(CASES.size()));
      var prefix = new StringBuilder();
      for (int i = 0, n = 1 + random.nextInt(4); i < n; i++)
         prefix.append(PRIORS.get(random.nextInt(PRIORS.size()))).append(SEPARATORS.get(random.nextInt(SEPARATORS.size())));
      String alone = predict(base.marked(), base);
      String placed = predict(prefix + base.marked(), base);
      Assertions.assertEquals(alone, placed, () -> "Earlier statements changed the prediction:\n" + prefix + base.marked());
   }

   @Property(tries = 1500, seed = "30002")
   @Label("PROP-LINE-BREAK one line break preserves the SQL context")
   void singleLineBreaksPreserveContext(@ForAll long seed) {
      var random = new Random(seed);
      var base = CASES.get(random.nextInt(CASES.size()));
      String marked = base.marked();
      int caret = marked.indexOf('|');
      String[] breaks = {"\n", "\r\n", "\r", "\n  ", "\n\t", "\r\n    "};
      var text = new StringBuilder();
      boolean changed = false;
      for (int i = 0; i < marked.length(); i++) {
         char c = marked.charAt(i);
         // Only spaces between tokens before the caret's line; never inside the caret's own token or a quote.
         if (c == ' ' && i < caret && marked.lastIndexOf('\'', i) == marked.lastIndexOf('\'', caret) && random.nextInt(3) == 0
               && marked.indexOf(' ', i + 1) >= 0 && marked.indexOf(' ', i + 1) < caret) {
            text.append(breaks[random.nextInt(breaks.length)]);
            changed = true;
         } else text.append(c);
      }
      if (!changed) return;
      String alone = predict(marked, base), formatted = predict(text.toString(), base);
      Assertions.assertEquals(alone.strip().replaceAll("\\s+", " "), formatted.strip().replaceAll("\\s+", " "),
         () -> "Line breaks changed the prediction:\n" + text);
   }

   @Property(tries = 1500, seed = "30003")
   @Label("PROP-COMMENT-BOUNDARY comments with semicolons and blank lines are not statement boundaries")
   void commentsDoNotCreateBoundaries(@ForAll long seed) {
      var random = new Random(seed);
      var base = CASES.get(random.nextInt(CASES.size()));
      String marked = base.marked();
      var spaces = new ArrayList<Integer>();
      for (int i = 0; i < marked.indexOf('|'); i++) if (marked.charAt(i) == ' ') spaces.add(i);
      if (spaces.isEmpty()) return;
      int at = spaces.get(random.nextInt(spaces.size()));
      String[] comments = {" /* ; */ ", " /* \n\n ; */ ", " -- ;\n", " /*;\r\n\r\n*/ ", " -- x; y\r\n"};
      String commented = marked.substring(0, at) + comments[random.nextInt(comments.length)] + marked.substring(at + 1);
      String alone = predict(marked, base), placed = predict(commented, base);
      // An exact replay may stop before the comment; it must never offer anything different or longer by mistake.
      Assertions.assertTrue(placed.isEmpty() || alone.startsWith(placed) || placed.startsWith(alone),
         () -> "Comment changed the prediction: " + placed + " vs " + alone + "\n" + commented);
      Assertions.assertTrue(!alone.isEmpty() || placed.isEmpty(), () -> "Comment produced an offer where there was none:\n" + commented);
   }

   private record Generated(Map<String, List<String>> schema, List<String> queries) {}

   private static String word(Random random) {
      String[] syllables = {"ka", "lo", "mi", "tor", "un", "ves", "dra", "pel", "qu", "zi", "nor", "bet"};
      var word = new StringBuilder();
      for (int i = 0, n = 2 + random.nextInt(3); i < n; i++) word.append(syllables[random.nextInt(syllables.length)]);
      return word.toString();
   }

   private static Generated generate(Random random) {
      var schema = new LinkedHashMap<String, List<String>>();
      var tables = new ArrayList<String>();
      for (int t = 0, n = 2 + random.nextInt(4); t < n; t++) {
         String table = "T" + word(random) + t;
         var columns = new ArrayList<String>();
         columns.add("id");
         for (int c = 0, m = 1 + random.nextInt(6); c < m; c++) columns.add(word(random) + "_" + c);
         schema.put("main." + table, columns);
         tables.add(table);
      }
      var queries = new ArrayList<String>();
      for (int q = 0, n = random.nextInt(5); q < n; q++) {
         String a = tables.get(random.nextInt(tables.size())), b = tables.get(random.nextInt(tables.size()));
         var ca = schema.get("main." + a); var cb = schema.get("main." + b);
         String colA = ca.get(random.nextInt(ca.size())), colB = cb.get(random.nextInt(cb.size()));
         queries.add(switch (random.nextInt(4)) {
            case 0 -> "SELECT * FROM " + a + " x WHERE x." + colA + " = 'v" + random.nextInt(99) + "'";
            case 1 -> "SELECT x." + colA + " FROM " + a + " x JOIN " + b + " y ON y." + colB + " = x." + colA;
            case 2 -> "SELECT x." + colA + ", COUNT(*) FROM " + a + " x GROUP BY x." + colA + " ORDER BY 2 DESC";
            default -> "SELECT * FROM " + a + " x WHERE x." + colA + " > " + random.nextInt(1000) + " AND x." + colA + " IS NOT NULL";
         });
      }
      return new Generated(schema, queries);
   }

   private static String cut(Random random, Generated generated) {
      String query = generated.queries().isEmpty() || random.nextBoolean()
         ? "SELECT * FROM " + generated.schema().keySet().iterator().next().substring(5) + " x WHERE x.id = 1 AND x."
            + generated.schema().values().iterator().next().getLast() + " = 2"
         : generated.queries().get(random.nextInt(generated.queries().size()));
      var ends = new ArrayList<Integer>();
      for (int i = 1; i <= query.length(); i++) if (i == query.length() || !Character.isLetterOrDigit(query.charAt(i)) && query.charAt(i) != '_')
         if (Character.isLetterOrDigit(query.charAt(i - 1)) || query.charAt(i - 1) == '.') ends.add(i);
      int end = ends.get(random.nextInt(ends.size()));
      // Optionally drop the end of the last word so the caret sits inside a partial identifier.
      int drop = random.nextInt(3);
      while (drop-- > 0 && end > 1 && Character.isLetterOrDigit(query.charAt(end - 1)) && Character.isLetterOrDigit(query.charAt(end - 2))) end--;
      return query.substring(0, end) + "|";
   }

   @net.jqwik.api.Example
   @Label("REG-GLUED-KEYWORD no keyword is glued to a finished column")
   void noKeywordGluedToColumn() throws Exception {
      var history = List.of(new GoldenScenarioAcceptanceTest.Event(HistoryIndex.ObservationType.EXECUTION, 2, "a", null, "main",
         "SELECT x.total FROM orders x"));
      var scenario = GoldenScenarioAcceptanceTest.scenario("p", "sqlite", "a", "main", "SELECT x.total|", true,
         Map.of("main.orders", List.of("id", "total")), history);
      String insertion = GoldenScenarioAcceptanceTest.insertion(scenario);
      Assertions.assertTrue(insertion.isEmpty() || Character.isWhitespace(insertion.charAt(0)), insertion);
   }

   @Property(tries = 2500, seed = "30004")
   @Label("PROP-NO-INVENTION predictions use only known identifiers and never copy literals")
   void predictionsInventNothing(@ForAll long seed) throws Exception {
      var random = new Random(seed);
      var generated = generate(random);
      var history = new ArrayList<GoldenScenarioAcceptanceTest.Event>();
      for (String query : generated.queries()) history.add(new GoldenScenarioAcceptanceTest.Event(
         HistoryIndex.ObservationType.EXECUTION, 1 + random.nextInt(3), "a", null, "main", query));
      String marked = cut(random, generated);
      var scenario = GoldenScenarioAcceptanceTest.scenario("p", "sqlite", "a", "main", marked, random.nextInt(5) > 0,
         generated.schema(), history);
      String insertion = GoldenScenarioAcceptanceTest.insertion(scenario);
      Assertions.assertEquals(insertion, GoldenScenarioAcceptanceTest.insertion(scenario), () -> "Nondeterministic: " + marked);
      Assertions.assertEquals(List.of(), GoldenScenarioAcceptanceTest.invented(scenario, insertion), () -> marked + " -> " + insertion);
      Assertions.assertFalse(insertion.contains("'v"), () -> "Copied a historical literal: " + marked + " -> " + insertion);
      if (!scenario.warm()) Assertions.assertFalse(insertion.matches("(?s).*\\bT[a-z]+\\d.*") && !marked.contains(insertion.strip()),
         () -> "Cold metadata produced an unverified table: " + insertion);
   }

   @Property(tries = 1000, seed = "30005")
   @Label("PROP-SCOPE-ISOLATION history of another connection or schema does not change the prediction")
   void otherScopesDoNotLeak(@ForAll long seed) {
      var random = new Random(seed);
      var generated = generate(random);
      String marked = cut(random, generated);
      var foreign = new ArrayList<GoldenScenarioAcceptanceTest.Event>();
      for (String query : generated.queries()) {
         boolean otherConnection = random.nextBoolean();
         foreign.add(new GoldenScenarioAcceptanceTest.Event(HistoryIndex.ObservationType.EXECUTION, 1 + random.nextInt(5),
            otherConnection ? "b" : "a", otherConnection ? null : "other", otherConnection ? "main" : "archive", query));
      }
      Assertions.assertEquals(predict(marked, List.of(), generated.schema()), predict(marked, foreign, generated.schema()),
         () -> "Foreign history leaked into " + marked);
   }

   @Property(tries = 800, seed = "30006")
   @Label("PROP-RIGHT-CONTEXT a continuation never repeats SQL already on the next line")
   void rightContextIsNotDuplicated(@ForAll long seed) {
      var random = new Random(seed);
      var generated = generate(random);
      if (generated.queries().isEmpty()) return;
      String query = generated.queries().get(random.nextInt(generated.queries().size()));
      var spaces = new ArrayList<Integer>();
      for (int i = 0; i < query.length(); i++) if (query.charAt(i) == ' ' && query.lastIndexOf('\'', i) < 0) spaces.add(i);
      int at = spaces.get(random.nextInt(spaces.size()));
      String marked = query.substring(0, at) + "|\n" + query.substring(at + 1);
      var history = List.of(new GoldenScenarioAcceptanceTest.Event(HistoryIndex.ObservationType.EXECUTION, 3, "a", null, "main", query));
      String insertion = predict(marked, history, generated.schema());
      String next = query.substring(at + 1).split("[\\s(]", 2)[0];
      Assertions.assertFalse(!insertion.isBlank() && insertion.strip().split("[\\s(]", 2)[0].equalsIgnoreCase(next),
         () -> "Duplicated right context '" + next + "' with '" + insertion + "' in " + marked);
   }

   @Property(tries = 500, seed = "30007")
   @Label("PROP-STALE a prediction for another revision or a dismissed state is never current")
   void stalePredictionsAreRejected(@ForAll long seed) {
      var random = new Random(seed);
      long revision = random.nextInt(5), liveRevision = random.nextInt(5), generation = random.nextInt(3), latest = random.nextInt(3);
      String connection = random.nextBoolean() ? "a" : "b", liveConnection = random.nextBoolean() ? "a" : "b";
      var snapshot = new GhostTextAddIn.Context(connection, 10, "SEL", true, revision, "sqlite", null, "main");
      var live = new GhostTextAddIn.Context(liveConnection, 10, "SEL", true, liveRevision, "sqlite", null, "main");
      Object dismissed = random.nextBoolean() ? snapshot : null;
      boolean current = PredictionEngine.current(generation, latest, snapshot, live, dismissed);
      boolean expected = generation == latest && revision == liveRevision && connection.equals(liveConnection) && dismissed == null;
      Assertions.assertEquals(expected, current);
   }

   @Property(tries = 500, seed = "30008")
   @Label("PROP-ACCEPT-INTEGRITY accepting token by token rebuilds the whole insertion without splitting characters")
   void tokenAcceptanceRebuildsInsertion(@ForAll long seed) {
      var random = new Random(seed);
      var generated = generate(random);
      String insertion = generated.queries().isEmpty() ? " WHERE x.id = 1"
         : " " + generated.queries().getFirst().substring("SELECT ".length()) + (random.nextBoolean() ? " AND \"Метка😀 x\" = 1" : "");
      String left = "SELECT";
      var rebuilt = new StringBuilder();
      String rest = insertion;
      for (int step = 0; !rest.isEmpty() && step < 500; step++) {
         String token = GhostKeyAcceptance.nextTokenFragment(left + rebuilt, rest);
         Assertions.assertFalse(token.isEmpty(), () -> "No progress at " + insertion);
         Assertions.assertFalse(Character.isLowSurrogate(rest.charAt(token.length() < rest.length() ? token.length() : 0))
            && token.length() < rest.length(), () -> "Split a surrogate pair in " + insertion);
         rebuilt.append(token);
         rest = rest.substring(token.length());
      }
      Assertions.assertEquals(insertion, rebuilt.toString());
   }
}
