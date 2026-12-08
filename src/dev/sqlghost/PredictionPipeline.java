package dev.sqlghost;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * The background Ghost Text prediction: exact replay, normalized templates, verified functions and the statistical
 * model, in production order. The editor supplies its state; headless runners supply fixtures. No UI or JDBC access.
 */
final class PredictionPipeline {
   private PredictionPipeline() {}

   /**
    * @param statement active statement text, caret offset within it and whether it starts at a known boundary
    * @param analysis production analysis of {@code statement} at its caret
    * @param verifiedNames metadata names for the analysis target
    * @param semantic DBeaver semantic scope, or null when unavailable
    * @param keywords dialect keywords matching the syntax prefix
    * @param cachedMetadata cached metadata for other targets met while replaying history; never loads
    */
   record Request(String connection, String dialect, String catalog, String schema, String sql, int cursor,
         boolean completeStart, String statementId, SqlCompletionContext.Analysis analysis, List<String> verifiedNames,
         boolean completeMetadata, SemanticAliases.Scope semantic, List<String> keywords,
         DatabaseCapabilities.Snapshot capabilities, Function<SqlCompletionContext.Target, MetadataSuggestions.Result> cachedMetadata,
         org.jgrapht.Graph<String,org.jgrapht.graph.DefaultWeightedEdge> graph, PredictionEngine engine,
         PredictionEngine.Previous previous, long deadline, boolean offerColumnPicker, long now,
         long traceId, long revision, long traceStart) {}

   /** {@code missing} lists replay targets whose metadata was not cached (at most two). */
   record Response(PredictionEngine.SQLContext context, PredictionEngine.Result result, PredictionDiagnostics.Source source,
         PredictionDiagnostics.Outcome outcome, Set<SqlCompletionContext.Target> missing) {}

   record Statement(String sql, int cursor, boolean completeStart) {}

   /**
    * The active statement around the caret of an editor text window. {@code windowStart} tells whether the window begins
    * at the document start; {@code safeAfter} is the first window offset known to be outside a string or comment.
    */
   static Statement statement(String window, int cursor, boolean windowStart, int safeAfter, org.jkiss.dbeaver.model.sql.SQLDialect dialect) {
      String masked = org.jkiss.dbeaver.model.sql.SQLUtils.maskDialectLineComments(dialect, window);
      int lineStart = Math.max(window.lastIndexOf('\n', cursor - 1), window.lastIndexOf('\r', cursor - 1)) + 1;
      if (!masked.regionMatches(lineStart, window, lineStart, cursor - lineStart)) return null;
      var bounds = SqlCompletionContext.activeStatement(masked, cursor);
      if (bounds == null || bounds.start() < safeAfter) return null;
      return new Statement(masked.substring(bounds.start(), bounds.end()), cursor - bounds.start(), windowStart || bounds.start() > 0);
   }

   /** Keyword choices at a statement start or partial keyword, before any model; null when this rule does not apply. */
   static List<CompletionChoices.Choice> opening(SqlCompletionContext.Analysis analysis, String linePrefix, boolean explicit,
         java.util.Collection<String> statementKeywords, java.util.Map<String, Integer> statementStarts) {
      SqlSyntax.Site site = analysis == null ? null : analysis.syntax();
      boolean commandStart = site != null && site.slot() == SqlSyntax.Slot.START && !site.prefix().isEmpty();
      return SqlSyntax.openingChoices(site, linePrefix, explicit, commandStart ? statementKeywords : List.of(),
         commandStart ? statementStarts : java.util.Map.of());
   }

   /** The first rule choice when the production insertion validator accepts it (possibly shortened), else nothing. */
   static List<CompletionChoices.Choice> rule(String sql, int cursor, List<CompletionChoices.Choice> choices) {
      if (choices.isEmpty()) return List.of();
      var context = PredictionEngine.context(null, "", "", sql, cursor, "");
      var choice = choices.getFirst();
      String insertion = PredictionEngine.validatedInsertion(context, choice.suffix());
      if (insertion.isEmpty()) return List.of();
      return List.of(insertion.equals(choice.suffix()) ? choice : new CompletionChoices.Choice(insertion, choice.label(), null, false));
   }

