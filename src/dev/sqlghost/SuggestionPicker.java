package dev.sqlghost;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.eclipse.jface.dialogs.PopupDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;

/** Compact completion list: icon, name with the typed part in bold, and type or kind on the right; details and examples on demand. */
final class SuggestionPicker extends PopupDialog {
   static final int MIN_WIDTH = 280, MAX_WIDTH = 600, MAX_ROWS = 8;
   private static final int PAD = 6, ICON = 16, GAP = 6, META_GAP = 18;
   private final Point anchor, aboveAnchor;
   private final Consumer<CompletionChoices.Choice> accept;
   private final Runnable onClose;
   private final DBCExecutionContext context;
   private final boolean automatic;
   /**
    * #186: true once the list is on screen and, when it takes the keyboard, active. Rows exist earlier (the add-in fills
    * the list before it opens the shell), but a key sent in between goes to the editor window just before the focus
    * moves away and is dropped (traced: a Return sent between the first rows and the popup's activation never reached SWT).
    */
   private volatile boolean ready;
   private Composite area, side, columnPart;
   private List<CompletionChoices.Choice> choices, visible;
   private Table rows;
   private Text filter;
   private Table details;
   private Table exampleRows;
   private Label status, detailsHeading;
   private Button samples, cancelSamples;
   private Font bold;
   private Color secondary;
   private int stickyWidth;
   private final java.util.Set<Integer> truncated = new java.util.HashSet<>();
   private ColumnInspector.SampleRequest sampleRequest;
   private boolean loading, suspended, navigated, chosen, arrived, stale = true;
   private volatile int selectionRevision;
   private int sampleRevision;
   private ColumnInspector.Info info;

   SuggestionPicker(Shell shell, Point anchor, Point aboveAnchor, List<CompletionChoices.Choice> choices, boolean takeFocus,
         DBCExecutionContext context, Consumer<CompletionChoices.Choice> accept, Runnable onClose) {
      super(shell, SWT.RESIZE, takeFocus, false, false, false, false, null, null);
      this.anchor = anchor; this.aboveAnchor = aboveAnchor; this.choices = choices; this.accept = accept; this.onClose = onClose; this.context = context;
      this.automatic = !takeFocus;
   }

   /** Kind of a candidate, shown as its icon. */
   enum Kind { SCHEMA, TABLE, VIEW, COLUMN, ALIAS, FUNCTION, KEYWORD, HISTORY, TEXT, NUMBER, DATE, BOOLEAN, NULL, LIST,
      ARGUMENT, JOIN, BINARY, JSON, XML, UUID, OTHER }

   /** Display model of one row; {@code matchStart..matchEnd} is the part of {@code name} the user already typed. */
   record Row(String name, String meta, Kind kind, int matchStart, int matchEnd) {}

   static Row row(CompletionChoices.Choice choice, ColumnInspector.Info data, String query) {
      String label = choice.label();
      int separator = choice.function() != null && choice.suffix().isEmpty() ? -1 : label.indexOf("  ·  ");
      String name = separator < 0 ? label : label.substring(0, separator), meta = separator < 0 ? "" : label.substring(separator + 5);
      Kind kind = switch (meta) {
         case "Table" -> Kind.TABLE;
         case "Schema" -> Kind.SCHEMA;
         case "Column" -> Kind.COLUMN;
         case "Alias" -> Kind.ALIAS;
         case "Function" -> Kind.FUNCTION;
         case "SQL", "SQL template", "Template" -> Kind.KEYWORD;
         case "History" -> Kind.HISTORY;
         case "Value" -> valueKind(name);
         case "Compatible argument" -> Kind.ARGUMENT;
         default -> choice.function() != null ? Kind.FUNCTION
            : meta.startsWith("Foreign key") || meta.startsWith("Virtual foreign key") || meta.startsWith("Similar columns") ? Kind.JOIN
            : choice.column() != null ? (choice.column().table() ? Kind.TABLE : Kind.COLUMN) : Kind.OTHER;
      };
      if (choice.column() != null && data != null && choice.column().table()) {
         if (data.typeName().toUpperCase(Locale.ROOT).contains("VIEW")) kind = Kind.VIEW;
         if (!data.typeName().isBlank()) meta = data.typeName().toLowerCase(Locale.ROOT);
      } else if (choice.column() != null && data != null) {
         // #140: the icon is the data type's; keys, index and partition evidence are words beside the type.
         if (!data.typeName().isBlank()) {
            meta = data.typeName();
            kind = typeKind(data.type(), data.typeName(), kind);
         }
         if (data.text().contains("\nPrimary key")) meta += "  ·  PK";
         if (data.text().contains("\nForeign key → ")) meta += "  ·  FK";
         if (ColumnInspector.leadingIndex(data.text())) meta += "  ·  indexed";
         if (data.text().contains("\nPartition key")) meta += "  ·  partition key";
      }
      int start = 0, end = 0;
      String lower = name.toLowerCase(Locale.ROOT);
      if (query != null && !query.isBlank()) {
         int found = lower.indexOf(query.strip().toLowerCase(Locale.ROOT));
         if (found >= 0) { start = found; end = found + query.strip().length(); }
      } else {
         String suffix = choice.suffix();
         for (String whole : List.of(name, name.isEmpty() ? name : name.substring(0, name.length() - 1))) {
            if (!suffix.isEmpty() && whole.length() > suffix.length() && whole.regionMatches(true, whole.length() - suffix.length(), suffix, 0, suffix.length())) {
               end = whole.length() - suffix.length();
               break;
            }
         }
      }
      return new Row(name, meta, kind, start, end);
   }

