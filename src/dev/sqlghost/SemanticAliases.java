package dev.sqlghost;

import java.util.List;
import org.eclipse.jface.text.Position;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;

/** Reuses DBeaver's background semantic model without blocking editor input. */
final class SemanticAliases implements AutoCloseable {
   record Request(SQLEditor editor, long revision, int offset) {}
   private final CompletionCache<Request> cache = new CompletionCache<>(32, 4, System::nanoTime);

   record Scope(List<String> aliases, List<String> columns,
         java.util.Set<String> predictedWords, boolean expectsTable, boolean expectsColumn, boolean expectsValue) {}

   static Scope inspect(org.jkiss.dbeaver.model.sql.semantics.SQLDocumentSyntaxContext syntax,
         org.jkiss.dbeaver.model.sql.SQLDialect dialect, int modelOffset, int statementOffset, String statement) {
      if (syntax == null) return null;
      try {
         var item = syntax.findScriptItem(modelOffset);
         if (item == null || item.item.isDirty() || item.item.getQueryModel() == null) return null;
         String original = item.item.getOriginalText();
         if (original == null) return null;
         int leading = original.length() - original.stripLeading().length();
         int ours = statement.length() - statement.stripLeading().length();
         if (modelOffset < item.offset || item.offset + leading != statementOffset + ours
               || !withoutTerminator(original).equals(withoutTerminator(statement))) return null;
         var context = org.jkiss.dbeaver.model.sql.semantics.completion.SQLQueryCompletionContext.prepareCompletionContext(
            item, modelOffset, null, dialect);
         var inspection = context.getInspectionResult();
         var data = context.getDataContext();
         if (inspection == null || data == null || data.getKnownSources() == null) return null;
         var aliases = data.getKnownSources().getResolutionResults().values().stream()
            .map(binding -> binding.aliasOrNull).filter(java.util.Objects::nonNull)
            .map(org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbol::getName).distinct().toList();
         var columns = data.getColumnsList().stream().filter(column -> column.symbol != null)
            .map(column -> column.symbol.getName()).distinct().toList();
         return new Scope(aliases, columns, java.util.Set.copyOf(inspection.predictedWords()),
            inspection.expectingTableReference(), inspection.expectingColumnName() || inspection.expectingColumnReference(),
            inspection.expectingValue());
      } catch (RuntimeException | LinkageError unavailable) {
         return null;
      }
   }

   private static String withoutTerminator(String sql) {
      String trimmed = sql.strip();
      return trimmed.endsWith(";") ? trimmed.substring(0, trimmed.length()-1).stripTrailing() : trimmed;
   }

   MetadataSuggestions.Result find(Request request, Runnable ready) {
      var snapshot = cache.snapshot(request);
      List<String> aliases = snapshot.names() == null ? List.of() : snapshot.names();
      Runnable refresh = snapshot.refresh() ? () -> cache.request(request, () -> {
         var context = request.editor().obtainCompletionContext(new VoidProgressMonitor(), new Position(request.offset()));
         if (context == null || context.getAliasesInUse() == null) return List.of();
         return context.getAliasesInUse().stream().filter(java.util.Objects::nonNull).sorted().toList();
      }, ready) : null;
      return new MetadataSuggestions.Result(aliases, aliases, refresh);
   }
   void release(SQLEditor editor) { cache.invalidate(request -> request.editor() == editor); }

   public void close() { cache.close(); }
}