   /** Whether metadata {@code name} is the history key {@code expected}; a quoted key matches its exact unquoted text. */
   static boolean sameName(String name, String expected) {
      if (expected.length() >= 2) {
         char open = expected.charAt(0), close = expected.charAt(expected.length() - 1);
         if (open == '"' && close == '"' || open == '`' && close == '`')
            return name.equals(expected.substring(1, expected.length() - 1).replace(String.valueOf(open).repeat(2), String.valueOf(open)));
         if (open == '[' && close == ']') return name.equals(expected.substring(1, expected.length() - 1).replace("]]", "]"));
      }
      return HistoryIndex.key(name).equals(expected);
   }

   /**
    * The sources of one request, shared by the first-hit {@link #predict} and by {@link SequenceProvider}, which asks
    * every one. Each method runs one source; none decides whether another runs.
    */
   static final class Sources {
      final PredictionEngine.SQLContext context;
      /** Replay targets whose metadata was not cached (at most two). */
      final Set<SqlCompletionContext.Target> missing = new LinkedHashSet<>();
      private final Request request;
      private final Function<PredictionEngine.SQLContext, List<PredictionEngine.Ranked>> statisticalRank;
      private final BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> replayCandidates;

      Sources(Request request) {
         this.request = request;
         String scope = request.statementId() + SqlCompletionContext.scopePath(request.sql(), request.cursor());
         context = PredictionEngine.scopedContext(request.connection(), request.dialect(), request.catalog(), request.schema(),
            request.sql(), request.cursor(), scope);
         var target = request.analysis().target();
         var semantic = request.semantic();
         var identifiers = new IdentifierIndex(request.verifiedNames());
         var engine = request.engine();
         long deadline = request.deadline();
         BiFunction<PredictionEngine.SQLContext, Boolean, List<PredictionEngine.Ranked>> rank = (state, requireComplete) -> {
            var current = state.parser().target();
            boolean sameTarget = target != null && current != null && target.tableSearch() == current.tableSearch()
               && Objects.equals(target.relation(), current.relation()) && Objects.equals(target.schema(), current.schema());
            boolean metadataComplete = sameTarget && request.completeMetadata();
            if (requireComplete && current != null && current.localColumns() == null && !metadataComplete) {
               PredictionDiagnostics.record(request.traceId(), request.revision(), PredictionDiagnostics.Outcome.METADATA_UNAVAILABLE,
                  PredictionDiagnostics.Source.STATISTICAL, 0, 0, request.traceStart());
            }
            var matches = sameTarget && (!requireComplete || metadataComplete)
               ? identifiers.matching(state.partialToken(), deadline) : List.<String>of();
            if (matches == null) return List.of();
            var candidates = PredictionEngine.candidates(state, matches, List.of(), request.keywords(), metadataComplete, requireComplete);
            if (state == context && semantic != null) candidates = candidates.stream().filter(candidate -> switch (candidate.tokenType()) {
               case TABLE -> semantic.expectsTable();
               case COLUMN -> semantic.expectsColumn() && semantic.columns().stream().anyMatch(candidate.token()::equalsIgnoreCase);
               case ALIAS -> semantic.aliases().stream().anyMatch(candidate.token()::equalsIgnoreCase);
               case KEYWORD -> semantic.predictedWords().isEmpty() ||
                  semantic.predictedWords().stream().anyMatch(candidate.token()::equalsIgnoreCase);
               default -> true;
            }).toList();
            var ranked = engine.distribution(state, candidates, request.graph(), request.now());
            if (state == context) PredictionDiagnostics.ranked(request.traceId(), request.revision(), ranked, request.traceStart());
            return ranked;
         };
         replayCandidates = (state, expected) -> {
            var current = state.parser().target();
            if (current == null) {
               var offered = PredictionEngine.candidates(state, List.of(), List.of(), request.keywords());
               // #156: a remembered call replays only for a function verified for this server; replay checks the "(".
               if (!SqlSyntax.WINDOW_CALLS.contains(expected) && request.capabilities().arguments(new SqlCompletionContext.FunctionCall(
                     expected.toLowerCase(java.util.Locale.ROOT), 0)) == null) return offered;
               var result = new java.util.ArrayList<>(offered);
               result.add(new PredictionEngine.Candidate(expected, expected, PredictionEngine.TokenType.OTHER, expected, "", false, true));
               return result;
            }
            var snapshot = current.equals(target)
               ? new MetadataSuggestions.Result(List.of(), request.verifiedNames(), null, request.completeMetadata())
               : request.cachedMetadata().apply(current);
            if (current.localColumns() == null && !snapshot.complete()) {
               if (missing.size() < 2) missing.add(current);
               return PredictionEngine.candidates(state, List.of(), List.of(), request.keywords());
            }
            var verified = snapshot.names().stream().filter(name -> sameName(name, expected)).toList();
            return PredictionEngine.candidates(state, verified, List.of(), request.keywords(), snapshot.complete());
         };
         statisticalRank = state -> rank.apply(state, true);
      }

