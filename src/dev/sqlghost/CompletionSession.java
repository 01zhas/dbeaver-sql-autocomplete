package dev.sqlghost;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import dev.sqlghost.CompletionChoices.Choice;
import dev.sqlghost.Recommendation.Source;

/**
 * #172: what one editor computed for one caret, so that typing on is answered from memory. It keeps the pool as computed
 * and the text typed since; every answer is derived from those two, so Backspace gets back the original candidates.
 * Widget-free and immutable.
 *
 * <p>The ghost computed for the anchor stays valid while the typed text spells its beginning: the resulting SQL is the
 * same. Candidates are reused only while the typed text continues the same word, and a new computation is skipped only
 * when {@link Computed#complete} and the typed text leave nothing a longer word could add.
 */
final class CompletionSession {
   /** Cheap counters for measurements and tests. */
   static final AtomicLong ANALYSES = new AtomicLong(), GENERATIONS = new AtomicLong(), INCREMENTAL = new AtomicLong(),
      REUSED = new AtomicLong(), RANKED = new AtomicLong();
   /** Nanosecond stamps of the latest edit, the latest list close and the edit handler's own duration (#148 latency). */
   static final AtomicLong EDIT_NS = new AtomicLong(), CLOSE_NS = new AtomicLong(), EDIT_COST_NS = new AtomicLong(),
      CLOSE_WALL_MS = new AtomicLong();
   private static final AtomicLong KNOWLEDGE = new AtomicLong();
   /** Anchors kept for Backspace below the newest one. */
   private static final int DEPTH = 8;
   private static final Set<Source> LEARNED = java.util.EnumSet.of(Source.EXACT_HISTORY, Source.TEMPLATE_HISTORY,
      Source.LINE_HISTORY, Source.STATISTICAL);

   /** What a computation depended on besides the text and the editor's caret and defaults. */
   record Stamp(long knowledge, String principal, long executionContext) {
      static Stamp of(String connection, long executionContext) {
         return new Stamp(KNOWLEDGE.get(), Principals.suffix(connection), executionContext);
      }
   }

   /** Executions, cleared history, catalog or session changes: nothing computed before may be reused. */
   static void knowledgeChanged() {
      KNOWLEDGE.incrementAndGet();
   }

   /**
    * One finished computation.
    *
    * @param request the ranking view it was computed for; null when only a ghost is kept
    * @param pool its ranked candidates
    * @param inlineEdits the {@link CandidatePool#edit edits} that may be drawn inline
    * @param complete a longer word cannot add candidates: nothing pending, partial or capped
    * @param opening opening keywords, which own the caret and never open a list by being typed
    */
   record Computed(Recommendation.Context request, List<Recommendation> pool, Set<String> inlineEdits,
         RecommendationOrchestrator.Rules rules, DatabaseCapabilities.FunctionInfo signature, boolean complete,
         boolean opening) {
      static final Computed GHOST_ONLY = new Computed(null, List.of(), Set.of(), null, null, false, false);
   }

   /**
    * What the session shows for one caret.
    *
    * @param inline the ghost, or null
    * @param rows the list narrowed to the typed word, or null when the session cannot say
    * @param covered no new computation is needed
    */
   record View(CompletionSession session, GhostTextAddIn.Context caret, Choice inline, List<Choice> rows, boolean covered) {}

   final GhostTextAddIn.Context anchor, caret;
   final Stamp stamp;
   private final Choice ghost;
   private final Computed computed;
   private final String typed;
   private final CompletionSession parent;
   /** What was ranked per typed text of this anchor: the same pool and text rank the same, so Backspace ranks nothing (#148). */
   private final Map<String, Ranked> ranked;

   private record Ranked(List<Recommendation> rows, Choice top) {}

   private CompletionSession(GhostTextAddIn.Context anchor, GhostTextAddIn.Context caret, Stamp stamp, Choice ghost,
         Computed computed, String typed, CompletionSession parent, Map<String, Ranked> ranked) {
      this.ranked = ranked;
      this.anchor = anchor;
      this.caret = caret;
      this.stamp = stamp;
      this.ghost = ghost;
      this.computed = computed;
      this.typed = typed;
      this.parent = parent;
   }

   /** A new anchor at {@code caret}; {@code previous} is kept for Backspace when typing led from it to here. */
   static CompletionSession start(GhostTextAddIn.Context caret, Stamp stamp, Choice ghost, Computed computed,
         CompletionSession previous) {
      CompletionSession parent = previous == null || !previous.caret.equals(caret) || !previous.stamp.equals(stamp) ? null
         : previous.typed.isEmpty() ? previous.parent : previous;
      return new CompletionSession(caret, caret, stamp, ghost, computed, "", bounded(parent, DEPTH), new java.util.HashMap<>());
   }