   /** The kind of a column's data type, from the declared name first (drivers map some types to VARCHAR or OTHER). */
   static Kind typeKind(int type, String typeName, Kind unknown) {
      String name = typeName.toUpperCase(Locale.ROOT);
      if (name.startsWith("_") || name.endsWith("[]") || name.startsWith("ARRAY")) return Kind.LIST;
      if (name.startsWith("JSON")) return Kind.JSON;
      if (name.equals("UUID")) return Kind.UUID;
      if (name.equals("XML")) return Kind.XML;
      if (name.startsWith("BOOL")) return Kind.BOOLEAN;
      if (name.startsWith("DATE") || name.startsWith("TIME") || name.startsWith("INTERVAL")) return Kind.DATE;
      return switch (type) {
         case java.sql.Types.BOOLEAN, java.sql.Types.BIT -> Kind.BOOLEAN;
         case java.sql.Types.TINYINT, java.sql.Types.SMALLINT, java.sql.Types.INTEGER, java.sql.Types.BIGINT, java.sql.Types.REAL,
              java.sql.Types.FLOAT, java.sql.Types.DOUBLE, java.sql.Types.NUMERIC, java.sql.Types.DECIMAL -> Kind.NUMBER;
         case java.sql.Types.CHAR, java.sql.Types.VARCHAR, java.sql.Types.LONGVARCHAR, java.sql.Types.NCHAR, java.sql.Types.NVARCHAR,
              java.sql.Types.LONGNVARCHAR, java.sql.Types.CLOB, java.sql.Types.NCLOB -> Kind.TEXT;
         case java.sql.Types.DATE, java.sql.Types.TIME, java.sql.Types.TIMESTAMP, java.sql.Types.TIME_WITH_TIMEZONE,
              java.sql.Types.TIMESTAMP_WITH_TIMEZONE -> Kind.DATE;
         case java.sql.Types.BINARY, java.sql.Types.VARBINARY, java.sql.Types.LONGVARBINARY, java.sql.Types.BLOB -> Kind.BINARY;
         case java.sql.Types.ARRAY -> Kind.LIST;
         case java.sql.Types.SQLXML -> Kind.XML;
         default -> unknown;
      };
   }

   private static Kind valueKind(String value) {
      String upper = value.toUpperCase(Locale.ROOT);
      if (upper.equals("NULL")) return Kind.NULL;
      if (upper.equals("TRUE") || upper.equals("FALSE")) return Kind.BOOLEAN;
      if (upper.matches("(DATE|TIME|TIMESTAMP|INTERVAL)\\s*'.*") || value.matches("'\\d{4}-\\d{2}-\\d{2}.*'")) return Kind.DATE;
      if (value.contains("', '") || value.matches(".*\\d,\\s*-?\\d.*") || upper.contains(" AND ")) return Kind.LIST;
      if (value.startsWith("'")) return Kind.TEXT;
      return value.matches("-?[\\d.]+(E-?\\d+)?") ? Kind.NUMBER : Kind.TEXT;
   }

