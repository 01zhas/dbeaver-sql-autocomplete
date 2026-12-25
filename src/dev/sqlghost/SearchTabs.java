package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;

/**
 * Flat filter strip of the Search Everywhere popup: text tabs on the left (one active, underlined in the accent colour)
 * and two small icon toggles on the right (active connection only, ask the database). No bordered buttons.
 */
final class SearchTabs extends Canvas {
   private static final String[][] TABS = {
      {"", "All"}, {"objects", "Objects"}, {"code", "Code"}, {"scripts", "Scripts"}, {"open", "Files"}, {"commands", "Commands"}};
   private final List<Rectangle> tabBounds = new ArrayList<>();
   private final Rectangle[] modeBounds = {new Rectangle(0, 0, 0, 0), new Rectangle(0, 0, 0, 0)};
   private final boolean[] modeOn = new boolean[2];
   private final String[] modeTip = new String[2];
   private boolean modesEnabled = true;
   private int tab, hover = -2;
   private Runnable onChange = () -> { };
   private final Color accent, fg, dim, bg, line;

   SearchTabs(Composite parent, Color bg, Color fg, Color dim, Color accent, Color line) {
      super(parent, SWT.DOUBLE_BUFFERED);
      this.bg = bg; this.fg = fg; this.dim = dim; this.accent = accent; this.line = line;
      setBackground(bg);
      addListener(SWT.Paint, e -> paint(e.gc));
      addListener(SWT.MouseDown, e -> click(e.x, e.y));
      addListener(SWT.MouseMove, e -> {
         int h = at(e.x, e.y);
         if (h != hover) { hover = h; tip(h); redraw(); }
      });
      addListener(SWT.MouseExit, e -> { hover = -2; redraw(); });
   }

   void onChange(Runnable r) { onChange = r; }
   void modes(boolean enabled, String activeTip, String liveTip) {
      modesEnabled = enabled; modeTip[0] = activeTip; modeTip[1] = liveTip; redraw();
   }
   String group() { return TABS[tab][0]; }
   boolean active() { return modeOn[0] && modesEnabled; }
   boolean live() { return modeOn[1] && modesEnabled; }

   /** Alt+1..5 pick a tab (again: back to All), Alt+6 and Alt+7 flip the modes, Alt+0 shows All. */
   void press(int n) {
      if (n == 0) tab = 0;
      else if (n <= 5) tab = tab == n ? 0 : n;
      else if (modesEnabled) modeOn[n - 6] = !modeOn[n - 6];
      else return;
      redraw();
      onChange.run();
   }

   private void tip(int h) {
      if (h >= 100) setToolTipText(modeTip[h - 100]);
      else setToolTipText(h >= 0 ? "Alt+" + h : "");
   }

   private int at(int x, int y) {
      for (int i = 0; i < tabBounds.size(); i++) if (tabBounds.get(i).contains(x, y)) return i;
      for (int i = 0; i < 2; i++) if (modeBounds[i].contains(x, y)) return 100 + i;
      return -1;
   }

   private void click(int x, int y) {
      int h = at(x, y);
      if (h >= 100) { if (modesEnabled) { modeOn[h - 100] = !modeOn[h - 100]; redraw(); onChange.run(); } }
      else if (h >= 0) { tab = h; redraw(); onChange.run(); }
   }

   @Override
   public Point computeSize(int wHint, int hHint, boolean changed) {
      GC gc = new GC(this);
      int h = Math.round(gc.getFontMetrics().getHeight() * 1.9f);
      gc.dispose();
      return new Point(wHint == SWT.DEFAULT ? 400 : wHint, h);
   }

   private void paint(GC gc) {
      Rectangle r = getClientArea();
      gc.setAntialias(SWT.ON);
      gc.setBackground(bg);
      gc.fillRectangle(r);
      int fhh = gc.getFontMetrics().getHeight(), pad = fhh / 3, x = fhh / 2, h = r.height;
      tabBounds.clear();
      int modesLeft = r.width - 4 - Math.round(gc.getFontMetrics().getHeight() * 1.6f) * 2 - gc.getFontMetrics().getHeight() / 4 - pad;
      for (int i = 0; i < TABS.length; i++) {
         Point ext = gc.textExtent(TABS[i][1]);
         if (x + ext.x + pad > modesLeft) break; // a narrow window drops the last tabs (Alt+number still works)
         Rectangle b = new Rectangle(x - pad, 0, ext.x + 2 * pad, h);
         tabBounds.add(b);
         boolean sel = i == tab;
         gc.setForeground(sel ? fg : hover == i ? fg : dim);
         gc.drawText(TABS[i][1], x, (h - ext.y) / 2 - 1, true);
         if (sel) {
            gc.setBackground(accent);
            gc.fillRoundRectangle(x - 2, h - 3, ext.x + 4, 3, 3, 3);
         }
         x += ext.x + 3 * pad;
      }
      int fh = gc.getFontMetrics().getHeight(), size = Math.round(fh * 1.6f), gap = fh / 4, rx = r.width - 4 - size * 2 - gap;
      int u = Math.max(2, fh / 5); // icon unit: follows the font, so scaling keeps the proportions
      for (int i = 0; i < 2; i++) {
         Rectangle b = new Rectangle(rx + i * (size + gap), (h - size) / 2 - 1, size, size);
         modeBounds[i] = b;
         boolean on = modeOn[i] && modesEnabled;
         if (on) {
            gc.setBackground(accent);
            gc.setAlpha(45);
            gc.fillRoundRectangle(b.x, b.y, b.width, b.height, fh / 2, fh / 2);
            gc.setAlpha(255);
         } else if (hover == 100 + i && modesEnabled) {
            gc.setBackground(line);
            gc.setAlpha(120);
            gc.fillRoundRectangle(b.x, b.y, b.width, b.height, fh / 2, fh / 2);
            gc.setAlpha(255);
         }
         gc.setForeground(!modesEnabled ? line : on ? accent : dim);
         gc.setLineWidth(Math.max(1, fh / 8));
         int cx = b.x + size / 2, cy = b.y + size / 2;
         if (i == 0) { // database cylinder
            gc.drawOval(cx - u * 2, cy - u * 2, u * 4, u + u / 2);
            gc.drawLine(cx - u * 2, cy - u, cx - u * 2, cy + u);
            gc.drawLine(cx + u * 2, cy - u, cx + u * 2, cy + u);
            gc.drawArc(cx - u * 2, cy, u * 4, u * 2, 180, 180);
         } else { // magnifier
            gc.drawOval(cx - u * 2 - u / 2, cy - u * 2 - u / 2, u * 3, u * 3);
            gc.drawLine(cx + u / 2, cy + u / 2, cx + u * 2 + u / 2, cy + u * 2 + u / 2);
         }
      }
      gc.setForeground(line);
      gc.setLineWidth(1);
      gc.drawLine(0, h - 1, r.width, h - 1);
      // the underline of the selected tab sits over the separator
      if (tab < tabBounds.size()) {
         gc.setBackground(accent);
         Point ext = gc.textExtent(TABS[tab][1]);
         gc.fillRoundRectangle(tabBounds.get(tab).x + 4, h - 3, ext.x + 4, 3, 3, 3);
      }
   }
}
