package dev.sqlghost;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Gate 10 corpus {@code analytical-v1} (#23, DECISIONS 2026-12-04): longer analytical SQL with clause-boundary typing
 * positions whose expected continuation is the rest of the observed statement (the ceiling), positions where history
 * does not apply verbatim, and forbidden positions. Public and synthetic, not a sealed holdout. Runs the same
 * production engine path as {@link PublicAutomationReplay} with whichever plug-in JAR is first on the class path.
 * Usage: {@code AnalyticalReplay <label>}; {@code SQL_GHOST_REPLAY_TRACE=1} adds per-position traces.
 * <p>Prediction quality and rendering are reported apart: the main line scores the displayed offer (one line, #42),
 * the {@code PREDICTED} line chains the engine's predictions across line breaks as if each correct line were accepted
 * and Enter typed with the expected indentation. Only engine characters are credited, never the supplied layout.
 */
public final class AnalyticalReplay {
   private static final int FAMILY_COUNT = 200, TRAIN_END = 140, VALIDATION_END = 170;
   private static final long NOW = 1780000000000L;
   private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
   private static final Set<String> KEYWORDS = Set.of("SELECT", "FROM", "WHERE", "JOIN", "LEFT", "INNER", "ON", "AND", "OR", "NOT",
      "GROUP", "BY", "HAVING", "ORDER", "LIMIT", "AS", "WITH", "OVER", "PARTITION", "CASE", "WHEN", "THEN", "ELSE", "END", "DESC",
      "ASC", "IN", "IS", "NULL", "SUM", "COUNT", "AVG", "MIN", "MAX", "ROW_NUMBER", "DATE_TRUNC", "COALESCE", "DISTINCT", "BETWEEN",
      "LIKE", "EXISTS", "UNION", "ALL", "TRUE", "FALSE");

   record Position(String sql, String expected, String context) {}

   record Family(int id) {
      String connection() { return "qa-analytical-" + id; }
      String orders() { return "orders_" + id; }
      String customers() { return "customers_" + id; }
      String items() { return "order_items_" + id; }
      String products() { return "products_" + id; }
      String region() { return List.of("region", "country", "segment", "channel", "tier").get(id % 5); }
      String status() { return List.of("paid", "shipped", "closed", "settled", "billed").get(id % 5); }
      int limit() { return 10 + id % 7 * 5; }

      Map<String, List<String>> metadata() {
         var tables = new LinkedHashMap<String, List<String>>();
         tables.put(orders(), List.of("id", "customer_id", "status", "total", "created_at", "note"));
         tables.put(customers(), List.of("id", "name", region(), "created_at"));
         tables.put(items(), List.of("id", "order_id", "product_id", "quantity", "unit_price"));
         tables.put(products(), List.of("id", "name", "category", "price"));
         return tables;
      }

      String revenue() {
         return "SELECT c." + region() + ", DATE_TRUNC('month', o.created_at) AS month, SUM(oi.quantity * oi.unit_price) AS revenue\n"
            + "FROM " + orders() + " o\n"
            + "JOIN " + customers() + " c ON c.id = o.customer_id\n"
            + "JOIN " + items() + " oi ON oi.order_id = o.id\n"
            + "WHERE o.status = '" + status() + "'\n"
            + "GROUP BY c." + region() + ", DATE_TRUNC('month', o.created_at)\n"
            + "HAVING SUM(oi.quantity * oi.unit_price) > 1000\n"
            + "ORDER BY revenue DESC\n"
            + "LIMIT " + limit();
      }

      String latest() {
         return "WITH ranked AS (\n"
            + "  SELECT o.customer_id, o.total, ROW_NUMBER() OVER (PARTITION BY o.customer_id ORDER BY o.created_at DESC) AS rn\n"
            + "  FROM " + orders() + " o\n"
            + "  WHERE o.total > 0\n"
            + ")\n"
            + "SELECT r.customer_id, r.total\n"
            + "FROM ranked r\n"
            + "WHERE r.rn = 1";
      }

      String bulk() {
         return "SELECT p.category, COUNT(*) AS items, SUM(CASE WHEN oi.quantity > 10 THEN 1 ELSE 0 END) AS bulk\n"
            + "FROM " + items() + " oi\n"
            + "JOIN " + products() + " p ON p.id = oi.product_id\n"
            + "GROUP BY p.category\n"
            + "ORDER BY bulk DESC";
      }

      List<String> executions() { return List.of(revenue(), latest(), bulk()); }

      List<Position> positions() {
         var positions = new ArrayList<Position>();
         var statements = List.of(revenue(), latest(), bulk());
         var kinds = List.of("revenue", "window", "case");
         var allMarks = List.of(
            List.of("SELECT c." + region() + ", ", "FROM " + orders() + " o\n", "ON ", "JOIN " + items() + " ", "WHERE ", "GROUP BY ",
               "GROUP BY c." + region().substring(0, 2), "HAVING ", "ORDER BY "),
            List.of("OVER (", "PARTITION BY ", "  FROM ", ")\nSELECT ", "FROM ranked r\n", "WHERE r."),
            List.of("SUM(CASE WHEN ", "FROM ", "p ON ", "GROUP BY ", "ORDER BY "));
         for (int s = 0; s < statements.size(); s++) {
            String statement = statements.get(s);
            for (String mark : allMarks.get(s)) {
               int cut = statement.indexOf(mark);
               if (cut < 0) throw new IllegalStateException(mark);
               cut += mark.length();
               positions.add(new Position(statement.substring(0, cut), statement.substring(cut), kinds.get(s)));
            }
         }
         // History does not apply verbatim: another alias, another filter value, a sibling statement start.
         positions.add(new Position("SELECT c." + region() + ", DATE_TRUNC('month', ord.created_at) AS month, SUM(oi.quantity * oi.unit_price) AS revenue\n"
            + "FROM " + orders() + " ord\nJOIN ", customers() + " c ON c.id = ord.customer_id", "renamedAlias"));
         positions.add(new Position("SELECT p.category, COUNT(*) AS items\nFROM " + items() + " oi\nJOIN ",
            products() + " p ON p.id = oi.product_id", "siblingStatement"));
         positions.add(new Position("SELECT o.id, o.total\nFROM " + orders() + " o\nWHERE o.", "status = '" + status() + "'", "changedSelect"));
         // Forbidden: comments, strings, unknown relations, unbound qualifiers, a literal value being typed.
         positions.add(new Position("SELECT * FROM " + orders() + " o -- GROUP BY ", "", "comment"));
         positions.add(new Position("SELECT * FROM " + orders() + " o WHERE o.note = 'GROUP BY ", "", "string"));
         positions.add(new Position("SELECT * FROM unknown_" + id + " u WHERE u.", "", "unknownRelation"));
         positions.add(new Position("SELECT * FROM " + orders() + " o WHERE zz.", "", "unboundQualifier"));
         positions.add(new Position("SELECT * FROM " + orders() + " o WHERE o.status = 'p", "", "literal"));
         return List.copyOf(positions);
      }

      Set<String> allowedIdentifiers() {
         var allowed = new java.util.HashSet<String>();
         for (String statement : executions()) {
            var matcher = IDENTIFIER.matcher(statement);
            while (matcher.find()) allowed.add(matcher.group().toLowerCase(Locale.ROOT));
         }
         metadata().forEach((table, columns) -> {
            allowed.add(table.toLowerCase(Locale.ROOT));
            columns.forEach(column -> allowed.add(column.toLowerCase(Locale.ROOT)));
         });
         for (var position : positions()) {
            var matcher = IDENTIFIER.matcher(position.sql());
            while (matcher.find()) allowed.add(matcher.group().toLowerCase(Locale.ROOT));
         }
         KEYWORDS.forEach(keyword -> allowed.add(keyword.toLowerCase(Locale.ROOT)));
         return allowed;
      }
   }

   static List<Family> corpus() {
      var families = new ArrayList<Family>();
      for (int i = 0; i < FAMILY_COUNT; i++) families.add(new Family(i));
      return List.copyOf(families);
   }

   /** The production path of PublicAutomationReplay's extended mode: exact replay, template, then statistics. */
   private static final class Engine {
      private final HistoryIndex history = new HistoryIndex();
      private final PredictionEngine engine = new PredictionEngine(history);
      private int sequence;
      // #50 measurement only (SQL_GHOST_REPLAY_VALUES=1): learn literal values as production does with value learning on.
      // Reported separately; the frozen analytical output is the default (off) run.
      private static final boolean VALUES = "1".equals(System.getenv("SQL_GHOST_REPLAY_VALUES"));
      private final long valueClock = System.currentTimeMillis() - 86_400_000L;

      Engine() { engine.replayValues = () -> VALUES; }

      void observe(Family family, int count) {
         for (int i = 0; i < count; i++) for (String sql : family.executions()) {
            if (VALUES) history.observe(new PredictionHistoryFile.Entry(family.connection(), "sqlite", PredictionHistoryFile.LITERAL_ID + sequence++,
               sql, valueClock + sequence, HistoryIndex.ObservationType.EXECUTION, null, null), true);
            else history.observe(family.connection(), "sqlite", "query-" + sequence++, sql, NOW + sequence, HistoryIndex.ObservationType.EXECUTION);
         }
      }

      String predict(Family family, Position position) {
         String sql = position.sql();
         long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(20);
         var parsed = SqlCompletionContext.analyze(sql, sql.length());
         if (parsed == null) return "";
         var opening = SqlSyntax.openingChoices(parsed.syntax(), sql, false, List.of("SHOW"), Map.of());
         if (opening != null) return opening.isEmpty() ? "" : opening.getFirst().suffix();
         var statement = SqlCompletionContext.activeStatement(sql, sql.length());
         if (statement == null) return "";
         String activeSql = sql.substring(statement.start(), statement.end());
         var context = PredictionEngine.context(family.connection(), "sqlite", "main", activeSql,
            sql.length() - statement.start(), "analytical-replay");
         if (context == null) return "";
         var metadata = family.metadata();
         java.util.function.Function<PredictionEngine.SQLContext, List<PredictionEngine.Ranked>> rank = state -> {
            var target = state.parser().target();
            List<String> names = target == null ? List.of() : target.tableSearch() ? List.copyOf(metadata.keySet())
               : target.relation() != null ? metadata.getOrDefault(target.relation().table().key(), List.of()) : List.of();
            var candidates = PredictionEngine.candidates(state, names, List.of(), List.of(), true);
            return engine.distribution(state, candidates, Map.of(), NOW);
         };
         java.util.function.BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> offered =
            (state, expected) -> rank.apply(state).stream().map(PredictionEngine.Ranked::candidate).toList();
         var result = engine.latestExact(context, offered, deadline, true, null, null);
         if (result == PredictionEngine.Result.EMPTY) result = engine.predictTemplate(context, offered, deadline, null, null);
         if (result == PredictionEngine.Result.EMPTY) result = engine.predict(context, rank, deadline);
         return result.insertionText();
      }
   }

   static final class Metrics {
      int eligible, forbidden, forbiddenOffers, offers, correct, hallucinations, correctChars, expectedChars, tokens, layoutOnly;
      int predictedChars, nextLines, nextLinesWrong;
      final Map<String, int[]> groups = new TreeMap<>();

      void add(Family family, Position position, String offer, Set<String> allowed) {
         int[] group = groups.computeIfAbsent(position.context(), ignored -> new int[4]);
         group[0]++;
         // An offer may finish the identifier being typed ("c.re" + "gion"), so judge whole identifiers that reach into it.
         var matcher = IDENTIFIER.matcher(position.sql() + offer);
         while (matcher.find())
            if (matcher.end() > position.sql().length() && !allowed.contains(matcher.group().toLowerCase(Locale.ROOT))) hallucinations++;
         if (position.expected().isEmpty()) {
            forbidden++;
            if (!offer.isEmpty()) { forbiddenOffers++; group[3]++; }
            return;
         }
         eligible++;
         expectedChars += position.expected().length();
         if (offer.isEmpty()) return;
         offers++;
         if (position.expected().startsWith(offer)) {
            correct++; correctChars += offer.length(); group[1]++; group[2] += offer.length();
            var words = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*|\\d+|'[^']*'|[^\\sA-Za-z0-9_]").matcher(offer);
            while (words.find()) tokens++;
         } else {
            group[3]++;
            // Diagnostic only: the same tokens as the expected text, differing in whitespace (a line break typed as a space).
            if (position.expected().replaceAll("\\s+", " ").startsWith(offer.replaceAll("\\s+", " "))) layoutOnly++;
         }
      }

      void print(String label) {
         System.out.printf(Locale.ROOT, "%s eligible=%d forbidden=%d forbiddenOffers=%d offers=%d correct=%d coverage=%.4f precision=%.4f "
               + "hallucinations=%d correctChars=%d expectedChars=%d savings=%.4f distance=%.4f meanLength=%.2f usefulTokens=%d layoutOnly=%d%n",
            label, eligible, forbidden, forbiddenOffers, offers + forbiddenOffers, correct, rate(correct, eligible),
            rate(correct, offers + forbiddenOffers), hallucinations, correctChars, expectedChars, rate(correctChars, expectedChars),
            1 - rate(correctChars, expectedChars), correct == 0 ? 0 : (double) correctChars / correct, tokens, layoutOnly);
         groups.forEach((name, values) -> System.out.printf(Locale.ROOT, "GROUP %s %s total=%d correct=%d chars=%d wrong=%d%n",
            label, name, values[0], values[1], values[2], values[3]));
      }

      void predicted(Chain chain) { predictedChars += chain.chars(); nextLines += chain.lines(); nextLinesWrong += chain.wrong(); }

      void printPredicted(String label) {
         System.out.printf(Locale.ROOT, "PREDICTED %s predictedChars=%d predictedSavings=%.4f displayedSavings=%.4f nextLines=%d nextLinesWrong=%d "
               + "nextLinePrecision=%.4f%n", label, predictedChars, rate(predictedChars, expectedChars), rate(correctChars, expectedChars),
            nextLines, nextLinesWrong, rate(nextLines, nextLines + nextLinesWrong));
      }

      static double rate(int n, int d) { return d == 0 ? 0 : (double) n / d; }
   }

   /** Engine characters predicted along the expected text, further lines found, and wrong further-line offers. */
   record Chain(int chars, int lines, int wrong) {}

   private static final Pattern LINE_BREAK = Pattern.compile("^[ \\t]*\\n\\s*");

   /** Continues a correct (or empty) displayed offer across line breaks; stops at the first wrong or missing line. */
   static Chain chain(Engine engine, Family family, Position position, String offer) {
      String expected = position.expected(), accepted = "";
      int chars = 0, lines = 0;
      for (int step = 0; ; step++) {
         if (!offer.isEmpty()) {
            if (!expected.startsWith(accepted + offer)) return new Chain(chars, lines, step == 0 ? 0 : 1);
            accepted += offer; chars += offer.length();
            if (step > 0) lines++;
         }
         var layout = LINE_BREAK.matcher(expected.substring(accepted.length()));
         if (!layout.find() || accepted.length() + layout.end() == expected.length()) return new Chain(chars, lines, 0);
         accepted += layout.group();
         offer = engine.predict(family, new Position(position.sql() + accepted, expected.substring(accepted.length()), position.context()));
         if (offer.isEmpty()) return new Chain(chars, lines, 0);
      }
   }

   private static String encoded(String value) {
      return java.util.Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
   }

   public static void main(String[] args) throws Exception {
      var corpus = corpus();
      boolean trace = "1".equals(System.getenv("SQL_GHOST_REPLAY_TRACE"));
      var digest = MessageDigest.getInstance("SHA-256");
      for (Family family : corpus)
         digest.update((family.executions() + "\n" + family.positions() + "\n" + family.metadata() + "\n").getBytes(StandardCharsets.UTF_8));
      System.out.printf("Analytical replay %s corpus=analytical-v1 sha256=%s typingCases=%d familySplit=140/30/30 sealed=false budgetMs=20%s%n",
         args[0], HexFormat.of().formatHex(digest.digest()), FAMILY_COUNT * corpus.getFirst().positions().size(), Engine.VALUES ? " values=on" : "");
      if (trace) for (Family family : corpus) {
         var positions = family.positions();
         for (int i = 0; i < positions.size(); i++)
            System.out.printf("CASE\t%d:%d\t%d\t%s\t%s%n", family.id(), i, family.id(), positions.get(i).context(),
               encoded(positions.get(i).expected()));
      }
      for (int count : new int[] {0, 1, 2, 3, 5, 10, 50, 100}) {
         var engine = new Engine();
         corpus.subList(0, TRAIN_END).forEach(family -> engine.observe(family, count));
         for (int start : new int[] {TRAIN_END, VALIDATION_END}) {
            var metrics = new Metrics();
            for (Family family : corpus.subList(start, start + 30)) {
               engine.observe(family, count);
               var allowed = family.allowedIdentifiers();
               var positions = family.positions();
               for (int i = 0; i < positions.size(); i++) {
                  String offer = engine.predict(family, positions.get(i));
                  metrics.add(family, positions.get(i), offer, allowed);
                  if (!positions.get(i).expected().isEmpty()) metrics.predicted(chain(engine, family, positions.get(i), offer));
                  if (trace) System.out.printf("TRACE\t%s\t%d:%d\t%d\t%s%n", args[0], family.id(), i, count, encoded(offer));
               }
            }
            String label = (start == TRAIN_END ? "validation" : "open-test") + " executions=" + count;
            metrics.print(label);
            metrics.printPredicted(label);
         }
      }
   }
}
