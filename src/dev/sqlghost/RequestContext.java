package dev.sqlghost;

/**
 * One completion request as the editor captured it (#152): caret and scope, the active statement and its analysis. It is
 * immutable and travels from routing through gathering to ranking. Document, session and persistent knowledge are read
 * from {@link KnowledgeEngine} under {@link #lineScope}.
 *
 * @param statement the active statement, or null when the editor cannot delimit it
 * @param requested a list was asked for, or is already open for this caret
 */
record RequestContext(GhostTextAddIn.Context caret, int modelOffset, GhostTextAddIn.EditorStatement statement,
      SqlCompletionContext.Analysis analysis, SemanticAliases.Scope semantic, boolean requested, long deadline) {

   RequestContext withAnalysis(SqlCompletionContext.Analysis resolved) {
      return new RequestContext(caret, modelOffset, statement, resolved, semantic, requested, deadline);
   }

   KnowledgeEngine.Scope lineScope() {
      return new KnowledgeEngine.Scope(caret.connection(), caret.dialect(), caret.catalog(), caret.schema());
   }

   /** The providers' and ranker's view of this request. */
   Recommendation.Context ranking(String prefix, Familiarity familiarity, boolean list, long limit) {
      return new Recommendation.Context(caret.revision(),
         java.util.Objects.hash(caret.connection(), caret.catalog(), caret.schema()), caret.connection(), caret.dialect(),
         caret.catalog(), caret.schema(), statement == null ? "" : statement.sql(), statement == null ? 0 : statement.cursor(),
         prefix, analysis, familiarity, list, limit);
   }
}
