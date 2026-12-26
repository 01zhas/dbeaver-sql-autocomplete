package dev.sqlghost;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import dev.sqlghost.EvalMetrics.Inline;
import dev.sqlghost.EvalMetrics.Row;

/**
 * Headless replay of tests/eval/*.sql through the production providers, orchestrator and history stores (#152, #158).
 * Metadata is synthetic, complete and warm. {@link #request} and {@link #gather} mirror GhostTextAddIn
 * (refreshResolved, gather, publish): keep them in step.
 *
 * <p>{@code EvalHarness run train|dev [log.tsv]} prints the metrics; {@code EvalHarness compare a.tsv b.tsv} compares two
 * logs, which is how a change to production code is judged: run once per build, from the repository root.
 */
public final class EvalHarness {
   private static final SQLDialect DIALECT = BasicSQLDialect.INSTANCE;
   /** Dialect id given to the providers; StarRocksDialectEval sets it, with {@link #catalog}. */
   static String ID = DIALECT.getDialectId();
   private static final int LIST_LIMIT = 96;
   private static final long SEED = 152;

   /** A variant for in-process comparison: providers left out, and a reordering of the ranked pool before the list. */
   record Variant(Set<String> without, UnaryOperator<List<Recommendation>> order) {
      static final Variant PRODUCTION = new Variant(Set.of(), UnaryOperator.identity());
   }

   record Probe(boolean abstain, List<String> oneOf, String sql) {}

   /** One group: tables by qualified name, foreign keys, and statements (String) and probes in session order. */
   record Group(String name, Map<String, List<String>> tables, List<String[]> keys, List<Object> steps) {
      String schema() {
         String first = tables.keySet().iterator().next();
         return first.substring(0, first.indexOf('.'));
      }
   }

   static List<Group> load(String split) throws IOException {
      return load(Path.of("tests/eval", split + ".sql"));
   }

   /** Told the nanoseconds of every request: engine time only, no UI and no JDBC. */
   static java.util.function.LongConsumer timing = nanos -> {};

   static List<Group> load(Path file) throws IOException {
      var groups = new ArrayList<Group>();
      Group group = null;
      var sql = new StringBuilder();
      for (String line : Files.readAllLines(file)) {
         if (line.startsWith("#")) continue;
         if (line.startsWith("== ")) {
            groups.add(group = new Group(line.substring(3), new LinkedHashMap<>(), new ArrayList<>(), new ArrayList<>()));
         } else if (line.startsWith("table ")) {
            // Tabs after "table " when names contain spaces.
            var parts = line.indexOf('\t') < 0 ? line.split(" ") : ("table\t" + line.substring(6)).split("\t");
            group.tables().put(parts[1], List.of(parts).subList(2, parts.length));
         } else if (line.startsWith("fk ")) {
            group.keys().add(line.substring(3).split("[.=]"));
         } else if (line.startsWith("?ABSTAIN ")) {
            group.steps().add(new Probe(true, List.of(), line.substring(9)));
         } else if (line.startsWith("?ONE_OF ")) {
            int space = line.indexOf(' ', 8);
            group.steps().add(new Probe(false, List.of(line.substring(8, space).replace('~', ' ').split("\\|")), line.substring(space + 1)));
         } else if (line.equals(";")) {
            group.steps().add(sql.toString().stripTrailing());
            sql.setLength(0);
         } else {
            sql.append(line).append('\n');
         }
      }
      return groups;
   }

   /** The production history stores of one console session. */
   private static final class Session implements AutoCloseable {
      final HistoryIndex index = new HistoryIndex();
      final SchemaGraph graph = new SchemaGraph();
      final FeedbackCollector feedback = new FeedbackCollector(index, graph);
      final KnowledgeEngine knowledge = new KnowledgeEngine(new SqlHistory(), index, graph, feedback);
      final PredictionEngine engine = new PredictionEngine(index);
      final Group group;

      Session(Group group) {
         this.group = group;
         engine.replayValues = () -> true;
      }

