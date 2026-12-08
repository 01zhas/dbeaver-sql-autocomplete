package dev.sqlghost;

import java.util.LinkedHashMap;
import java.util.List;

/** Runs every provider for one request and publishes the one ranked snapshot both surfaces filter (#152). No SWT. */
final class RecommendationOrchestrator {
   private final List<Recommendation.Provider> providers;

   RecommendationOrchestrator(List<Recommendation.Provider> providers) {
      this.providers = List.copyOf(providers);
   }

   /** Local only: providers do not block, so asynchronous results arrive through a later call for the same revision. */
   Recommendation.Snapshot recommend(Recommendation.Context context) {
      var batches = new LinkedHashMap<String, Recommendation.Batch>();
      for (var provider : providers) {
         try {
            batches.put(provider.name(), provider.provide(context));
         } catch (RuntimeException e) {
            // One broken provider must not remove the others' suggestions; the class name only, never SQL.
            System.getLogger("dev.sqlghost").log(System.Logger.Level.WARNING,
               "Candidate provider " + provider.name() + " failed: " + e.getClass().getName());
         }
      }
      return SharedRanker.rank(context, batches);
   }
}
