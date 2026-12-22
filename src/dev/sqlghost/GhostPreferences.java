package dev.sqlghost;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jface.preference.BooleanFieldEditor;
import org.eclipse.jface.preference.ComboFieldEditor;
import org.eclipse.jface.preference.FieldEditorPreferencePage;
import org.eclipse.jface.preference.IPersistentPreferenceStore;
import org.eclipse.jface.preference.RadioGroupFieldEditor;
import org.eclipse.jface.preference.IntegerFieldEditor;
import org.eclipse.ui.IWorkbench;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.dialogs.PreferencesUtil;
import org.eclipse.jface.util.PropertyChangeEvent;
import org.eclipse.ui.IWorkbenchPreferencePage;
import org.eclipse.ui.preferences.ScopedPreferenceStore;
import java.util.ArrayList;
import java.util.List;

public final class GhostPreferences extends FieldEditorPreferencePage implements IWorkbenchPreferencePage {
   static final String KEYWORD_CASE = "completionKeywordCase";
   static final String MODE = "completionMode";
   static final String RECORD = "recordHistory";
   static final String SAMPLES = "allowExamples";
   static final String LEARN_VALUES = "learnLiteralValues";
   /** #50: continue remembered statements past the single learned value of a comparison. */
   static final String REPLAY_VALUES = "replayLearnedValues";
   /** #44: let a suggestion span the line breaks of a remembered statement. */
   static final String MULTILINE = "multilineSuggestions";
   /** Search Everywhere (double Shift / Ctrl+Shift+Alt+A) and its background catalog index. */
   static final String SEARCH = "searchEverywhere", SEARCH_SHIFT = "searchDoubleShift", SEARCH_DEEP = "searchLoadTables", SEARCH_COLUMNS = "searchLoadColumns", SEARCH_DAYS = "searchForgetAfterDays", SEARCH_CODE = "searchCode";
   static final String INSERT_HINTS = "insertValueHints";
   static final String SAMPLE_ROWS = "exampleRows";
   static final String SAMPLE_TIMEOUT = "exampleTimeout";
   /** Outside a running platform (the lightweight SWT fixture, #21) there is no instance location; keep settings in memory there. */
   static final IPersistentPreferenceStore STORE = org.eclipse.core.runtime.Platform.isRunning()
      ? new ScopedPreferenceStore(InstanceScope.INSTANCE, "dev.sqlghost.dbeaver") : new org.eclipse.jface.preference.PreferenceStore();

   static {
      STORE.setDefault(KEYWORD_CASE, "auto");
      STORE.setDefault(MODE, "auto");
      STORE.setDefault(RECORD, true);
      STORE.setDefault(LEARN_VALUES, true);
      STORE.setDefault(REPLAY_VALUES, true);
      STORE.setDefault(MULTILINE, true);
      STORE.setDefault(INSERT_HINTS, true);
      STORE.setDefault(SAMPLES, true);
      STORE.setDefault(SEARCH, true);
      STORE.setDefault(SEARCH_SHIFT, true);
      STORE.setDefault(SEARCH_DEEP, false);
      STORE.setDefault(SEARCH_COLUMNS, false);
      STORE.setDefault(SEARCH_DAYS, 90);
      STORE.setDefault(SEARCH_CODE, true);
      STORE.setDefault(SAMPLE_ROWS, 5);
      STORE.setDefault(SAMPLE_TIMEOUT, 3);
   }

   public GhostPreferences() {
      super(GRID);
      setPreferenceStore(STORE);
   }

   public void init(IWorkbench workbench) {}

   private BooleanFieldEditor samples;
   private IntegerFieldEditor rows, timeout;
   private Composite exampleGroup;
   private Button ghostProvider, nativeProvider;
   private Label providerState;
   private Table indexed;

   /** A full-width group with two columns, so label + field editors line up; other rows span both columns. */
   private Group group(String title) {
      Group group = new Group(getFieldEditorParent(), SWT.NONE);
      group.setText(title); group.setLayout(new GridLayout(2, false));
      group.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
      return group;
   }

