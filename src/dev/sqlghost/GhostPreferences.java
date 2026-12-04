package dev.sqlghost;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jface.preference.BooleanFieldEditor;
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

public final class GhostPreferences extends FieldEditorPreferencePage implements IWorkbenchPreferencePage {
   static final String MODE = "completionMode";
   static final String RECORD = "recordHistory";
   static final String SAMPLES = "allowExamples";
   static final String LEARN_VALUES = "learnLiteralValues";
   /** #50: continue remembered statements past the single learned value of a comparison. */
   static final String REPLAY_VALUES = "replayLearnedValues";
   static final String SAMPLE_ROWS = "exampleRows";
   static final String SAMPLE_TIMEOUT = "exampleTimeout";
   /** Outside a running platform (the lightweight SWT fixture, #21) there is no instance location; keep settings in memory there. */
   static final IPersistentPreferenceStore STORE = org.eclipse.core.runtime.Platform.isRunning()
      ? new ScopedPreferenceStore(InstanceScope.INSTANCE, "dev.sqlghost.dbeaver") : new org.eclipse.jface.preference.PreferenceStore();

   static {
      STORE.setDefault(MODE, "auto");
      STORE.setDefault(RECORD, true);
      STORE.setDefault(LEARN_VALUES, true);
      STORE.setDefault(REPLAY_VALUES, true);
      STORE.setDefault(SAMPLES, true);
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
   private Group group(String title) {
      Group group = new Group(getFieldEditorParent(), SWT.NONE);
      group.setText(title); group.setLayout(new GridLayout());
      group.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
      return group;
   }
   protected void createFieldEditors() {
      Composite suggestions = group("Suggestions");
      addField(new RadioGroupFieldEditor(MODE, "Suggestions", 1, new String[][] {
         {"Automatic", "auto"}, {"Only when requested", "manual"}, {"Off", "off"}
      }, suggestions));
      Label shortcut = new Label(suggestions, SWT.WRAP); shortcut.setText("Show suggestions: " + WelcomeDialog.shortcut());
      Label ghostKeys = new Label(suggestions, SWT.WRAP);
      ghostKeys.setText("Ghost Text: Tab accepts all, Right Arrow accepts one SQL token, Esc dismisses.");
      Button keys = new Button(suggestions, SWT.PUSH); keys.setText("Change keyboard shortcuts…");
      keys.addListener(SWT.Selection, e -> PreferencesUtil.createPreferenceDialogOn(getShell(), "org.eclipse.ui.preferencePages.Keys", null, null).open());
      Composite history = group("History");
      addField(new BooleanFieldEditor(RECORD, "Learn from executed SQL and accepted suggestions", history));
      addField(new BooleanFieldEditor(LEARN_VALUES, "Learn literal values (stored only on this computer; turning off deletes them)", history));
      addField(new BooleanFieldEditor(REPLAY_VALUES, "Continue remembered statements past a value when only one value was learned for it", history));
      Button clearValues = new Button(history, SWT.PUSH); clearValues.setText("Clear learned values…");
      clearValues.addListener(SWT.Selection, e -> clearValues(clearValues));
      exampleGroup = group("Examples");
      samples = new BooleanFieldEditor(SAMPLES, "Allow loading column examples on request", exampleGroup); addField(samples);
      rows = new IntegerFieldEditor(SAMPLE_ROWS, "Maximum example rows (1–20)", exampleGroup); rows.setValidRange(1, 20); addField(rows);
      timeout = new IntegerFieldEditor(SAMPLE_TIMEOUT, "Example query timeout in seconds (1–15)", exampleGroup); timeout.setValidRange(1, 15); addField(timeout);
      Button welcome = new Button(getFieldEditorParent(), SWT.PUSH); welcome.setText("Welcome and practice…");
      welcome.addListener(SWT.Selection, e -> new WelcomeDialog(getShell()).open());
      Button diagnostics = new Button(getFieldEditorParent(), SWT.PUSH); diagnostics.setText("Installation diagnostics…");
      diagnostics.addListener(SWT.Selection, e -> Diagnostics.show(getShell()));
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
   @Override public void propertyChange(PropertyChangeEvent event) {
      super.propertyChange(event);
      if (event.getSource() == samples && rows != null && timeout != null) {
         boolean enabled = samples.getBooleanValue(); rows.setEnabled(enabled, exampleGroup); timeout.setEnabled(enabled, exampleGroup);
      }
   }
   @Override public boolean performOk() {
      boolean saved = super.performOk();
      HistoryCapture.FEEDBACK.setLearnValues(STORE.getBoolean(LEARN_VALUES));
      return saved;
   }
   @Override protected void initialize() {
      super.initialize();
      if (samples != null) { rows.setEnabled(samples.getBooleanValue(), exampleGroup); timeout.setEnabled(samples.getBooleanValue(), exampleGroup); }
   }
}
