package dev.sqlghost;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.eclipse.jface.text.IDocument;
import org.jgrapht.Graph;
import org.jgrapht.graph.DefaultWeightedEdge;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLUtils;

/**
 * The one read contract over document, session and persisted knowledge (#152, #158), over the existing stores. Persisted
 * knowledge is reloaded into the same memory the session writes, so providers see one thing.
 *
 * <p>Barrier: {@link #published} completes once every execution, clear and journal load reported before the call is
 * readable. The learning path waits for it on the execution thread, so a request made after the statement has finished
 * sees it. A reader never blocks: if it is not done, the result is incomplete and should be refreshed when it is.
 *
 * <p>Nothing here is verified metadata: learned names are ranking hints. Verified names come from the metadata engine,
 * which owns datasource identity.
 */
record KnowledgeEngine(SqlHistory lines, HistoryIndex index, SchemaGraph graph, FeedbackCollector feedback) {
   /** Bound on the execution thread; normal publication takes milliseconds. */
   private static final long PUBLISH_WAIT_MILLIS = 500;

   record Scope(String connection, String dialect, String catalog, String schema) {
      /** The line history namespace of this scope. */
      String lines() { return SqlHistory.scope(connection, dialect, catalog, schema); }
   }

   /** Learns one successfully executed statement. Never call it for failed or unexecuted SQL. */
   void executed(String connection, String sql, SQLDialect dialect, String catalog, String schema) {
      if (connection == null || sql == null) return;
      // A datasource without its own dialect still learns structure, under the generic SQL rules.
      SQLDialect rules = dialect == null ? BasicSQLDialect.INSTANCE : dialect;
      lines.remember(connection, sql, rules.getDialectId(), catalog, schema);
      feedback.confirmed(null, connection, rules.getDialectId(), catalog, schema,
         SQLUtils.maskDialectLineComments(rules, sql), HistoryIndex.ObservationType.EXECUTION);
      try {
         published().get(PUBLISH_WAIT_MILLIS, TimeUnit.MILLISECONDS);
      } catch (InterruptedException interrupted) {
         Thread.currentThread().interrupt();
      } catch (ExecutionException | TimeoutException late) {
         // Never hold query execution; published() stays incomplete until the worker catches up.
      }
   }

   CompletableFuture<Void> published() { return feedback.published(); }

   /** Words near the caret of this document, and of executed or accepted history. */
   Familiarity familiarity(Scope scope, IDocument document, int cursor) {
      return Familiarity.of(document, cursor, lines.usedWords(scope.lines()));
   }

   List<SqlHistory.Suggestion> lineMatches(Scope scope, String prefix, boolean scanEarlierTokens) {
      return lines.suggestions(scope.lines(), prefix, scanEarlierTokens);
   }

   List<SqlHistory.Suggestion> recentContinuations(Scope scope, String statement) {
      return lines.recentContinuations(scope.lines(), statement);
   }

   Map<String, Integer> statementStarts(Scope scope) { return lines.statementStarts(scope.lines()); }

   List<String> aliases(Scope scope, AliasSuggestions.Site site) {
      return lines.learnedAliases(scope.connection(), site, scope.dialect(), scope.catalog(), scope.schema());
   }

   /** Executed statements with this token prefix in exactly this scope, most recent first. */
   List<HistoryIndex.HistoryRecord> statements(Scope scope, List<String> prefix, String partial, long deadline) {
      return index.latest(scope.connection(), scope.dialect(), scope.catalog(), scope.schema(), prefix, partial, deadline);
   }

   /** As {@link #statements}, with aliases normalized. */
   List<HistoryIndex.HistoryRecord> templates(Scope scope, List<String> prefix, String partial, long deadline) {
      return index.latestTemplates(scope.connection(), scope.dialect(), scope.catalog(), scope.schema(), prefix, partial, deadline);
   }

   /** Learned literal values; empty unless the user keeps value learning on. */
   List<HistoryIndex.Value> values(Scope scope, LiteralValues.Site site, long now) {
      return feedback.learnValues ? index.values(scope.connection(), scope.dialect(), scope.catalog(), scope.schema(), site, now) : List.of();
   }

   Graph<String, DefaultWeightedEdge> relations(Scope scope) {
      return graph.snapshotGraph(SchemaGraph.scope(scope.connection(), scope.catalog(), scope.dialect()));
   }
}