   /** Popup width for content: within {@link #MIN_WIDTH}..{@link #MAX_WIDTH} and the screen, never shrinking while open. */
   static int fitWidth(int content, int screen, int previous) {
      int width = Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, content));
      return Math.max(Math.min(width, Math.max(160, screen - 16)), Math.min(previous, Math.max(160, screen - 16)));
   }

   protected Control createDialogArea(Composite parent) {
      area = (Composite) super.createDialogArea(parent);
      GridLayout layout = new GridLayout(2, false);
      layout.marginWidth = 2; layout.marginHeight = 2; layout.horizontalSpacing = 6; layout.verticalSpacing = 2;
      area.setLayout(layout);
      filter = new Text(area, SWT.BORDER | SWT.SEARCH);
      filter.setMessage("Filter suggestions");
      filter.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
      if (automatic) { ((GridData)filter.getLayoutData()).exclude = true; filter.setVisible(false); }
      rows = new Table(area, SWT.SINGLE | SWT.FULL_SELECTION | SWT.V_SCROLL | SWT.NO_SCROLL);
      rows.setData("sqlghost.role", "suggestions");
      rows.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
      // SWT clips owner drawing to the native cell, which can be narrower than a columnless table.
      var rowColumn = new TableColumn(rows, SWT.LEFT);
      rowColumn.setResizable(false);
      rows.addListener(SWT.Resize, e -> fitRowColumn());
      FontData[] fonts = rows.getFont().getFontData();
      for (FontData font : fonts) font.setStyle(font.getStyle() | SWT.BOLD);
      bold = new Font(rows.getDisplay(), fonts);
      rows.addDisposeListener(e -> bold.dispose());
      RGB fg = rows.getForeground().getRGB(), bg = rows.getBackground().getRGB();
      secondary = new Color(rows.getDisplay(), (fg.red * 55 + bg.red * 45) / 100, (fg.green * 55 + bg.green * 45) / 100, (fg.blue * 55 + bg.blue * 45) / 100);
      rows.addListener(SWT.MeasureItem, e -> e.height = Math.max(e.height, ICON + 6));
      rows.addListener(SWT.EraseItem, this::erase);
      rows.addListener(SWT.PaintItem, this::paint);
      rows.addListener(SWT.MouseHover, e -> {
         TableItem item = rows.getItem(new Point(e.x, e.y));
         int index = item == null ? -1 : rows.indexOf(item);
         rows.setToolTipText(index >= 0 && truncated.contains(index) && index < visible.size() ? tooltip(visible.get(index)) : null);
      });
      side = new Composite(area, SWT.NONE); side.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
      GridLayout sideLayout = new GridLayout(3, false); sideLayout.marginWidth = 0; sideLayout.marginHeight = 0; sideLayout.verticalSpacing = 3;
      side.setLayout(sideLayout);
      ((GridData)side.getLayoutData()).exclude = true; side.setVisible(false);
      detailsHeading = heading(side, "Details");
      details = new Table(side, SWT.BORDER | SWT.FULL_SELECTION | SWT.V_SCROLL | SWT.H_SCROLL);
      details.setData("sqlghost.role", "details");
      TableColumn property = new TableColumn(details, SWT.LEFT); property.setWidth(100);
      TableColumn value = new TableColumn(details, SWT.LEFT); value.setWidth(220);
      GridData detailData = new GridData(SWT.FILL, SWT.FILL, true, true, 3, 1); detailData.widthHint = 320; detailData.heightHint = 120; details.setLayoutData(detailData);
      columnPart = new Composite(side, SWT.NONE);
      columnPart.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true, 3, 1));
      GridLayout columnLayout = new GridLayout(3, false); columnLayout.marginWidth = 0; columnLayout.marginHeight = 0; columnLayout.verticalSpacing = 3;
      columnPart.setLayout(columnLayout);
      heading(columnPart, "Example values");
      exampleRows = new Table(columnPart, SWT.BORDER | SWT.FULL_SELECTION | SWT.V_SCROLL | SWT.H_SCROLL);
      exampleRows.setData("sqlghost.role", "examples");
      exampleRows.setLinesVisible(true);
      TableColumn rowNumber = new TableColumn(exampleRows, SWT.RIGHT); rowNumber.setWidth(30);
      TableColumn exampleValue = new TableColumn(exampleRows, SWT.LEFT); exampleValue.setWidth(290);
      GridData examplesData = new GridData(SWT.FILL, SWT.FILL, true, true, 3, 1); examplesData.heightHint = 100; exampleRows.setLayoutData(examplesData);
      samples = new Button(columnPart, SWT.PUSH); samples.setText("Load examples"); samples.setEnabled(false);
      samples.setToolTipText("Read sample values of this column from the database (Shift+Tab)");
      samples.addListener(SWT.Selection, e -> loadSamples());
      cancelSamples = new Button(columnPart, SWT.PUSH); cancelSamples.setText("Cancel"); cancelSamples.setEnabled(false);
      cancelSamples.addListener(SWT.Selection, e -> cancelSample());
      Button refreshDetails = new Button(columnPart, SWT.PUSH);
      refreshDetails.setText("Refresh details");
      refreshDetails.addListener(SWT.Selection, e -> {
         CompletionChoices.Choice selected = selected();
         if (selected != null && selected.column() != null) {
            HistoryCapture.INSPECTOR.clearInfo(context, selected.column());
            showDetails();
         }
      });
      status = new Label(area, SWT.NONE);
      GridData statusData = new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1); statusData.horizontalIndent = PAD; status.setLayoutData(statusData);
      status.setForeground(secondary);
      filter.addModifyListener(e -> { refresh(); preload(); });
      getShell().addListener(automatic ? SWT.Show : SWT.Activate, e -> ready = true);
      filter.addListener(SWT.DefaultSelection, e -> acceptSelection());
      rows.addListener(SWT.DefaultSelection, e -> acceptSelection());
      rows.addListener(SWT.Selection, e -> { navigated = chosen = true; showDetails(); });
      for (Control control : new Control[]{filter, rows}) {
         control.addListener(SWT.Traverse, e -> {
            if (e.detail == SWT.TRAVERSE_TAB_PREVIOUS) e.doit = !loadSamples();
         });
         control.addListener(SWT.KeyDown, e -> {
            if (control == filter && (e.keyCode == SWT.ARROW_UP || e.keyCode == SWT.ARROW_DOWN)) e.doit = !moveSelection(e.keyCode == SWT.ARROW_UP ? -1 : 1);
            else if (e.keyCode == SWT.F5) e.doit = !loadSamples();
            else if (e.keyCode == SWT.F2) { toggleDetails(); e.doit = false; }
         });
      }
      refresh(); preload(); return area;
   }

   private Label heading(Composite parent, String text) {
      Label label = new Label(parent, SWT.NONE); label.setText(text); label.setFont(bold);
      label.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 3, 1));
      return label;
   }

   private void erase(Event e) {
      e.detail &= ~SWT.FOREGROUND;
      if ((e.detail & SWT.SELECTED) == 0) return;
      Rectangle client = rows.getClientArea();
      Color old = e.gc.getBackground();
      e.gc.setBackground(rows.getDisplay().getSystemColor(SWT.COLOR_LIST_SELECTION));
      e.gc.fillRectangle(client.x, e.y, client.width, e.height);
      e.gc.setBackground(old);
      e.detail &= ~(SWT.SELECTED | SWT.BACKGROUND | SWT.HOT);
   }

   private void paint(Event e) {
      int index = rows.indexOf((TableItem) e.item);
      if (visible == null || index < 0 || index >= visible.size()) return;
      CompletionChoices.Choice choice = visible.get(index);
      Row row = row(choice, cachedInfo(choice), filter.getText());
      GC gc = e.gc;
      boolean selected = rows.getSelectionIndex() == index;
      Color text = selected ? rows.getDisplay().getSystemColor(SWT.COLOR_LIST_SELECTION_TEXT) : rows.getForeground();
      Rectangle client = rows.getClientArea();
      int x = client.x + PAD, right = client.x + client.width - PAD, middle = e.y + e.height / 2;
      Image icon = icon(row.kind());
      if (icon != null) { Rectangle size = icon.getBounds(); gc.drawImage(icon, x, middle - size.height / 2); }
      x += ICON + GAP;
      Font regular = rows.getFont();
      gc.setFont(regular);
      // #140: a short name leaves its room to the type and key words, which otherwise keep two fifths of the row.
      String meta = ellipsize(gc, row.meta(), Math.max(0, Math.max((right - x) * 2 / 5, right - x - META_GAP - width(gc, row))));
      int metaWidth = meta.isEmpty() ? 0 : gc.textExtent(meta).x;
      int nameLimit = right - x - (metaWidth == 0 ? 0 : metaWidth + META_GAP);
      String name = row.name();
      gc.setForeground(text);
      boolean cut = width(gc, row) > nameLimit || !meta.equals(row.meta());
      if (width(gc, row) > nameLimit) {
         gc.setFont(regular);
         String shown = ellipsize(gc, name, nameLimit);
         gc.drawText(shown, x, middle - gc.textExtent(shown).y / 2, true);
      } else {
         for (int part = 0; part < 3; part++) {
            int from = part == 0 ? 0 : part == 1 ? row.matchStart() : row.matchEnd();
            int to = part == 0 ? row.matchStart() : part == 1 ? row.matchEnd() : name.length();
            if (from >= to) continue;
            String piece = name.substring(from, to);
            gc.setFont(part == 1 ? bold : regular);
            gc.drawText(piece, x, middle - gc.textExtent(piece).y / 2, true);
            x += gc.textExtent(piece).x;
         }
      }
      if (cut) truncated.add(index); else truncated.remove(index);
      if (!meta.isEmpty()) {
         gc.setFont(regular);
         gc.setForeground(selected ? text : secondary);
         gc.drawText(meta, right - metaWidth, middle - gc.textExtent(meta).y / 2, true);
      }
   }

   private int width(GC gc, Row row) {
      String name = row.name();
      gc.setFont(rows.getFont());
      int width = gc.textExtent(name.substring(0, row.matchStart()) + name.substring(row.matchEnd())).x;
      gc.setFont(bold);
      width += gc.textExtent(name.substring(row.matchStart(), row.matchEnd())).x;
      gc.setFont(rows.getFont());
      return width;
   }

   private static String ellipsize(GC gc, String text, int limit) {
      if (text.isEmpty() || gc.textExtent(text).x <= limit) return text;
      if (limit < gc.textExtent("…").x) return "";
      int low = 0, high = text.length();
      while (low < high) {
         int mid = (low + high + 1) / 2;
         if (gc.textExtent(text.substring(0, mid) + "…").x <= limit) low = mid; else high = mid - 1;
      }
      return low == 0 ? "…" : text.substring(0, low) + "…";
   }

   private String tooltip(CompletionChoices.Choice choice) {
      Row row = row(choice, cachedInfo(choice), null);
      return row.meta().isEmpty() ? row.name() : row.name() + "  —  " + row.meta();
   }

   private static final java.util.Map<Kind, Image> ICONS = new java.util.EnumMap<>(Kind.class);
   private static boolean iconsUnavailable;

   /** DBeaver's own object icons (theme and HiDPI aware); none outside the DBeaver runtime. */
   private static Image icon(Kind kind) {
      if (iconsUnavailable || !org.eclipse.core.runtime.Platform.isRunning()) return null;
      if (ICONS.containsKey(kind)) return ICONS.get(kind);
      Image loaded;
      Kind k = kind;
      {
         try {
            org.jkiss.dbeaver.model.DBPImage image = switch (k) {
               case SCHEMA -> org.jkiss.dbeaver.model.DBIcon.TREE_SCHEMA;
               case TABLE -> org.jkiss.dbeaver.model.DBIcon.TREE_TABLE;
               case VIEW -> org.jkiss.dbeaver.model.DBIcon.TREE_VIEW;
               case COLUMN -> org.jkiss.dbeaver.model.DBIcon.TREE_COLUMN;
               case BINARY -> org.jkiss.dbeaver.model.DBIcon.TYPE_BINARY;
               case JSON -> org.jkiss.dbeaver.model.DBIcon.TYPE_JSON;
               case XML -> org.jkiss.dbeaver.model.DBIcon.TYPE_XML;
               case UUID -> org.jkiss.dbeaver.model.DBIcon.TYPE_UUID;
               case ALIAS -> org.jkiss.dbeaver.model.DBIcon.TREE_TABLE_ALIAS;
               case FUNCTION -> org.jkiss.dbeaver.model.DBIcon.TREE_FUNCTION;
               case KEYWORD -> org.jkiss.dbeaver.ui.UIIcon.SQL_SCRIPT;
               case HISTORY -> org.jkiss.dbeaver.ui.UIIcon.FIND_REPLACE_OPEN_HISTORY;
               case TEXT -> org.jkiss.dbeaver.model.DBIcon.TYPE_STRING;
               case NUMBER -> org.jkiss.dbeaver.model.DBIcon.TYPE_NUMBER;
               case DATE -> org.jkiss.dbeaver.model.DBIcon.TYPE_DATETIME;
               case BOOLEAN -> org.jkiss.dbeaver.model.DBIcon.TYPE_BOOLEAN;
               case NULL -> org.jkiss.dbeaver.model.DBIcon.TYPE_UNKNOWN;
               case LIST -> org.jkiss.dbeaver.model.DBIcon.TYPE_ARRAY;
               case ARGUMENT -> org.jkiss.dbeaver.model.DBIcon.TREE_ARGUMENT;
               case JOIN -> org.jkiss.dbeaver.model.DBIcon.TREE_REFERENCE;
               case OTHER -> org.jkiss.dbeaver.model.DBIcon.TREE_INFO;
            };
            loaded = org.jkiss.dbeaver.ui.DBeaverIcons.getImage(image);
         } catch (Throwable unavailable) {
            iconsUnavailable = true;
            return null;
         }
      }
      ICONS.put(kind, loaded);
      return loaded;
   }

   /** Sizes the list to its rows and content, keeps it beside the caret and on the caret's monitor. */
   private void fit() {
      Shell shell = getShell();
      if (shell == null || shell.isDisposed() || rows.isDisposed()) return;
      int count = visible == null ? 0 : visible.size(), content = 0;
      GC gc = new GC(rows);
      try {
         for (int i = 0; i < Math.min(count, 200); i++) {
            CompletionChoices.Choice choice = visible.get(i);
            Row row = row(choice, cachedInfo(choice), filter.getText());
            int width = width(gc, row) + (row.meta().isEmpty() ? 0 : META_GAP + gc.textExtent(row.meta()).x);
            content = Math.max(content, width);
         }
      } finally { gc.dispose(); }
      int scroll = count > MAX_ROWS && rows.getVerticalBar() != null ? rows.getVerticalBar().getSize().x : 0;
      var bounds = monitor().getClientArea();
      stickyWidth = fitWidth(2 * PAD + ICON + GAP + content + scroll + 4, bounds.width, stickyWidth);
      GridData data = (GridData) rows.getLayoutData();
      int height = rows.getItemHeight() * Math.max(1, Math.min(MAX_ROWS, count));
      if (data.widthHint == stickyWidth && data.heightHint == height) {
         fitRowColumn();
         return;
      }
      data.widthHint = stickyWidth; data.heightHint = height;
      Point size = shell.computeSize(SWT.DEFAULT, SWT.DEFAULT, true);
      Point location = getInitialLocation(size);
      shell.setBounds(new Rectangle(location.x, location.y, size.x, size.y));
      fitRowColumn();
   }

   private void fitRowColumn() {
      int width = rows.getClientArea().width;
      TableColumn column = rows.getColumn(0);
      if (column.getWidth() != width) column.setWidth(width);
   }

   private Monitor monitor() {
      Shell parent = getParentShell();
      for (Monitor monitor : parent.getDisplay().getMonitors()) if (monitor.getBounds().contains(anchor)) return monitor;
      return parent.getMonitor();
   }

   void toggleDetails() {
      boolean show = !side.getVisible();
      ((GridData)side.getLayoutData()).exclude = !show;
      side.setVisible(show);
      if (show) { preloadRevision++; showDetails(); }
      else {
         selectionRevision++;
         examplesRequested = false;
         cancelSample();
         preload();
      }
      relayout();
      updateStatus();
   }
   private void relayout() {
      area.layout(true, true);
      Point size = getShell().computeSize(SWT.DEFAULT, SWT.DEFAULT, true);
      Point location = getInitialLocation(size);
      getShell().setBounds(new Rectangle(location.x, location.y, size.x, size.y));
   }
   /** Example values and their actions apply to columns only. */
   private void showColumnPart(boolean show) {
      if (columnPart.getVisible() == show) return;
      ((GridData)columnPart.getLayoutData()).exclude = !show;
      columnPart.setVisible(show);
      if (side.getVisible()) relayout();
   }
   protected Control getFocusControl() { return filter; }
   protected Point getInitialLocation(Point size) {
      var bounds = monitor().getClientArea();
      int y = anchor.y + size.y > bounds.y + bounds.height && aboveAnchor.y - size.y >= bounds.y
         ? aboveAnchor.y - size.y : anchor.y;
      return new Point(Math.max(bounds.x, Math.min(anchor.x, bounds.x + bounds.width - size.x)),
         Math.max(bounds.y, Math.min(y, bounds.y + bounds.height - size.y)));
   }
   protected Point getInitialSize() {
      fit();
      return getShell().computeSize(SWT.DEFAULT, SWT.DEFAULT, true);
   }
   void update(List<CompletionChoices.Choice> choices, boolean loading) {
      // #168: once the user is stepping through the rows, late results must not move them. Typing resets this.
      if (navigated && !suspended) choices = CompletionChoices.keepOrder(this.choices, choices);
      if (!this.choices.equals(choices) || this.loading != loading || suspended) {
         suspended = false;
         arrived = !CompletionChoices.keepSelection(this.choices, choices, chosen);
         this.choices = choices; this.loading = loading;
         if (rows != null && !rows.isDisposed()) { refresh(); if (!narrowing) preload(); }
      }
   }
   /** #172: the same list for a longer or shorter word, in place: no loading state, no new details for the same row. */
   void narrow(List<CompletionChoices.Choice> rows) {
      navigated = false;
      // A preload already running for these rows goes on; restarting it would ask for the same details again.
      narrowing = rows.stream().limit(PRELOAD_ROWS).map(CompletionChoices.Choice::column)
         .allMatch(ref -> ref == null || preloading.contains(ref) || HistoryCapture.INSPECTOR.cachedInfo(context, ref) != null);
      try { update(rows, false); } finally { narrowing = false; }
   }
   private boolean narrowing;
   private List<ColumnInspector.Ref> preloading = List.of();
   /** The rows on screen, or null while they are stale. */
   List<CompletionChoices.Choice> shown() { return suspended ? null : choices; }
   void suspend() {
      stale = true;
      suspended = true;
      navigated = false;
      selectionRevision++; preloadRevision++;
      cancelSample(); info = null;
      if (samples != null && !samples.isDisposed()) samples.setEnabled(false);
      if (details != null && !details.isDisposed()) setDetails("Updating suggestions…");
      if (status != null && !status.isDisposed()) status.setText("Updating suggestions…");
   }
   boolean ready() { return ready; }
   public boolean close() { ready = false; cancelSample(); selectionRevision++; preloadRevision++; boolean closed = super.close(); if (closed) onClose.run(); return closed; }
   private CompletionChoices.Choice selected() {
      int i = rows.getSelectionIndex(); return visible != null && i >= 0 && i < visible.size() ? visible.get(i) : null;
   }
   private void refresh() {
      CompletionChoices.Choice previous = selected();
      String query = filter.getText().strip().toLowerCase(Locale.ROOT);
      if (query.isEmpty()) visible = choices;
      else {
         // #35: names, identifier fragments, then cached descriptions; no JDBC call per edit.
         var ranked = new java.util.ArrayList<java.util.Map.Entry<Integer, CompletionChoices.Choice>>();
         for (var choice : choices) {
            ColumnInspector.Info data = cachedInfo(choice);
            String label = choice.label(), name = label.split("  ·  ", 2)[0];
            int rank = CompletionChoices.searchRank(query, name, label + (data == null ? "" : " " + data.text()));
            if (rank < 0 && !CompletionChoices.filter(List.of(choice), query).isEmpty()) rank = 1;
            if (rank >= 0) ranked.add(java.util.Map.entry(rank, choice));
         }
         ranked.sort(java.util.Map.Entry.comparingByKey());
         visible = ranked.stream().map(java.util.Map.Entry::getValue).toList();
      }
      rows.setRedraw(false);
      try {
         rows.setItemCount(visible.size());
         for (int i = 0; i < visible.size(); i++) {
            String label = displayLabel(visible.get(i));
            TableItem item = rows.getItem(i);
            if (!label.equals(item.getText())) item.setText(label);
         }
         int index = CompletionChoices.selectionIndex(visible, arrived ? null : previous);
         boolean late = arrived; arrived = false;
         if (!late && previous != null && !visible.contains(previous)) {
            for (int i = 0; i < visible.size(); i++) {
               var candidate = visible.get(i);
               if (candidate.label().equals(previous.label()) && java.util.Objects.equals(candidate.column(), previous.column())
                     && candidate.identifier() == previous.identifier()) { index = i; break; }
            }
         }
         if (index >= 0) { rows.setSelection(index); rows.showSelection(); }
         else rows.deselectAll();
      } finally { rows.setRedraw(true); }
      rows.redraw();
      updateStatus();
      fit();
      if (stale || !sameTarget(previous, selected())) { stale = false; showDetails(); }
   }
   /** Typing changes what a row inserts, not what it names. */
   private static boolean sameTarget(CompletionChoices.Choice a, CompletionChoices.Choice b) {
      return a == b || a != null && b != null && a.label().equals(b.label()) && java.util.Objects.equals(a.column(), b.column())
         && java.util.Objects.equals(a.function(), b.function());
   }
   private void updateStatus() {
      if (status == null || status.isDisposed()) return;
      CompletionChoices.Choice choice = selected();
      boolean column = sampleable(choice, GhostPreferences.STORE.getBoolean(GhostPreferences.SAMPLES));
      status.setText(suspended ? "Updating suggestions…" : loading ? "Loading metadata…" : visible == null || visible.isEmpty() ? "No matching suggestions"
         : side.getVisible() ? (column ? "Shift+Tab examples  ·  F2 hide details" : "F2 hide details")
         : "Enter insert  ·  F2 details" + (column ? "  ·  Shift+Tab examples" : ""));
   }
   private String displayLabel(CompletionChoices.Choice choice) {
      ColumnInspector.Info data = cachedInfo(choice);
      if (data == null || data.typeName().isBlank()) return choice.label();
      Row row = row(choice, data, null);
      return row.name() + "  ·  " + (choice.column().table() ? data.typeName() : row.meta());
   }
   private ColumnInspector.Info cachedInfo(CompletionChoices.Choice choice) {
      var ref = choice.column();
      return ref == null ? null : HistoryCapture.INSPECTOR.cachedInfo(context, ref);
   }
   private boolean examplesRequested;
   private volatile int preloadRevision;
   /** Rows whose type, key and description labels load without a request: the top of the visible list (#7). */
   private static final int PRELOAD_ROWS = 20;

   /**
    * Fills labels for the first visible rows one lookup at a time. It stops while details are open, so the selected
    * row's request waits behind at most the lookup already running, and any refresh or suspension supersedes it.
    */
   private void preload() {
      int revision = ++preloadRevision;
      if (rows == null || rows.isDisposed() || side.getVisible() || visible == null) return;
      String requestedScope = scope();
      List<ColumnInspector.Ref> refs = visible.stream().limit(PRELOAD_ROWS).map(CompletionChoices.Choice::column)
         .filter(java.util.Objects::nonNull).distinct().filter(ref -> HistoryCapture.INSPECTOR.cachedInfo(context, ref) == null).toList();
      preloading = refs;
      var display = rows.getDisplay();
      // One request for the table rows first; whatever it did not fill is read row by row.
      HistoryCapture.INSPECTOR.inspectLabels(context, refs, () -> asyncExec(display, () -> {
         if (rows.isDisposed() || revision != preloadRevision || !java.util.Objects.equals(requestedScope, scope())) return;
         refresh();
         preloadNext(refs.stream().filter(ref -> HistoryCapture.INSPECTOR.cachedInfo(context, ref) == null).toList(), 0, revision, requestedScope);
      }), () -> !rows.isDisposed() && revision == preloadRevision);
   }

   private void preloadNext(List<ColumnInspector.Ref> refs, int index, int revision, String requestedScope) {
      if (index >= refs.size() || rows.isDisposed() || revision != preloadRevision || side.getVisible()) return;
      var display = rows.getDisplay();
      HistoryCapture.INSPECTOR.inspectLabel(context, refs.get(index), result -> asyncExec(display, () -> {
         if (rows.isDisposed() || revision != preloadRevision || !java.util.Objects.equals(requestedScope, scope())) return;
         refresh();
         preloadNext(refs, index + 1, revision, requestedScope);
      }), () -> !rows.isDisposed() && revision == preloadRevision);
   }

   /** A metadata callback may arrive after the workbench disposed the display; there is nothing left to update then. */
   private static void asyncExec(org.eclipse.swt.widgets.Display display, Runnable update) {
      if (!display.isDisposed()) try { display.asyncExec(update); } catch (org.eclipse.swt.SWTException disposed) { }
   }

   private void showDetails() {
      examplesRequested = false;
      cancelSample();
      int revision = ++selectionRevision;
      info = null; samples.setEnabled(false); samples.setText("Load examples");
      exampleRows.removeAll();
      updateStatus();
      CompletionChoices.Choice choice = selected();
      showColumnPart(choice != null && choice.column() != null && !choice.column().table());
      if (choice != null && choice.function() != null) {
         detailsHeading.setText("Function"); setDetails(choice.function().details()); return;
      }
      if (choice == null || choice.column() == null) {
         Row row = choice == null ? null : row(choice, null, null);
         detailsHeading.setText(row == null ? "Details" : kindTitle(row.kind()));
         setDetails(row == null ? "Select a suggestion" : "Name: " + row.name() + (row.meta().isEmpty() ? "" : "\nKind: " + row.meta()));
         return;
      }
      if (!side.getVisible()) return;
      detailsHeading.setText(choice.column().table() ? "Table" : "Column");
      setDetails("Loading column details…");
      var display = details.getDisplay();
      String scope = scope();
      HistoryCapture.INSPECTOR.inspect(context, choice.column(), result -> asyncExec(display, () -> {
         if (details.isDisposed() || revision != selectionRevision) return;
         if (!java.util.Objects.equals(scope, scope())) { setDetails("Connection context changed. Refresh details."); return; }
         info = result; setColumnDetails(result, choice.columnAlias()); samples.setEnabled(GhostPreferences.STORE.getBoolean(GhostPreferences.SAMPLES));
         if (examplesRequested) {
            examplesRequested = false;
            loadSamples();
         }
      }), () -> !details.isDisposed() && revision == selectionRevision);
   }
   private static String kindTitle(Kind kind) {
      return switch (kind) {
         case SCHEMA -> "Schema"; case TABLE, VIEW -> "Table"; case ALIAS -> "Alias"; case KEYWORD -> "SQL"; case HISTORY -> "From history";
         case TEXT, NUMBER, DATE, BOOLEAN, NULL, LIST -> "Learned value"; case JOIN -> "Join condition";
         default -> "Details";
      };
   }
   private void setColumnDetails(ColumnInspector.Info info, String alias) {
      String properties = info.text();
      int firstRow = properties.indexOf('\n');
      if (alias != null && firstRow >= 0 && properties.startsWith("Column: ")) {
         properties = properties.substring(0, firstRow) + "\nAlias: " + alias + properties.substring(firstRow);
      }
      setDetails(properties);
   }
   private void setDetails(String text) {
      details.setRedraw(false);
      details.removeAll();
      for (String line : text.split("\n")) {
         if (line.isBlank()) continue;
         int separator = line.indexOf(": ");
         TableItem item = new TableItem(details, SWT.NONE);
         if (separator > 0) item.setText(new String[]{line.substring(0, separator), line.substring(separator + 2)});
         else if (line.startsWith("Foreign key → ")) item.setText(new String[]{"Foreign key", line.substring(14)});
         else if (line.equals("Primary key")) item.setText(new String[]{"Primary key", "Yes"});
         else item.setText(new String[]{"", line});
      }
      details.getColumn(0).pack();
      TableColumn value = details.getColumn(1);
      value.pack();
      if (value.getWidth() < 220) value.setWidth(220);
      details.setRedraw(true);
   }
   private String scope() {
      var defaults = context == null || context.getContextDefaults() == null ? null : context.getContextDefaults().getCachedDefault();
      return defaults == null ? "" : String.valueOf(defaults.catalogName()) + "\0" + String.valueOf(defaults.schemaName());
   }
   /** Whether the examples action applies to {@code choice}; the editor passes Shift+Tab on to DBeaver otherwise. */
   static boolean sampleable(CompletionChoices.Choice choice, boolean samplesEnabled) {
      return samplesEnabled && choice != null && choice.column() != null && !choice.column().table();
   }
   /** Loads examples of the selected column; false, without side effects, when the action does not apply. */
   boolean loadSamples() {
      CompletionChoices.Choice choice = selected();
      if (!sampleable(choice, GhostPreferences.STORE.getBoolean(GhostPreferences.SAMPLES))) return false;
      if (!side.getVisible()) toggleDetails();
      if (info == null) { examplesRequested = true; return true; }
      if (!samples.isEnabled()) return true;
      if (samples.getText().startsWith("Refresh")) HistoryCapture.INSPECTOR.clearExamples(context, choice.column());
      int revision = selectionRevision; int sampleId = ++sampleRevision; String requestedScope = scope(); samples.setEnabled(false); cancelSamples.setEnabled(true);
      setExamples("Loading examples…", false);
      var display = details.getDisplay();
      int limit = Math.max(1, Math.min(20, GhostPreferences.STORE.getInt(GhostPreferences.SAMPLE_ROWS)));
      int timeout = Math.max(1, Math.min(15, GhostPreferences.STORE.getInt(GhostPreferences.SAMPLE_TIMEOUT)));
      sampleRequest = HistoryCapture.INSPECTOR.examples(context, choice.column(), info.type(), limit, timeout, result -> display.asyncExec(() -> {
         if (details.isDisposed() || revision != selectionRevision || sampleId != sampleRevision) return;
         if (!java.util.Objects.equals(requestedScope, scope())) {
            setExamples("Connection context changed. Refresh details.", false);
            return;
         }
         sampleRequest = null; cancelSamples.setEnabled(false);
         setExamples(result, !ColumnInspector.sampleMessage(result)); samples.setText("Refresh examples"); samples.setEnabled(true);
      }));
      return true;
   }
   private void setExamples(String text, boolean values) {
      exampleRows.setRedraw(false);
      exampleRows.removeAll();
      String[] split = values ? ColumnInspector.summaryAndValues(text) : new String[]{"", text};
      if (!split[0].isEmpty()) {
         TableItem summary = new TableItem(exampleRows, SWT.NONE);
         summary.setText(new String[]{"", split[0]});
         summary.setForeground(secondary);
      }
      String[] lines = values ? split[1].split("\n", -1) : new String[]{text};
      for (int i = 0; i < lines.length; i++) {
         TableItem row = new TableItem(exampleRows, SWT.NONE);
         row.setText(new String[]{values ? Integer.toString(i + 1) : "", lines[i]});
         if (!values) row.setForeground(secondary);
      }
      exampleRows.setRedraw(true);
   }
   private void cancelSample() {
      if (sampleRequest == null) return;
      sampleRevision++; sampleRequest.cancel(); sampleRequest = null;
      if (cancelSamples != null && !cancelSamples.isDisposed()) {
         cancelSamples.setEnabled(false);
         setExamples("Loading cancelled", false);
         samples.setEnabled(info != null && GhostPreferences.STORE.getBoolean(GhostPreferences.SAMPLES));
      }
   }
   boolean moveSelection(int direction) {
      if (suspended) return true;
      if (visible == null || visible.isEmpty()) return false;
      navigated = chosen = true;
      rows.setSelection(CompletionChoices.cycle(rows.getSelectionIndex(), direction, visible.size())); rows.showSelection(); rows.redraw(); showDetails(); return true;
   }
   void focusFilter() { if (filter != null && !filter.isDisposed()) { getShell().forceActive(); filter.setFocus(); } }
   /** The row Enter would accept, or null while the list is stale or empty. */
   CompletionChoices.Choice selectedChoice() { return suspended ? null : selected(); }
   boolean acceptSelection() {
      if (suspended) return true;
      CompletionChoices.Choice choice = selected();
      if (choice == null) return false;
      if (choice.suffix().isEmpty()) return true;
      try { accept.accept(choice); } finally { close(); }
      return true;
   }
}