   private static CompletionSession bounded(CompletionSession session, int depth) {
      if (session == null || depth == 0) return null;
      var parent = bounded(session.parent, depth - 1);
      return parent == session.parent ? session
         : new CompletionSession(session.anchor, session.caret, session.stamp, session.ghost, session.computed, session.typed, parent, session.ranked);
   }

   /** Whether an edit leaves the shown ghost unused: typing its own characters, or Backspace, does not (#172). */
   static boolean ignores(Choice shown, String inserted, View view) {
      return view == null || !inserted.isEmpty() && !shown.suffix().startsWith(inserted);
   }

   /**
    * One edit ending at this session's caret: {@code removed} characters before it replaced by {@code inserted}.
    * Null when the edit is not typing or Backspace on the same line, or the scope changed: recompute from scratch.
    */
   View edit(int removed, String inserted, long revision, Stamp now) {
      if (!stamp.equals(now) || revision != caret.revision() + 1 || removed < 0 || (removed > 0) == !inserted.isEmpty()
            || inserted.indexOf('\n') >= 0 || inserted.indexOf('\r') >= 0) return null;
      CompletionSession from = this;
      int cut = removed;
      while (cut > from.typed.length()) {
         if (from.parent == null) return null;
         cut -= from.typed.length();
         from = from.parent;
      }
      String text = from.typed.substring(0, from.typed.length() - cut) + inserted;
      var at = from.anchor;
      String line = at.prefix() + text;
      if (line.length() > SqlHistory.MAX_LINE_LENGTH) return null;
      var next = new GhostTextAddIn.Context(at.connection(), at.offset() + text.length(), line, at.endsLine(), revision,
         at.dialect(), at.catalog(), at.schema());
      return new CompletionSession(at, next, from.stamp, from.ghost, from.computed, text, from.parent, from.ranked).view();
   }

   private View view() {
      Choice rest = rest();
      var request = computed.request();
      // Only a longer or shorter form of the same word filters the same pool.
      if (request == null || !typed.chars().allMatch(c -> Character.isUnicodeIdentifierPart(c) || c == '$'))
         return new View(this, caret, rest, null, false);
      String word = request.prefix() + typed;
      boolean complete = computed.complete() && !request.prefix().isEmpty();
      var rebased = new ArrayList<Recommendation>();
      var inlineEdits = new HashSet<String>();
      for (var candidate : computed.pool()) {
         // History and the model answer for the word typed: one that no longer fits may hide another that does.
         if (!typed.isEmpty() && !java.util.Collections.disjoint(candidate.sources(), LEARNED)
               && (candidate.replaced() != 0 || !candidate.insertion().startsWith(typed))) complete = false;
         var moved = move(candidate, typed, word);
         if (moved == null) {
            // Typed in another case, or still found as a fragment: only a new computation spells it right. One typed
            // exactly to its end is simply used up.
            if (!candidate.insertion().equals(typed) && (candidate.insertion().regionMatches(true, 0, typed, 0, typed.length())
                  || candidate.choice() != null && candidate.choice().identifier() && fragment(candidate, word))) complete = false;
            continue;
         }
         rebased.add(moved);
         if (computed.inlineEdits().contains(CandidatePool.edit(candidate, request.prefix())))
            inlineEdits.add(CandidatePool.edit(moved, word));
      }
      String sql = request.sql().substring(0, request.cursor()) + typed + request.sql().substring(request.cursor());
      var context = new Recommendation.Context(caret.revision(), request.scopeEpoch(), request.connection(), request.dialect(),
         request.catalog(), request.schema(), sql, request.cursor() + typed.length(), word, request.analysis(),
         request.familiarity(), request.explicit(), Long.MAX_VALUE);
      INCREMENTAL.incrementAndGet();
      var rules = computed.rules();
      // Without a list, typing answers only while the ghost is being typed, and only where routing cannot call for a
      // list: opening keywords, or a caret that names no relation or column.
      boolean covered = complete && (rules.list() || rest != null && (computed.opening()
         || request.analysis() == null || request.analysis().target() == null));
      var known = ranked.get(typed);
      if (known == null) {
         // #148: when the only thing left is the name typed in full, nothing is ranked: it changes no text, so the order
         // of one row and any ghost beside it (append-only) are known without the ranker.
         if (rebased.size() == 1 && spent(rebased.getFirst(), word)) known = new Ranked(rules.list() ? List.of(rebased.getFirst()) : null, null);
         else {
            RANKED.incrementAndGet();
            var snapshot = SharedRanker.rank(context, Map.of("session", new Recommendation.Batch(rebased, false)));
            var rows = rules.list() ? SurfaceSelector.dropdown(snapshot, context, rules.limit()) : null;
            var top = rest == null && covered && rules.endsLine()
               ? RecommendationOrchestrator.inline(snapshot, context, rules, rows, inlineEdits) : null;
            known = new Ranked(rows, top == null ? null : RecommendationOrchestrator.choice(top));
         }
         if (ranked.size() >= 64) ranked.clear(); // a very long word retyped many ways
         ranked.put(typed, known);
      }
      var rows = known.rows();
      Choice inline = rest != null ? rest : known.top();
      return new View(this, caret, inline, rows == null ? null : SurfaceSelector.listRows(computed.signature(), rows, word), covered);
   }

