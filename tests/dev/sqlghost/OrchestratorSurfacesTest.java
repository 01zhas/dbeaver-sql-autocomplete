package dev.sqlghost;

import java.util.List;

/** #152: both surfaces are views of one ranked snapshot; metadata and learned SQL compete there in both directions. */
public final class OrchestratorSurfacesTest {
   private static final long NOW = 1_800_000_000_000L;
   private static final String SQL = "SELECT * FROM t WHERE am";

   private static RecommendationOrchestrator.Offer offer(String history, List<String> columns, String sql, boolean list) {
      return offer(history, 1, columns, sql, list);
   }

   private static RecommendationOrchestrator.Offer offer(String history, int runs, List<String> columns, String sql, boolean list) {
      var index = new HistoryIndex();
      for (int i = 0; history != null && i < runs; i++)
         index.observe("db", "starrocks", "r" + i, history, NOW - 1, HistoryIndex.ObservationType.EXECUTION);
      var analysis = SqlCompletionContext.analyzeStatement(sql, sql.length(), false);
      long deadline = System.nanoTime() + 5_000_000_000L;
      var in = new RecommendationOrchestrator.Inputs();
      in.names = columns;
      in.namesComplete = true;
      in.capabilities = new DatabaseCapabilities.Snapshot("", "", "", List.of(), List.of(), false);
      in.sequence = new SequenceProvider(new PredictionPipeline.Request("db", "starrocks", null, null, sql, sql.length(), true, "s",
         analysis, columns, true, null, List.of(), in.capabilities, target -> new MetadataSuggestions.Result(List.of(), columns, null, true),
         SchemaGraph.asGraph(java.util.Map.of()), new PredictionEngine(index), null, deadline, false, NOW, 0, 0, 0));
      var context = new Recommendation.Context(7, 1, "db", "starrocks", null, null, sql, sql.length(),
         analysis.target() == null ? "" : analysis.target().prefix(), analysis, Familiarity.NONE, list, deadline);
      return new RecommendationOrchestrator(RecommendationOrchestrator.providers(in))
         .offer(context, new RecommendationOrchestrator.Rules(list, list ? 96 : 0, true, true, ""));
   }

