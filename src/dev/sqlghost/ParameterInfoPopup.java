package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.graphics.TextLayout;
import org.eclipse.swt.graphics.TextStyle;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Monitor;
import org.eclipse.swt.widgets.Shell;

/** Verified signature of the function call at the caret, above the call, with the active argument in bold; never takes focus. */
final class ParameterInfoPopup {
   private static final int PAD = 5;

   /** Rendered text: the overload counter ends at {@code counterEnd}; the active argument spans {@code activeStart..activeEnd}. */
   record Content(String text, int counterEnd, int activeStart, int activeEnd) {}

   static Content format(DatabaseCapabilities.FunctionInfo info, int overload) {
      int count = info.overloads().size();
      int index = Math.floorMod(overload, count);
      var descriptor = info.overloads().get(index);
      String counter = count > 1 ? "‹ " + (index + 1) + "/" + count + " ›  " : "";
      var text = new StringBuilder(counter).append(descriptor.name()).append('(');
      List<String> arguments = arguments(descriptor);
      int active = info.argumentIndex(), start = -1, end = -1;
      if (active >= arguments.size() && !arguments.isEmpty() && arguments.getLast().endsWith("…")) active = arguments.size() - 1;
      for (int i = 0; i < arguments.size(); i++) {
         if (i > 0) text.append(", ");
         if (i == active) start = text.length();
         text.append(arguments.get(i));
         if (i == active) end = text.length();
      }
      text.append(')');
      if (!descriptor.returnType().isBlank()) text.append(" → ").append(descriptor.returnType());
      return new Content(text.toString(), counter.length(), start, end);
   }

   /** The first overload whose known arity accepts the typed arguments, else the first one (#16). Unknown arities never win. */
   static int preferred(DatabaseCapabilities.FunctionInfo info) {
      if (info.argumentIndex() < 0) return 0;
      for (int i = 0; i < info.overloads().size(); i++) if (accepts(info, i)) return i;
      return 0;
   }

   /** Whether overload {@code index} is known to take the typed number of arguments. */
   static boolean accepts(DatabaseCapabilities.FunctionInfo info, int index) {
      int max = maxArguments(info.overloads().get(Math.floorMod(index, info.overloads().size())));
      return max != UNKNOWN_ARITY && (info.argumentIndex() < max || max == 0 && info.argumentIndex() == 0);
   }

   private static final int UNKNOWN_ARITY = -1;
   private static final java.util.regex.Pattern COUNT_ONLY = java.util.regex.Pattern.compile("(\\d+) arguments?");

   /** Largest argument count an overload takes: variadic is unbounded; count-only metadata ("2 arguments") gives just the count. */
   private static int maxArguments(DatabaseCapabilities.Descriptor descriptor) {
      var structured = descriptor.structured().arguments();
      if (!structured.isEmpty()) return structured.getLast().variadic() ? Integer.MAX_VALUE : structured.size();
      String reported = descriptor.arguments().strip();
      if (reported.equals("?") || reported.contains("…") || reported.contains("...")) return UNKNOWN_ARITY;
      var count = COUNT_ONLY.matcher(reported);
      if (count.matches()) return Integer.parseInt(count.group(1));
      return reported.isEmpty() ? 0 : arguments(descriptor).size();
   }

   /** Argument labels: structured names and types where known (optional in brackets, variadic with an ellipsis), else the reported list. */
   private static List<String> arguments(DatabaseCapabilities.Descriptor descriptor) {
      var structured = descriptor.structured().arguments();
      var result = new ArrayList<String>();
      if (!structured.isEmpty()) {
         for (var argument : structured) {
            String label = (argument.name().isBlank() ? "" : argument.name() + " ") + argument.type();
            if (argument.variadic()) label = label.isBlank() ? "…" : label + " …";
            result.add(argument.optional() ? "[" + label.strip() + "]" : label.strip());
         }
         return result;
      }
      String reported = descriptor.arguments();
      if (reported.equals("?")) { result.add("…"); return result; }
      int depth = 0, from = 0;
      for (int i = 0; i < reported.length(); i++) {
         char c = reported.charAt(i);
         if (c == '(') depth++;
         else if (c == ')') depth--;
         else if (c == ',' && depth == 0) { result.add(reported.substring(from, i).strip()); from = i + 1; }
      }
      if (!reported.isBlank()) result.add(reported.substring(from).strip());
      return result;
   }

   private final Shell parent;
   private Shell shell;
   private Canvas canvas;
   private TextLayout layout;
   private Font bold;
   private DatabaseCapabilities.FunctionInfo info;
   private int overload;
   private Point anchor;
   private int lineHeight;

   ParameterInfoPopup(Shell parent) { this.parent = parent; }

   boolean visible() { return shell != null && !shell.isDisposed() && shell.isVisible(); }

