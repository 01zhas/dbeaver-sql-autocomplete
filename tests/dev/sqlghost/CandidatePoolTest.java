package dev.sqlghost;

import java.util.List;
import java.util.Set;
import dev.sqlghost.Recommendation.*;

/** #152: equal edits merge their evidence, whatever order providers answer in. */
public final class CandidatePoolTest {
   public static void main(String[] args) {
      String id = Recommendation.identity(Type.COLUMN, "t", 0, "mount");
      var metadata = new Recommendation(id, "mount", 0, Type.COLUMN, "t", Set.of(Source.METADATA), Verification.VERIFIED,
         Freshness.CURRENT, new Signals(1, 1, 0, 0, 0, 0, 0, 5), null);
      var history = new Recommendation(id, "mount", 0, Type.COLUMN, "t", Set.of(Source.EXACT_HISTORY), Verification.UNKNOWN,
         Freshness.SAVED, new Signals(1, 0, 0, 0, 0.8, 0, 0.4, 5), null);
      var longer = new Recommendation(Recommendation.identity(Type.SEQUENCE, "t", 0, "mount > 0"), "mount > 0", 0,
         Type.SEQUENCE, "t", Set.of(Source.EXACT_HISTORY), Verification.SYNTACTIC, Freshness.SAVED, Signals.NONE, null);
      var one = CandidatePool.merge(List.of(new Batch(List.of(metadata), false), new Batch(List.of(history, longer), false)));
      var other = CandidatePool.merge(List.of(new Batch(List.of(history, longer), false), new Batch(List.of(metadata), false)));
      // A learned construction stays distinct from its first token.
      check(one.size() == 2 && Set.copyOf(one).equals(Set.copyOf(other)), "order changed the pool: " + one + " / " + other);
      var column = one.stream().filter(c -> c.identity().equals(id)).findFirst().orElseThrow();
      check(column.sources().equals(Set.of(Source.METADATA, Source.EXACT_HISTORY)), "sources " + column.sources());
      check(column.verification() == Verification.VERIFIED && column.freshness() == Freshness.CURRENT, "strongest state");
      check(column.signals().executionHistory() == 0.8 && column.signals().syntaxContext() == 1, "signals " + column.signals());
      System.out.println("CandidatePoolTest passed");
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
