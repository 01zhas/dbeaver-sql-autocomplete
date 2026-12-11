package dev.sqlghost;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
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
   static final double CONTEXT = .20, LEXICAL = .25, VERIFIED = .35, LEARNED = .30, EDIT_UTILITY = .02;
   /** The caret asks for exactly this kind of edit (join, alias, template, ungrouped expressions): ahead of plain columns. */
   static final double EXPECTED = .35;
   /** The identifier typed in full stays first. */
   static final double EXACT = .5;
   /** Recency/frequency evidence. */
   static final double DOCUMENT = .03, SESSION = .03, EXECUTED = .05, ACCEPTED = .04;
   /** A grammatical edit is much weaker proof than a verified one; UNKNOWN is none. */
   static final double SYNTACTIC_SHARE = .25;
   /** Characters saved stop counting here, so long text is not rewarded for being long. */
   static final int UTILITY_CAP = 8;

   static final int LIMIT = 256;

   private static final Pattern PLACEHOLDER = Pattern.compile("NUMBER|STRING|ALIAS_[0-9]+");

   private static final Pattern WORD_END = Pattern.compile("[^A-Z0-9_]");

   private static final Comparator<Recommendation> TIES = Comparator
      .comparing(Recommendation::verification, Comparator.reverseOrder())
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
      var safe = CandidatePool.merge(byProvider.values(), context.prefix()).stream()
         .filter(candidate -> safe(context, candidate, sites)).toList();
      // #147: a function never ranks above a column of the queried tables.
      double lowestColumn = safe.stream().filter(candidate -> candidate.choice() != null && candidate.choice().column() != null
            && !candidate.choice().column().table()).mapToDouble(SharedRanker::score).min().orElse(Double.POSITIVE_INFINITY);
      // #167: a continuation stands below the verified name it merely extends until it is habitual, then above it. The
      // model's own support for that name comes from the same executions, so weights alone cannot separate the two.
      var names = safe.stream().filter(candidate -> candidate.verification() == Recommendation.Verification.VERIFIED
         && candidate.choice() != null && candidate.choice().identifier()).toList();
      var placed = new HashMap<Recommendation, Double>();
      var prior = DialectPrior.of(context.dialect());
      var priorContexts = new HashMap<Integer, String[]>();
      for (var candidate : safe) {
         double score = score(candidate);
         if (prior != null) score += LEARNED * prior(prior, context, candidate, priorContexts);
         if (candidate.type() == Recommendation.Type.FUNCTION) score = Math.min(score, lowestColumn - 1e-9);
         if (replayed(candidate)) {
            boolean habitual = candidate.signals().executionHistory() >= RankingConfig.MIN_FIRST_PROBABILITY;
            for (var name : names) {
               // A name typed in full (nothing left to insert) stays first.
               if (name.insertion().isEmpty() || !extends_(candidate, name)) continue;
               score = habitual ? Math.max(score, score(name) + 1e-9) : Math.min(score, score(name) - 1e-9);
            }
         }
         placed.put(candidate, score);
      }
      var ranked = safe.stream().sorted(Comparator.<Recommendation>comparingDouble(placed::get).reversed().thenComparing(TIES))
         .limit(LIMIT).toList();
      return new Recommendation.Snapshot(context.revision(), context.scopeEpoch(), ranked,
         java.util.Collections.unmodifiableSet(pending), java.util.Collections.unmodifiableMap(placed));
   }

   /** #152 G: how likely the dialect writes this keyword or function here; nothing for names and learned text. */
   private static double prior(DialectPrior prior, Recommendation.Context context, Recommendation candidate,
         Map<Integer, String[]> contexts) {
      boolean function = candidate.type() == Recommendation.Type.FUNCTION;
      if (!function && candidate.type() != Recommendation.Type.KEYWORD) return 0;
      String left = context.sql().substring(0, context.cursor() - candidate.replaced());
      int typed = wordStart(left);
      var before = contexts.computeIfAbsent(candidate.replaced(), n -> prior.contexts(left.substring(0, typed)));
      String word = word(left.substring(typed), candidate);
      return prior.probability(before, function ? word + "(" : word);
   }

   /** #183: a keyword or function the dialect rejects here. */
   private static boolean offersHere(Recommendation.Context context, Recommendation candidate) {
      boolean function = candidate.type() == Recommendation.Type.FUNCTION;
      if (!function && candidate.type() != Recommendation.Type.KEYWORD) return true;
      String left = context.sql().substring(0, context.cursor() - candidate.replaced());
      int typed = wordStart(left);
      return SqlSyntax.offersHere(context.dialect(),
         HistoryIndex.tokenize(left.substring(0, typed)).stream().map(HistoryIndex.Lexeme::token).toList(),
         word(left.substring(typed), candidate), function);
   }

   private static int wordStart(String left) {
      int start = left.length();
      while (start > 0 && Character.isUnicodeIdentifierPart(left.charAt(start - 1))) start--;
      return start;
   }

   private static String word(String typed, Recommendation candidate) {
      return WORD_END.split((typed + candidate.insertion()).strip().toUpperCase(Locale.ROOT), 2)[0];
   }

   static boolean replayed(Recommendation candidate) {
      return candidate.sources().contains(Recommendation.Source.EXACT_HISTORY)
         || candidate.sources().contains(Recommendation.Source.TEMPLATE_HISTORY);
   }

   /** {@code longer} writes {@code name} and then goes on with something else. */
   static boolean extends_(Recommendation longer, Recommendation name) {
      String text = longer.insertion(), start = name.insertion();
      return longer.replaced() == name.replaced() && text.length() > start.length()
         && text.regionMatches(true, 0, start, 0, start.length()) && !Character.isUnicodeIdentifierPart(text.codePointAt(start.length()));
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
         + EDIT_UTILITY * Math.min(s.editUtility(), UTILITY_CAP) / UTILITY_CAP
         + (expected(candidate) ? EXPECTED : 0)
         + (s.lexicalMatch() == 1 && candidate.choice() != null && candidate.choice().identifier() ? EXACT : 0);
   }

   private static boolean expected(Recommendation candidate) {
      return switch (candidate.type()) {
         case JOIN, ALIAS -> true;
         case SNIPPET -> candidate.choice() != null && !SqlSnippets.is(candidate.choice());
         case SEQUENCE -> candidate.choice() != null && candidate.sources().equals(java.util.Set.of(Recommendation.Source.DOCUMENT));
         default -> false;
      };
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
      // A learned or temporal value stands inside or right of a literal; LiteralValues already checked its right context.
      if (candidate.type() == Recommendation.Type.VALUE) return true;
      if (!offersHere(context, candidate)) return false;
      boolean name = candidate.choice() != null && candidate.choice().identifier();
      for (var word : HistoryIndex.tokenize(insertion)) {
         if (word.token().equals(";")) return false;
         if (candidate.type() != Recommendation.Type.SNIPPET && !name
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
