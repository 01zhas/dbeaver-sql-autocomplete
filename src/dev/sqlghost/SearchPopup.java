package dev.sqlghost;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.eclipse.core.commands.Command;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.preference.IPreferenceNode;
import org.eclipse.jface.preference.PreferenceManager;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.KeyAdapter;
import org.eclipse.swt.events.KeyEvent;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableColumn;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IEditorReference;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.commands.ICommandService;
import org.eclipse.ui.dialogs.PreferencesUtil;
import org.eclipse.ui.handlers.IHandlerService;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.keys.IBindingService;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseFolder;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.runtime.DefaultProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.navigator.actions.NavigatorHandlerObjectOpen;

/** The popup: a text field over a result table. Searching is an in-memory scan, so it runs on the UI thread. */
final class SearchPopup {
   private static final int ROWS = 60;
   private static SearchPopup current;

   private final Shell shell;
   private final Text input;
   private final Table table;
   private final Label status;
   private final IWorkbenchWindow window;
   private final List<SearchItem> live;
   private final Map<String, IEditorReference> editors;
   private List<SearchIndex.Hit> hits = List.of();
   private boolean closing;
   private final org.jkiss.dbeaver.ui.editors.sql.SQLEditor sql;
   private final String datasource, schema;
   private final org.jkiss.dbeaver.model.DBPDataSourceContainer container;
   private SearchTabs tabs;
   private final Map<String, org.eclipse.swt.graphics.Image> icons = new HashMap<>();
   private org.eclipse.swt.graphics.Font bold;
   private final List<org.eclipse.swt.graphics.Color> ownColors = new ArrayList<>();
   private org.eclipse.swt.graphics.Color accent, dimColor, fgColor, bgColor, lineColor;
   private List<SearchItem> liveResult = List.of();
   private String liveQuery = "";
   private boolean liveRunning;
   private int liveTick;
   private final Map<String, org.eclipse.jface.text.templates.Template> templates = new HashMap<>();
   private String lastQuery;
   private int generation;

   private void addTemplates() {
      var source = sql.getDataSourceContainer();
      var driver = source == null ? null : source.getDriver();
      var contexts = new java.util.HashSet<String>();
      contexts.add(org.jkiss.dbeaver.ui.editors.sql.templates.SQLContextTypeBase.ID_SQL);
      if (driver != null) {
         contexts.add(org.jkiss.dbeaver.ui.editors.sql.templates.SQLContextTypeDriver.getTypeId(driver));
         contexts.add(org.jkiss.dbeaver.ui.editors.sql.templates.SQLContextTypeProvider.getTypeId(driver.getProviderDescriptor().getId()));
      }
      for (var t : sql.getTemplatesPage().getTemplateStore().getTemplates()) {
         if (!contexts.contains(t.getContextTypeId())) continue;
         String key = t.getContextTypeId() + "/" + t.getName();
         if (templates.putIfAbsent(key, t) == null)
            live.add(new SearchItem(SearchItem.Kind.TEMPLATE, t.getName(), t.getDescription(), key));
      }
   }

   static boolean isOpen() {
      return current != null;
   }

   static void open() {
      if (current != null) return;
      IWorkbenchWindow win = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
      if (win == null || win.getShell() == null) return;
      SearchDbIndexer.refreshConnected();
      current = new SearchPopup(win);
   }

