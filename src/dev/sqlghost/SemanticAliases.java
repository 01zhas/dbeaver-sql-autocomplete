package dev.sqlghost;

import java.util.List;
import org.eclipse.jface.text.Position;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;

/** Reuses DBeaver's background semantic model without blocking editor input. */
final class SemanticAliases implements AutoCloseable {
   record Request(SQLEditor editor, long revision, int offset) {}
   private final CompletionCache<Request> cache = new CompletionCache<>(32, 4, System::nanoTime);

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
   public void close() { cache.close(); }
}
