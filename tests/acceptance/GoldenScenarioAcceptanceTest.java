package dev.sqlghost;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Golden scenarios (tests/golden/*.golden) through the production Ghost Text path: history is ingested through
 * SqlHistory and FeedbackCollector as DBeaver events do, the statement is resolved, the keyword opening rule is
 * applied, then {@link PredictionPipeline} predicts. Fixtures state the expected behaviour; this runner never
 * re-implements prediction. Not covered here: learned-alias, WHERE-alias and dialect-template rules, literal values,
 * the completion list and installed-editor timing (see qa/3.0/GOLDEN.md).
 */
final class GoldenScenarioAcceptanceTest {
   enum Kind { MUST, ONE_OF, MAY, MUST_NOT, ABSTAIN }
   record Expectation(Kind kind, List<String> texts) {}
   record Event(HistoryIndex.ObservationType type, int times, String connection, String catalog, String schema, String sql) {}
   record Scenario(String id, String category, String file, String connection, String dialect, String catalog, String schema,
         String document, int caret, boolean warm, boolean complete, Map<String, List<String>> metadata, List<Event> history,
         List<Expectation> expectations, String known) {}
   record Outcome(Scenario scenario, String insertion, String source, List<String> violations, List<String> hallucinations,
         boolean deterministic) {
      boolean passed() { return violations.isEmpty() && hallucinations.isEmpty() && deterministic; }
   }

   private static final Pattern WORD = Pattern.compile("\"(?:[^\"]|\"\")*\"|`[^`]*`|[\\p{L}_][\\p{L}\\p{N}_$]*");
   private static final Pattern STRING = Pattern.compile("'(?:[^']|'')*'");

   // ---- Fixture parsing -------------------------------------------------------------------------------------------

   static List<Scenario> load(Path directory) throws IOException {
      var scenarios = new ArrayList<Scenario>();
      try (var files = Files.list(directory)) {
         for (Path file : files.filter(path -> path.toString().endsWith(".golden")).sorted().toList()) parse(file, scenarios);
      }
      return scenarios;
   }

   private static void parse(Path file, List<Scenario> out) throws IOException {
      var defaults = new LinkedHashMap<String, String>(Map.of("conn", "a", "dialect", "sqlite", "schema", "main", "metadata", "warm"));
      var catalogs = new LinkedHashMap<String, List<String>>();
      Map<String, String> block = null;
      List<Event> history = null;
      List<Expectation> expectations = null;
      int number = 0;
      for (String raw : Files.readAllLines(file)) {
         number++;
         String line = raw.strip();
         if (line.startsWith("#")) continue;
         if (line.isEmpty()) {
            if (block != null) out.add(scenario(file, block, defaults, catalogs, history, expectations));
            block = null;
            continue;
         }
         int colon = line.indexOf(':');
         if (colon < 0) throw new IllegalArgumentException(file + ":" + number + " expected key: value");
         String key = line.substring(0, colon).strip(), value = line.substring(colon + 1).strip();
         if (key.startsWith("@")) {
            if (key.equals("@table")) {
               String[] parts = value.split("=", 2);
               catalogs.put(parts[0].strip(), List.of(parts[1].strip().split("\\s*,\\s*")));
            } else defaults.put(key.substring(1), value);
            continue;
         }
         if (block == null) { block = new LinkedHashMap<>(); history = new ArrayList<>(); expectations = new ArrayList<>(); }
         switch (key) {
            case "history" -> history.add(event(value, defaults, block));
            case "expect" -> expectations.add(expectation(value));
            default -> block.put(key, value);
         }
      }
      if (block != null) out.add(scenario(file, block, defaults, catalogs, history, expectations));
   }

   private static Scenario scenario(Path file, Map<String, String> block, Map<String, String> defaults,
         Map<String, List<String>> catalogs, List<Event> history, List<Expectation> expectations) {
      String[] id = block.get("id").split("\\s+", 2);
      String sql = unescape(block.get("sql"));
      int caret = caret(sql);
      if (caret < 0 || id.length < 2 || expectations.isEmpty()) throw new IllegalArgumentException(file + ": incomplete " + block);
      var metadata = new LinkedHashMap<>(catalogs);
      for (var entry : block.entrySet()) if (entry.getKey().startsWith("table ")) {
         metadata.put(entry.getKey().substring(6).strip(), List.of(entry.getValue().split("\\s*,\\s*")));
      }
      String catalog = block.getOrDefault("catalog", defaults.get("catalog"));
      return new Scenario(id[0], id[1], file.getFileName().toString(), block.getOrDefault("conn", defaults.get("conn")),
         block.getOrDefault("dialect", defaults.get("dialect")), catalog, block.getOrDefault("schema", defaults.get("schema")),
         sql.substring(0, caret) + sql.substring(caret + 1), caret, !"cold".equals(block.getOrDefault("metadata", defaults.get("metadata"))),
         "warm".equals(block.getOrDefault("metadata", defaults.get("metadata"))), metadata, List.copyOf(history), List.copyOf(expectations), block.get("known"));
   }

   /** {@code exec*2 [conn=b schema=archive] SELECT ...}; types exec, accept, manual. */
   private static Event event(String value, Map<String, String> defaults, Map<String, String> block) {
      var parts = value.split("\\s+", 2);
      String head = parts[0], rest = parts[1];
      int times = head.contains("*") ? Integer.parseInt(head.substring(head.indexOf('*') + 1)) : 1;
      var type = switch (head.replaceAll("\\*.*", "")) {
         case "exec" -> HistoryIndex.ObservationType.EXECUTION;
         case "accept" -> HistoryIndex.ObservationType.ACCEPTANCE;
         case "manual" -> HistoryIndex.ObservationType.MANUAL_INPUT;
         default -> throw new IllegalArgumentException("Unknown history event " + head);
      };
      String connection = block.getOrDefault("conn", defaults.get("conn"));
      String catalog = block.getOrDefault("catalog", defaults.get("catalog"));
      String schema = block.getOrDefault("schema", defaults.get("schema"));
      if (rest.startsWith("[")) {
         int end = rest.indexOf(']');
         for (String setting : rest.substring(1, end).strip().split("\\s+")) {
            String[] pair = setting.split("=", 2);
            switch (pair[0]) {
               case "conn" -> connection = pair[1];
               case "catalog" -> catalog = pair[1];
               case "schema" -> schema = pair[1];
               default -> throw new IllegalArgumentException("Unknown scope " + setting);
            }
         }
         rest = rest.substring(end + 1).strip();
      }
      return new Event(type, times, connection, catalog, schema, unescape(rest));
   }

   private static Expectation expectation(String value) {
      String[] parts = value.split("\\s+", 2);
      var kind = Kind.valueOf(parts[0]);
      var texts = new ArrayList<String>();
      if (parts.length > 1) {
         var matcher = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(parts[1]);
         while (matcher.find()) texts.add(unescape(matcher.group(1).replace("\\\"", "\"")));
      }
      if ((kind == Kind.ABSTAIN) != texts.isEmpty()) throw new IllegalArgumentException("Bad expectation " + value);
      return new Expectation(kind, List.copyOf(texts));
   }

   private static String unescape(String text) {
      var matcher = Pattern.compile("\\\\u([0-9a-fA-F]{4})").matcher(text.replace("\\n", "\n").replace("\\r", "\r").replace("\\t", "\t"));
      var result = new StringBuilder();
      while (matcher.find()) matcher.appendReplacement(result, java.util.regex.Matcher.quoteReplacement(
         String.valueOf((char) Integer.parseInt(matcher.group(1), 16))));
      return matcher.appendTail(result).toString();
   }

   // ---- Production path ------------------------------------------------------------------------------------------

   static Outcome run(Scenario scenario) throws Exception {
      String first = predict(scenario);
      String second = predict(scenario);
      String insertion = first.substring(first.indexOf('\0') + 1), source = first.substring(0, first.indexOf('\0'));
      var violations = new ArrayList<String>();
      // Several MAY lines are alternatives: an offer is incorrect only when it matches none of them.
      var allowed = scenario.expectations().stream().filter(expectation -> expectation.kind() == Kind.MAY)
         .flatMap(expectation -> expectation.texts().stream()).toList();
      if (!insertion.isEmpty() && !allowed.isEmpty() && allowed.stream().noneMatch(text -> insertion.startsWith(text) || text.startsWith(insertion)))
         violations.add("INCORRECT");
      for (var expectation : scenario.expectations()) {
         boolean matches = expectation.texts().stream().anyMatch(insertion::startsWith);
         // A correct but shorter continuation misses recall; it is not an incorrect offer.
         boolean shorter = !insertion.isEmpty() && expectation.texts().stream().anyMatch(text -> text.startsWith(insertion));
         switch (expectation.kind()) {
            case MUST, ONE_OF -> {
               if (insertion.isEmpty()) violations.add("FALSE_ABSTENTION");
               else if (!matches) violations.add(shorter ? "SHORT" : "INCORRECT");
            }
            case MAY -> { }
            case MUST_NOT -> { if (!insertion.isEmpty() && matches) violations.add("FORBIDDEN"); }
            case ABSTAIN -> { if (!insertion.isEmpty()) violations.add("UNJUSTIFIED_OFFER"); }
         }
      }
      return new Outcome(scenario, insertion, source, violations, hallucinations(scenario, insertion), first.equals(second));
   }

   /** The caret marker: the one {@code |} that is not part of {@code ||}; -1 when there is none or several. */
   static int caret(String marked) {
      int found = -1;
      for (int i = 0; i < marked.length(); i++) {
         if (marked.charAt(i) != '|') continue;
         boolean paired = i > 0 && marked.charAt(i - 1) == '|' || i + 1 < marked.length() && marked.charAt(i + 1) == '|';
         if (paired) continue;
         if (found >= 0) return -1;
         found = i;
      }
      return found;
   }

   /** A scenario for generated tests; {@code marked} contains {@code |} at the caret. */
   static Scenario scenario(String id, String dialect, String connection, String schema, String marked, boolean warm,
         Map<String, List<String>> metadata, List<Event> history) {
      int caret = caret(marked);
      return new Scenario(id, "generated", "generated", connection, dialect, null, schema,
         marked.substring(0, caret) + marked.substring(caret + 1), caret, warm, warm, metadata, history,
         List.of(new Expectation(Kind.MAY, List.of(""))), null);
   }

   /** The production insertion for the scenario's caret (empty when nothing is offered). */
   static String insertion(Scenario scenario) throws Exception {
      String result = predict(scenario);
      return result.substring(result.indexOf('\0') + 1);
   }

   /** Identifiers and literals the insertion would invent (see {@link #hallucinations}). */
   static List<String> invented(Scenario scenario, String insertion) { return hallucinations(scenario, insertion); }

   /** Returns {@code source + '\0' + insertion} for a fresh production state built from the scenario. */
   private static String predict(Scenario scenario) throws Exception {
      try (var state = new State(null)) {
         for (var event : scenario.history()) for (int i = 0; i < event.times(); i++) state.ingest(event, scenario.dialect());
         state.settle();
         return state.predict(scenario);
      }
   }

   /**
    * One production learning state: SqlHistory, HistoryIndex, SchemaGraph and FeedbackCollector, optionally persisted
    * in {@code directory} like the plugin's state location, so a new State on the same directory is a restart.
    */
   static final class State implements AutoCloseable {
      final HistoryIndex index = new HistoryIndex();
      final SchemaGraph graph = new SchemaGraph();
      final SqlHistory sqlHistory = new SqlHistory();
      final FeedbackCollector feedback = new FeedbackCollector(index, graph);
      private final HistoryFile historyFile;
      private int editors;

      State(Path directory) throws IOException {
         feedback.learnValues = false;
         historyFile = directory == null ? null : new HistoryFile(directory.resolve("learned-sql.tsv"));
         if (directory != null) {
            feedback.open(directory.resolve("prediction-history.tsv"), error -> { throw new AssertionError(error); });
            sqlHistory.restore(historyFile.read());
         }
      }

      /** Ingests one observation the way DBeaver execution and editor acceptance events do. */
      void ingest(Event event, String dialect) throws InterruptedException {
         // Real observations happen at different moments; equal timestamps would make recency order depend on timing.
         long stamp = System.currentTimeMillis();
         while (System.currentTimeMillis() == stamp) Thread.sleep(1);
         if (event.type() == HistoryIndex.ObservationType.EXECUTION) {
            sqlHistory.remember(event.connection(), event.sql(), dialect, event.catalog(), event.schema());
            feedback.confirmed(null, event.connection(), dialect, event.catalog(), event.schema(), event.sql(), event.type());
         } else {
            String id = "golden-editor-" + editors++;
            feedback.confirmed(id, event.connection(), dialect, event.catalog(), event.schema(), event.sql(), event.type());
            feedback.finish(id);
         }
      }

      /** An editor acceptance stays pending per editor until the statement is executed, diverges or the editor closes. */
      void accept(String editor, Event event, String dialect) throws InterruptedException {
         long stamp = System.currentTimeMillis();
         while (System.currentTimeMillis() == stamp) Thread.sleep(1);
         feedback.confirmed(editor, event.connection(), dialect, event.catalog(), event.schema(), event.sql(), event.type());
      }

      void finish(String editor) { feedback.finish(editor); }

      void settle() throws Exception {
         feedback.barrier().get(10, TimeUnit.SECONDS);
         feedback.flush().get(10, TimeUnit.SECONDS);
      }

      /** Returns {@code source + '\0' + insertion} for the scenario's document and caret in this state. */
      String predict(Scenario scenario) {
         var dialect = dialect(scenario.dialect());
         String document = scenario.document();
         int caret = scenario.caret();
         int lineStart = Math.max(document.lastIndexOf('\n', caret - 1), document.lastIndexOf('\r', caret - 1)) + 1;
         String linePrefix = document.substring(lineStart, caret);
         if (caret < document.length() && Character.isJavaIdentifierPart(document.charAt(caret))) return "NONE\0";
         boolean endsLine = caret == document.length() || document.charAt(caret) == '\n' || document.charAt(caret) == '\r';
         if (!endsLine || !EditorPredictionEligibility.mayPredict(linePrefix, document, caret)) return "NONE\0";
         var statement = PredictionPipeline.statement(document, caret, true, 0, dialect);
         if (statement == null) return "NONE\0";
         var analysis = SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), false);
         var opening = PredictionPipeline.opening(analysis, linePrefix, false, dialect.getCompletionStatementKeywords(),
            sqlHistory.statementStarts(scenario.connection()));
         if (opening != null) {
            var rule = PredictionPipeline.rule(statement.sql(), statement.cursor(), opening);
            return "OPENING\0" + (rule.isEmpty() ? "" : rule.getFirst().suffix());
         }
         if (analysis == null) return "NONE\0";
         var target = analysis.target();
         var names = target == null ? List.<String>of() : names(scenario, target);
         var keywords = analysis.syntax() == null || analysis.syntax().prefix().isBlank() ? List.<String>of()
            : List.copyOf(dialect.getMatchedKeywords(analysis.syntax().prefix()));
         var capabilities = new DatabaseCapabilities.Snapshot(product(scenario.dialect()), version(scenario.dialect()), "",
            List.of(), List.of(), scenario.complete());
         var response = PredictionPipeline.predict(new PredictionPipeline.Request(scenario.connection(), scenario.dialect(),
            scenario.catalog(), scenario.schema(), statement.sql(), statement.cursor(), statement.completeStart(),
            (caret - statement.cursor()) + ":" + scenario.catalog() + "\0" + scenario.schema(), analysis, names,
            scenario.complete() && target != null, null, keywords, capabilities,
            current -> new MetadataSuggestions.Result(List.of(), names(scenario, current), null, scenario.complete()),
            graph.snapshotGraph(scenario.connection()), engine(), null, Long.MAX_VALUE, false,
            System.currentTimeMillis(), 0, 0, 0));
         return response.source() + "\0" + response.result().insertionText();
      }

      /** As in production: the experimental value replay (#50) needs its flag and value learning on. */
      boolean valueReplay = PredictionEngine.VALUE_REPLAY;

      private PredictionEngine engine() {
         var engine = new PredictionEngine(index);
         engine.replayValues = () -> valueReplay && feedback.learnValues;
         return engine;
      }

      /** Saves like a DBeaver shutdown: the prediction journal on close, the learned SQL through HistoryFile. */
      @Override public void close() throws IOException {
         feedback.close();
         try {
            if (!feedback.awaitClosed(10, TimeUnit.SECONDS)) throw new IOException("feedback did not stop");
         } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
         }
         if (historyFile != null) historyFile.write(sqlHistory.snapshot());
      }
   }

   private static final Map<String, org.jkiss.dbeaver.model.sql.SQLDialect> DIALECTS = new java.util.concurrent.ConcurrentHashMap<>();

   /** DBeaver's own dialect for the scenario (keywords, comment syntax), loaded headlessly; generic SQL otherwise. */
   static org.jkiss.dbeaver.model.sql.SQLDialect dialect(String id) {
      return DIALECTS.computeIfAbsent(id, key -> {
         String type = switch (key) {
            case "postgresql" -> "org.jkiss.dbeaver.ext.postgresql.model.PostgreDialect";
            case "mysql", "starrocks" -> "org.jkiss.dbeaver.ext.mysql.model.MySQLDialect";
            case "sqlite" -> "org.jkiss.dbeaver.ext.sqlite.model.SQLiteSQLDialect";
            default -> null;
         };
         try {
            return type == null ? BasicSQLDialect.INSTANCE
               : (org.jkiss.dbeaver.model.sql.SQLDialect) Class.forName(type).getConstructor().newInstance();
         } catch (ReflectiveOperationException | LinkageError error) {
            return BasicSQLDialect.INSTANCE;
         }
      });
   }

   private static String product(String dialect) {
      return switch (dialect) { case "starrocks" -> "starrocks"; case "postgresql" -> "postgresql"; case "mysql" -> "mysql"; default -> "sqlite"; };
   }

   private static String version(String dialect) { return dialect.equals("starrocks") ? "3.5.8" : ""; }

   /** Verified metadata for a target: tables of the schema, or the columns of the relation. Cold metadata knows nothing. */
   private static List<String> names(Scenario scenario, SqlCompletionContext.Target target) {
      if (!scenario.warm()) return List.of();
      var schemaName = target.schema() != null ? target.schema()
         : target.relation() != null ? target.relation().schema() : null;
      String schema = schemaName == null ? scenario.schema() : schemaName.text();
      boolean quotedSchema = schemaName != null && schemaName.quoted();
      var result = new ArrayList<String>();
      for (var entry : scenario.metadata().entrySet()) {
         String key = entry.getKey();
         String tableSchema = key.substring(0, key.indexOf('.')), table = key.substring(key.indexOf('.') + 1);
         if (!(quotedSchema ? tableSchema.equals(schema) : tableSchema.equalsIgnoreCase(schema))) continue;
         if (target.tableSearch()) { result.add(table); continue; }
         var name = target.relation().table();
         if (name.quoted() ? table.equals(name.text()) : table.equalsIgnoreCase(name.text())) return entry.getValue();
      }
      return target.tableSearch() ? result : List.of();
   }

   /** Identifiers and literals in the insertion that occur nowhere in the document, metadata, history or dialect keywords. */
   private static List<String> hallucinations(Scenario scenario, String insertion) {
      if (insertion.isEmpty()) return List.of();
      var known = new java.util.HashSet<String>();
      var dialect = dialect(scenario.dialect());
      var sources = new ArrayList<String>();
      sources.add(scenario.document());
      scenario.history().forEach(event -> sources.add(event.sql()));
      for (String source : sources) {
         var words = WORD.matcher(source);
         while (words.find()) known.add(words.group().toLowerCase(Locale.ROOT));
         var strings = STRING.matcher(source);
         while (strings.find()) known.add(strings.group());
      }
      scenario.metadata().forEach((table, columns) -> {
         known.add(table.substring(table.indexOf('.') + 1).toLowerCase(Locale.ROOT));
         known.add(table.substring(0, table.indexOf('.')).toLowerCase(Locale.ROOT));
         columns.forEach(column -> known.add(column.toLowerCase(Locale.ROOT)));
      });
      var result = new ArrayList<String>();
      String full = scenario.document().substring(0, scenario.caret()) + insertion;
      String head = scenario.document().substring(0, scenario.caret());
      // Judge whole tokens that the insertion completes or adds, not the typed prefix alone.
      var words = WORD.matcher(full);
      while (words.find()) {
         if (words.end() <= head.length()) continue;
         String word = words.group();
         String key = word.toLowerCase(Locale.ROOT);
         boolean keyword = dialect.getKeywordType(word.toUpperCase(Locale.ROOT)) != null
            || dialect.getCompletionStatementKeywords().stream().anyMatch(word::equalsIgnoreCase);
         // A call to a function the production capability catalog verifies for this database is not invented.
         boolean verifiedFunction = full.startsWith("(", words.end()) && new DatabaseCapabilities.Snapshot(product(scenario.dialect()),
            version(scenario.dialect()), "", List.of(), List.of(), scenario.warm())
            .arguments(new SqlCompletionContext.FunctionCall(word, 0)) != null;
         keyword |= verifiedFunction;
         if (!keyword && !known.contains(key) && !known.contains(key.replace("\"", "")) ) result.add(word);
      }
      var strings = STRING.matcher(full);
      while (strings.find()) if (strings.end() > head.length() && !known.contains(strings.group())) result.add(strings.group());
      return result;
   }

   // ---- Test and report ------------------------------------------------------------------------------------------

   @Test
   void goldenScenariosMeetTheirExpectations() throws Exception {
      var scenarios = load(Path.of("tests/golden"));
      var ids = new java.util.HashSet<String>();
      for (var scenario : scenarios) assertTrue(ids.add(scenario.id()), "duplicate id " + scenario.id());
      var outcomes = new ArrayList<Outcome>();
      for (var scenario : scenarios) outcomes.add(run(scenario));
      String report = report(outcomes);
      System.out.println(report);
      Path output = Path.of(System.getProperty("golden.report", "test-results/golden-report.txt"));
      Files.createDirectories(output.toAbsolutePath().getParent());
      Files.writeString(output, report);
      var unexpected = outcomes.stream().filter(outcome -> !outcome.passed() && outcome.scenario().known() == null).toList();
      var fixed = outcomes.stream().filter(outcome -> outcome.passed() && outcome.scenario().known() != null).toList();
      assertTrue(unexpected.isEmpty() && fixed.isEmpty(), "Unexpected golden results:\n" + String.join("\n",
         java.util.stream.Stream.concat(unexpected.stream(), fixed.stream()).map(GoldenScenarioAcceptanceTest::line).toList()));
   }

   static String line(Outcome outcome) {
      var scenario = outcome.scenario();
      return scenario.id() + " [" + scenario.category() + "] " + (outcome.passed() ? "PASS" : "FAIL " + outcome.violations()
         + (outcome.hallucinations().isEmpty() ? "" : " hallucinated " + outcome.hallucinations())
         + (outcome.deterministic() ? "" : " NONDETERMINISTIC")) + (scenario.known() == null ? "" : " known=" + scenario.known())
         + " got=" + quote(outcome.insertion()) + " via " + outcome.source();
   }

   private static String quote(String text) { return "\"" + text.replace("\n", "\\n") + "\""; }

   static String report(List<Outcome> outcomes) {
      var text = new StringBuilder("Golden scenarios: ").append(outcomes.size()).append('\n');
      int must = 0, mustMet = 0, falseAbstain = 0, offers = 0, incorrectOffers = 0, abstainCases = 0, abstainMet = 0, hallucinated = 0;
      int deterministic = 0, usefulChars = 0;
      var categories = new TreeMap<String, int[]>();
      for (var outcome : outcomes) {
         var kinds = outcome.scenario().expectations().stream().map(Expectation::kind).toList();
         boolean required = kinds.contains(Kind.MUST) || kinds.contains(Kind.ONE_OF);
         if (required) { must++; if (outcome.passed()) mustMet++; if (outcome.violations().contains("FALSE_ABSTENTION")) falseAbstain++; }
         if (kinds.contains(Kind.ABSTAIN)) { abstainCases++; if (outcome.insertion().isEmpty()) abstainMet++; }
         if (!outcome.insertion().isEmpty()) {
            offers++;
            boolean bad = outcome.violations().stream().anyMatch(v -> !v.equals("FALSE_ABSTENTION") && !v.equals("SHORT"))
               || !outcome.hallucinations().isEmpty();
            if (bad) incorrectOffers++; else usefulChars += outcome.insertion().length();
         }
         if (!outcome.hallucinations().isEmpty()) hallucinated++;
         if (outcome.deterministic()) deterministic++;
         var row = categories.computeIfAbsent(outcome.scenario().category(), ignored -> new int[2]);
         row[0]++;
         if (outcome.passed()) row[1]++;
      }
      text.append(String.format(Locale.ROOT, "Mandatory recall: %d/%d; false abstention: %d/%d%n", mustMet, must, falseAbstain, must));
      text.append(String.format(Locale.ROOT, "Offers: %d; incorrect offers: %d/%d; useful characters: %d%n", offers, incorrectOffers, offers, usefulChars));
      text.append(String.format(Locale.ROOT, "Required abstentions met: %d/%d; hallucinating scenarios: %d; deterministic: %d/%d%n",
         abstainMet, abstainCases, hallucinated, deterministic, outcomes.size()));
      categories.forEach((category, row) -> text.append(String.format(Locale.ROOT, "  %-14s %3d/%3d%n", category, row[1], row[0])));
      for (var outcome : outcomes) if (!outcome.passed() || outcome.scenario().known() != null || Boolean.getBoolean("golden.verbose")) text.append(line(outcome)).append('\n');
      return text.toString();
   }
}