   private SearchPopup(IWorkbenchWindow win) {
      this.window = win;
      // Live sources are read before the popup takes the focus: command handlers depend on the active part.
      this.editors = new HashMap<>();
      this.live = collectLive(win, editors);
      var part = win.getActivePage() == null ? null : win.getActivePage().getActiveEditor();
      sql = part instanceof org.jkiss.dbeaver.ui.editors.sql.SQLEditor editor ? editor : null;
      org.jkiss.dbeaver.model.DBPDataSourceContainer active = sql == null ? null : sql.getDataSourceContainer();
      try {
         if (active == null && part != null && part.getEditorInput() instanceof org.jkiss.dbeaver.ui.editors.IDatabaseEditorInput di && di.getNavigatorNode() != null)
            active = di.getNavigatorNode().getDataSourceContainer();
      } catch (RuntimeException | LinkageError ignored) {
         // not an object editor
      }
      container = active;
      datasource = active == null ? null : active.getId();
      schema = sql == null ? "" : HistoryCapture.activeSchema(sql.getExecutionContext());
      if (sql != null) {
         try { addTemplates(); }
         catch (RuntimeException | LinkageError unavailable) {
            System.getLogger("SQL Ghost").log(System.Logger.Level.WARNING, "SQL template registry unavailable");
         }
      }
      Shell parent = win.getShell();
      shell = new Shell(parent, SWT.NO_TRIM | SWT.ON_TOP);
      Display d = shell.getDisplay();
      boolean dark = false;
      try { dark = org.jkiss.dbeaver.ui.UIStyles.isDarkTheme(); } catch (RuntimeException | LinkageError ignored) { /* light palette */ }
      ownColors.add(bgColor = dark ? new org.eclipse.swt.graphics.Color(43, 45, 48) : new org.eclipse.swt.graphics.Color(255, 255, 255));
      ownColors.add(fgColor = dark ? new org.eclipse.swt.graphics.Color(223, 225, 229) : new org.eclipse.swt.graphics.Color(30, 31, 34));
      ownColors.add(accent = dark ? new org.eclipse.swt.graphics.Color(84, 150, 240) : new org.eclipse.swt.graphics.Color(35, 112, 214));
      ownColors.add(dimColor = blend(fgColor, bgColor, 0.55f));
      ownColors.add(lineColor = blend(fgColor, bgColor, 0.18f));
      shell.setBackground(lineColor);
      GridLayout outer = new GridLayout(1, false);
      outer.marginWidth = outer.marginHeight = 1;
      shell.setLayout(outer);
      Composite body = new Composite(shell, SWT.NONE);
      body.setBackground(bgColor);
      body.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
      GridLayout gl = new GridLayout(1, false);
      gl.marginWidth = 12;
      gl.marginTop = 10;
      gl.marginBottom = 6;
      gl.verticalSpacing = 6;
      body.setLayout(gl);
      input = new Text(body, SWT.SEARCH | SWT.ICON_SEARCH);
      input.setMessage("Search everywhere   (: templates  @ database  / files  > commands  ? settings)");
      var big = org.eclipse.jface.resource.JFaceResources.getFontRegistry().defaultFontDescriptor().increaseHeight(2).createFont(d);
      input.setFont(big);
      input.addListener(SWT.Dispose, e -> big.dispose());
      input.setBackground(bgColor);
      input.setForeground(fgColor);
      GridData ig = new GridData(SWT.FILL, SWT.CENTER, true, false);
      ig.heightHint = input.computeSize(SWT.DEFAULT, SWT.DEFAULT).y + 6;
      input.setLayoutData(ig);
      tabs = new SearchTabs(body, bgColor, fgColor, dimColor, accent, lineColor);
      tabs.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
      tabs.modes(container != null,
            "Active connection only (Alt+6)" + (container == null ? ": no connection in the current editor" : ": " + container.getName()),
            "Ask the database too, including the DDL of the active schema's tables (Alt+7; up to 200 objects, 20 s)");
      tabs.onChange(() -> { search(); input.setFocus(); });
      table = new Table(body, SWT.SINGLE | SWT.FULL_SELECTION | SWT.V_SCROLL);
      table.setBackground(bgColor);
      table.setForeground(fgColor);
      GridData td = new GridData(SWT.FILL, SWT.FILL, true, true);
      td.heightHint = table.getItemHeight() * 14;
      table.setLayoutData(td);
      table.setHeaderVisible(false);
      table.setLinesVisible(false);
      new TableColumn(table, SWT.NONE);
      new TableColumn(table, SWT.NONE);
      new TableColumn(table, SWT.RIGHT);
      table.addListener(SWT.MeasureItem, e -> e.height = Math.max(e.height, 26));
      table.addListener(SWT.EraseItem, this::eraseRow);
      table.addListener(SWT.PaintItem, this::paintCell);
      table.addListener(SWT.Dispose, e -> { icons.values().forEach(org.eclipse.swt.graphics.Image::dispose); if (bold != null) bold.dispose(); });
      status = new Label(body, SWT.NONE);
      status.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
      status.setBackground(bgColor);
      status.setForeground(dimColor);

      Rectangle pb = parent.getBounds();
      int w = Math.min(820, Math.max(520, pb.width - 80));
      shell.setSize(w, 470);
      shell.setLocation(pb.x + (pb.width - w) / 2, pb.y + Math.min(120, pb.height / 6));
      table.addListener(SWT.Resize, e -> {
         int tw = table.getClientArea().width;
         table.getColumn(0).setWidth(tw * 40 / 100);
         table.getColumn(1).setWidth(tw * 44 / 100);
         table.getColumn(2).setWidth(tw - table.getColumn(0).getWidth() - table.getColumn(1).getWidth());
      });
      shell.layout(true, true);
      table.notifyListeners(SWT.Resize, new org.eclipse.swt.widgets.Event());
      input.addListener(SWT.Modify, e -> scheduleSearch());
      input.addKeyListener(new KeyAdapter() {
         @Override
         public void keyPressed(KeyEvent e) {
            int n = table.getItemCount(), i = table.getSelectionIndex();
            if ((e.stateMask & SWT.ALT) != 0 && e.keyCode >= '0' && e.keyCode <= '7') {
               tabs.press(e.keyCode - '0');
               e.doit = false;
               return;
            }
            switch (e.keyCode) {
               case SWT.ARROW_DOWN -> { select(Math.min(n - 1, i + 1)); e.doit = false; }
               case SWT.ARROW_UP -> { select(Math.max(0, i - 1)); e.doit = false; }
               case SWT.PAGE_DOWN -> { select(Math.min(n - 1, i + 10)); e.doit = false; }
               case SWT.PAGE_UP -> { select(Math.max(0, i - 10)); e.doit = false; }
               case SWT.CR, SWT.KEYPAD_CR -> { activate(); e.doit = false; }
               case SWT.ESC -> { close(); e.doit = false; }
               default -> { }
            }
         }
      });
      table.addListener(SWT.DefaultSelection, e -> activate());
      table.addListener(SWT.MouseUp, e -> { if (table.getItem(new Point(e.x, e.y)) != null) activate(); });
      shell.addListener(SWT.Deactivate, e -> d.asyncExec(() -> { if (!shell.isDisposed() && shell.getDisplay().getActiveShell() != shell) close(); }));
      shell.addListener(SWT.Dispose, e -> { current = null; ownColors.forEach(org.eclipse.swt.graphics.Color::dispose); });
      shell.open();
      // the theme styles widgets when the shell opens: put the popup's own palette back afterwards
      d.asyncExec(() -> {
         if (shell.isDisposed()) return;
         for (var c : new org.eclipse.swt.widgets.Control[] {body, table, status, input, tabs}) { c.setBackground(bgColor); c.setForeground(fgColor); }
         status.setForeground(dimColor);
         shell.setBackground(lineColor);
         shell.redraw();
      });
      input.setFocus();
      search();
   }

