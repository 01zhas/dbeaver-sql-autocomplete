package dev.sqlghost;

import java.util.List;

/** #152: list opening and caret-owning rows are decided without an editor. */
public final class ListRoutingTest {
   private static final List<CompletionChoices.Choice> NONE = List.of();

   private static final class Sources implements RecommendationOrchestrator.OwnedSources {
      RecommendationOrchestrator.Remainder remainder;
      List<LiteralValues.Suggestion> values = List.of();
      List<CompletionChoices.Choice> temporal = NONE, opening;
      int temporalAsked;

      public RecommendationOrchestrator.Remainder remainder() { return remainder; }
      public List<LiteralValues.Suggestion> learnedValues() { return values; }
      public List<CompletionChoices.Choice> temporal() { temporalAsked++; return temporal; }
      public List<CompletionChoices.Choice> opening() { return opening; }
   }

   private static GhostTextAddIn.Context caret(String sql, boolean endsLine) {
      return new GhostTextAddIn.Context("db", sql.length(), sql, endsLine, 3, "starrocks", null, null);
   }

   private static RequestContext request(String sql, boolean endsLine, boolean requested) {
      return new RequestContext(caret(sql, endsLine), sql.length(), new GhostTextAddIn.EditorStatement(sql, sql.length(), true),
         SqlCompletionContext.analyzeStatement(sql, sql.length(), requested), null, requested, Long.MAX_VALUE);
   }

   private static SurfaceSelector.ListState typed(String nextChar) {
      return new SurfaceSelector.ListState(false, false, null, true, false, nextChar);
   }

   public static void main(String[] args) {
      var sources = new Sources();
      String dot = "SELECT * FROM Album al WHERE al.";
      var opened = RecommendationOrchestrator.route(request(dot, true, false), typed(""), sources);
      check(opened.path() == RecommendationOrchestrator.Path.NAMES && opened.opens() && opened.list() && opened.resetContinuation(),
         "dot opens " + opened);
      var moved = RecommendationOrchestrator.route(request(dot, true, false),
         new SurfaceSelector.ListState(false, false, null, false, false, ""), sources);
      check(!moved.opens() && !moved.list() && moved.path() == RecommendationOrchestrator.Path.NAMES, "caret move " + moved);
      check(!RecommendationOrchestrator.route(request(dot, false, false), typed("x"), sources).opens(), "inside a name");
      check(RecommendationOrchestrator.route(request(dot, false, false), typed("x"), sources).path()
         == RecommendationOrchestrator.Path.SUPPRESSED, "no inline text inside a line");
      // Typing on in the same word keeps the continuation.
      var next = RecommendationOrchestrator.route(request(dot + "Ti", true, false),
         new SurfaceSelector.ListState(true, false, caret(dot, true), true, false, ""), sources);
      check(next.opens() && !next.resetContinuation(), "continuation " + next);

      // One learned value is inline at the end of a line; two, or a requested one, are a list.
      String where = "SELECT * FROM t WHERE a = ";
      sources.values = List.of(new LiteralValues.Suggestion("'x'", "x", 1));
      var inline = RecommendationOrchestrator.route(request(where, true, false), typed(""), sources);
      check(inline.path() == RecommendationOrchestrator.Path.VALUES && !inline.list() && !inline.resetContinuation()
         && inline.owned().size() == 1 && inline.ownedType() == Recommendation.Type.VALUE, "one value " + inline);
      check(RecommendationOrchestrator.route(request(where, true, true), typed(""), sources).list(), "requested value");
      sources.temporal = List.of(new CompletionChoices.Choice("'X'", "dup", null, false),
         new CompletionChoices.Choice("'y'", "y", null, false));
      var two = RecommendationOrchestrator.route(request(where, true, false), typed(""), sources);
      check(two.list() && two.resetContinuation() && two.owned().size() == 2, "merged values " + two);
      sources.values = List.of();
      sources.temporal = NONE;
      check(RecommendationOrchestrator.route(request(where, true, false),
         new SurfaceSelector.ListState(true, true, null, true, false, ""), sources).path()
         == RecommendationOrchestrator.Path.CLOSE_VALUES, "value list closes");

      // An accepted remainder owns exactly its own caret and no other source is asked.
      int asked = sources.temporalAsked;
      sources.remainder = new RecommendationOrchestrator.Remainder(caret(where, true),
         new CompletionChoices.Choice("1", "1", null, false));
      var kept = RecommendationOrchestrator.route(request(where, true, false), typed(""), sources);
      check(kept.path() == RecommendationOrchestrator.Path.REMAINDER && sources.temporalAsked == asked, "remainder " + kept);
      sources.remainder = null;

      sources.opening = List.of(new CompletionChoices.Choice("ECT", "SELECT", null, false));
      var opening = RecommendationOrchestrator.route(request("SEL", true, true), typed(""), sources);
      check(opening.path() == RecommendationOrchestrator.Path.OPENING && opening.list()
         && opening.owned().equals(sources.opening), "statement opening " + opening);
      var missing = new RequestContext(caret("x", true), 1, null, null, null, true, Long.MAX_VALUE);
      sources.opening = null;
      var nothing = RecommendationOrchestrator.route(missing, typed(""), sources);
      check(nothing.path() == RecommendationOrchestrator.Path.NO_STATEMENT && nothing.list(), "no statement " + nothing);

      check(SurfaceSelector.closesAutomaticList(true, false, NONE), "empty automatic list");
      var date = new CompletionChoices.Choice("CURRENT_DATE", "CURRENT_DATE  ·  Current date", null, false, null, 0, null, TemporalExpressions.MARK);
      check(!SurfaceSelector.closesAutomaticList(true, false, List.of(date)), "an automatic list of date offers stays open");
      check(SurfaceSelector.closesAutomaticList(true, false, List.of(new CompletionChoices.Choice("x", "x  ·  Value", null, false))), "other value rows still close it");
      check(!SurfaceSelector.closesAutomaticList(true, true, NONE) && !SurfaceSelector.closesAutomaticList(false, false, NONE),
         "loading or requested list stays");
      System.out.println("ListRoutingTest passed");
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
