package dev.sqlghost;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.ui.IStartup;

/** Early startup: installs the double-Shift trigger and schedules the background indexers. Cheap and non-blocking. */
public final class SearchStartup implements IStartup {
   static final long DOUBLE_MS = 350;

   @Override
   public void earlyStartup() {
      if (!SearchState.enabled()) return;
      Display display = Display.getDefault();
      display.asyncExec(() -> { var l = new ShiftShift(); display.addFilter(SWT.KeyDown, l); display.addFilter(SWT.KeyUp, l); display.addFilter(SWT.MouseDown, l); });
      SearchState.loadRecents();
      SearchDbIndexer.start();
      SearchScriptIndexer.start();
   }

   /** Two clean Shift taps (no other key or click while Shift is down or between them) at most {@value #DOUBLE_MS} ms apart. */
   static final class ShiftShift implements Listener {
      private long upAt;
      private boolean held, clean;

      @Override
      public void handleEvent(Event e) {
         boolean shift = e.keyCode == SWT.SHIFT && e.type != SWT.MouseDown;
         if (!shift) { upAt = 0; clean = false; return; }
         long now = System.currentTimeMillis();
         if (e.type == SWT.KeyDown) {
            if (held) return; // key repeat
            held = true;
            clean = true;
            if (upAt > 0 && now - upAt <= DOUBLE_MS) {
               upAt = 0;
               if (SearchState.enabled() && SearchState.doubleShift() && !SearchPopup.isOpen()) Display.getDefault().asyncExec(SearchPopup::open);
            }
         } else { // KeyUp
            held = false;
            upAt = clean ? now : 0;
         }
      }
   }
}
