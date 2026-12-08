package dev.sqlghost;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The only relevance function (#152): merge, drop unsafe edits, score, sort. The result depends on the candidates and the
 * request, never on provider order. Surfaces filter this order and never re-score it.
 */
final class SharedRanker {
   /** Initial hand-set weights, NOT tuned. Tune on training workloads only and validate on holdouts. */
   static final double CONTEXT = .20, LEXICAL = .15, VERIFIED = .35, LEARNED = .30, EDIT_UTILITY = .02;
   /** Recency/frequency evidence. */
   static final double DOCUMENT = .03, SESSION = .03, EXECUTED = .05, ACCEPTED = .04;
   /** A grammatical edit is much weaker proof than a verified one; UNKNOWN is none. */
   static final double SYNTACTIC_SHARE = .25;
   /** Characters saved stop counting here, so long text is not rewarded for being long. */
   static final int UTILITY_CAP = 8;

   static final int LIMIT = 256;

   private static final Pattern PLACEHOLDER = Pattern.compile("NUMBER|STRING|ALIAS_[0-9]+");

   private static final Comparator<Recommendation> ORDER = Comparator.comparingDouble(SharedRanker::score).reversed()
      .thenComparing(Recommendation::verification, Comparator.reverseOrder())
      .thenComparing(Recommendation::freshness, Comparator.reverseOrder())
      .thenComparingInt(candidate -> candidate.insertion().length())
      .thenComparing(Recommendation::insertion)
      .thenComparing(Recommendation::identity);

   private SharedRanker() {}

   static Recommendation.Snapshot rank(Recommendation.Context context, Map<String, Recommendation.Batch> byProvider) {
      var pending = new TreeSet<String>();
      byProvider.forEach((name, batch) -> { if (batch.pending()) pending.add(name); });
      // One parse per distinct replaced length.
      var sites = new HashMap<Integer, Optional<PredictionEngine.SQLContext>>();
      var ranked = CandidatePool.merge(byProvider.values(), context.prefix()).stream()
         .filter(candidate -> safe(context, candidate, sites)).sorted(ORDER).limit(LIMIT).toList();
      return new Recommendation.Snapshot(context.revision(), context.scopeEpoch(), ranked,
         java.util.Collections.unmodifiableSet(pending));
   }

   static double score(Recommendation candidate) {
      var s = candidate.signals();
      double verified = switch (candidate.verification()) {
         case VERIFIED -> 1;
         case SYNTACTIC -> SYNTACTIC_SHARE;
         case UNKNOWN -> 0;
      };
      return CONTEXT * s.syntaxContext() + LEXICAL * s.lexicalMatch() + VERIFIED * verified + LEARNED * s.modelConfidence()
         + DOCUMENT * s.documentUse() + SESSION * s.sessionUse() + EXECUTED * s.executionHistory() + ACCEPTED * s.acceptedHistory()
         + EDIT_UTILITY * Math.min(s.editUtility(), UTILITY_CAP) / UTILITY_CAP;
   }

   /**
    * An edit is unsafe when it reaches outside the typed token, ends the statement, leaves a learned placeholder, glues
    * to the identifier after the caret, or repeats or misorders what is already right of the caret.
    */
   private static boolean safe(Recommendation.Context context, Recommendation candidate,
         Map<Integer, Optional<PredictionEngine.SQLContext>> sites) {
      String insertion = candidate.insertion();
      int replaced = candidate.replaced(), cursor = context.cursor();
      if (insertion.isBlank() || replaced < 0 || replaced > context.prefix().length() || replaced > cursor) return false;
      for (var word : HistoryIndex.tokenize(insertion)) {
         if (word.token().equals(";")) return false;
         if (candidate.type() != Recommendation.Type.SNIPPET
               && PLACEHOLDER.matcher(insertion.substring(word.start(), word.end())).matches()) return false;
      }
      String right = context.sql().substring(cursor);
      if (!right.isEmpty() && Character.isUnicodeIdentifierPart(right.codePointAt(0))
            && Character.isUnicodeIdentifierPart(insertion.codePointBefore(insertion.length()))) return false;
      var site = sites.computeIfAbsent(replaced, n -> Optional.ofNullable(PredictionEngine.context(context.connection(),
         context.dialect(), context.schema(), context.sql().substring(0, cursor - n) + right, cursor - n, "")));
      return site.isPresent() && PredictionEngine.fitsRight(site.get(), insertion);
   }
}
