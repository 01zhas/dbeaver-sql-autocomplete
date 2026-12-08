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
   private final PredictionPipeline.Request request;
   private Set<SqlCompletionContext.Target> missing = Set.of();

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

   /** {@code context.sql()} is the active statement and {@code context.cursor()} the caret within it. */
   @Override public Batch provide(Context at) {
      if (at.analysis() == null) return Batch.EMPTY;
      var sources = new PredictionPipeline.Sources(new PredictionPipeline.Request(at.connection(), at.dialect(), at.catalog(),
         at.schema(), at.sql(), at.cursor(), request.completeStart(), request.statementId(), at.analysis(), request.verifiedNames(),
         request.completeMetadata(), request.semantic(), request.keywords(), request.capabilities(), request.cachedMetadata(),
         request.graph(), request.engine(), request.previous(), at.deadlineNanos(), false, request.now(), request.traceId(),
         at.revision(), request.traceStart()));
      var context = sources.context;
      if (context == null) return Batch.EMPTY;
      var found = new ArrayList<Recommendation>();
      learned(found, Source.EXACT_HISTORY, sources.exact());
      learned(found, Source.TEMPLATE_HISTORY, sources.template());
      for (var choice : request.capabilities().popup(context, at.deadlineNanos())) {
         if (!PredictionEngine.validInsertion(context, choice.suffix())) continue;
         boolean verified = choice.function().overloads().stream().anyMatch(DatabaseCapabilities.Descriptor::verified);
         found.add(candidate(choice.suffix(), Type.FUNCTION, Source.FUNCTION_CATALOG,
            verified ? Verification.VERIFIED : Verification.UNKNOWN, Freshness.CURRENT, 0, 0, choice));
      }
      learned(found, Source.STATISTICAL, sources.statistical());
      String fact = sources.grammarFact();
      if (!fact.isEmpty()) found.add(candidate(fact, fact.endsWith(")") ? Type.FUNCTION : Type.KEYWORD, Source.GRAMMAR,
         Verification.SYNTACTIC, Freshness.CURRENT, 0, 0, null));
      missing = Set.copyOf(sources.missing);
      return new Batch(List.copyOf(found), !missing.isEmpty());
   }

   /** A replayed or generated construction; its source already validated every step against the right context. */
   private static void learned(List<Recommendation> found, Source source, PredictionEngine.Result result) {
      if (result.insertionText().isEmpty()) return;
      var tokens = result.explanation().stream().map(PredictionEngine.Ranked::candidate).toList();
      boolean verified = !tokens.isEmpty() && tokens.stream().allMatch(PredictionEngine.Candidate::metadataVerified);
      var type = tokens.size() != 1 ? Type.SEQUENCE : switch (tokens.getFirst().tokenType()) {
         case KEYWORD -> Type.KEYWORD;
         case TABLE -> Type.TABLE;
         case COLUMN, CTE -> Type.COLUMN;
         case ALIAS, ALIAS_DECLARATION, ALIAS_REFERENCE -> Type.ALIAS;
         case OPERATOR, OTHER -> Type.SEQUENCE;
      };
      boolean statistical = source == Source.STATISTICAL;
      found.add(candidate(result.insertionText(), type, source, verified ? Verification.VERIFIED : Verification.SYNTACTIC,
         verified ? Freshness.CURRENT : Freshness.SAVED, statistical ? 0 : 1, statistical ? result.score() : 0, null));
   }

   private static Recommendation candidate(String insertion, Type type, Source source, Verification verification,
         Freshness freshness, double history, double model, CompletionChoices.Choice choice) {
      return new Recommendation(Recommendation.identity(type, "", 0, insertion), insertion, 0, type, "",
         java.util.Collections.unmodifiableSet(EnumSet.of(source)), verification, freshness,
         new Signals(1, 1, 0, 0, history, 0, model, insertion.length()), choice);
   }
}
