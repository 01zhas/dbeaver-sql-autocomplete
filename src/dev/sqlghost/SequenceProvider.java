package dev.sqlghost;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import dev.sqlghost.Recommendation.*;

/**
 * Exact history, templates, verified functions, the statistical model and grammar facts as common candidates (#152).
 * Every source is asked: none hides another and none is chosen here. One instance serves one request.
 */
final class SequenceProvider implements Recommendation.Provider {
   /** A normalized template weighs somewhat less than the statement as executed. */
   private static final double TEMPLATE_CONFIDENCE = .85;
   private final PredictionPipeline.Request request;
   private Set<SqlCompletionContext.Target> missing = Set.of();
   private final java.util.Map<String, PredictionEngine.Result> results = new java.util.HashMap<>();

   /**
    * @param request inputs the {@link Context} does not carry (history engine, verified names, capabilities and so on).
    *    Its connection, dialect, defaults, statement, caret, analysis and deadline are replaced by the context's, and
    *    {@code offerColumnPicker} is ignored: which surface shows what is not a provider's decision.
    */
   SequenceProvider(PredictionPipeline.Request request) {
      this.request = request;
   }

   @Override public String name() {
      return "sequence";
   }

   /** Replay targets the last {@link #provide} found no cached metadata for; the caller schedules their loading. */
   Set<SqlCompletionContext.Target> missing() {
      return missing;
   }

   /** The replayed or generated result behind an insertion, for stabilizing the next prediction; null if none. */
   PredictionEngine.Result result(String insertion) {
      return results.get(insertion);
   }

   /** {@code context.sql()} is the active statement and {@code context.cursor()} the caret within it. */
   @Override public Batch provide(Context at) {
      var analysis = request.analysis() != null ? request.analysis() : at.analysis();
      if (analysis == null) return Batch.EMPTY;
      // A requested list has no deadline of its own; replay and the model keep theirs.
      long deadline = Math.min(request.deadline(), at.deadlineNanos());
      var sources = new PredictionPipeline.Sources(new PredictionPipeline.Request(at.connection(), at.dialect(), at.catalog(),
         at.schema(), at.sql(), at.cursor(), request.completeStart(), request.statementId(), analysis, request.verifiedNames(),
         request.completeMetadata(), request.semantic(), request.keywords(), request.capabilities(), request.cachedMetadata(),
         request.graph(), request.engine(), request.previous(), deadline, false, request.now(), request.traceId(),
         at.revision(), request.traceStart()));
      var context = sources.context;
      if (context == null) return Batch.EMPTY;
      var found = new ArrayList<Recommendation>();
      boolean typed = !context.partialToken().isEmpty();
      learned(found, Source.EXACT_HISTORY, sources.exact(), typed);
      learned(found, Source.TEMPLATE_HISTORY, sources.template(), typed);
      for (var choice : request.capabilities().popup(context, deadline)) {
         if (!PredictionEngine.validInsertion(context, choice.suffix())) continue;
         boolean verified = choice.function().overloads().stream().anyMatch(DatabaseCapabilities.Descriptor::verified);
         found.add(candidate(choice.suffix(), Type.FUNCTION, Source.FUNCTION_CATALOG,
            verified ? Verification.VERIFIED : Verification.SYNTACTIC, Freshness.CURRENT, typed, 0, 0, choice));
      }
      learned(found, Source.STATISTICAL, sources.statistical(), typed);
      String fact = sources.grammarFact();
      if (!fact.isEmpty()) found.add(candidate(fact, fact.endsWith(")") ? Type.FUNCTION : Type.KEYWORD, Source.GRAMMAR,
         Verification.SYNTACTIC, Freshness.CURRENT, typed, 0, 0, null));
      missing = Set.copyOf(sources.missing);
      // #179: past the deadline replay keeps only the tokens validated so far, so the next key computes again.
      return new Batch(List.copyOf(found), !missing.isEmpty() || System.nanoTime() >= deadline);
   }

   /** A replayed or generated construction; its source already validated every step against the right context. */
   private void learned(List<Recommendation> found, Source source, PredictionEngine.Result result, boolean typed) {
      if (result.insertionText().isEmpty()) return;
      results.putIfAbsent(result.insertionText(), result);
      var tokens = result.explanation().stream().map(PredictionEngine.Ranked::candidate).toList();
      // Replay offers only identifiers verified now, so a replayed construction is verified as a whole.
      boolean verified = source != Source.STATISTICAL
         || !tokens.isEmpty() && tokens.stream().allMatch(PredictionEngine.Candidate::metadataVerified);
      var type = tokens.size() != 1 ? Type.SEQUENCE : switch (tokens.getFirst().tokenType()) {
         case KEYWORD -> Type.KEYWORD;
         case TABLE -> Type.TABLE;
         case COLUMN, CTE -> Type.COLUMN;
         case ALIAS, ALIAS_DECLARATION, ALIAS_REFERENCE -> Type.ALIAS;
         case OPERATOR, OTHER -> Type.SEQUENCE;
      };
      boolean statistical = source == Source.STATISTICAL;
      // A replay carries how habitual it is (#167), the model its probability. The model repeating a replayed edit adds
      // no confidence: it learned from the same executions.
      boolean repeated = statistical && found.stream().anyMatch(c -> c.insertion().equals(result.insertionText())
         && (c.sources().contains(Source.EXACT_HISTORY) || c.sources().contains(Source.TEMPLATE_HISTORY)));
      double confidence = repeated ? 0 : result.score();
      found.add(candidate(result.insertionText(), type, source, verified ? Verification.VERIFIED : Verification.SYNTACTIC,
         verified ? Freshness.CURRENT : Freshness.SAVED, typed, statistical ? 0 : confidence,
         source == Source.TEMPLATE_HISTORY ? TEMPLATE_CONFIDENCE * confidence : confidence, null));
   }

   private static Recommendation candidate(String insertion, Type type, Source source, Verification verification,
         Freshness freshness, boolean typed, double history, double model, CompletionChoices.Choice choice) {
      return new Recommendation(Recommendation.identity(type, "", 0, insertion), insertion, 0, type, "",
         java.util.Collections.unmodifiableSet(EnumSet.of(source)), verification, freshness,
         new Signals(typed ? .9 : 0, 1, 0, 0, history, 0, model, insertion.length()), choice);
   }
}