   public static void main(String[] args) {
      // One snapshot object: the ghost and every row are its elements, in its order.
      var both = offer("SELECT * FROM t WHERE amount > 10", List.of("amount", "amended"), SQL, true);
      var ranked = both.snapshot().ranked();
      check(both.inline() != null && ranked.stream().anyMatch(row -> row == both.inline()), "ghost is not from the snapshot " + both);
      int last = -1;
      for (var row : both.rows()) {
         int at = -1;
         for (int i = 0; i < ranked.size(); i++) if (ranked.get(i) == row) at = i;
         check(at > last, "row is not from the snapshot or out of order " + row);
         last = at;
      }
      // #167: after one execution the verified column stays first in the list; ghost text offers the continuation (#158).
      check(both.inline().insertion().startsWith("ount >"), "learned ghost " + both.inline());
      var listed = both.rows().stream().map(Recommendation::insertion).toList();
      check(both.rows().getFirst().type() == Recommendation.Type.COLUMN && listed.indexOf("ount") >= 0
         && listed.indexOf("ount") < listed.indexOf(both.inline().insertion()), "column before one-run continuation " + listed);
      check(RecommendationOrchestrator.choice(both.inline(), "am").label().startsWith("amount >"), "label");

      // A habitually executed continuation outranks the verified column on both surfaces; the column stays listed.
      var habit = offer("SELECT * FROM t WHERE amount > 10", 3, List.of("amount", "amended"), SQL, true);
      check(habit.inline().insertion().startsWith("ount >") && habit.rows().getFirst() == habit.inline(), "habit first " + habit.rows());
      check(habit.rows().stream().anyMatch(row -> row.insertion().equals("ount")), "column kept " + habit.rows());

      // Without that history the verified columns lead and no ghost is guessed between two of them.
      var cold = offer(null, List.of("amount", "amended"), SQL, true);
      check(cold.rows().getFirst().type() == Recommendation.Type.COLUMN, "column first " + cold.rows());

      // The learned statement names a column that no longer exists: never shown, on either surface.
      var stale = offer("SELECT * FROM t WHERE amiss > 10", List.of("amount"), SQL, true);
      check(stale.snapshot().ranked().stream().noneMatch(row -> row.insertion().startsWith("iss")), "stale edit " + stale.snapshot());
      check(stale.rows().getFirst().insertion().equals("ount"), "verified column wins " + stale.rows());

      // The identifier typed in full stays first.
      var exact = offer(null, List.of("am_total", "am"), SQL, true);
      check(exact.rows().getFirst().insertion().equals("am"), "exact first " + exact.rows());

      // Without a list there are no rows, and a bare metadata name is not drawn inline.
      var ghostOnly = offer(null, List.of("amount"), SQL, false);
      check(ghostOnly.rows().isEmpty(), "rows without a list");

      // Rows owning the caret keep their order and exclude every other provider.
      var in = new RecommendationOrchestrator.Inputs();
      in.owned = List.of(new CompletionChoices.Choice("'zz'", "zz  ·  Value", null, false),
         new CompletionChoices.Choice("'a'", "a  ·  Value", null, false));
      in.ownedType = Recommendation.Type.VALUE;
      in.names = List.of("amount");
      String value = "SELECT * FROM t WHERE a = ";
      var context = new Recommendation.Context(1, 1, "db", "starrocks", null, null, value, value.length(), "",
         SqlCompletionContext.analyzeStatement(value, value.length(), false), Familiarity.NONE, true, Long.MAX_VALUE);
      var owned = new RecommendationOrchestrator(RecommendationOrchestrator.providers(in))
         .offer(context, new RecommendationOrchestrator.Rules(true, 96, true, false, ""));
      check(owned.rows().stream().map(Recommendation::insertion).toList().equals(List.of("'zz'", "'a'")), "owned " + owned.rows());
      // #147 (was CompletionChoices.afterColumns): a queried column stays ahead of a matching function.
      var relation = SqlCompletionContext.analyzeStatement("SELECT * FROM Album al WHERE al.", 32, false).target().relation();
      var column = row("mount", Recommendation.Type.COLUMN, Recommendation.Verification.UNKNOWN,
         new CompletionChoices.Choice("mount", "amount  ·  Column", null, true, new ColumnInspector.Ref(relation, "amount")));
      var function = row("avg(", Recommendation.Type.FUNCTION, Recommendation.Verification.VERIFIED, null);
      check(rank(column, function).ranked().equals(List.of(column, function)), "column before function");
      check(rank(function).ranked().equals(List.of(function)), "function leads without columns");

      // #120, #146 (was inlineBesideList): the first row completes a typed name; not a keyword, not without a typed name.
      var typed = offerNames(List.of("amount"), true);
      check(typed.inline() != null && typed.inline() == typed.rows().getFirst(), "name beside list " + typed);
      check(offerNames(List.of("amount"), false).inline() == null, "ghost without a typed name");
      // The inline margin is judged on the score that ordered the snapshot: a function held below a column is no rival.
      var keyword = row("nd", Recommendation.Type.KEYWORD, Recommendation.Verification.SYNTACTIC, null);
      var weak = new Recommendation("weak", "ge", 0, Recommendation.Type.COLUMN, "", java.util.Set.of(Recommendation.Source.METADATA),
         Recommendation.Verification.UNKNOWN, Recommendation.Freshness.CURRENT, Recommendation.Signals.NONE,
         new CompletionChoices.Choice("ge", "age  ·  Column", null, true, new ColumnInspector.Ref(relation, "age")));
      var ordered = rank(keyword, weak, function);
      check(ordered.ranked().equals(List.of(keyword, weak, function)), "order " + ordered.ranked());
      check(ordered.score(function) < ordered.score(weak), "held below " + ordered);
      check(SurfaceSelector.inline(ordered, contextFor()).orElse(null) == keyword, "raw score used for the margin");
      System.out.println("OrchestratorSurfacesTest passed");
   }

   private static RecommendationOrchestrator.Offer offerNames(List<String> columns, boolean typedName) {
      var in = new RecommendationOrchestrator.Inputs();
      in.names = columns;
      var context = new Recommendation.Context(1, 1, "db", "starrocks", null, null, SQL, SQL.length(), "am",
         SqlCompletionContext.analyzeStatement(SQL, SQL.length(), false), Familiarity.NONE, true, Long.MAX_VALUE);
      return new RecommendationOrchestrator(RecommendationOrchestrator.providers(in))
         .offer(context, new RecommendationOrchestrator.Rules(true, 96, true, typedName, ""));
   }

   private static Recommendation row(String insertion, Recommendation.Type type, Recommendation.Verification verification,
         CompletionChoices.Choice choice) {
      return new Recommendation(Recommendation.identity(type, "", 0, insertion), insertion, 0, type, "",
         java.util.Set.of(Recommendation.Source.METADATA), verification, Recommendation.Freshness.CURRENT,
         new Recommendation.Signals(.9, 1, 0, 0, 0, 0, 0, 4), choice);
   }

   private static Recommendation.Context contextFor() {
      String sql = "SELECT * FROM t WHERE a";
      return new Recommendation.Context(1, 1, "db", "starrocks", null, null, sql, sql.length(), "a", null,
         Familiarity.NONE, true, Long.MAX_VALUE);
   }

   private static Recommendation.Snapshot rank(Recommendation... rows) {
      return SharedRanker.rank(contextFor(), java.util.Map.of("p", new Recommendation.Batch(List.of(rows), false)));
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