   private void scheduleSearch() {
      int tick = ++generation;
      shell.getDisplay().timerExec(40, () -> { if (!shell.isDisposed() && tick == generation) search(); });
   }


   private static org.eclipse.swt.graphics.Color blend(org.eclipse.swt.graphics.Color a, org.eclipse.swt.graphics.Color b, float t) {
      return new org.eclipse.swt.graphics.Color((int) (a.getRed() * t + b.getRed() * (1 - t)), (int) (a.getGreen() * t + b.getGreen() * (1 - t)),
            (int) (a.getBlue() * t + b.getBlue() * (1 - t)));
   }

   private void eraseRow(org.eclipse.swt.widgets.Event e) {
      boolean sel = (e.detail & SWT.SELECTED) != 0;
      e.detail &= ~(SWT.SELECTED | SWT.HOT | SWT.FOCUSED | SWT.FOREGROUND | SWT.BACKGROUND);
      var gc = e.gc;
      var cb = ((TableItem) e.item).getBounds(e.index);
      org.eclipse.swt.graphics.Color rowColor = sel ? blend(accent, bgColor, 0.22f) : bgColor;
      gc.setBackground(rowColor);
      gc.fillRectangle(0, cb.y - 2, table.getClientArea().width, table.getItemHeight() + 4);
      if (sel) rowColor.dispose();
   }