   /** Shows or updates the popup; {@code lineTop} is the display position of the caret line's top-left corner. */
   void show(DatabaseCapabilities.FunctionInfo info, Point lineTop, int lineHeight) {
      // A new call starts at the overload that fits; a manual choice stays until a comma rules it out (#16).
      if (this.info == null || !this.info.overloads().equals(info.overloads())
            || this.info.argumentIndex() != info.argumentIndex() && !accepts(info, overload) && info.argumentIndex() >= 0)
         overload = preferred(info);
      this.info = info; this.anchor = lineTop; this.lineHeight = lineHeight;
      if (shell == null || shell.isDisposed()) create();
      render();
   }

   /** Overloads in the visible hint; 0 when hidden. */
   int overloads() { return visible() && info != null ? info.overloads().size() : 0; }

   /** Shows the previous ({@code -1}) or next ({@code +1}) overload, wrapping around. */
   void step(int delta) {
      if (info == null || info.overloads().size() < 2) return;
      overload += delta;
      render();
   }

   /**
    * Keyboard overload navigation (#3): Alt+Up / Alt+Down while a visible hint has several overloads, the caret stays in
    * the editor and native assist is closed; otherwise 0, and the host's command (Move Lines) keeps the key.
    */
   static int keyboardStep(int key, int modifiers, int overloads, boolean nativeAssistActive) {
      if (overloads < 2 || nativeAssistActive || modifiers != SWT.ALT) return 0;
      return key == SWT.ARROW_UP ? -1 : key == SWT.ARROW_DOWN ? 1 : 0;
   }

   void hide() {
      info = null;
      if (shell != null && !shell.isDisposed()) shell.setVisible(false);
   }

   void dispose() {
      info = null;
      if (shell != null && !shell.isDisposed()) shell.dispose();
      shell = null;
   }

   private void create() {
      shell = new Shell(parent, SWT.TOOL | SWT.ON_TOP | SWT.NO_FOCUS | SWT.NO_TRIM);
      shell.setLayout(new FillLayout());
      var display = shell.getDisplay();
      shell.setBackground(display.getSystemColor(SWT.COLOR_INFO_BACKGROUND));
      canvas = new Canvas(shell, SWT.NO_FOCUS | SWT.DOUBLE_BUFFERED);
      canvas.setBackground(display.getSystemColor(SWT.COLOR_INFO_BACKGROUND));
      canvas.setForeground(display.getSystemColor(SWT.COLOR_INFO_FOREGROUND));
      layout = new TextLayout(display);
      layout.setFont(parent.getFont());
      FontData[] fonts = parent.getFont().getFontData();
      for (FontData font : fonts) font.setStyle(font.getStyle() | SWT.BOLD);
      bold = new Font(display, fonts);
      canvas.addListener(SWT.Paint, e -> {
         e.gc.setForeground(canvas.getForeground());
         layout.draw(e.gc, PAD, PAD - 1);
         Rectangle size = canvas.getClientArea();
         e.gc.setForeground(display.getSystemColor(SWT.COLOR_WIDGET_NORMAL_SHADOW));
         e.gc.drawRectangle(0, 0, size.width - 1, size.height - 1);
      });
      canvas.addListener(SWT.MouseDown, e -> {
         if (info == null || info.overloads().size() < 2) return;
         int end = format(info, overload).counterEnd();
         int counterRight = layout.getBounds(0, Math.max(0, end - 1)).width + PAD;
         if (e.x > counterRight) return;
         step(e.x < counterRight / 2 ? -1 : 1);
      });
      canvas.setToolTipText("Click ‹ or ›, or press " + ("cocoa".equals(SWT.getPlatform()) ? "⌥↑ / ⌥↓" : "Alt+Up / Alt+Down") + ", to switch overloads");
      shell.addDisposeListener(e -> { layout.dispose(); bold.dispose(); });
   }

   private void render() {
      Content content = format(info, overload);
      layout.setText(content.text());
      layout.setStyle(null, 0, Math.max(0, content.text().length() - 1));
      if (content.activeStart() >= 0 && content.activeEnd() > content.activeStart())
         layout.setStyle(new TextStyle(bold, null, null), content.activeStart(), content.activeEnd() - 1);
      Rectangle bounds = layout.getBounds();
      Point size = new Point(bounds.width + 2 * PAD, bounds.height + 2 * PAD - 2);
      Monitor monitor = parent.getMonitor();
      for (Monitor candidate : parent.getDisplay().getMonitors()) if (candidate.getBounds().contains(anchor)) monitor = candidate;
      Rectangle area = monitor.getClientArea();
      int y = anchor.y - size.y - 2 >= area.y ? anchor.y - size.y - 2 : anchor.y + lineHeight + 2;
      int x = Math.max(area.x, Math.min(anchor.x, area.x + area.width - size.x));
      shell.setBounds(x, y, Math.min(size.x, area.width), size.y);
      canvas.redraw();
      if (!shell.isVisible()) shell.setVisible(true);
   }
}
