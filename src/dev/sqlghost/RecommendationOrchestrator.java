package dev.sqlghost;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.BiFunction;

/** Runs every provider for one request and publishes the one ranked snapshot both surfaces filter (#152). No SWT. */
final class RecommendationOrchestrator {
   private final List<Recommendation.Provider> providers;
   private final BiFunction<Recommendation.Context, List<Recommendation>, List<Recommendation>> ranker;

   RecommendationOrchestrator(List<Recommendation.Provider> providers,
         BiFunction<Recommendation.Context, List<Recommendation>, List<Recommendation>> ranker) {
      this.providers = List.copyOf(providers);
      this.ranker = ranker;
   }

   /** Local only: providers do not block, so asynchronous results arrive through a later call for the same revision. */
   Recommendation.Snapshot recommend(Recommendation.Context context) {
      var batches = new ArrayList<Recommendation.Batch>();
      var pending = new LinkedHashSet<String>();
      for (var provider : providers) {
         try {
            var batch = provider.provide(context);
            batches.add(batch);
            if (batch.pending()) pending.add(provider.name());
         } catch (RuntimeException e) {
            // One broken provider must not remove the others' suggestions; the class name only, never SQL.
            System.getLogger("dev.sqlghost").log(System.Logger.Level.WARNING,
               "Candidate provider " + provider.name() + " failed: " + e.getClass().getName());
         }
      }
      return new Recommendation.Snapshot(context.revision(), context.scopeEpoch(),
         List.copyOf(ranker.apply(context, CandidatePool.merge(batches))), java.util.Collections.unmodifiableSet(pending));
   }
}
