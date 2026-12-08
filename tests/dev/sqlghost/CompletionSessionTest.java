package dev.sqlghost;

import java.util.List;
import dev.sqlghost.CompletionChoices.Choice;

/** #172: typing on is answered from the computed pool; anything that could change validity computes again. */
public final class CompletionSessionTest {
   private static long revision = 10;
   private static CompletionSession.View view;

   /** What the editor does for one finished computation, through the production orchestrator. */
   private static CompletionSession computed(String sql, boolean list, boolean complete, RecommendationOrchestrator.Inputs in,
         CompletionSession previous, GhostTextAddIn.Context at) {
      var analysis = SqlCompletionContext.analyzeStatement(sql, sql.length(), list);
      var request = new RequestContext(at, sql.length(), new GhostTextAddIn.EditorStatement(sql, sql.length(), true), analysis,
         null, list, Long.MAX_VALUE);
      String prefix = analysis.target() != null ? analysis.target().prefix() : analysis.syntax().prefix();
      var ranking = request.ranking(prefix, Familiarity.NONE, list, Long.MAX_VALUE);
      var rules = new RecommendationOrchestrator.Rules(list, list ? 96 : 0, true, !prefix.isEmpty(), "");
      var offer = new RecommendationOrchestrator(RecommendationOrchestrator.providers(in)).offer(ranking, rules);
      var ghost = offer.inline() == null ? null : RecommendationOrchestrator.choice(offer.inline());
      return CompletionSession.start(at, stamp(), ghost, new CompletionSession.Computed(ranking, offer.snapshot().ranked(),
         offer.inlineEdits(), rules, null, complete, in.owned != null), previous);
   }

   private static GhostTextAddIn.Context caret(String sql) {
      return new GhostTextAddIn.Context("db", sql.length(), sql, true, revision, "starrocks", "", "dw");
   }

   private static CompletionSession.Stamp stamp() {
      return CompletionSession.Stamp.of("db", 1);
   }

   private static CompletionSession type(CompletionSession session, String text) {
      view = session.edit(0, text, ++revision, stamp());
      check(view != null, "typing " + text);
      return view.session();
   }

   private static CompletionSession backspace(CompletionSession session, int count) {
      view = session.edit(count, "", ++revision, stamp());
      check(view != null, "backspace");
      return view.session();
   }

   private static String ghost() {
      return view.inline() == null ? null : view.inline().suffix();
   }

   private static List<String> rows() {
      return view.rows() == null ? null : view.rows().stream().map(row -> row.label().split("  ·  ")[0]).sorted().toList();
   }

   private static RecommendationOrchestrator.Inputs opening() {
      var in = new RecommendationOrchestrator.Inputs();
      in.owned = List.of(new Choice("ELECT", "SELECT  ·  SQL", null, false));
      return in;
   }

   private static RecommendationOrchestrator.Inputs tables(String... names) {
      var in = new RecommendationOrchestrator.Inputs();
      in.names = List.of(names);
      in.namesComplete = true;
      return in;
   }

