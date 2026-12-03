package dev.sqlghost;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Public synthetic replay. Do not submit its open validation/test split as sealed holdout evidence. */
public final class PublicAutomationReplay {
   private static final int FAMILY_COUNT = 200;
   private static final int TRAIN_END = 140;
   private static final int VALIDATION_END = 170;
   private static final long NOW = 1780000000000L;

   record Position(String sql, String expected, String context) {}

   record Family(int id, String table, String alias, String field) {
      String connection() { return "qa-family-" + id; }
      String from() { return "SELECT * FROM " + table; }
      String predicate() { return " WHERE " + alias + "." + field + " ="; }
      String execution() { return from() + " " + alias + predicate() + " 'fixture-" + id + "'"; }
      List<String> columns() { return List.of(field, "id", "created_at", "updated_at"); }

      List<Position> positions() {
         var positions = new ArrayList<>(List.of(new Position("SEL", "ECT", "opening"),
            new Position(from() + " ", alias + predicate(), "learnedAlias"),
            new Position(from() + " " + alias, predicate(), "historicalReplay"),
            new Position(from() + " " + alias + " WHERE " + alias + "." + field.substring(0, 2),
               field.substring(2) + " =", "historicalReplay"),
            new Position("SELECT get_json_s", "tring(", "coldFunction"),
            new Position(from() + " WHERE qa_hidden.", "", "missingScope")));
         if ("1".equals(System.getenv("SQL_GHOST_REPLAY_EXTENDED"))) {
            positions.addAll(List.of(
               new Position("sel", "ect", "openingLower"),
               new Position("SELECT * FROM " + table.substring(0, 4), table.substring(4) + " " + alias + predicate(), "table"),
               new Position(from() + " " + alias + "\nWHERE ", alias + "." + field + " =", "multilineAlias"),
               new Position(from() + " " + alias + "\nWHERE " + alias + ".", field + " =", "multilineColumn"),
               new Position(from() + " renamed WHERE renamed." + field.substring(0, 2),
                  field.substring(2) + " =", "renamedAlias"),
               new Position(from() + " " + alias + " WHER", "E " + alias + "." + field + " =", "clause"),
               new Position(from() + " " + alias + " GROU", "P BY", "clause"),
               new Position(from() + " " + alias + " ORDE", "R BY", "clause"),
               new Position(from() + " " + alias + " LIMI", "T", "clause"),
               new Position(from() + " " + alias + " WHERE " + alias + "." + field + " IS NO", "T", "predicate"),
               new Position(from() + " " + alias + " WHERE " + alias + "." + field + " IS TR", "UE", "predicate"),
               new Position("SELECT *\nFROM " + table.substring(0, 4), table.substring(4) + " " + alias + predicate(), "multilineTable"),
               new Position("SELECT * FROM qa_old old;\n" + from() + " " + alias + " WHERE " + alias + ".",
                  field + " =", "scriptSemicolon"),
               new Position("SELECT * FROM qa_old old\n\n" + from() + " " + alias + " WHERE " + alias + ".",
                  field + " =", "scriptBlankLine"),
               new Position("WITH recent AS (SELECT 1 AS value) SELECT * FROM recent r WHERE r.va", "lue", "cteColumn"),
               new Position(from() + " a JOIN " + table + " b ON a." + field.substring(0, 2),
                  field.substring(2), "selfJoinColumn"),
               new Position(from() + " " + alias + " WHERE EXISTS (SELECT * FROM " + table + " inner_t WHERE inner_t."
                  + field.substring(0, 2), field.substring(2), "nestedColumn"),
               new Position(from() + " " + alias + " JOIN " + table + " other ON missing.", "", "joinScope"),
               new Position(from() + " " + alias + " WHER", "E " + alias + "." + field + " =", "coldMetadataClause"),
               new Position(from() + " " + alias + " WHERE " + alias + "." + field.substring(0, 2), "", "coldMetadataColumn"),
               new Position(from() + " " + alias + " WHERE " + alias + "." + field + " IS N", "", "ambiguous"),
               new Position(from() + " " + alias + " WHERE " + alias + "." + field + " = 'secret", "", "literal"),
               new Position(from() + " " + alias + " -- SEL", "", "comment"),
               new Position("SELECT * FROM qa_unknown u WHERE u.", "", "unknownTable")
            ));
         }
         return List.copyOf(positions);
      }
   }

