package dev.sqlghost;

import java.util.List;
import java.util.function.Consumer;
import org.eclipse.jface.dialogs.PopupDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;

final class SuggestionPicker extends PopupDialog {
   private final Point anchor, aboveAnchor;
   private final Consumer<CompletionChoices.Choice> accept;
   private final Runnable onClose;
   private final DBCExecutionContext context;
   private final boolean automatic;
   private Composite area, side;
   private List<CompletionChoices.Choice> choices, visible;
   private org.eclipse.swt.widgets.List rows;
   private Text filter;
   private Table details;
   private Table exampleRows;
   private Label status;
   private Button samples, cancelSamples;
   private ColumnInspector.SampleRequest sampleRequest;
   private boolean loading, suspended;
   private int selectionRevision;
   private int sampleRevision;
   private int preloadRevision;
   private String preloadScope;
   private final java.util.Map<ColumnInspector.Ref, ColumnInspector.Info> columnInfo = new java.util.HashMap<>();
   private ColumnInspector.Info info;

   SuggestionPicker(Shell shell, Point anchor, Point aboveAnchor, List<CompletionChoices.Choice> choices, boolean takeFocus,
         DBCExecutionContext context, Consumer<CompletionChoices.Choice> accept, Runnable onClose) {
      super(shell, SWT.RESIZE, takeFocus, false, false, false, false, "SQL Ghost Text", null);
      this.anchor = anchor; this.aboveAnchor = aboveAnchor; this.choices = choices; this.accept = accept; this.onClose = onClose; this.context = context;
      this.automatic = !takeFocus;
   }
   protected Control createDialogArea(Composite parent) {
      area = (Composite) super.createDialogArea(parent);
      area.setLayout(new GridLayout(2, false));
      Label caption = new Label(area, SWT.NONE); caption.setText("&Filter suggestions:");
      caption.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
      filter = new Text(area, SWT.BORDER | SWT.SEARCH);
      filter.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
      if (automatic) {
         ((GridData)caption.getLayoutData()).exclude = true; caption.setVisible(false);
         ((GridData)filter.getLayoutData()).exclude = true; filter.setVisible(false);
      }
      rows = new org.eclipse.swt.widgets.List(area, SWT.BORDER | SWT.V_SCROLL | SWT.SINGLE);
      GridData listData = new GridData(SWT.FILL, SWT.FILL, true, true); listData.widthHint = 300; listData.heightHint = rows.getItemHeight() * 6;
      rows.setLayoutData(listData);
      side = new Composite(area, SWT.NONE); side.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true)); side.setLayout(new GridLayout());
      ((GridData)side.getLayoutData()).exclude = true; side.setVisible(false);
      Label heading = new Label(side, SWT.NONE); heading.setText("Column properties");
      details = new Table(side, SWT.BORDER | SWT.FULL_SELECTION | SWT.V_SCROLL | SWT.H_SCROLL);
      details.setHeaderVisible(true);
      TableColumn property = new TableColumn(details, SWT.LEFT); property.setText("Property"); property.setWidth(105);
      TableColumn value = new TableColumn(details, SWT.LEFT); value.setText("Value"); value.setWidth(195);
      GridData detailData = new GridData(SWT.FILL, SWT.FILL, true, true); detailData.widthHint = 300; detailData.heightHint = 120; details.setLayoutData(detailData);
      Label examplesHeading = new Label(side, SWT.NONE); examplesHeading.setText("Example values");
      exampleRows = new Table(side, SWT.BORDER | SWT.FULL_SELECTION | SWT.V_SCROLL | SWT.H_SCROLL);
      exampleRows.setHeaderVisible(true); exampleRows.setLinesVisible(true);
      TableColumn rowNumber = new TableColumn(exampleRows, SWT.RIGHT); rowNumber.setText("#"); rowNumber.setWidth(35);
      TableColumn exampleValue = new TableColumn(exampleRows, SWT.LEFT); exampleValue.setText("Value"); exampleValue.setWidth(245);
      GridData examplesData = new GridData(SWT.FILL, SWT.FILL, true, true); examplesData.heightHint = 100; exampleRows.setLayoutData(examplesData);
      Button refreshDetails = new Button(side, SWT.PUSH);
      refreshDetails.setText("Refresh column details");
      refreshDetails.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
      refreshDetails.addListener(SWT.Selection, e -> {
         CompletionChoices.Choice selected = selected();
         if (selected != null && selected.column() != null) {
            HistoryCapture.INSPECTOR.clearInfo(context, selected.column());
            showDetails();
         }
      });
      samples = new Button(side, SWT.PUSH); samples.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false)); samples.setText("Load examples"); samples.setEnabled(false);
      samples.setToolTipText("Read up to five values from this column");
      samples.addListener(SWT.Selection, e -> loadSamples());
      cancelSamples = new Button(side, SWT.PUSH);
      cancelSamples.setText("Cancel loading");
      cancelSamples.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
      cancelSamples.setEnabled(false);
      cancelSamples.addListener(SWT.Selection, e -> cancelSample());
      status = new Label(area, SWT.NONE); status.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
      filter.addModifyListener(e -> refresh());
      filter.addListener(SWT.DefaultSelection, e -> acceptSelection());
      rows.addListener(SWT.DefaultSelection, e -> acceptSelection());
      rows.addListener(SWT.Selection, e -> showDetails());
      filter.addListener(SWT.Traverse, e -> {
         if (e.detail == SWT.TRAVERSE_TAB_PREVIOUS) { loadSamples(); e.doit = false; }
      });
      filter.addListener(SWT.KeyDown, e -> {
         if (e.keyCode == SWT.ARROW_UP || e.keyCode == SWT.ARROW_DOWN) e.doit = !moveSelection(e.keyCode == SWT.ARROW_UP ? -1 : 1);
         else if (e.keyCode == SWT.F5) { loadSamples(); e.doit = false; }
         else if (e.keyCode == SWT.F2) { toggleDetails(); e.doit = false; }
      });
      rows.addListener(SWT.Traverse, e -> {
         if (e.detail == SWT.TRAVERSE_TAB_PREVIOUS) { loadSamples(); e.doit = false; }
      });
      rows.addListener(SWT.KeyDown, e -> {
         if (e.keyCode == SWT.F5) { loadSamples(); e.doit = false; }
         else if (e.keyCode == SWT.F2) { toggleDetails(); e.doit = false; }
      });
      refresh(); preload(); return area;
   }
   void toggleDetails() {
      boolean show = !side.getVisible();
      ((GridData)side.getLayoutData()).exclude = !show;
      side.setVisible(show);
      area.layout(true, true);
      getShell().pack();
      getShell().setLocation(getInitialLocation(getShell().getSize()));
   }
   protected Control getFocusControl() { return filter; }
   protected Point getInitialLocation(Point size) {
      var bounds = getParentShell().getMonitor().getClientArea();
      int y = anchor.y + size.y > bounds.y + bounds.height && aboveAnchor.y - size.y >= bounds.y
         ? aboveAnchor.y - size.y : anchor.y;
      return new Point(Math.max(bounds.x, Math.min(anchor.x, bounds.x + bounds.width - size.x)),
         Math.max(bounds.y, Math.min(y, bounds.y + bounds.height - size.y)));
   }
   void update(List<CompletionChoices.Choice> choices, boolean loading) {
      if (!this.choices.equals(choices) || this.loading != loading || suspended) {
         suspended = false;
         this.choices = choices; this.loading = loading;
         if (rows != null && !rows.isDisposed()) { refresh(); preload(); }
      }
   }
   void suspend() {
      suspended = true;
      selectionRevision++; preloadRevision++;
      cancelSample(); info = null;
      if (samples != null && !samples.isDisposed()) samples.setEnabled(false);
      if (details != null && !details.isDisposed()) setDetails("Updating suggestions…");
      if (status != null && !status.isDisposed()) status.setText("Updating suggestions…");
   }
   public boolean close() { cancelSample(); selectionRevision++; preloadRevision++; boolean closed = super.close(); if (closed) onClose.run(); return closed; }
   private CompletionChoices.Choice selected() {
      int i = rows.getSelectionIndex(); return visible != null && i >= 0 && i < visible.size() ? visible.get(i) : null;
   }
   private void refresh() {
      CompletionChoices.Choice previous = selected();
      String query = filter.getText().strip().toLowerCase(java.util.Locale.ROOT);
      if (query.isEmpty()) visible = choices;
      else {
         visible = choices.stream().filter(choice -> {
            ColumnInspector.Info data = columnInfo.get(choice.column());
            String searchable = choice.label() + (data == null ? "" : " " + data.text());
            return searchable.toLowerCase(java.util.Locale.ROOT).contains(query)
               || !CompletionChoices.filter(List.of(choice), query).isEmpty();
         }).toList();
      }
      rows.setItems(visible.stream().map(this::displayLabel).toArray(String[]::new));
      int index = CompletionChoices.selectionIndex(visible, previous);
      if (previous != null && !visible.contains(previous)) {
         for (int i = 0; i < visible.size(); i++) {
            var candidate = visible.get(i);
            if (candidate.label().equals(previous.label()) && java.util.Objects.equals(candidate.column(), previous.column())
                  && candidate.identifier() == previous.identifier()) { index = i; break; }
         }
      }
      if (index >= 0) rows.setSelection(index);
      status.setText(suspended ? "Updating suggestions…" : loading ? "Loading metadata…" : visible.isEmpty() ? "No matching suggestions"
         : "↑↓ select  •  Enter insert  •  F2 details");
      if (!java.util.Objects.equals(previous, selected()) || info == null) showDetails();
   }
   private String displayLabel(CompletionChoices.Choice choice) {
      ColumnInspector.Info data = columnInfo.get(choice.column());
      if (data == null) return choice.label();
      for (String line : data.text().split("\n"))
         if (line.startsWith("Type: ")) return choice.label() + "  ·  " + line.substring(6);
      return choice.label();
   }
   private void preload() {
      String currentScope = scope();
      if (!java.util.Objects.equals(preloadScope, currentScope)) { columnInfo.clear(); preloadScope = currentScope; }
      int revision = ++preloadRevision;
      List<ColumnInspector.Ref> refs = choices.stream().map(CompletionChoices.Choice::column)
         .filter(java.util.Objects::nonNull).distinct().filter(ref -> !columnInfo.containsKey(ref)).toList();
      preloadNext(refs, 0, revision, currentScope);
   }
   private void preloadNext(List<ColumnInspector.Ref> refs, int index, int revision, String requestedScope) {
      if (index >= refs.size() || rows.isDisposed() || revision != preloadRevision) return;
      ColumnInspector.Ref ref = refs.get(index);
      var display = rows.getDisplay();
      HistoryCapture.INSPECTOR.inspect(context, ref, result -> display.asyncExec(() -> {
         if (rows.isDisposed() || revision != preloadRevision || !java.util.Objects.equals(requestedScope, scope())) return;
         columnInfo.put(ref, result);
         refresh();
         preloadNext(refs, index + 1, revision, requestedScope);
      }));
   }
   private void showDetails() {
      cancelSample();
      int revision = ++selectionRevision;
      info = null; samples.setEnabled(false); samples.setText("Load examples");
      CompletionChoices.Choice choice = selected();
      if (choice != null && choice.function() != null) {
         setDetails(choice.function().details()); exampleRows.removeAll(); return;
      }
      if (choice == null || choice.column() == null) {
         setDetails(choice == null ? "Select a suggestion" : choice.label() + "\nSelect a column to see its metadata."); exampleRows.removeAll(); return;
      }
      setDetails("Loading column details…"); exampleRows.removeAll();
      var display = details.getDisplay();
      String scope = scope();
      HistoryCapture.INSPECTOR.inspect(context, choice.column(), result -> display.asyncExec(() -> {
         if (details.isDisposed() || revision != selectionRevision) return;
         if (!java.util.Objects.equals(scope, scope())) { setDetails("Connection context changed. Refresh column details."); return; }
         info = result; setColumnDetails(result, choice.columnAlias()); samples.setEnabled(GhostPreferences.STORE.getBoolean(GhostPreferences.SAMPLES));
      }));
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
      details.removeAll();
      for (String line : text.split("\n")) {
         if (line.isBlank()) continue;
         int separator = line.indexOf(": ");
         TableItem item = new TableItem(details, SWT.NONE);
         if (separator > 0) item.setText(new String[]{line.substring(0, separator), line.substring(separator + 2)});
         else item.setText(new String[]{"", line});
      }
      TableColumn value = details.getColumn(1);
      value.pack();
      if (value.getWidth() < 195) value.setWidth(195);
   }
   private String scope() {
      var defaults = context == null || context.getContextDefaults() == null ? null : context.getContextDefaults().getCachedDefault();
      return defaults == null ? "" : String.valueOf(defaults.catalogName()) + "\0" + String.valueOf(defaults.schemaName());
   }
   void loadSamples() {
      CompletionChoices.Choice choice = selected();
      if (choice == null || choice.column() == null || info == null || !samples.isEnabled()) return;
      if (!side.getVisible()) toggleDetails();
      if (samples.getText().startsWith("Refresh")) HistoryCapture.INSPECTOR.clearExamples(context, choice.column());
      int revision = selectionRevision; int sampleId = ++sampleRevision; String requestedScope = scope(); samples.setEnabled(false); cancelSamples.setEnabled(true);
      setExamples("Loading examples…");
      var display = details.getDisplay();
      int limit = Math.max(1, Math.min(20, GhostPreferences.STORE.getInt(GhostPreferences.SAMPLE_ROWS)));
      int timeout = Math.max(1, Math.min(15, GhostPreferences.STORE.getInt(GhostPreferences.SAMPLE_TIMEOUT)));
      sampleRequest = HistoryCapture.INSPECTOR.examples(context, choice.column(), info.type(), limit, timeout, result -> display.asyncExec(() -> {
         if (details.isDisposed() || revision != selectionRevision || sampleId != sampleRevision) return;
         if (!java.util.Objects.equals(requestedScope, scope())) {
            setExamples("Connection context changed. Refresh column details.");
            return;
         }
         sampleRequest = null; cancelSamples.setEnabled(false);
         setExamples(result); samples.setText("Refresh examples"); samples.setEnabled(true);
      }));
   }
   private void setExamples(String text) {
      exampleRows.removeAll();
      String[] values = text.split("\n", -1);
      for (int i = 0; i < values.length; i++) {
         TableItem row = new TableItem(exampleRows, SWT.NONE);
         row.setText(new String[]{Integer.toString(i + 1), values[i]});
      }
   }
   private void cancelSample() {
      if (sampleRequest == null) return;
      sampleRevision++; sampleRequest.cancel(); sampleRequest = null;
      if (cancelSamples != null && !cancelSamples.isDisposed()) {
         cancelSamples.setEnabled(false);
         setExamples("Loading cancelled");
         samples.setEnabled(info != null && GhostPreferences.STORE.getBoolean(GhostPreferences.SAMPLES));
      }
   }
   boolean moveSelection(int direction) {
      if (suspended) return true;
      if (visible == null || visible.isEmpty()) return false;
      rows.setSelection(CompletionChoices.cycle(rows.getSelectionIndex(), direction, visible.size())); rows.showSelection(); showDetails(); return true;
   }
   void focusFilter() { if (filter != null && !filter.isDisposed()) { getShell().forceActive(); filter.setFocus(); } }
   boolean acceptSelection() {
      if (suspended) return true;
      CompletionChoices.Choice choice = selected();
      if (choice == null) return false;
      if (choice.suffix().isEmpty()) return true;
      try { accept.accept(choice); } finally { close(); }
      return true;
   }
}