   /** The row {@link #move} leaves for a name typed in full: it replaces itself. */
   private static boolean spent(Recommendation candidate, String word) {
      return candidate.choice() != null && candidate.choice().identifier() && candidate.replaced() == word.length()
         && candidate.insertion().equals(word);
   }

   /** The ghost without what was typed of it, or null. */
   private Choice rest() {
      if (ghost == null || typed.isEmpty()) return ghost;
      String suffix = ghost.suffix();
      if (ghost.replace() != 0 || suffix.length() <= typed.length() || !suffix.startsWith(typed)) return null;
      return new Choice(suffix.substring(typed.length()), ghost.label(), ghost.learned(), ghost.identifier(), ghost.column(),
         ghost.cursorBack(), ghost.function(), ghost.columnAlias());
   }

   /** The same resulting edit after {@code typed}, or null when the candidate no longer fits it. */
   private static Recommendation move(Recommendation candidate, String typed, String word) {
      if (typed.isEmpty()) return candidate;
      String insertion = candidate.insertion();
      int replaced = candidate.replaced();
      var choice = candidate.choice();
      if (replaced > 0) {
         if (candidate.type() == Recommendation.Type.TABLE && choice != null && !fragment(candidate, word)) return null;
         replaced += typed.length();
      }
      else if (!insertion.startsWith(typed)) return null;
      else if (insertion.length() > typed.length()) insertion = insertion.substring(typed.length());
      else if (choice != null && choice.identifier()) {
         // The name is typed in full: it stays listed, as a row that replaces itself.
         insertion = word;
         replaced = word.length();
      } else return null;
      var s = candidate.signals();
      double lexical = s.lexicalMatch();
      if (choice != null && lexical > 0) {
         int rank = CompletionChoices.searchRank(unquoted(word), unquoted(name(candidate)), null);
         lexical = rank < 0 ? 0 : new double[] {1, 0.9, 0.6, 0.4, 0.2}[rank];
      }
      var row = choice == null ? null : new Choice(insertion, choice.label(), choice.learned(), choice.identifier(),
         choice.column(), choice.cursorBack(), choice.function(), choice.columnAlias(), replaced);
      return new Recommendation(Recommendation.identity(candidate.type(), candidate.scope(), replaced, insertion), insertion,
         replaced, candidate.type(), candidate.scope(), candidate.sources(), candidate.verification(), candidate.freshness(),
         new Recommendation.Signals(lexical, s.syntaxContext(), s.documentUse(), s.sessionUse(), s.executionHistory(),
            s.acceptedHistory(), s.modelConfidence(), Math.max(0, insertion.length() - replaced)), row);
   }

   /** As the providers search: tables by a contiguous part of the name, columns and schemas by its words. */
   private static boolean fragment(Recommendation candidate, String word) {
      String name = unquoted(name(candidate)), typed = unquoted(word);
      return candidate.type() == Recommendation.Type.TABLE
         ? name.toLowerCase(java.util.Locale.ROOT).contains(typed.toLowerCase(java.util.Locale.ROOT))
         : CompletionChoices.searchRank(typed, name, null) >= 0;
   }

   private static String name(Recommendation candidate) {
      if (candidate.choice() == null) return candidate.insertion();
      String label = candidate.choice().label();
      int detail = label.indexOf("  ·  ");
      return detail < 0 ? label : label.substring(0, detail);
   }

   private static String unquoted(String text) {
      return SqlCompletionContext.unquoted(text);
   }
}
