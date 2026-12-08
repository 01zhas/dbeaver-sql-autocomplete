package dev.sqlghost;

import java.util.List;

import dev.sqlghost.Recommendation.*;

/** #152: every sequence source exports its validated edit; an earlier source does not hide a later one. */
public final class SequenceProviderTest {
   private static final long NOW = 1_800_000_000_000L;

   private static List<Recommendation> provide(HistoryIndex index, String sql, String right, List<String> columns) {
      return batch(index, sql, right, columns, 5_000_000_000L).candidates();
   }

   private static Batch batch(HistoryIndex index, String sql, String right, List<String> columns, long budgetNanos) {
      var analysis = SqlCompletionContext.analyzeStatement(sql + right, sql.length(), false);
      var capabilities = new DatabaseCapabilities.Snapshot("", "", "", List.of(), List.of(), false);
      long deadline = System.nanoTime() + budgetNanos;
      var request = new PredictionPipeline.Request("db", "starrocks", null, null, sql + right, sql.length(), true, "s", analysis,
         columns, true, null, List.of(), capabilities, target -> new MetadataSuggestions.Result(List.of(), columns, null, true),
         SchemaGraph.asGraph(java.util.Map.of()), new PredictionEngine(index), null, deadline, true, NOW, 0, 0, 0);
      return new SequenceProvider(request).provide(new Recommendation.Context(1, 1, "db", "starrocks", null, null, sql + right,
         sql.length(), "", analysis, null, false, deadline));
   }

   private static Recommendation of(List<Recommendation> all, Source source) {
      return all.stream().filter(candidate -> candidate.sources().contains(source)).findFirst().orElse(null);
   }

   public static void main(String[] args) {
      var index = new HistoryIndex();
      for (int i = 0; i < 5; i++)
         index.observe("db", "starrocks", "r" + i, "SELECT a FROM t WHERE a > 1 ORDER BY a", NOW - 100 + i,
            HistoryIndex.ObservationType.EXECUTION);
      var all = provide(index, "SELECT a FROM t WHERE a > 1 ORD", "", List.of("a"));
      var exact = of(all, Source.EXACT_HISTORY);
      var fact = of(all, Source.GRAMMAR);
      var model = of(all, Source.STATISTICAL);
      check(exact != null && fact != null && model != null, "several sources answer at once: " + all);
      check(exact.insertion().startsWith("ER BY") && exact.type() == Type.SEQUENCE, "full construction " + exact);
      check(fact.insertion().equals("ER") && !fact.identity().equals(exact.identity()), "first token stays distinct " + fact);
      check(exact.signals().executionHistory() > .65 && exact.signals().executionHistory() < 1 && model.signals().modelConfidence() == 0, "a repeated edit adds no confidence " + all);

      // The remembered column is no longer verified: replay must not export it.
      var unverified = provide(index, "SELECT a FROM t WHERE ", "", List.of("b"));
      check(unverified.stream().noneMatch(candidate -> candidate.insertion().startsWith("a")), "unverified " + unverified);
      // Right context that the edit would glue to.
      var glued = provide(index, "SELECT a FROM t WHERE a > 1 ORD", "ers", List.of("a"));
      check(glued.isEmpty(), "invalid edit exported " + glued);
      // An edit never repeats what already stands right of the caret.
      var before = provide(index, "SELECT a FROM t WHERE a > 1 ORD", " BY a", List.of("a"));
      check(before.stream().noneMatch(candidate -> candidate.insertion().contains("BY")), "right context repeated " + before);
      // #179: a replay cut by its time budget is unfinished, so a session must not reuse it as complete.
      check(!batch(index, "SELECT a FROM t WHERE a > 1 ORD", "", List.of("a"), 5_000_000_000L).pending(), "finished replay pending");
      check(batch(index, "SELECT a FROM t WHERE a > 1 ORD", "", List.of("a"), -1).pending(), "cut replay reported complete");
      System.out.println("SequenceProviderTest passed");
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
