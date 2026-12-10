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

      // #148: the name typed in full stays in the pool, so Backspace restores it, but the automatic list does not offer it.
      String orders = "SELECT * FROM or";
      session = computed(orders, true, true, tables("orders", "orders_archive", "customers"), null, caret(orders));
      for (String c : List.of("d", "e", "r", "s")) session = type(session, c);
      check(view.covered() && List.of("orders", "orders_archive").equals(rows()), "pool keeps the typed name " + rows());
      long ranked = CompletionSession.RANKED.get();
      session = type(session, "_");
      check(CompletionSession.RANKED.get() == ranked + 1, "a longer name still ranks");
      var longer = rows();
      session = backspace(session, 1);
      check(CompletionSession.RANKED.get() == ranked + 1 && List.of("orders", "orders_archive").equals(rows()),
         "Backspace reuses what was ranked for that text " + rows());
      session = type(session, "_");
      check(CompletionSession.RANKED.get() == ranked + 1 && longer.equals(rows()), "retyping it does too " + rows());
      session = backspace(session, 1);
      var offered = SurfaceSelector.actionable(view.rows(), view.caret().prefix(), "", "postgres");
      check(offered.size() == 1 && offered.getFirst().label().startsWith("orders_archive"), "a longer name stays " + offered);
      session = backspace(session, 1);
      check(view.covered() && List.of("orders", "orders_archive").equals(rows()), "Backspace restores " + rows());
      check(SurfaceSelector.actionable(view.rows(), view.caret().prefix(), "", "postgres").size() == 2, "nothing typed in full");
      session = computed(orders, true, true, tables("orders", "customers"), null, caret(orders));
      for (String c : List.of("d", "e", "r")) session = type(session, c);
      ranked = CompletionSession.RANKED.get();
      session = type(session, "s");
      check(CompletionSession.RANKED.get() == ranked, "the typed name alone closes the list without ranking");
      check(view.covered() && List.of("orders").equals(rows()), "only the typed name is left " + rows());
      check(SurfaceSelector.actionable(view.rows(), view.caret().prefix(), "", "postgres").isEmpty(), "nothing actionable");
      check(CompletionChoices.noOp(view.rows().getFirst(), view.caret().prefix(), "", "postgres"), "effective edit");
      session = type(session, "x");
      check(view.covered() && rows().isEmpty(), "no row for a different name " + rows());

      // Tables are searched by a contiguous part, so a name merely holding the letters does not make the pool incomplete.
      session = computed(from, true, true, tables("sales_orders", "sales_rhub"), null, caret(from));
      for (String c : List.of("l", "e", "s", "_", "r")) session = type(session, c);
      check(view.covered() && List.of("sales_rhub").equals(rows()), "contiguous " + rows() + view.covered());

      // A candidate typed exactly to its end is used up; the longer ghost goes on being answered.
      var keyword = new RecommendationOrchestrator.Inputs();
      keyword.owned = List.of(new Choice("RE x = 1", "…", null, false), new Choice("RE", "WHERE  ·  SQL", null, false));
      session = computed("WHE", false, true, keyword, null, caret("WHE"));
      session = type(session, "R");
      session = type(session, "E");
      check(view.covered() && " x = 1".equals(ghost()), "used up " + ghost() + view.covered());

      // Wherever a narrowed answer replaces a computation, it equals a fresh one: every position, typing and Backspace.
      differential("salary", "sales_orders", "sales_rhub", "sales_rhub_archive", "sales_vat", "SalesTotals");
      walk("sa", "salary", "sales", "sales_orders", "sales_rhub", "sales_rhub_archive", "sales_vat", "SalesTotals", "usa_rates");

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

   private static void differential(String... names) {
      String from = "SELECT * FROM sa";
      int covered = 0;
      for (String word : List.of("les_rhub_a", "les_orders", "lary", "les_vat", "lEs", "les_hub")) {
         var session = computed(from, true, true, listing(from, names), null, caret(from));
         var carried = computedGhost(from, names);
         for (int i = 1; i <= 2 * word.length(); i++) {
            boolean typing = i <= word.length();
            session = typing ? type(session, word.substring(i - 1, i)) : backspace(session, 1);
            if (!view.covered()) continue;
            covered++;
            String now = from + word.substring(0, typing ? i : 2 * word.length() - i);
            var narrowed = view;
            var fresh = fresh(now, listing(now, names));
            check(narrowed.rows().stream().map(CompletionSessionTest::edit).toList().equals(fresh.rows()),
               "rows at " + now + ": " + narrowed.rows().stream().map(CompletionSessionTest::edit).toList() + " fresh " + fresh.rows());
            // The one allowed difference (#172): a ghost being typed stays, even where a fresh one would prefer another.
            String typed = now.substring(from.length());
            if (fresh.ghost() != null && !(carried.startsWith(typed) && narrowed.inline() != null
                  && narrowed.inline().suffix().equals(carried.substring(typed.length()))))
               check(narrowed.inline() != null && narrowed.inline().suffix().equals(fresh.ghost()),
                  "ghost at " + now + ": " + narrowed.inline() + " fresh " + fresh.ghost());
         }
      }
      check(covered > 40, "positions compared " + covered);
   }

   /**
    * Random typing and Backspace as the editor drives the session: an uncovered or lost caret is computed again over the
    * previous anchors, and every covered answer equals a fresh computation of that text.
    */
   private static void walk(String start, String... names) {
      String from = "SELECT * FROM " + start;
      var random = new java.util.Random(172);
      int covered = 0, computations = 0, keys = 0;
      for (int round = 0; round < 300; round++) {
         var session = computed(from, true, random.nextInt(3) > 0, listing(from, names), null, caret(from));
         var ghosts = new java.util.HashSet<String>();
         if (fresh(from, listing(from, names)).ghost() != null) ghosts.add(from + fresh(from, listing(from, names)).ghost());
         String typed = "", goal = names[random.nextInt(names.length)];
         for (int step = 0; step < 20; step++, keys++) {
            boolean erase = !typed.isEmpty() && random.nextInt(4) == 0;
            int next = start.length() + typed.length();
            String key = erase ? "" : next < goal.length() && random.nextInt(8) > 0 ? goal.substring(next, next + 1)
               : String.valueOf("sale_trAS".charAt(random.nextInt(9)));
            typed = erase ? typed.substring(0, typed.length() - 1) : typed + key;
            view = session.edit(erase ? 1 : 0, key, ++revision, stamp());
            String now = from + typed;
            var expected = fresh(now, listing(now, names));
            if (view != null && view.covered()) {
               covered++;
               session = view.session();
               var rows = view.rows().stream().map(CompletionSessionTest::edit).toList();
               check(rows.equals(expected.rows()), "rows at " + now + ": " + rows + " fresh " + expected.rows());
               String ghost = view.inline() == null ? null : view.inline().suffix();
               // The one allowed difference (#172): the rest of a ghost computed for a shorter text stays.
               check(java.util.Objects.equals(ghost, expected.ghost()) || ghost != null && ghosts.contains(now + ghost),
                  "ghost at " + now + ": " + ghost + " fresh " + expected.ghost());
            } else {
               computations++;
               var at = view != null ? view.caret() : new GhostTextAddIn.Context("db", now.length(), now, true, revision,
                  "starrocks", "", "dw");
               // Every third lookup is partial, so anchors stack up and Backspace returns through them.
               session = computed(now, true, random.nextInt(3) > 0, listing(now, names), view != null ? view.session() : null, at);
               if (expected.ghost() != null) ghosts.add(now + expected.ghost());
            }
         }
      }
      check(covered > keys / 2 && computations > 0, "covered " + covered + " computed " + computations + " of " + keys);
      System.out.println("walk: keys=" + keys + " covered=" + covered + " computed=" + computations);
   }

   /** The table lookup as the editor gets it: prefix names plus those holding the word. */
   private static RecommendationOrchestrator.Inputs listing(String sql, String[] names) {
      var in = tables(names);
      String word = sql.substring(sql.lastIndexOf(' ') + 1).toLowerCase(java.util.Locale.ROOT);
      in.fragments = java.util.Arrays.stream(names).filter(n -> n.toLowerCase(java.util.Locale.ROOT).contains(word)).toList();
      return in;
   }

   private static String computedGhost(String sql, String[] names) {
      return java.util.Objects.toString(fresh(sql, listing(sql, names)).ghost(), "");
   }

   private record Fresh(List<String> rows, String ghost) {}

   private static Fresh fresh(String sql, RecommendationOrchestrator.Inputs in) {
      var analysis = SqlCompletionContext.analyzeStatement(sql, sql.length(), true);
      String prefix = analysis.target().prefix();
      var context = new RequestContext(caret(sql), sql.length(), new GhostTextAddIn.EditorStatement(sql, sql.length(), true),
         analysis, null, true, Long.MAX_VALUE).ranking(prefix, Familiarity.NONE, true, Long.MAX_VALUE);
      var offer = new RecommendationOrchestrator(RecommendationOrchestrator.providers(in)).offer(context,
         new RecommendationOrchestrator.Rules(true, 96, true, true, ""));
      return new Fresh(SurfaceSelector.listRows(null, offer.rows(), prefix).stream().map(CompletionSessionTest::edit).toList(),
         offer.inline() == null ? null : offer.inline().insertion());
   }

   /** What accepting a row does. */
   private static String edit(Choice row) {
      return row.replace() + ":" + row.suffix();
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
