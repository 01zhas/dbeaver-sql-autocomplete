package dev.sqlghost;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;

public final class SearchOpenHandler extends AbstractHandler {
   @Override
   public Object execute(ExecutionEvent event) {
      if (SearchState.enabled()) {
         SearchState.loadRecents();
         SearchDbIndexer.start(); // idempotent: first use also wakes the indexers if startup was skipped
         SearchScriptIndexer.start();
         SearchPopup.open();
      }
      return null;
   }
}