   static List<Family> corpus() {
      List<Family> families = new ArrayList<>();
      for (int i = 0; i < FAMILY_COUNT; i++) {
         String table = List.of("audit_events", "employee_log", "payment_items", "ticket_events", "warehouse_parts").get(i % 5);
         String alias = List.of("ev", "emp", "pi", "tk", "wp").get(i % 5) + (i % 17);
         String field = List.of("StatusValue", "RecordName", "PaymentState", "TicketOwner", "PartLabel").get(i % 5);
         families.add(new Family(i, table + "_" + i, alias, field));
      }
      return List.copyOf(families);
   }

   interface Predictor {
      void observe(Family family, int count);
      String predict(Family family, Position position);
      default String emptyReason() { return "UNCLASSIFIED"; }
   }

   private static final class Stable implements Predictor {
      private final SqlHistory history = new SqlHistory();

      public void observe(Family family, int count) {
         for (int i = 0; i < count; i++) history.remember(family.connection(), family.execution());
      }

      public String predict(Family family, Position position) {
         String sql = position.sql();
         var context = SqlCompletionContext.analyze(sql, sql.length(), false);
         if (context == null) return "";
         var opening = SqlSyntax.openingChoices(context.syntax(), sql, false, List.of("SHOW"),
            history.statementStarts(family.connection()));
         if (opening != null) return opening.isEmpty() ? "" : opening.getFirst().suffix();
         if (context.syntax() == null && context.target() == null) return "";
         var aliases = CompletionChoices.predicateAliases(context);
         if (!aliases.isEmpty() && sql.stripTrailing().endsWith("WHERE")) return aliases.getFirst().suffix();
         var match = history.recentContinuations(family.connection(), SqlCompletionContext.statementPrefix(sql, true));
         return match.isEmpty() ? "" : match.getFirst().suffix();
      }
   }

   private static final class Adaptive implements Predictor {
      private final HistoryIndex history = new HistoryIndex();
      private final PredictionEngine engine = new PredictionEngine(history);
      private final java.lang.reflect.Method capability;
      private String emptyReason = "UNCLASSIFIED";

      Adaptive() {
         java.lang.reflect.Method entry;
         try {
            entry = Class.forName("dev.sqlghost.DatabaseCapabilities").getDeclaredMethod("builtInCompletion",
               String.class, String.class, String.class, String.class, int.class);
         } catch (ClassNotFoundException preCapabilityPreview) { entry = null; }
         catch (NoSuchMethodException error) { throw new IllegalStateException(error); }
         capability = entry;
      }

      public void observe(Family family, int count) {
         for (int i = 0; i < count; i++) history.observe(family.connection(), "sqlite", "query-" + i,
            family.execution(), NOW + i, HistoryIndex.ObservationType.EXECUTION);
      }

