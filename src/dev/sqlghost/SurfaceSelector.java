package dev.sqlghost;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What each surface shows from one {@link SharedRanker} snapshot (#152). Both only filter; neither re-orders. A snapshot
 * of another revision or scope shows nothing.
 */
final class SurfaceSelector {
   /** Initial, untuned. */
   static final double INLINE_MIN_SCORE = .25, INLINE_MIN_MARGIN = .05;

   private SurfaceSelector() {}

   /**
    * The best append-only candidate, or nothing. Only that one is gated: when it is not confident, a lower-ranked one
    * does not take its place.
    */
   static Optional<Recommendation> inline(Recommendation.Snapshot snapshot, Recommendation.Context context) {
      return inline(snapshot, context, snapshot.ranked());
   }

   /** As above among {@code eligible}, a subsequence of the snapshot: only those may be drawn or rival one another. */
   static Optional<Recommendation> inline(Recommendation.Snapshot snapshot, Recommendation.Context context,
         List<Recommendation> eligible) {
      if (stale(snapshot, context)) return Optional.empty();
      var first = eligible.stream().filter(SurfaceSelector::appendable).findFirst();
      // #158, #167: ghost text still offers a once-executed continuation of the name the list puts first.
      return first.map(top -> eligible.stream().filter(longer -> appendable(longer) && SharedRanker.replayed(longer)
            && SharedRanker.extends_(longer, top)).findFirst().orElse(top))
         .filter(top -> confident(top, eligible, snapshot));
   }

   /**
    * #120, #146: beside an open list, once part of a name is typed, the ghost completes it with the first row. No
    * confidence gate on purpose: the list shows the alternatives. Still append-only, a listed name, and not merely saved.
    */
   static Recommendation besideList(List<Recommendation> rows) {
      if (rows.isEmpty()) return null;
      var first = rows.getFirst();
      return first.replaced() == 0 && first.choice() != null && first.choice().identifier()
         && first.freshness() != Recommendation.Freshness.SAVED ? first : null;
   }

   static List<Recommendation> dropdown(Recommendation.Snapshot snapshot, Recommendation.Context context, int limit) {
      if (stale(snapshot, context)) return List.of();
      String typed = unquoted(context.prefix());
      // Two spellings of one keyword or alias are one row; names may differ only by case and both stay.
      var shown = new java.util.HashSet<String>();
      return snapshot.ranked().stream()
         .filter(candidate -> CompletionChoices.searchRank(typed, unquoted(result(candidate, context.prefix())), null) >= 0)
         .filter(candidate -> shown.add(candidate.replaced() + "\0" + candidate.insertion().toLowerCase(Locale.ROOT))
            || candidate.choice() != null && candidate.choice().identifier())
         .limit(limit).toList();
   }

   private static boolean stale(Recommendation.Snapshot snapshot, Recommendation.Context context) {
      return snapshot.revision() != context.revision() || snapshot.scopeEpoch() != context.scopeEpoch();
   }

   /** Ghost text cannot replace typed characters, and a name only remembered from disk needs the list's check first (#86). */
   private static boolean appendable(Recommendation candidate) {
      boolean savedName = candidate.freshness() == Recommendation.Freshness.SAVED && switch (candidate.type()) {
         case TABLE, COLUMN, SCHEMA, JOIN -> true;
         default -> false;
      };
      return candidate.replaced() == 0 && !savedName
         && (candidate.choice() == null || !SqlSnippets.is(candidate.choice()));
   }

   /**
    * Either it replays executed SQL or the statistical model is sure, or the edit is at least grammatical and clearly ahead of every candidate that
    * disagrees with it. A longer or shorter form of the same text is not a rival.
    */
   private static boolean confident(Recommendation top, List<Recommendation> ranked, Recommendation.Snapshot snapshot) {
      double score = snapshot.score(top);
      if (score < INLINE_MIN_SCORE) return false;
      if (SharedRanker.replayed(top) || top.signals().modelConfidence() >= RankingConfig.MIN_FIRST_PROBABILITY) return true;
      if (top.verification() == Recommendation.Verification.UNKNOWN) return false;
      for (var other : ranked) {
         if (other == top || other.replaced() == top.replaced()
               && (other.insertion().startsWith(top.insertion()) || top.insertion().startsWith(other.insertion()))) continue;
         if (score - snapshot.score(other) < INLINE_MIN_MARGIN) return false;
      }
      return true;
   }

   /** The token as it would read after the edit. */
   private static String result(Recommendation candidate, String prefix) {
      return prefix.substring(0, Math.max(0, prefix.length() - candidate.replaced())) + candidate.insertion();
   }

   private static String unquoted(String text) {
      return text.replace("\"", "").replace("`", "").toLowerCase(Locale.ROOT);
   }
}