      PredictionEngine.Result exact() {
         return request.completeStart() ? request.engine().latestExact(context, replayCandidates, request.deadline(), true,
            request.catalog(), request.schema(), request.now()) : PredictionEngine.Result.EMPTY;
      }

      PredictionEngine.Result template() {
         return request.completeStart() ? request.engine().predictTemplate(context, replayCandidates, request.deadline(),
            request.catalog(), request.schema(), request.now()) : PredictionEngine.Result.EMPTY;
      }

      PredictionEngine.Result statistical() {
         var engine = request.engine();
         return engine.stabilize(engine.predict(context, statisticalRank, request.deadline()), request.previous(), context,
            statisticalRank, request.deadline());
      }

      String grammarFact() {
         return SqlSyntax.grammarFact(context, request.verifiedNames(), request.completeMetadata());
      }
   }

   static Response predict(Request request) {
      var sources = new Sources(request);
      var context = sources.context;
      long deadline = request.deadline();
      var exact = sources.exact();
      var source = exact != PredictionEngine.Result.EMPTY ? PredictionDiagnostics.Source.EXACT : PredictionDiagnostics.Source.NONE;
      if (exact == PredictionEngine.Result.EMPTY) exact = sources.template();
      if (exact != PredictionEngine.Result.EMPTY && source == PredictionDiagnostics.Source.NONE) source = PredictionDiagnostics.Source.TEMPLATE;
      var learned = exact;
      if (learned == PredictionEngine.Result.EMPTY && !request.offerColumnPicker()) {
         String function = request.capabilities().best(context, deadline);
         if (!function.isEmpty() && PredictionEngine.validInsertion(context, function)) {
            learned = new PredictionEngine.Result(function, 1, List.of());
            source = PredictionDiagnostics.Source.FUNCTION;
         }
      }
      var result = learned != PredictionEngine.Result.EMPTY ? learned
         : request.offerColumnPicker() ? PredictionEngine.Result.EMPTY
         : sources.statistical();
      if (source == PredictionDiagnostics.Source.NONE && !result.insertionText().isEmpty()) source = PredictionDiagnostics.Source.STATISTICAL;
      if (result.insertionText().isEmpty() && !request.offerColumnPicker()) {
         String fact = sources.grammarFact();
         if (!fact.isEmpty()) {
            result = new PredictionEngine.Result(fact, 1, List.of());
            source = PredictionDiagnostics.Source.FUNCTION;
         }
      }
      var outcome = Thread.currentThread().isInterrupted() ? PredictionDiagnostics.Outcome.CANCELLED
         : System.nanoTime() >= deadline && result.insertionText().isEmpty() ? PredictionDiagnostics.Outcome.DEADLINE_EXCEEDED
         : context == null ? PredictionDiagnostics.Outcome.INVALID_CONTEXT
         : result.insertionText().isEmpty() ? PredictionDiagnostics.Outcome.NO_CANDIDATE : PredictionDiagnostics.Outcome.SUCCESS;
      PredictionDiagnostics.record(request.traceId(), request.revision(), outcome, source, -1, result.score(), request.traceStart());
      return new Response(context, result, source, outcome, sources.missing);
   }
}
