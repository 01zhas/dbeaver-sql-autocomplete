package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * What each surface shows from one {@link SharedRanker} snapshot (#152). Both only filter; neither re-orders. A snapshot
 * of another revision or scope shows nothing.
 */
final class SurfaceSelector {
   /** Initial, untuned. */
   static final double INLINE_MIN_SCORE = .25, INLINE_MIN_MARGIN = .05;

   private SurfaceSelector() {}

   /**
    * The editor's list as one request sees it.
    *
    * @param automatic the open or pending list was opened by typing
    * @param values it holds literal values rather than names
    * @param continuation the context of the list before this revision, or null
    * @param nextChar the character right of the caret, or empty
    */
   record ListState(boolean automatic, boolean values, GhostTextAddIn.Context continuation, boolean typedThisRevision,
         boolean nativeAssist, String nextChar) {}

   /** Whether {@code after} still filters the list opened at {@code before}: same scope and word start, longer name. */
   static boolean continuesList(GhostTextAddIn.Context before, GhostTextAddIn.Context after, boolean values) {
      return before != null && after != null && Objects.equals(before.connection(), after.connection())
         && Objects.equals(before.dialect(), after.dialect()) && Objects.equals(before.catalog(), after.catalog())
         && Objects.equals(before.schema(), after.schema())
         && before.offset() - before.prefix().length() == after.offset() - after.prefix().length()
         && (values ? after.prefix().startsWith(before.prefix())
            : CompletionChoices.continuesQualifiedPrefix(before.prefix(), after.prefix()));
   }

   /** The user keeps typing the name an identifier list is filtering. */
   static boolean continuesNames(RequestContext request, ListState state) {
      var analysis = request.analysis();
      var statement = request.statement();
      return (analysis.target() != null && (!analysis.target().tableSearch() || state.automatic())
            || analysis.target() == null && state.automatic()
               && (SqlCompletionContext.columnSources(statement.sql(), statement.cursor()) != null
                  || SqlCompletionContext.undeclaredQualifier(statement.sql(), statement.cursor()) != null))
         && continuesList(state.continuation(), request.caret(), state.values());
   }

   /** Whether typing opens the compact list here: a surface rule, independent of what the list will hold. */
   static boolean opensList(RequestContext request, ListState state, boolean continuing) {
      var context = request.caret();
      var statement = request.statement();
      // 3.1.1: identifier lists also open with SQL to the right, unless the caret is inside a name.
      if (request.requested() || state.nativeAssist()
            || !context.endsLine() && EditorPredictionEligibility.continuesName(state.nextChar())
               && !CompletionChoices.closesOpenQuote(context.prefix(), state.nextChar(), context.dialect())) return false;
      // 3.1.1 (#69): every automatic rule must see the typed revision, not only the dot rule.
      boolean typed = state.typedThisRevision();
      if (EditorPredictionEligibility.automaticColumnPicker(false, false, typed, request.analysis(), context.prefix(),
            continuing)) return true;
      String left = statement.sql().substring(0, statement.cursor());
      var resolved = SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), true, context.dialect());
      var sources = SqlCompletionContext.columnSources(statement.sql(), statement.cursor());
      return EditorPredictionEligibility.automaticNameList(false, false, typed, resolved, left)
         || EditorPredictionEligibility.automaticSourceList(false, false, typed, sources, left)
         || EditorPredictionEligibility.automaticEmptySlot(false, false, typed, resolved, sources, left,
            SqlCompletionContext.projectionStart(statement.sql(), statement.cursor()))
         // `SELECT p.` before any FROM: the columns of what recent queries called p; without any the list does not open.
         || typed && SqlCompletionContext.undeclaredQualifier(statement.sql(), statement.cursor()) != null;
   }

   /** The list as drawn: the signature of the surrounding call, which inserts nothing, then the ranked rows. */
   static List<CompletionChoices.Choice> listRows(DatabaseCapabilities.FunctionInfo signature, List<Recommendation> ranked,
         String prefix) {
      var rows = new ArrayList<CompletionChoices.Choice>();
      if (signature != null) rows.add(new CompletionChoices.Choice("", signature.summary(), null, false, null, 0, signature));
      for (var row : ranked) rows.add(RecommendationOrchestrator.choice(row, prefix));
      return rows;
   }

   /**
    * #148: the rows of an automatic list that would change something. A name typed in full is not offered again; the
    * candidates it was filtered from stay with the caller, so Backspace brings them back.
    */
   static List<CompletionChoices.Choice> actionable(List<CompletionChoices.Choice> rows, String linePrefix, String next,
         String dialect) {
      return rows.stream().filter(row -> !CompletionChoices.noOp(row, linePrefix, next, dialect)).toList();
   }

   /**
    * #148: the list is finished only when a row was removed as already typed and no name is left. A list that never had a
    * name, such as one still waiting for metadata, is not finished.
    */
   static boolean spent(List<CompletionChoices.Choice> rows, List<CompletionChoices.Choice> live) {
      return live.size() < rows.size() && live.stream().noneMatch(CompletionChoices.Choice::identifier);
   }

   /** 3.1.1: an automatic list opens only with a selectable identifier; it never shows empty or keyword-only. */
   static boolean closesAutomaticList(boolean automatic, boolean loading, List<CompletionChoices.Choice> rows) {
      // An automatic list holds names; the one other thing it keeps open is the date offers of a temporal comparison.
      return automatic && !loading && rows.stream().noneMatch(row -> row.identifier() || TemporalExpressions.is(row));
   }

   /**
    * The best append-only candidate, or nothing. Only that one is gated: when it is not confident, a lower-ranked one
    * does not take its place.
    */
   static Optional<Recommendation> inline(Recommendation.Snapshot snapshot, Recommendation.Context context) {
      return inline(snapshot, context, snapshot.ranked());
   }

   /** As above among {@code eligible}, a subsequence of the snapshot: only those may be drawn or rival one another. */
   static Optional<Recommendation> inline(Recommendation.Snapshot snapshot, Recommendation.Context context,
         List<Recommendation> eligible) {
      if (stale(snapshot, context)) return Optional.empty();
      var first = eligible.stream().filter(SurfaceSelector::appendable).findFirst();
      // #158, #167: ghost text still offers a once-executed continuation of the name the list puts first.
      return first.map(top -> eligible.stream().filter(longer -> appendable(longer) && SharedRanker.replayed(longer)
            && SharedRanker.extends_(longer, top)).findFirst().orElse(top))
         .filter(top -> confident(top, eligible, snapshot));
   }

   /**
    * #120, #146: beside an open list, once part of a name is typed, the ghost completes it with the first row. No
    * confidence gate on purpose: the list shows the alternatives. Still append-only, a listed name, and not merely saved.
    */
   static Recommendation besideList(List<Recommendation> rows) {
      if (rows.isEmpty()) return null;
      var first = rows.getFirst();
      return first.replaced() == 0 && first.choice() != null && first.choice().identifier()
         && first.freshness() != Recommendation.Freshness.SAVED ? first : null;
   }

   static List<Recommendation> dropdown(Recommendation.Snapshot snapshot, Recommendation.Context context, int limit) {
      if (stale(snapshot, context)) return List.of();
      String typed = unquoted(context.prefix());
      // Two spellings of one keyword or alias are one row; names may differ only by case and both stay.
      var shown = new java.util.HashSet<String>();
      return snapshot.ranked().stream()
         .filter(candidate -> CompletionChoices.searchRank(typed, unquoted(result(candidate, context.prefix())), null) >= 0)
         .filter(candidate -> shown.add(candidate.replaced() + "\0" + candidate.insertion().toLowerCase(Locale.ROOT))
            || candidate.choice() != null && candidate.choice().identifier())
         .limit(limit).toList();
   }

   private static boolean stale(Recommendation.Snapshot snapshot, Recommendation.Context context) {
      return snapshot.revision() != context.revision() || snapshot.scopeEpoch() != context.scopeEpoch();
   }

   /** Ghost text cannot replace typed characters, and a name only remembered from disk needs the list's check first (#86). */
   private static boolean appendable(Recommendation candidate) {
      boolean savedName = candidate.freshness() == Recommendation.Freshness.SAVED && switch (candidate.type()) {
         case TABLE, COLUMN, SCHEMA, JOIN -> true;
         default -> false;
      };
      return candidate.replaced() == 0 && !savedName
         && (candidate.choice() == null || !SqlSnippets.is(candidate.choice()));
   }

   /**
    * Either it replays executed SQL or the statistical model is sure, or the edit is at least grammatical and clearly ahead of every candidate that
    * disagrees with it. A longer or shorter form of the same text is not a rival.
    */
   private static boolean confident(Recommendation top, List<Recommendation> ranked, Recommendation.Snapshot snapshot) {
      double score = snapshot.score(top);
      if (score < INLINE_MIN_SCORE) return false;
      if (SharedRanker.replayed(top) || top.signals().modelConfidence() >= RankingConfig.MIN_FIRST_PROBABILITY) return true;
      if (top.verification() == Recommendation.Verification.UNKNOWN) return false;
      for (var other : ranked) {
         if (other == top || other.replaced() == top.replaced()
               && (other.insertion().startsWith(top.insertion()) || top.insertion().startsWith(other.insertion()))) continue;
         if (score - snapshot.score(other) < INLINE_MIN_MARGIN) return false;
      }
      return true;
   }

   /** The token as it would read after the edit. */
   private static String result(Recommendation candidate, String prefix) {
      return prefix.substring(0, Math.max(0, prefix.length() - candidate.replaced())) + candidate.insertion();
   }

   private static String unquoted(String text) {
      return SqlCompletionContext.unquoted(text).toLowerCase(Locale.ROOT);
   }
}