      void execute(String sql) throws Exception {
         knowledge.executed(group.name(), sql, DIALECT, "", System.getProperty("sqlghost.historySchema", group.schema()));
         feedback.barrier().get();
      }

      @Override public void close() {
         feedback.close();
      }

      List<String> names(SqlCompletionContext.Target target) {
         if (target == null) return List.of();
         if (target.localColumns() != null) return target.localColumns();
         if (target.tableSearch()) {
            String prefix = (target.schema() == null ? group.schema() : target.schema().text()) + ".";
            return group.tables().keySet().stream().filter(t -> t.regionMatches(true, 0, prefix, 0, prefix.length()))
               .map(t -> t.substring(prefix.length())).toList();
         }
         String table = "." + target.relation().table().text().toLowerCase(Locale.ROOT);
         return group.tables().entrySet().stream().filter(e -> e.getKey().toLowerCase(Locale.ROOT).endsWith(table))
            .map(Map.Entry::getValue).findFirst().orElse(List.of());
      }
   }

   private record Answer(Recommendation.Context context, RecommendationOrchestrator.Offer offer, String prefix) {}

   /** One request for the caret at the end of {@code typed}; {@code requested} is Ctrl+Space, otherwise typing. */
   private static Answer request(Session session, String typed, boolean requested, Variant variant) {
      var statement = PredictionPipeline.statement(typed, typed.length(), true, 0, DIALECT);
      if (statement == null) return null;
      String sql = statement.sql(), connection = session.group.name(), schema = session.group.schema();
      int cursor = statement.cursor();
      String left = sql.substring(0, cursor);
      var analysis = SqlCompletionContext.analyzeStatement(sql, cursor, false);
      var in = new RecommendationOrchestrator.Inputs();
      var knowledge = session.knowledge;
      long now = System.currentTimeMillis(), deadline = System.nanoTime() + 10_000_000_000L;
      String linePrefix = typed.substring(typed.lastIndexOf('\n') + 1);

      var values = LiteralValues.suggestions(session.index, connection, ID, "", schema, sql, cursor, now);
      var opening = values.isEmpty() ? PredictionPipeline.opening(analysis, linePrefix, requested,
         DIALECT.getCompletionStatementKeywords(), knowledge.statementStarts(new KnowledgeEngine.Scope(connection, ID, "", session.group.schema())), ID) : null;
      if (PredictionPipeline.selectOpening(analysis)) opening = PredictionPipeline.withHabits(opening, analysis, requested,
         knowledge.recentContinuations(new KnowledgeEngine.Scope(connection, ID, "", session.group.schema()),
            SqlCompletionContext.historyPrefix(left, statement.completeStart())));
      boolean list = requested;
      if (!values.isEmpty()) {
         in.owned = values.stream().map(v -> new CompletionChoices.Choice(v.insertion(), v.value() + "  ·  Value", null, false)).toList();
         in.ownedType = Recommendation.Type.VALUE;
         list = requested || values.size() > 1;
      } else if (opening != null) {
         in.owned = requested ? opening : PredictionPipeline.rule(sql, cursor, opening);
      } else {
         if (analysis == null) return null;
         if (!requested) {
            var resolved = SqlCompletionContext.analyzeStatement(sql, cursor, true);
            var sources = SqlCompletionContext.columnSources(sql, cursor);
            list = EditorPredictionEligibility.automaticColumnPicker(false, false, true, analysis, linePrefix, false)
               || EditorPredictionEligibility.automaticNameList(false, false, true, resolved, left)
               || EditorPredictionEligibility.automaticSourceList(false, false, true, sources, left)
               || EditorPredictionEligibility.automaticEmptySlot(false, false, true, resolved, sources, left,
                  SqlCompletionContext.projectionStart(sql, cursor))
               || SqlCompletionContext.undeclaredQualifier(sql, cursor) != null;
         }
         if (list) {
            var resolved = SqlCompletionContext.analyzeStatement(sql, cursor, true);
            if (resolved != null) analysis = resolved;
         }
         gather(in, session, sql, cursor, statement.completeStart(), analysis, list, !requested && list, deadline);
      }
      var inline = in.owned == null ? SqlCompletionContext.analyzeStatement(sql, cursor, false) : null;
      String function = "";
      if (inline != null) {
         List<String> keywords = inline.syntax() == null || inline.syntax().prefix().isBlank() ? List.of()
            : List.copyOf(DIALECT.getMatchedKeywords(inline.syntax().prefix()));
         var reported = catalog.apply(left);
         in.sequence = new SequenceProvider(new PredictionPipeline.Request(connection, ID, "", schema, sql, cursor,
            statement.completeStart(), "0", inline, List.copyOf(in.names), in.namesComplete, null, keywords, reported,
            target -> new MetadataSuggestions.Result(List.of(), session.names(target), null, true),
            knowledge.relations(new KnowledgeEngine.Scope(connection, ID, "", schema)), session.engine, null, deadline, false, now, 0, 0, 0));
         var engine = PredictionEngine.context(connection, ID, schema, sql, cursor, "");
         if (engine != null) function = reported.best(engine, deadline);
      }
      var target = analysis == null ? null : analysis.target();
      String prefix = target != null ? target.prefix() : in.sources != null ? in.sources.prefix()
         : analysis != null && analysis.syntax() != null ? analysis.syntax().prefix() : "";
      if (!left.endsWith(prefix)) prefix = "";
      var familiar = list && in.owned == null
         ? knowledge.familiarity(new KnowledgeEngine.Scope(connection, ID, "", session.group.schema()), new org.eclipse.jface.text.Document(typed), typed.length()) : Familiarity.NONE;
      var context = new Recommendation.Context(1, 1, connection, ID, "", schema, sql, cursor, prefix, analysis, familiar, list, deadline);
      var providers = RecommendationOrchestrator.providers(in).stream().filter(p -> !variant.without().contains(p.name())).toList();
      String last = left.isEmpty() ? "" : left.substring(left.length() - 1);
      return new Answer(context, new RecommendationOrchestrator(providers).offer(context, new RecommendationOrchestrator.Rules(
         list, list ? LIST_LIMIT : 0, true, EditorPredictionEligibility.continuesName(last), function)), prefix);
   }

