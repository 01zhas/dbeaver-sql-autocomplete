package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.codemining.AbstractCodeMiningProvider;
import org.eclipse.jface.text.codemining.ICodeMining;
import org.eclipse.jface.text.codemining.LineContentCodeMining;
import org.eclipse.jface.text.source.ISourceViewerExtension5;
import org.eclipse.jface.util.IPropertyChangeListener;

/**
 * Shows the column name in front of each INSERT value (see {@link InsertValueHints}) through the platform's
 * {@code codeMiningProviders} extension point, so it uses the editor's own inlay-hint rendering and settings.
 * Registered for SQL editors only (plugin.xml {@code enabledWhen}).
 */
public final class InsertValueHintsProvider extends AbstractCodeMiningProvider {
   private final IPropertyChangeListener changed = e -> {
      if (!GhostPreferences.INSERT_HINTS.equals(e.getProperty())) return;
      var viewer = getAdapter(ITextViewer.class);
      if (viewer instanceof ISourceViewerExtension5 minings && viewer.getTextWidget() != null && !viewer.getTextWidget().isDisposed()) {
         viewer.getTextWidget().getDisplay().asyncExec(() -> {
            if (!viewer.getTextWidget().isDisposed()) minings.updateCodeMinings();
         });
      }
   };

   public InsertValueHintsProvider() {
      GhostPreferences.STORE.addPropertyChangeListener(changed);
   }

   @Override public void dispose() {
      GhostPreferences.STORE.removePropertyChangeListener(changed);
      super.dispose();
   }

   @Override public CompletableFuture<List<? extends ICodeMining>> provideCodeMinings(ITextViewer viewer, IProgressMonitor monitor) {
      return CompletableFuture.supplyAsync(() -> {
         var result = new ArrayList<ICodeMining>();
         var document = viewer.getDocument();
         if (document == null || !GhostPreferences.STORE.getBoolean(GhostPreferences.INSERT_HINTS)) return result;
         try {
            for (var hint : InsertValueHints.compute(document.get())) {
               if (monitor.isCanceled()) break;
               result.add(new LineContentCodeMining(new Position(hint.offset(), 1), false, this) {
                  { setLabel(hint.label()); } // a label from the start means "already resolved"
               });
            }
         } catch (RuntimeException e) {
            result.clear(); // the document changed while computing; the next reconcile recomputes
         }
         return result;
      });
   }
}