   public static void main(String[] args) {
      // The ghost of a statement opening is consumed character by character without another computation.
      long generations = CompletionSession.GENERATIONS.get();
      var session = computed("S", false, true, opening(), null, caret("S"));
      var start = session;
      for (String c : List.of("E", "L", "E", "C")) {
         session = type(session, c);
         check(view.covered() && view.caret().prefix().endsWith(c) && view.caret().revision() == revision, "consumed " + c);
      }
      check("T".equals(ghost()), "rest " + ghost());
      check(!CompletionSession.ignores(new Choice("T", "t", null, false), "T", view), "typing the ghost is not ignoring it");
      check(CompletionSession.ignores(new Choice("T", "t", null, false), "x", view), "a mismatch ignores it");
      check(CompletionSession.ignores(new Choice("T", "t", null, false), "T", null), "another edit ignores it");
      session = type(session, "T");
      check(ghost() == null && !view.covered(), "fully typed");
      session = backspace(session, 2);
      check("CT".equals(ghost()) && view.covered(), "backspace restores " + ghost());
      session = backspace(session, 3);
      check("ELECT".equals(ghost()), "back to the anchor " + ghost());
      check(!CompletionSession.ignores(view.inline(), "", view), "backspace is not ignoring");
      session = type(session, "H");
      check(ghost() == null && !view.covered(), "mismatch computes again");
      check(generations == CompletionSession.GENERATIONS.get(), "no provider generation");

      // Matching text that ends the word keeps the ghost, but the new caret needs its own computation.
      var line = new RecommendationOrchestrator.Inputs();
      line.owned = List.of(new Choice("ECT * FROM t", "…", null, false));
      session = computed("SEL", false, true, line, null, caret("SEL"));
      for (String c : List.of("E", "C", "T", " ")) session = type(session, c);
      check("* FROM t".equals(ghost()) && !view.covered() && view.rows() == null, "across words " + ghost());

      // A complete name list narrows locally, and Backspace brings the whole pool back.
      String from = "SELECT * FROM sa";
      session = computed(from, true, true, tables("sales_orders", "sales_vat", "salary"), null, caret(from));
      var anchor = session;
      session = type(session, "l");
      session = type(session, "e");
      check(view.covered() && List.of("sales_orders", "sales_vat").equals(rows()), "narrowed " + rows());
      for (var row : view.rows()) check(("sale" + row.suffix()).startsWith("sales_"), "rebased " + row.suffix());
      for (String c : List.of("s", "_", "v")) session = type(session, c);
      check(view.covered() && List.of("sales_vat").equals(rows()) && "at".equals(ghost()), "narrowed " + rows() + ghost() );
      session = backspace(session, 5);
      check(view.covered() && List.of("salary", "sales_orders", "sales_vat").equals(rows()), "original pool " + rows());
      check(session.edit(1, "", revision + 1, stamp()) == null, "below the only anchor");

      // Tables are searched by a contiguous part, so a name merely holding the letters does not make the pool incomplete.
      session = computed(from, true, true, tables("sales_orders", "sales_rhub"), null, caret(from));
      for (String c : List.of("l", "e", "s", "_", "r")) session = type(session, c);
      check(view.covered() && List.of("sales_rhub").equals(rows()), "contiguous " + rows() + view.covered());

      // Partial coverage still narrows what it has, but asks again.
      session = computed(from, true, false, tables("sales_orders", "salary"), null, caret(from));
      session = type(session, "l");
      check(!view.covered() && rows().equals(List.of("salary", "sales_orders")), "partial " + rows() + view.covered());

      // Another case of a listed name is spelled only by a new computation.
      session = computed(from, true, true, tables("saLes"), null, caret(from));
      session = type(session, "l");
      check(!view.covered(), "case");

      // History that no longer fits may hide history that does.
      var history = tables("salary", "sales_orders");
      history.continuations = List.of(new SqlHistory.Suggestion(from + "lary s", "lary s"));
      session = computed(from, true, true, history, null, caret(from));
      session = type(session, "l");
      session = type(session, "e");
      check(!view.covered(), "history diverged");

      // A later anchor keeps the earlier one for Backspace.
      session = computed(from, true, false, tables("sales_orders", "salary"), null, caret(from));
      session = type(session, "l");
      var later = computed(from + "l", true, true, tables("sales_orders"), session, view.caret());
      later = type(later, "e");
      later = backspace(later, 2);
      check(rows().equals(List.of("salary", "sales_orders")) && later.caret.offset() == from.length(), "earlier anchor " + rows());

      // Anything else, or anything that changes validity, starts over.
      check(anchor.edit(1, "x", anchor.caret.revision() + 1, stamp()) == null, "replacement");
      check(anchor.edit(0, "\n", anchor.caret.revision() + 1, stamp()) == null, "new line");
      check(anchor.edit(0, "l", anchor.caret.revision() + 2, stamp()) == null, "an edit elsewhere, e.g. right of the caret");
      check(anchor.edit(0, "l", anchor.caret.revision() + 1, CompletionSession.Stamp.of("db", 2)) == null, "another connection");
      var before = stamp();
      check(anchor.edit(0, "l", anchor.caret.revision() + 1, before) == null == !before.equals(anchor.stamp), "same stamp");
      CompletionSession.knowledgeChanged();
      check(start.edit(0, "E", start.caret.revision() + 1, stamp()) == null, "knowledge changed");
      session = computed("S", false, true, opening(), null, caret("S"));
      Principals.use("db", session, "analyst", "");
      Principals.use("db", session, "analyst", "auditor");
      check(session.edit(0, "E", session.caret.revision() + 1, stamp()) == null, "role changed");
      System.out.println("CompletionSessionTest passed");
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
