package dev.sqlghost;

import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;

/** The common candidate pool: equal edits become one candidate carrying the union of their evidence (#152). */
final class CandidatePool {
   static final int LIMIT = 256;

   private CandidatePool() {}

   /** Order of {@code batches} must not matter to the ranker: merging keeps the strongest of every attribute. */
   static List<Recommendation> merge(Collection<Recommendation.Batch> batches) {
      var merged = new LinkedHashMap<String, Recommendation>();
      for (var batch : batches) {
         for (var candidate : batch.candidates()) {
            var existing = merged.get(candidate.identity());
            if (existing != null) merged.put(candidate.identity(), union(existing, candidate));
            else if (merged.size() < LIMIT) merged.put(candidate.identity(), candidate);
         }
      }
      return List.copyOf(merged.values());
   }

   private static Recommendation union(Recommendation a, Recommendation b) {
      var sources = EnumSet.noneOf(Recommendation.Source.class);
      sources.addAll(a.sources());
      sources.addAll(b.sources());
      boolean second = prefer(b, a);
      var best = second ? b : a;
      var other = second ? a : b;
      return new Recommendation(best.identity(), best.insertion(), best.replaced(), best.type(), best.scope(),
         java.util.Collections.unmodifiableSet(sources),
         a.verification().compareTo(b.verification()) >= 0 ? a.verification() : b.verification(),
         a.freshness().compareTo(b.freshness()) >= 0 ? a.freshness() : b.freshness(),
         a.signals().strongest(b.signals()), best.choice() != null ? best.choice() : other.choice());
   }

   /** Which of two equal edits supplies the text and presentation: independent of arrival order. */
   private static boolean prefer(Recommendation a, Recommendation b) {
      int order = a.verification().compareTo(b.verification());
      if (order == 0) order = a.freshness().compareTo(b.freshness());
      if (order == 0) order = Boolean.compare(a.choice() != null, b.choice() != null);
      if (order == 0) order = b.insertion().compareTo(a.insertion());
      return order > 0;
   }
}
