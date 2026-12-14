package dev.sqlghost;

import java.util.List;
import java.util.Set;
import dev.sqlghost.Recommendation.*;

/** #152: equal edits merge their evidence, whatever order providers answer in. */
public final class CandidatePoolTest {
   public static void main(String[] args) {
      // #168: a late row never moves the rows the user is stepping through.
      var a = new CompletionChoices.Choice("a", "a", null, true);
      var b = new CompletionChoices.Choice("b", "b", null, true);
      var late = new CompletionChoices.Choice("c", "c", null, true);
      var order = CompletionChoices.keepOrder(java.util.List.of(a, b), java.util.List.of(late, b, a));
      if (!order.equals(java.util.List.of(a, b, late))) throw new AssertionError(order);
      if (!CompletionChoices.keepOrder(java.util.List.of(a, b), java.util.List.of(late, b)).equals(java.util.List.of(b, late)))
         throw new AssertionError("a removed row leaves");
      // #186: a row that arrives late lets the best row be selected; narrowing or reordering keeps the selection.
      if (CompletionChoices.keepSelection(List.of(a), List.of(late, a), false)) throw new AssertionError("a late row must not keep the old selection");
      if (!CompletionChoices.keepSelection(List.of(a, b), List.of(b, a), false)) throw new AssertionError("a reorder must keep the selection");
      if (!CompletionChoices.keepSelection(List.of(a, b), List.of(b), false)) throw new AssertionError("narrowing must keep the selection");
      var typed = new CompletionChoices.Choice("", "a", null, true);
      if (!CompletionChoices.keepSelection(List.of(a, b), List.of(typed), false)) throw new AssertionError("a longer word changes the suffix, not the row");
      if (!CompletionChoices.keepSelection(List.of(a), List.of(late, a), true)) throw new AssertionError("a chosen row stays selected");
      String id = Recommendation.identity(Type.COLUMN, "t", 0, "mount");
      var metadata = new Recommendation(id, "mount", 0, Type.COLUMN, "t", Set.of(Source.METADATA), Verification.VERIFIED,
         Freshness.CURRENT, new Signals(1, 1, 0, 0, 0, 0, 0, 5), null);
      var history = new Recommendation(id, "mount", 0, Type.COLUMN, "t", Set.of(Source.EXACT_HISTORY), Verification.UNKNOWN,
         Freshness.SAVED, new Signals(1, 0, 0, 0, 0.8, 0, 0.4, 5), null);
      var longer = new Recommendation(Recommendation.identity(Type.SEQUENCE, "t", 0, "mount > 0"), "mount > 0", 0,
         Type.SEQUENCE, "t", Set.of(Source.EXACT_HISTORY), Verification.SYNTACTIC, Freshness.SAVED, Signals.NONE, null);
      var one = CandidatePool.merge(List.of(new Batch(List.of(metadata), false), new Batch(List.of(history, longer), false)), "");
      var other = CandidatePool.merge(List.of(new Batch(List.of(history, longer), false), new Batch(List.of(metadata), false)), "");
      // A learned construction stays distinct from its first token.
      check(one.size() == 2 && Set.copyOf(one).equals(Set.copyOf(other)), "order changed the pool: " + one + " / " + other);
      var column = one.stream().filter(c -> c.identity().equals(id)).findFirst().orElseThrow();
      check(column.sources().equals(Set.of(Source.METADATA, Source.EXACT_HISTORY)), "sources " + column.sources());
      check(column.verification() == Verification.VERIFIED && column.freshness() == Freshness.CURRENT, "strongest state");
      check(column.signals().executionHistory() == 0.8 && column.signals().syntaxContext() == 1, "signals " + column.signals());
      var appended = new Recommendation(Recommendation.identity(Type.SEQUENCE, "", 0, "unt"), "unt", 0, Type.SEQUENCE, "",
         Set.of(Source.STATISTICAL), Verification.SYNTACTIC, Freshness.SAVED, Signals.NONE, null);
      var replacing = new Recommendation(id, "mount", 2, Type.COLUMN, "t", Set.of(Source.METADATA), Verification.VERIFIED,
         Freshness.CURRENT, Signals.NONE, null);
      var same = CandidatePool.merge(List.of(new Batch(List.of(appended, replacing), false)), "mo");
      check(same.size() == 1 && same.get(0).type() == Type.COLUMN && same.get(0).sources().size() == 2, "one edit " + same);
      // VA-139: a learned "ount" after "MO" is the column the list writes as "MOUNT", not a second row.
      var cased = new Recommendation(Recommendation.identity(Type.COLUMN, "t", 2, "MOUNT"), "MOUNT", 2, Type.COLUMN, "t",
         Set.of(Source.METADATA), Verification.VERIFIED, Freshness.CURRENT, Signals.NONE,
         new CompletionChoices.Choice("MOUNT", "MOUNT  ·  Column", null, true));
      var folded = CandidatePool.merge(List.of(new Batch(List.of(appended), false), new Batch(List.of(cased), false)), "MO");
      check(folded.size() == 1 && folded.get(0).insertion().equals("MOUNT") && folded.get(0).sources().size() == 2, "cased " + folded);
      // Two listed names differing only in case: history text must not be attached to either one.
      var other2 = new Recommendation(Recommendation.identity(Type.COLUMN, "t", 2, "Mount"), "Mount", 2, Type.COLUMN, "t",
         Set.of(Source.METADATA), Verification.VERIFIED, Freshness.CURRENT, Signals.NONE,
         new CompletionChoices.Choice("Mount", "Mount  ·  Column", null, true));
      var ambiguous = CandidatePool.merge(List.of(new Batch(List.of(appended, cased, other2), false)), "MO");
      check(ambiguous.size() == 3, "ambiguous " + ambiguous);
      orchestration(metadata, history);
      System.out.println("CandidatePoolTest passed");
   }

   private static void orchestration(Recommendation metadata, Recommendation history) {
      var orchestrator = new RecommendationOrchestrator(List.of(provider("broken", null),
         provider("metadata", new Batch(List.of(metadata), true)), provider("history", new Batch(List.of(history), false))));
      var snapshot = orchestrator.recommend(new Context(7, 3, "c", "postgresql", "", "", "SELECT ", 7, "", null, null, false, 0));
      check(snapshot.revision() == 7 && snapshot.scopeEpoch() == 3, "revision binding");
      check(snapshot.ranked().size() == 1 && snapshot.ranked().get(0).sources().size() == 2, "merged " + snapshot.ranked());
      check(snapshot.pendingProviders().equals(Set.of("metadata")), "pending " + snapshot.pendingProviders());
   }

   private static Provider provider(String name, Batch batch) {
      return new Provider() {
         public String name() { return name; }

         public Batch provide(Context context) {
            if (batch == null) throw new IllegalStateException("broken");
            return batch;
         }
      };
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