      public String predict(Family family, Position position) {
         emptyReason = "UNCLASSIFIED";
         String sql = position.sql();
         String configuredBudget = System.getenv("SQL_GHOST_REPLAY_BUDGET_MS");
         long deadline = configuredBudget == null ? Long.MAX_VALUE
            : System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(Long.parseLong(configuredBudget));
         var parsed = SqlCompletionContext.analyze(sql, sql.length());
         if (parsed == null) { emptyReason = "INVALID_CONTEXT"; return ""; }
         var opening = SqlSyntax.openingChoices(parsed.syntax(), sql, false, List.of("SHOW"), Map.of());
         if (opening != null) return opening.isEmpty() ? "" : opening.getFirst().suffix();
         if (position.context().equals("coldFunction") && capability != null) {
            try { return (String) capability.invoke(null, "StarRocks", "3.5.8", "mysql", sql, sql.length()); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
         }
         var statement = SqlCompletionContext.activeStatement(sql, sql.length());
         if (statement == null) return "";
         String activeSql = sql.substring(statement.start(), statement.end());
         var context = PredictionEngine.context(family.connection(), "sqlite", "main", activeSql,
            sql.length() - statement.start(), "public-replay");
         if (context == null) return "";
         int[] initial = {-1, -1, -1};
         java.util.function.Function<PredictionEngine.SQLContext,List<PredictionEngine.Ranked>> rank = state -> {
            var target = state.parser().target();
            boolean metadataReady = !position.context().startsWith("coldMetadata");
            List<String> names = !metadataReady || target == null ? List.of() : target.tableSearch() ? List.of(family.table())
               : target.relation() != null && target.relation().table().key().equals(family.table())
                  ? ("1".equals(System.getenv("SQL_GHOST_REPLAY_EXTENDED")) ? family.columns() : List.of(family.field())) : List.of();
            var candidates = PredictionEngine.candidates(state, names, List.of(), List.of(), metadataReady);
            var ranked = engine.distribution(state, candidates, Map.of(), NOW);
            if (state == context) {
               initial[0] = candidates.size(); initial[1] = ranked.size();
               initial[2] = ConfidenceGate.confident(ranked, RankingConfig.MIN_FIRST_PROBABILITY) ? 1 : 0;
            }
            return ranked;
         };
         if (!"1".equals(System.getenv("SQL_GHOST_REPLAY_EXTENDED"))) {
            var exact = engine.latestExact(context, rank, Long.MAX_VALUE);
            return (exact == PredictionEngine.Result.EMPTY ? engine.predict(context, rank, Long.MAX_VALUE) : exact).insertionText();
         }
         java.util.function.BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> offered =
            (state, expected) -> rank.apply(state).stream().map(PredictionEngine.Ranked::candidate).toList();
         var exact = engine.latestExact(context, offered, deadline, true, null, null);
         if (exact == PredictionEngine.Result.EMPTY)
            exact = engine.predictTemplate(context, offered, deadline, null, null);
         var result = exact == PredictionEngine.Result.EMPTY ? engine.predict(context, rank, deadline) : exact;
         if (result.insertionText().isEmpty()) emptyReason = System.nanoTime() >= deadline ? "DEADLINE"
            : initial[0] < 0 ? "INITIAL_RANK_NOT_CALLED" : initial[0] == 0 ? "NO_CANDIDATE"
            : initial[1] == 0 ? "ALL_FILTERED" : initial[2] == 0 ? "INSUFFICIENT_CONFIDENCE" : "OTHER";
         return result.insertionText();
      }
      public String emptyReason() { return emptyReason; }
   }

   private static final class Metrics {
      int eligible, offered, outsideScope, correct, invalid, missedScope, aliasTotal, aliasCorrect, replayTotal, replayCorrect,
         coldTotal, coldCorrect, manualKeys, tabSaved;
      final Map<String, int[]> groups = new java.util.TreeMap<>();
      final Map<String, Integer> emptyReasons = new java.util.TreeMap<>();
      final Map<String, Integer> emptyGroups = new java.util.TreeMap<>();

      void add(Position position, String ghost, String reason) {
         int[] group = groups.computeIfAbsent(position.context(), ignored -> new int[5]);
         group[0]++;
         if (ghost.isEmpty()) group[1]++;
         else if (!position.expected().isEmpty() && position.expected().startsWith(ghost)) {
            group[2]++; group[4] += ghost.codePointCount(0, ghost.length());
         } else group[3]++;
         if (!position.expected().isEmpty()) {
            eligible++;
            manualKeys += keys(position.expected());
            if (ghost.isEmpty()) {
               emptyReasons.merge(reason, 1, Integer::sum);
               emptyGroups.merge(position.context() + ":" + reason, 1, Integer::sum);
            }
         } else {
            missedScope++;
            if (!ghost.isEmpty()) {
               invalid++;
               outsideScope++;
            }
            return;
         }
         boolean valid = !ghost.isEmpty() && position.expected().startsWith(ghost);
         if (!ghost.isEmpty()) offered++;
         if (valid) {
            correct++;
            tabSaved += Math.max(0, keys(ghost) - 1);
         } else if (!ghost.isEmpty()) invalid++;
         switch (position.context()) {
            case "learnedAlias" -> { aliasTotal++; if (valid) aliasCorrect++; }
            case "historicalReplay" -> { replayTotal++; if (valid) replayCorrect++; }
            case "coldFunction" -> { coldTotal++; if (valid) coldCorrect++; }
            default -> { }
         }
      }