   /** The function catalog for the text left of the caret. */
   static java.util.function.Function<String, DatabaseCapabilities.Snapshot> catalog =
      left -> new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "", List.of(), List.of(), true);

   private static void gather(RecommendationOrchestrator.Inputs in, Session session, String sql, int cursor, boolean completeStart,
         SqlCompletionContext.Analysis analysis, boolean list, boolean automatic, long deadline) {
      var knowledge = session.knowledge;
      String connection = session.group.name();
      var site = analysis.syntax();
      var target = analysis.target();
      var predicateAliases = CompletionChoices.predicateAliases(analysis);
      in.visibleAliases = list ? analysis.visibleAliases() : List.of();
      if (!predicateAliases.isEmpty() && analysis.visibleAliases().size() == 1 && site != null
            && (site.prefix().equalsIgnoreCase("WHERE")
               || site.prefix().isEmpty() && EditorPredictionEligibility.endsWithWhere(sql, cursor)))
         in.aliasRule = PredictionPipeline.rule(sql, cursor, predicateAliases);
      if (list && (site != null || target != null) && predicateAliases.isEmpty() && (target == null || !target.tableSearch()))
         in.continuations = knowledge.recentContinuations(new KnowledgeEngine.Scope(connection, ID, "", session.group.schema()),
            SqlCompletionContext.historyPrefix(sql.substring(0, cursor), completeStart));
      if (target != null) {
         in.names = session.names(target);
         in.namesComplete = true;
      }
      if (list && target != null && target.tableSearch() && target.schema() == null) in.schemas = List.of(session.group.schema());
      var written = list && target == null ? SqlCompletionContext.listSources(sql, cursor, null) : null;
      var columnSources = written != null || !list || target != null ? written : SqlCompletionContext.undeclaredSources(sql, cursor,
         knowledge.statements(new KnowledgeEngine.Scope(connection, ID, "", session.group.schema()), List.of("SELECT"), "", deadline));
      in.sources = columnSources;
      if (columnSources != null) in.sourceNames = columnSources.sources().stream().map(source -> session.names(
         new SqlCompletionContext.Target(source.relation(), null, "", source.localColumns()))).toList();
      var aliasSite = AliasSuggestions.detect(sql, cursor);
      if (aliasSite != null) {
         var learned = knowledge.aliases(new KnowledgeEngine.Scope(connection, ID, "", session.group.schema()), aliasSite);
         if (list) {
            in.declaration = aliasSite;
            in.learnedAliases = learned;
         } else if (!learned.isEmpty() && aliasSite.object() != null) {
            var verified = AliasSuggestions.learned(aliasSite, learned, List.of(), List.of(aliasSite.table()), true);
            if (!verified.isEmpty()) in.aliasRule = PredictionPipeline.rule(sql, cursor, List.of(new CompletionChoices.Choice(
               verified.getFirst().substring(aliasSite.prefix().length()), verified.getFirst() + "  ·  Alias", null, false)));
         }
      }
      var joins = JoinSuggestions.query(sql.substring(0, cursor));
      if (!joins.sites().isEmpty()) {
         var found = new ArrayList<String>();
         // key: child table, child column, parent table, parent column.
         for (var join : joins.sites()) for (var key : session.group.keys()) {
            if (key[0].equalsIgnoreCase(join.leftTable()) && key[2].equalsIgnoreCase(join.rightTable()))
               found.add("F:" + join.leftAlias() + "." + key[1] + " = " + join.rightAlias() + "." + key[3] + "\tfk");
            else if (key[2].equalsIgnoreCase(join.leftTable()) && key[0].equalsIgnoreCase(join.rightTable()))
               found.add("F:" + join.leftAlias() + "." + key[3] + " = " + join.rightAlias() + "." + key[1] + "\tfk");
         }
         in.joins = found;
         in.leftExpression = joins.leftExpression();
         String single = JoinSuggestions.inlinePredicate(found, joins.leftExpression());
         if (single != null) in.joinRule = PredictionPipeline.rule(sql, cursor,
            List.of(new CompletionChoices.Choice(single, single + "  ·  Foreign key", null, false)));
      }
      if (site != null && site.slot() == SqlSyntax.Slot.START) in.statementKeywords = List.copyOf(DIALECT.getCompletionStatementKeywords());
      if (site != null && site.slot() == SqlSyntax.Slot.EXPRESSION && !site.prefix().isEmpty())
         in.dialectMatches = List.copyOf(DIALECT.getMatchedKeywords(site.prefix()));
      in.statementStarts = knowledge.statementStarts(new KnowledgeEngine.Scope(connection, ID, "", session.group.schema()));
      if (site != null && SqlSyntax.dialectTemplatePrefix(site.prefix())) {
         var template = SqlSyntax.dialectTemplate(PredictionEngine.context(connection, ID, session.group.schema(), sql, cursor, ""));
         if (template != null) in.templateRule = List.of(template);
      }
      in.capabilities = catalog.apply(sql.substring(0, cursor));
      in.snippets = list && !automatic;
   }

   private static String normal(String text) {
      return text.replace("\"", "").replace("`", "").replaceAll("\\s+", " ").replaceAll(" ?([(),=<>+*/.-]) ?", "$1")
         .toLowerCase(Locale.ROOT).strip();
   }

   /**
    * Edit equivalence: the typed token after the edit reads as a stretch of {@code rest} (what the user is going to write
    * from the start of that token) that covers at least {@code word} and does not stop inside a name or number.
    */
   static boolean matches(Recommendation candidate, String prefix, String rest, String word) {
      String produced = normal(prefix.substring(0, Math.max(0, prefix.length() - candidate.replaced())) + candidate.insertion());
      String wanted = normal(rest);
      return !produced.isEmpty() && produced.length() >= normal(word).length() && wanted.startsWith(produced)
         && (produced.length() == wanted.length() || !part(wanted.charAt(produced.length()))
            || !part(produced.charAt(produced.length() - 1)));
   }

   private static boolean part(char c) {
      return Character.isLetterOrDigit(c) || c == '_';
   }

   private static final Pattern CLAUSE = Pattern.compile(
      "(?i)\\b(WITH|SELECT|FROM|JOIN|ON|WHERE|GROUP\\s+BY|HAVING|PARTITION\\s+BY|ORDER\\s+BY|LIMIT)\\b");

   private static String clause(String before) {
      var matcher = CLAUSE.matcher(before);
      String last = "START";
      while (matcher.find()) last = matcher.group(1).toUpperCase(Locale.ROOT).replaceAll("\\s+", "_");
      return last;
   }

   /** The text of the last ghost measured; printed with {@code -Dsqlghost.ghosts=true}. */
   private static String lastGhost = "";

   /** The rank in the requested list, whether the pool held the edit, and the ghost shown while typing. */
   private static Row measure(Session session, Variant variant, String id, int state, String typed, boolean abstain,
         BiPredicate<Recommendation, String> right) {
      long start = System.nanoTime();
      var asked = request(session, typed, true, variant);
      long between = System.nanoTime();
      var typing = request(session, typed, false, variant);
      timing.accept(between - start);
      timing.accept(System.nanoTime() - between);
      boolean generated = false;
      int rank = 0;
      if (asked != null && !abstain) {
         var snapshot = asked.offer().snapshot();
         var ordered = variant.order().apply(snapshot.ranked());
         generated = ordered.stream().anyMatch(c -> right.test(c, asked.prefix()));
         var rows = SurfaceSelector.dropdown(new Recommendation.Snapshot(snapshot.revision(), snapshot.scopeEpoch(), ordered,
            snapshot.pendingProviders(), snapshot.scores()), asked.context(), LIST_LIMIT);
         for (int i = 0; i < rows.size() && rank == 0; i++) if (right.test(rows.get(i), asked.prefix())) rank = i + 1;
      }
      var ghost = typing == null ? null : typing.offer().inline();
      lastGhost = ghost == null ? "" : ghost.insertion();
      var inline = ghost == null ? Inline.NONE : !abstain && right.test(ghost, typing.prefix()) ? Inline.CORRECT : Inline.WRONG;
      int saved = inline == Inline.CORRECT ? Math.max(0, ghost.insertion().length() - ghost.replaced() - 1) : 0;
      if (inline == Inline.WRONG && Boolean.getBoolean("sqlghost.ghosts") && !id.contains(":"))
         System.out.println("WRONGGHOST\t" + id + "\t" + typed.replace('\n', ' ') + "\t" + ghost.insertion().replace('\n', ' '));
      return new Row(session.group.name(), id, state, clause(typed), abstain, generated, rank, inline, saved);
   }

   /** Every token start, and two characters into every word of four or more. */
   private static void statement(Session session, Variant variant, String sql, String id, int state, List<Row> rows) {
      int covered = 0;
      for (var token : HistoryIndex.tokenize(sql)) {
         String word = sql.substring(token.start(), token.end());
         for (int typed : word.length() >= 4 && Character.isLetter(word.charAt(0)) ? new int[] {0, 2} : new int[] {0}) {
            int cursor = token.start() + typed;
            if (cursor == 0) continue;
            var row = measure(session, variant, id + ":" + cursor, state, sql.substring(0, cursor), false, (candidate, prefix) -> {
               // The word must be finished: what is typed plus what the edit adds reaches the end of this token.
               int from = cursor - prefix.length();
               return from >= 0 && sql.substring(0, cursor).endsWith(prefix)
                  && matches(candidate, prefix, sql.substring(from), sql.substring(Math.min(from, token.start()), token.end()));
            });
            if (state == 0 && Boolean.getBoolean("sqlghost.ghosts"))
               System.out.println("GHOST\t" + (row.inline() == Inline.NONE ? "NONE" : row.inline()) + "\t" + row.id() + "\t"
                  + sql.substring(0, cursor).replace('\n', ' ') + "\t" + lastGhost.replace('\n', ' ') + "\t|"
                  + sql.substring(cursor).replace('\n', ' ') + "\t" + row.rank() + "\t" + row.generated());
            if (state == 0 && !row.generated() && Boolean.getBoolean("sqlghost.misses"))
               System.out.println("MISS\t" + row.clause() + "\t" + sql.substring(0, cursor).replace('\n', ' ') + "\t|" + sql.substring(cursor).replace('\n', ' '));
            // Characters already accepted by an earlier ghost cannot be saved twice.
            int saved = 0;
            if (row.saved() > 0 && cursor >= covered) {
               saved = row.saved();
               covered = cursor + saved + 1;
            }
            rows.add(new Row(row.group(), row.id(), state, row.clause(), false, row.generated(), row.rank(), row.inline(), saved));
         }
      }
   }

   /** Each statement is replayed after 0, 1 and 2 successful executions of itself, on top of everything before it. */
   static List<Row> replay(List<Group> groups, Variant variant) throws Exception {
      return replay(groups, variant, 0, 1, 2);
   }

   /** The same with the given, ascending, numbers of earlier executions. */
   static List<Row> replay(List<Group> groups, Variant variant, int... states) throws Exception {
      PredictionEngine.multiline = () -> true;
      var rows = new ArrayList<Row>();
      for (var group : groups) {
         try (var session = new Session(group)) {
            int number = 0;
            for (var step : group.steps()) {
               number++;
               if (step instanceof Probe probe) {
                  rows.add(measure(session, variant, "probe" + number, 0, probe.sql(), probe.abstain(), (candidate, prefix) ->
                     probe.oneOf().stream().anyMatch(name -> name.regionMatches(true, 0, prefix, 0, prefix.length())
                        && matches(candidate, prefix, name, name))));
               } else {
                  int executed = 0;
                  for (int state : states) {
                     for (; executed < state; executed++) session.execute((String) step);
                     statement(session, variant, (String) step, "s" + number, state, rows);
                  }
               }
            }
         }
      }
      return rows;
   }

   /**
    * A working day: every statement of a group is run {@code uses} times, then {@code others} statements about other tables
    * on the same connection and schema, and only then each is asked again. What is lost against {@code others == 0} is
    * forgotten, not unlearned.
    */
   static List<Row> replayAfter(List<Group> groups, List<String> others, int uses) throws Exception {
      PredictionEngine.multiline = () -> true;
      var rows = new ArrayList<Row>();
      for (var group : groups) {
         try (var session = new Session(group)) {
            for (int use = 0; use < uses; use++)
               for (var step : group.steps()) if (step instanceof String sql) session.execute(sql);
            for (String sql : others) session.execute(sql);
            int number = 0;
            for (var step : group.steps()) {
               number++;
               if (step instanceof String sql) statement(session, Variant.PRODUCTION, sql, "s" + number, uses, rows);
            }
         }
      }
      return rows;
   }

   public static void main(String[] args) throws Exception {
      if (args.length == 3 && args[0].equals("compare")) {
         var a = EvalMetrics.read(Path.of(args[1]));
         var b = EvalMetrics.read(Path.of(args[2]));
         for (var metric : EvalMetrics.ALL) {
            var d = EvalMetrics.compare(metric, a, b, SEED);
            System.out.printf(Locale.ROOT, "%-12s A=%.3f B=%.3f B-A=%+.3f 95%% [%+.3f, %+.3f]%n", metric.name(), d.a(), d.b(),
               d.difference(), d.low(), d.high());
         }
         return;
      }
      if (args.length < 2 || !args[0].equals("run")) throw new IllegalArgumentException("run train|dev [log.tsv] | compare a.tsv b.tsv");
      var rows = replay(load(args[1]), Variant.PRODUCTION);
      System.out.print(args[1] + "\n" + EvalMetrics.table(rows));
      if (args.length > 2) EvalMetrics.write(Path.of(args[2]), rows);
   }
}