   private void paintCell(org.eclipse.swt.widgets.Event e) {
      var gc = e.gc;
      var item = (TableItem) e.item;
      int row = table.indexOf(item);
      if (row < 0 || row >= hits.size()) return;
      SearchItem it = hits.get(row).item();
      var cb = item.getBounds(e.index);
      gc.setClipping(cb);
      gc.setAntialias(SWT.ON);
      int y = cb.y + (cb.height - gc.getFontMetrics().getHeight()) / 2;
      switch (e.index) {
         case 0 -> {
            var img = badge(it);
            gc.drawImage(img, cb.x + 4, cb.y + (cb.height - img.getBounds().height) / 2);
            drawMatched(gc, it.name(), cb.x + 30, y);
         }
         case 1 -> {
            gc.setForeground(dimColor);
            gc.drawText(it.detail(), cb.x + 4, y, true);
         }
         default -> {
            String t = it.kind() == SearchItem.Kind.OBJECT && SearchLive.isLive(it) ? "Database (live)" : it.kind().label;
            gc.setForeground(dimColor);
            gc.drawText(t, cb.x + cb.width - 8 - gc.textExtent(t).x, y, true);
         }
      }
      gc.setClipping((org.eclipse.swt.graphics.Rectangle) null);
   }

   /** The name with the typed text in bold accent colour: a contiguous match if there is one, else the letters in order. */
   private void drawMatched(org.eclipse.swt.graphics.GC gc, String name, int x, int y) {
      String q = lastQuery.strip();
      if (!q.isEmpty() && hasKindPrefix(q)) q = q.substring(1).strip();
      if (q.startsWith("@")) q = q.substring(1);
      q = q.toLowerCase(java.util.Locale.ROOT);
      boolean[] on = new boolean[name.length()];
      String low = name.toLowerCase(java.util.Locale.ROOT);
      int at = q.isEmpty() ? -1 : low.indexOf(q);
      if (at >= 0) java.util.Arrays.fill(on, at, at + q.length(), true);
      else if (!q.isEmpty() && q.length() <= 40) {
         int qi = 0;
         for (int i = 0; i < low.length() && qi < q.length(); i++) if (low.charAt(i) == q.charAt(qi)) { on[i] = true; qi++; }
         if (qi < q.length()) java.util.Arrays.fill(on, false);
      }
      if (bold == null) {
         var fd = gc.getFont().getFontData();
         for (var f : fd) f.setStyle(SWT.BOLD);
         bold = new org.eclipse.swt.graphics.Font(gc.getDevice(), fd);
      }
      var normal = gc.getFont();
      int i = 0;
      while (i < name.length()) {
         int j = i;
         while (j < name.length() && on[j] == on[i]) j++;
         String seg = name.substring(i, j);
         gc.setFont(on[i] ? bold : normal);
         gc.setForeground(on[i] ? accent : fgColor);
         gc.drawText(seg, x, y, true);
         x += gc.textExtent(seg).x;
         i = j;
      }
      gc.setFont(normal);
   }