      void print(String label) {
         System.out.printf(Locale.ROOT,
            "%s eligible=%d forbidden=%d offered=%d correct=%d divergent=%d coverage=%.4f precision=%.4f useful=%.4f tabSavings=%.4f aliasRecall=%.4f replayCoverage=%.4f coldFunctionRecall=%.4f%n",
            label, eligible, missedScope, offered + outsideScope, correct, invalid, rate(offered, eligible), rate(correct, offered + outsideScope),
            rate(correct, eligible), rate(tabSaved, manualKeys), rate(aliasCorrect, aliasTotal),
            rate(replayCorrect, replayTotal), rate(coldCorrect, coldTotal));
         if ("1".equals(System.getenv("SQL_GHOST_REPLAY_EXTENDED")))
            groups.forEach((name, values) -> System.out.printf(Locale.ROOT,
               "GROUP %s %s total=%d empty=%d useful=%d wrong=%d useful-chars=%d%n", label, name,
               values[0], values[1], values[2], values[3], values[4]));
         if ("1".equals(System.getenv("SQL_GHOST_REPLAY_EXTENDED")))
            emptyReasons.forEach((reason, count) -> System.out.printf("EMPTY-REASON %s %s=%d%n", label, reason, count));
         if ("1".equals(System.getenv("SQL_GHOST_REPLAY_EXTENDED")))
            emptyGroups.forEach((reason, count) -> System.out.printf("EMPTY-GROUP %s %s=%d%n", label, reason, count));
      }

      static int keys(String text) { return text.codePointCount(0, text.length()); }
      static double rate(int n, int d) { return d == 0 ? 0 : (double) n / d; }
   }

   private static String encoded(String value) {
      return java.util.Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
   }

   public static void main(String[] args) throws Exception {
      boolean stable = args[0].equals("1.6.3");
      var corpus = corpus();
      boolean trace = "1".equals(System.getenv("SQL_GHOST_REPLAY_TRACE"));
      var digest = MessageDigest.getInstance("SHA-256");
      for (Family family : corpus) {
         digest.update((family.execution() + "\n" + family.positions() + "\n").getBytes(StandardCharsets.UTF_8));
         if ("1".equals(System.getenv("SQL_GHOST_REPLAY_EXTENDED")))
            digest.update(("metadata=" + family.columns() + "\n").getBytes(StandardCharsets.UTF_8));
      }
      String corpusName = "1".equals(System.getenv("SQL_GHOST_REPLAY_EXTENDED")) ? "public-v1-extended" : "public-v1";
      System.out.printf("Public replay %s corpus=%s sha256=%s typingCases=%d familySplit=140/30/30 sealed=false%n",
         args[0], corpusName, HexFormat.of().formatHex(digest.digest()), FAMILY_COUNT * corpus.getFirst().positions().size());
      if ("1".equals(System.getenv("SQL_GHOST_REPLAY_EXTENDED")))
         System.out.println("Engine budget ms=" + java.util.Objects.toString(System.getenv("SQL_GHOST_REPLAY_BUDGET_MS"), "unlimited")
            + "; empty reasons cover expected-continuation cases only");
      if (trace && stable) for (Family family : corpus) {
         var positions = family.positions();
         for (int i = 0; i < positions.size(); i++) {
            var position = positions.get(i);
            System.out.printf("CASE\t%d:%d\t%d\t%s\t%s%n", family.id(), i, family.id(), position.context(),
               encoded(position.expected()));
         }
      }
      for (int count : new int[] {0, 1, 2, 3, 5, 10}) {
         Predictor predictor = stable ? new Stable() : new Adaptive();
         corpus.subList(0, TRAIN_END).forEach(family -> predictor.observe(family, count));
         for (int start : new int[] {TRAIN_END, VALIDATION_END}) {
            var metrics = new Metrics();
            for (Family family : corpus.subList(start, start + 30)) {
               // The repeated success events precede every typing position for this independent workspace.
               predictor.observe(family, count);
               var positions = family.positions();
               for (int i = 0; i < positions.size(); i++) {
                  var position = positions.get(i);
                  String suggestion = predictor.predict(family, position);
                  metrics.add(position, suggestion, predictor.emptyReason());
                  if (trace) System.out.printf("TRACE\t%s\t%d:%d\t%d\t%s%n",
                     args[0], family.id(), i, count, encoded(suggestion));
               }
            }
            metrics.print((start == TRAIN_END ? "validation" : "open-test") + " executions=" + count);
         }
      }
   }
}
