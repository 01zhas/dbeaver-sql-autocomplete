package dev.sqlghost;

import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;

/** The common candidate pool: equal edits become one candidate carrying the union of their evidence (#152). */
final class CandidatePool {
   private CandidatePool() {}

   /** Uncapped on purpose: a cap here would keep whatever arrived first. Bound the list after ranking. */
   static List<Recommendation> merge(Collection<Recommendation.Batch> batches, String prefix) {
      var merged = new LinkedHashMap<String, Recommendation>();
      for (var batch : batches) {
         for (var candidate : batch.candidates()) {
            String key = edit(candidate, prefix);
            var existing = merged.get(key);
            merged.put(key, existing == null ? candidate : union(existing, candidate));
         }
      }
      return List.copyOf(merged.values());
   }

   /** Appending "ers" after "us" and replacing "us" with "users" are one edit, whatever the providers call it. */
   private static String edit(Recommendation candidate, String prefix) {
      String insertion = candidate.insertion();
      int replaced = candidate.replaced();
      if (replaced > 0 && replaced <= prefix.length() && insertion.startsWith(prefix.substring(prefix.length() - replaced))) {
         return "0\0" + insertion.substring(replaced);
      }
      return replaced + "\0" + insertion;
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
