package dev.sqlghost;

import java.util.List;
import java.util.Set;

/**
 * One candidate edit at the caret, from any provider (#152 contract). Immutable. Providers describe evidence; they never
 * choose what a surface shows.
 *
 * @param identity what the edit means: equal identities are the same edit and their evidence is merged
 * @param insertion text to put in place of the {@code replaced} characters before the caret
 * @param replaced characters before the caret that the edit replaces; 0 means append only
 * @param scope relation, schema or statement the candidate belongs to, empty when unscoped
 * @param choice presentation payload (label, column reference); null when the surface can derive it
 */
record Recommendation(String identity, String insertion, int replaced, Type type, String scope, Set<Source> sources,
      Verification verification, Freshness freshness, Signals signals, CompletionChoices.Choice choice) {

   enum Type { KEYWORD, TABLE, COLUMN, SCHEMA, ALIAS, FUNCTION, SNIPPET, JOIN, VALUE, SEQUENCE }

   enum Source { GRAMMAR, FUNCTION_CATALOG, METADATA, SAVED_METADATA, DOCUMENT, EXACT_HISTORY, TEMPLATE_HISTORY, LINE_HISTORY,
      STATISTICAL, FOREIGN_KEY }

   /** Ordered weakest first. UNKNOWN is not proof of validity. */
   enum Verification { UNKNOWN, SYNTACTIC, VERIFIED }

   /** Ordered weakest first. */
   enum Freshness { SAVED, STALE, CURRENT }

   /**
    * Evidence, each in [0, 1] and 0 when absent: how well the typed text matches, how well the grammar position fits, use
    * in this document, this session, executed and accepted history, and the statistical model's probability.
    * {@code editUtility} is the number of characters the user would not have to type.
    */
   record Signals(double lexicalMatch, double syntaxContext, double documentUse, double sessionUse, double executionHistory,
         double acceptedHistory, double modelConfidence, int editUtility) {
      static final Signals NONE = new Signals(0, 0, 0, 0, 0, 0, 0, 0);

      Signals strongest(Signals other) {
         return new Signals(Math.max(lexicalMatch, other.lexicalMatch), Math.max(syntaxContext, other.syntaxContext),
            Math.max(documentUse, other.documentUse), Math.max(sessionUse, other.sessionUse),
            Math.max(executionHistory, other.executionHistory), Math.max(acceptedHistory, other.acceptedHistory),
            Math.max(modelConfidence, other.modelConfidence), Math.max(editUtility, other.editUtility));
      }
   }

   /** The default identity: same kind of thing, same scope, same replaced range, same resulting text. */
   static String identity(Type type, String scope, int replaced, String insertion) {
      return type + "\0" + scope + "\0" + replaced + "\0" + insertion;
   }

   /** The immutable request every provider sees. {@code prefix} is the partial token before the caret. */
   record Context(long revision, long scopeEpoch, String connection, String dialect, String catalog, String schema, String sql,
         int cursor, String prefix, SqlCompletionContext.Analysis analysis, Familiarity familiarity, boolean explicit,
         long deadlineNanos) {}

   /** Local candidates now, and whether asynchronous enrichment is still expected. Providers never block on JDBC or disk. */
   record Batch(List<Recommendation> candidates, boolean pending) {
      static final Batch EMPTY = new Batch(List.of(), false);
   }

   interface Provider {
      String name();

      Batch provide(Context context);
   }

   /**
    * What both surfaces consume for one revision. {@code ranked} is best first; surfaces only filter it. {@code scores}
    * are the values that produced that order, after every ranking rule.
    */
   record Snapshot(long revision, long scopeEpoch, List<Recommendation> ranked, Set<String> pendingProviders,
         java.util.Map<Recommendation, Double> scores) {
      double score(Recommendation candidate) {
         return scores.get(candidate);
      }
   }
}