   /** A small coloured letter badge per kind of entry. */
   private org.eclipse.swt.graphics.Image badge(SearchItem it) {
      String first = it.detail().isEmpty() ? "" : it.detail().split("[ ·]")[0];
      String letter;
      int rgb;
      switch (it.kind()) {
         case OBJECT -> {
            String d = it.detail();
            if (first.equals("View") || d.contains(" View ")) { letter = "V"; rgb = 0x2A9D8F; }
            else if (first.equals("Column") || d.contains(" Column ")) { letter = "C"; rgb = 0x5B9A3C; }
            else if (first.equals("Procedure") || first.equals("Function") || first.equals("Routine") || d.contains(" Function ") || d.contains(" Procedure ")) { letter = "ƒ"; rgb = 0xD9822B; }
            else { letter = "T"; rgb = 0x3B82C4; }
         }
         case SCRIPT -> { letter = "S"; rgb = 0x7C6BC4; }
         case EDITOR -> { letter = "F"; rgb = 0x6B7C93; }
         case TEXT -> { letter = "#"; rgb = 0xB0892B; }
         case COMMAND -> { letter = ">"; rgb = 0x8A8F98; }
         case SETTING -> { letter = "⚙"; rgb = 0x8A8F98; }
         default -> { letter = ":"; rgb = 0xC25B8B; }
      }
      return icons.computeIfAbsent(letter + rgb, k -> {
         var d = shell.getDisplay();
         var img = new org.eclipse.swt.graphics.Image(d, 20, 20);
         var gc = new org.eclipse.swt.graphics.GC(img);
         gc.setAntialias(SWT.ON);
         gc.setBackground(bgColor);
         gc.fillRectangle(0, 0, 20, 20);
         var c = new org.eclipse.swt.graphics.Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255);
         gc.setBackground(c);
         gc.fillRoundRectangle(1, 1, 18, 18, 6, 6);
         gc.setForeground(d.getSystemColor(SWT.COLOR_WHITE));
         var f = gc.getFont().getFontData();
         for (var fd : f) { fd.setStyle(SWT.BOLD); fd.setHeight(Math.max(7, fd.getHeight() - 1)); }
         var font = new org.eclipse.swt.graphics.Font(d, f);
         gc.setFont(font);
         var ext = gc.textExtent(letter);
         gc.drawText(letter, 1 + (18 - ext.x) / 2, 1 + (18 - ext.y) / 2, true);
         font.dispose();
         c.dispose();
         gc.dispose();
         return img;
      });
   }

   private SearchIndex.Filter filter() {
      java.util.Set<String> groups = new java.util.HashSet<>();
      if (!tabs.group().isEmpty()) groups.add(tabs.group());
      return new SearchIndex.Filter(groups, tabs.active());
   }

   private static boolean hasKindPrefix(String q) {
      if (q.isEmpty()) return false;
      for (SearchItem.Kind k : SearchItem.Kind.values()) if (k.prefix == q.charAt(0)) return true;
      return false;
   }

   private void search() {
      long t = System.nanoTime();
      lastQuery = input.getText();
      String raw = lastQuery.strip();
      var filter = filter();
      List<SearchIndex.Hit> found = new ArrayList<>(SearchState.INDEX.search(lastQuery, ROWS, SearchState.RECENTS.ranks(), live, datasource, schema, filter));
      boolean textOnly = raw.startsWith("#");
      String plain = textOnly ? raw.substring(1).strip() : raw;
      boolean prefixed = hasKindPrefix(raw) && !textOnly;
      boolean wantsOpen = filter.groups().isEmpty() || filter.groups().contains("open");
      if ((textOnly || !prefixed) && wantsOpen && plain.length() >= 2) {
         for (var item : textHits(plain)) found.add(new SearchIndex.Hit(item, 1));
      }
      int objectHits = (int) found.stream().filter(h -> h.item().kind() == SearchItem.Kind.OBJECT).count();
      boolean dbAllowed = filter.groups().isEmpty() || filter.groups().contains("objects") || filter.groups().contains("code");
      boolean askDb = container != null && !textOnly && dbAllowed && (!prefixed || raw.startsWith("@")) && plain.replaceFirst("^@", "").strip().length() >= 3;
      String dbQuery = plain.startsWith("@") ? plain.substring(1).strip() : plain;
      if (askDb && (objectHits < 3 || tabs.live())) {
         if (liveKey(dbQuery).equals(liveQuery)) {
            java.util.Set<String> have = new java.util.HashSet<>();
            for (var h : found) have.add(h.item().name().toLowerCase(java.util.Locale.ROOT) + '|' + h.item().detail().split(" ")[0]);
            for (var item : liveResult) {
               boolean byCode = item.detail().contains(" contains \"");
               if (!filter.groups().isEmpty() && !filter.groups().contains(byCode ? "code" : "objects")) continue;
               boolean saved = false; // the same routine or view already found from its saved code words
               for (var h : found) {
                  String d = h.item().detail();
                  if (d.startsWith(item.name() + "(") || d.startsWith(item.name() + " ·")) { saved = true; break; }
               }
               if (saved) continue;
               if (have.add(item.name().toLowerCase(java.util.Locale.ROOT) + '|' + item.detail().split(" ")[0])) found.add(new SearchIndex.Hit(item, 2));
            }
         } else {
            startLive(dbQuery);
         }
      }
      hits = found;
      table.setRedraw(false);
      table.removeAll();
      for (var h : hits) {
         SearchItem it = h.item();
         TableItem ti = new TableItem(table, SWT.NONE);
         ti.setText(new String[] {it.name(), it.detail(), it.kind() == SearchItem.Kind.OBJECT && SearchLive.isLive(it) ? "Database (live)" : it.kind().label});
      }
      table.setRedraw(true);
      select(0);
      long ms = (System.nanoTime() - t) / 1_000_000;
      int total = SearchState.INDEX.size() + live.size();
      String base = input.getText().isBlank() && hits.isEmpty()
            ? "Type to search · " + total + " names indexed · recent picks appear here"
            : hits.size() + " shown of " + total + " names · " + ms + " ms · Enter open · Esc close";
      status.setText(liveRunning ? base + " · asking the database…" : liveNote.isEmpty() || !liveKey(dbQuery).equals(liveQuery) ? base : base + " · " + liveNote);
   }

   /** Case-insensitive text search inside the open text editors (first lines only; large files skipped). */
   private List<SearchItem> textHits(String q) {
      List<SearchItem> out = new ArrayList<>();
      String needle = q.toLowerCase(java.util.Locale.ROOT);
      for (var e : editors.entrySet()) {
         if (out.size() >= 20) break;
         try {
            var part = e.getValue().getEditor(false);
            if (!(part instanceof org.eclipse.ui.texteditor.ITextEditor te) || te.getDocumentProvider() == null) continue;
            var doc = te.getDocumentProvider().getDocument(te.getEditorInput());
            if (doc == null || doc.getLength() > 2_000_000) continue;
            String lower = doc.get().toLowerCase(java.util.Locale.ROOT);
            int from = 0, perFile = 0;
            while (perFile < 6 && out.size() < 20) {
               int at = lower.indexOf(needle, from);
               if (at < 0) break;
               int line = doc.getLineOfOffset(at);
               String text = doc.get(doc.getLineOffset(line), doc.getLineLength(line)).strip();
               if (text.length() > 140) text = text.substring(0, 140) + "…";
               out.add(new SearchItem(SearchItem.Kind.TEXT, text, e.getValue().getTitle() + " : line " + (line + 1), e.getKey() + '\t' + at + '\t' + q.length()));
               perFile++;
               from = doc.getLineOffset(line) + doc.getLineLength(line);
            }
         } catch (Exception | LinkageError ignored) {
            // an editor that cannot be read is skipped
         }
      }
      return out;
   }

   /** One debounced background query of the active connection's metadata; the answer re-runs the search. */
   private String liveKey(String q) {
      return q + (tabs.live() ? "\tddl" : "");
   }

   private Job liveJob;
   private String liveNote = "";

   private void startLive(String q) {
      int tick = ++liveTick;
      liveRunning = true;
      if (liveJob != null) liveJob.cancel();
      boolean ddl = tabs.live();
      String key = liveKey(q);
      shell.getDisplay().timerExec(500, () -> {
         if (shell.isDisposed() || tick != liveTick) return;
         Job job = new Job("Search Everywhere: ask the database") {
            @Override
            protected IStatus run(IProgressMonitor monitor) {
               String[] note = {""};
               List<SearchItem> res = SearchLive.search(container, q, ddl, note, monitor);
               Display.getDefault().asyncExec(() -> {
                  if (shell.isDisposed() || tick != liveTick) return;
                  liveRunning = false;
                  liveQuery = key;
                  liveResult = res;
                  liveNote = note[0];
                  search();
               });
               return Status.OK_STATUS;
            }
         };
         job.setSystem(true);
         job.setPriority(Job.DECORATE);
         liveJob = job;
         job.schedule();
      });
   }

   private void select(int i) {
      if (i < 0 || i >= table.getItemCount()) return;
      table.setSelection(i);
      table.showSelection();
   }

   private void activate() {
      if (!input.getText().equals(lastQuery)) search();
      int i = table.getSelectionIndex();
      if (i < 0 || i >= hits.size()) return;
      SearchItem item = hits.get(i).item();
      close();
      if (item.kind() != SearchItem.Kind.EDITOR && item.kind() != SearchItem.Kind.TEXT) {
         SearchState.RECENTS.used(item);
         SearchState.STATS.picked(item.id());
         Job.createSystem("Search Everywhere: save recents", (IProgressMonitor m) -> SearchState.saveRecents()).schedule();
      }
      // Run after the popup is gone so focus has returned to the previous part.
      Display.getDefault().asyncExec(() -> run(item));
   }

   private void run(SearchItem item) {
      try {
         switch (item.kind()) {
            case TEMPLATE -> {
               if (sql == null || window.getActivePage().getActiveEditor() != sql
                     || !java.util.Objects.equals(datasource, sql.getDataSourceContainer() == null ? null : sql.getDataSourceContainer().getId())) return;
               var viewer = sql.getTextViewer();
               if (viewer == null || !viewer.isEditable() || viewer.getTextWidget().isDisposed()
                     || !viewer.getTextWidget().getEditable() || viewer.getTextWidget().getBlockSelection()) return;
               sql.setFocus();
               sql.getTemplatesPage().insertTemplate(templates.get(item.key()), viewer.getDocument());
            }
            case EDITOR -> { var ref = editors.get(item.key()); if (ref != null) window.getActivePage().activate(ref.getEditor(true)); }
            case SCRIPT -> {
               var f = SearchScriptIndexer.file(item.key());
               if (f != null) IDE.openEditor(window.getActivePage(), f); // the ordinary SQL editor window of that script
               else { SearchState.INDEX.removeKey(item.key()); gone(item); }
            }
            case COMMAND -> window.getService(IHandlerService.class).executeCommand(item.key(), null);
            case SETTING -> PreferencesUtil.createPreferenceDialogOn(window.getShell(), item.key(), null, null).open();
            case TEXT -> openText(item);
            case OBJECT -> { if (SearchLive.isLive(item)) openLive(item); else openObject(item); }
         }
      } catch (Exception e) {
         org.jkiss.dbeaver.ui.UIUtils.showMessageBox(window.getShell(), "Search Everywhere",
               "Cannot open \"" + item.name() + "\": " + e.getMessage(), org.eclipse.swt.SWT.ICON_WARNING);
      }
   }

   private void openText(SearchItem item) throws Exception {
      String[] p = item.key().split("\t");
      var ref = editors.get(p[0]);
      if (ref == null) return;
      var part = ref.getEditor(true);
      window.getActivePage().activate(part);
      if (part instanceof org.eclipse.ui.texteditor.ITextEditor te) te.selectAndReveal(Integer.parseInt(p[1]), Integer.parseInt(p[2]));
   }

   /** A hit that came straight from the database: resolve the object through the connection's tree, then open it natively. */
   private void openLive(SearchItem item) {
      Job job = new Job("Open " + item.name()) {
         @Override
         protected IStatus run(IProgressMonitor monitor) {
            try {
               DBNDatabaseNode node = SearchLive.resolve(container, item.key(), new DefaultProgressMonitor(monitor));
               Display.getDefault().asyncExec(() -> {
                  if (node == null) org.jkiss.dbeaver.ui.UIUtils.showMessageBox(window.getShell(), "Search Everywhere",
                        "\"" + item.name() + "\" was found in the database but could not be located in the navigator.", SWT.ICON_INFORMATION);
                  else NavigatorHandlerObjectOpen.openEntityEditor(node, null, window);
               });
            } catch (Exception e) {
               return Status.warning("Search Everywhere: cannot open " + item.name(), e);
            }
            return Status.OK_STATUS;
         }
      };
      job.setUser(true);
      job.schedule();
   }

   /** Resolving a stored node URI can load metadata (user asked for it), so it runs as a job, not on the UI thread. */
   private void openObject(SearchItem item) {
      Job job = new Job("Open " + item.name()) {
         @Override
         protected IStatus run(IProgressMonitor monitor) {
            try {
               DBNNode node = item.key().startsWith("used\t") ? null
                     : DBWorkbench.getPlatform().getNavigatorModel().getNodeByPath(new DefaultProgressMonitor(monitor), SearchCode.objectUri(item.key()));
               if (node instanceof DBNDatabaseNode dn && isInsideEntity(dn)) { // a column etc.: open its table
                  DBNNode up = dn;
                  while (up instanceof DBNDatabaseNode u && !(u.getObject() instanceof DBSEntity)) up = u.getParentNode();
                  if (up != null) node = up;
               }
               final DBNNode target = node;
               if (target == null) {
                  // Stale (dropped or renamed since it was saved) or never loaded: forget it so it is not offered again.
                  if (item.key().startsWith("used\t")) {
                     Display.getDefault().asyncExec(() -> org.jkiss.dbeaver.ui.UIUtils.showMessageBox(window.getShell(), "Search Everywhere",
                           "\"" + item.name() + "\" was used in a query but is not loaded in the navigator yet. Expand its schema once.", SWT.ICON_INFORMATION));
                  } else {
                     String src = SearchState.INDEX.removeKey(item.key());
                     if (src != null && src.startsWith("code:")) SearchCode.drop(src.substring(5), SearchCode.objectUri(item.key()));
                     SearchDbIndexer.forgot(src);
                     Display.getDefault().asyncExec(() -> gone(item));
                  }
               } else {
                  Display.getDefault().asyncExec(() -> NavigatorHandlerObjectOpen.openEntityEditor(target, null, window));
               }
            } catch (Exception e) {
               return Status.warning("Search Everywhere: cannot open " + item.name(), e);
            }
            return Status.OK_STATUS;
         }
      };
      job.setUser(true);
      job.schedule();
   }

   private void gone(SearchItem item) {
      org.jkiss.dbeaver.ui.UIUtils.showMessageBox(window.getShell(), "Search Everywhere",
            "\"" + item.name() + "\" no longer exists (or its connection is unavailable). Removed from the search index.", SWT.ICON_INFORMATION);
   }

   /** A column or other child of a table: open the table instead. */
   private static boolean isInsideEntity(DBNDatabaseNode n) {
      for (DBNNode p = n.getParentNode(); p instanceof DBNDatabaseNode d; p = d.getParentNode()) {
         if (d.getObject() instanceof DBSEntity) return true;
      }
      return false;
   }

   private void close() {
      if (closing) return;
      closing = true;
      if (liveJob != null) liveJob.cancel();
      if (!shell.isDisposed()) shell.dispose();
      current = null;
   }

   // ---- live sources: open editors, commands, settings (small, read at open time) ----

   private static List<SearchItem> collectLive(IWorkbenchWindow win, Map<String, IEditorReference> editors) {
      List<SearchItem> out = new ArrayList<>();
      IWorkbenchPage page = win.getActivePage();
      if (page != null) {
         int n = 0;
         for (IEditorReference r : page.getEditorReferences()) {
            String key = "editor:" + n++;
            editors.put(key, r);
            out.add(new SearchItem(SearchItem.Kind.EDITOR, r.getTitle(), r.getTitleToolTip() == null ? "" : r.getTitleToolTip(), key));
         }
      }
      try {
         ICommandService cs = win.getService(ICommandService.class);
         IBindingService bs = win.getService(IBindingService.class);
         for (Command c : cs.getDefinedCommands()) {
            try {
               if (!c.isDefined() || !c.isHandled()) continue;
               String name = c.getName();
               if (name == null || name.isBlank()) continue;
               String cat = c.getCategory() != null && c.getCategory().isDefined() ? c.getCategory().getName() : "";
               String keys = bs == null ? null : bs.getBestActiveBindingFormattedFor(c.getId());
               out.add(new SearchItem(SearchItem.Kind.COMMAND, name, (cat == null ? "" : cat) + (keys == null ? "" : "   " + keys), c.getId()));
            } catch (Exception ignored) {
               // an undefined command is simply not offered
            }
         }
      } catch (RuntimeException ignored) {
         // commands are optional
      }
      try {
         PreferenceManager pm = PlatformUI.getWorkbench().getPreferenceManager();
         for (IPreferenceNode n : pm.getRootSubNodes()) addPrefs(n, "", out);
      } catch (RuntimeException ignored) {
         // settings are optional
      }
      return out;
   }

   private static void addPrefs(IPreferenceNode n, String path, List<SearchItem> out) {
      String label = n.getLabelText();
      if (label != null && !label.isBlank()) {
         out.add(new SearchItem(SearchItem.Kind.SETTING, label, path.isEmpty() ? "Preferences" : "Preferences › " + path, n.getId()));
      }
      String sub = path.isEmpty() ? label : path + " › " + label;
      for (IPreferenceNode c : n.getSubNodes()) addPrefs(c, sub == null ? "" : sub, out);
   }
}