   private static <T extends Control> T row(T control) {
      GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false);
      data.horizontalSpan = 2;
      control.setLayoutData(data);
      return control;
   }

   private static Label note(Composite parent, String text) {
      Label label = row(new Label(parent, SWT.WRAP));
      label.setText(text);
      ((GridData) label.getLayoutData()).widthHint = 480;
      return label;
   }

   /** Field editors widen the page grid to their column count; keep every group on its own full-width row. */
   @Override protected void adjustGridLayout() {
      super.adjustGridLayout();
      int columns = ((GridLayout) getFieldEditorParent().getLayout()).numColumns;
      for (Control child : getFieldEditorParent().getChildren())
         if (child instanceof Group && child.getLayoutData() instanceof GridData data) data.horizontalSpan = columns;
   }

   protected void createFieldEditors() {
      // #89: exactly one provider; plain radios so Restore Defaults can select the recommended one.
      if (HistoryCapture.cacheInstall) {
         Group install = group("Installation");
         note(install, "Warning: this plug-in is stored in DBeaver's cache. Starting DBeaver with -clean (or clearing its configuration) removes it silently. "
            + "To keep it, install it from the portable ZIP of the release (it needs no Help > Install New Software step).");
      }
      Group provider = group("Completion provider");
      ghostProvider = row(new Button(provider, SWT.RADIO)); ghostProvider.setText("SQL Ghost Text (recommended)");
      note(provider, "Ghost Text and the context-aware list. DBeaver's automatic completion is turned off while this is selected; "
         + "Ctrl+Space and " + WelcomeDialog.shortcut() + " open the SQL Ghost Text list.");
      nativeProvider = row(new Button(provider, SWT.RADIO)); nativeProvider.setText("Native DBeaver SQL Assist");
      note(provider, "DBeaver completion with your previous settings; SQL Ghost Text completion is off.");
      providerState = note(provider, "");
      showProvider(CompletionProvider.chosen());

      Composite suggestions = group("SQL Ghost Text suggestions");
      addField(new RadioGroupFieldEditor(MODE, "Show the list", 2, new String[][] {
         {"Automatically while typing", "auto"}, {"Only when requested", "manual"}
      }, suggestions));
      addField(new ComboFieldEditor(KEYWORD_CASE, "SQL keyword case", new String[][] {
         {"Automatic", "auto"}, {"UPPERCASE", "upper"}, {"lowercase", "lower"}
      }, suggestions));
      addField(new BooleanFieldEditor(MULTILINE, "Show suggestions that continue over several lines (not with word wrap)", suggestions));
      addField(new BooleanFieldEditor(INSERT_HINTS, "Show column names in front of INSERT ... VALUES values", suggestions));
      note(suggestions, "Show the list: " + WelcomeDialog.shortcut() + " · Ghost Text: Tab accepts all, Right Arrow accepts one SQL token, Esc dismisses.");
      Button keys = new Button(suggestions, SWT.PUSH); keys.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false, 2, 1)); keys.setText("Change keyboard shortcuts…");
      keys.addListener(SWT.Selection, e -> PreferencesUtil.createPreferenceDialogOn(getShell(), "org.eclipse.ui.preferencePages.Keys", null, null).open());

      Composite history = group("History, learning and privacy");
      note(history, "Learned SQL and values are stored only on this computer and never sent anywhere.");
      addField(new BooleanFieldEditor(RECORD, "Learn from executed SQL and accepted suggestions", history));
      addField(new BooleanFieldEditor(LEARN_VALUES, "Learn literal values (turning this off deletes them)", history));
      addField(new BooleanFieldEditor(REPLAY_VALUES, "Continue remembered statements past a value when only one value was learned for it", history));
      Button clearValues = new Button(history, SWT.PUSH); clearValues.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false, 2, 1)); clearValues.setText("Clear learned values…");
      clearValues.addListener(SWT.Selection, e -> clearValues(clearValues));

      exampleGroup = group("Column examples");
      samples = new BooleanFieldEditor(SAMPLES, "Allow loading column examples on request (Shift+Tab in the list)", exampleGroup); addField(samples);
      rows = new IntegerFieldEditor(SAMPLE_ROWS, "Maximum example rows (1–20)", exampleGroup); rows.setValidRange(1, 20); addField(rows);
      timeout = new IntegerFieldEditor(SAMPLE_TIMEOUT, "Example query timeout in seconds (1–15)", exampleGroup); timeout.setValidRange(1, 15); addField(timeout);

      Group search = group("Search Everywhere");
      note(search, "Press Shift twice or Ctrl+Shift+Alt+A to find tables, views, columns, scripts, open editors, commands and settings. "
         + "Names of all connections are kept in a local snapshot (names only, never data or credentials), so they are searchable "
         + "right after a restart, without connecting.");
      addField(new BooleanFieldEditor(SEARCH, "Enable Search Everywhere", search));
      addField(new BooleanFieldEditor(SEARCH_SHIFT, "Open with double Shift", search));
      addField(new BooleanFieldEditor(SEARCH_DEEP, "Preload schemas, tables and views of connected databases in the background (off: only what you open, expand or run is remembered)", search));
      addField(new BooleanFieldEditor(SEARCH_CODE, "Find words inside the code of routines, views and tables you open (column names, variables)", search));
      addField(new org.eclipse.jface.preference.IntegerFieldEditor(SEARCH_DAYS, "Forget names unused for this many days (0 = never; items you use often are kept several times longer)", search, 4));
      addField(new BooleanFieldEditor(SEARCH_COLUMNS, "Also load the columns of every table (extra metadata queries)", search));

      Group experimental = group("Persistent metadata index");
      note(experimental, "On by default. For a checked connection, table names you accept in the list are saved on this computer "
         + "(names only, never data or credentials), separately for each verified server, database, user, role and search path. "
         + "PostgreSQL only. Saved names are hints: they are always checked against the database before use.");
      indexed = row(new Table(experimental, SWT.CHECK | SWT.BORDER | SWT.V_SCROLL));
      ((GridData) indexed.getLayoutData()).heightHint = 48;
      MetadataIndex index = HistoryCapture.METADATA_INDEX;
      for (var source : postgresConnections()) {
         TableItem item = new TableItem(indexed, SWT.NONE);
         item.setText(source.getName());
         item.setData(source.getId());
         item.setChecked(index != null && index.enabled(source.getId()));
      }
      if (indexed.getItemCount() == 0) note(experimental, "No PostgreSQL connections.");
      Button forget = new Button(experimental, SWT.PUSH); forget.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false, 2, 1));
      forget.setText("Delete all saved names…");
      forget.addListener(SWT.Selection, e -> forgetIndex(forget));
      if (index == null) { indexed.setEnabled(false); forget.setEnabled(false); }

      Group project = group("Project");
      WelcomeDialog.projectLinks(project);
      Composite buttons = row(new Composite(project, SWT.NONE));
      buttons.setLayout(new GridLayout(3, false));
      Button welcome = new Button(buttons, SWT.PUSH); welcome.setText("Welcome…");
      welcome.addListener(SWT.Selection, e -> new WelcomeDialog(getShell()).open());
      Button diagnostics = new Button(buttons, SWT.PUSH); diagnostics.setText("Installation diagnostics…");
      diagnostics.addListener(SWT.Selection, e -> Diagnostics.show(getShell()));
      Button report = new Button(buttons, SWT.PUSH); report.setText("Report issue…");
      report.setToolTipText("Copy a short report (plug-in, versions, platform) for a bug report");
      report.addListener(SWT.Selection, e -> ReportIssue.open(getShell()));
   }

   private void showProvider(String chosen) {
      ghostProvider.setSelection(CompletionProvider.GHOST.equals(chosen));
      nativeProvider.setSelection(CompletionProvider.NATIVE.equals(chosen));
      providerState.setText(chosen.isEmpty() ? "No provider chosen yet: only native completion runs until you choose one." : "");
   }
   /** Deletes learned literal values after confirmation; reports the result only once the journal is written. */
   private void clearValues(Button button) {
      if (!org.eclipse.jface.dialogs.MessageDialog.openConfirm(getShell(), "Clear learned values",
            "Delete the literal values learned from executed SQL on this computer, for all connections?\n\n"
            + "Learned statements, aliases and other suggestions are kept. Value learning stays "
            + (STORE.getBoolean(LEARN_VALUES) ? "on, so new values are learned again." : "off.")))
         return;
      button.setEnabled(false);
      Display display = button.getDisplay();
      HistoryCapture.FEEDBACK.forgetValues().whenComplete((ignored, error) -> display.asyncExec(() -> {
         if (!button.isDisposed()) button.setEnabled(true);
         Shell shell = button.isDisposed() ? display.getActiveShell() : getShell();
         if (error == null) org.eclipse.jface.dialogs.MessageDialog.openInformation(shell, "Clear learned values", "Learned values were deleted.");
         else org.eclipse.jface.dialogs.MessageDialog.openError(shell, "Clear learned values",
            "Learned values were not deleted: " + (error.getCause() == null ? error : error.getCause()).getMessage());
      }));
   }
   private static List<org.jkiss.dbeaver.model.DBPDataSourceContainer> postgresConnections() {
      var found = new ArrayList<org.jkiss.dbeaver.model.DBPDataSourceContainer>();
      try {
         for (var project : org.jkiss.dbeaver.runtime.DBWorkbench.getPlatform().getWorkspace().getProjects()) {
            var registry = project.getDataSourceRegistry();
            if (registry == null) continue;
            for (var source : registry.getDataSources())
               if (source.getDriver() != null && "postgresql".equalsIgnoreCase(source.getDriver().getProviderId())) found.add(source);
         }
      } catch (RuntimeException | LinkageError unavailable) {
         // No workspace (outside DBeaver): nothing to list.
      }
      return found;
   }

   /** Global reset of the metadata index after confirmation; opt-in choices are kept. */
   private void forgetIndex(Button button) {
      MetadataIndex index = HistoryCapture.METADATA_INDEX;
      if (index == null || !org.eclipse.jface.dialogs.MessageDialog.openConfirm(getShell(), "Delete saved names",
            "Delete all table names saved by the persistent metadata index on this computer, for all connections?")) return;
      button.setEnabled(false);
      Display display = button.getDisplay();
      index.resetAll().whenComplete((ignored, error) -> display.asyncExec(() -> {
         if (!button.isDisposed()) button.setEnabled(true);
         if (error == null) return;
         Shell shell = button.isDisposed() ? display.getActiveShell() : getShell();
         org.eclipse.jface.dialogs.MessageDialog.openError(shell, "Delete saved names",
            "Some saved names could not be deleted: " + (error.getCause() == null ? error : error.getCause()).getMessage());
      }));
   }

   @Override public void propertyChange(PropertyChangeEvent event) {
      super.propertyChange(event);
      if (event.getSource() == samples && rows != null && timeout != null) {
         boolean enabled = samples.getBooleanValue(); rows.setEnabled(enabled, exampleGroup); timeout.setEnabled(enabled, exampleGroup);
      }
   }
   @Override public boolean performOk() {
      boolean saved = super.performOk();
      HistoryCapture.FEEDBACK.setLearnValues(STORE.getBoolean(LEARN_VALUES));
      String provider = ghostProvider.getSelection() ? CompletionProvider.GHOST : nativeProvider.getSelection() ? CompletionProvider.NATIVE : "";
      if (!provider.isEmpty() && !provider.equals(CompletionProvider.chosen())) CompletionProvider.choose(provider);
      MetadataIndex index = HistoryCapture.METADATA_INDEX;
      if (index != null && indexed != null)
         for (TableItem item : indexed.getItems()) {
            String id = (String) item.getData();
            if (item.getChecked() != index.enabled(id)) index.optIn(id, item.getChecked());
         }
      return saved;
   }

   @Override protected void performDefaults() {
      super.performDefaults();
      showProvider(CompletionProvider.GHOST);
      if (indexed != null) for (TableItem item : indexed.getItems()) item.setChecked(true);
   }
   @Override protected void initialize() {
      super.initialize();
      if (samples != null) { rows.setEnabled(samples.getBooleanValue(), exampleGroup); timeout.setEnabled(samples.getBooleanValue(), exampleGroup); }
   }
}
