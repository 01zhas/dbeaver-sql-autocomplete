package dev.sqlghost;

import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jface.preference.BooleanFieldEditor;
import org.eclipse.jface.preference.FieldEditorPreferencePage;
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
   static final String SAMPLE_ROWS = "exampleRows";
   static final String SAMPLE_TIMEOUT = "exampleTimeout";
   static final ScopedPreferenceStore STORE = new ScopedPreferenceStore(InstanceScope.INSTANCE, "dev.sqlghost.dbeaver");

   static {
      STORE.setDefault(MODE, "auto");
      STORE.setDefault(RECORD, true);
      STORE.setDefault(LEARN_VALUES, true);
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
      exampleGroup = group("Examples");
      samples = new BooleanFieldEditor(SAMPLES, "Allow loading column examples on request", exampleGroup); addField(samples);
      rows = new IntegerFieldEditor(SAMPLE_ROWS, "Maximum example rows (1–20)", exampleGroup); rows.setValidRange(1, 20); addField(rows);
      timeout = new IntegerFieldEditor(SAMPLE_TIMEOUT, "Example query timeout in seconds (1–15)", exampleGroup); timeout.setValidRange(1, 15); addField(timeout);
      Button welcome = new Button(getFieldEditorParent(), SWT.PUSH); welcome.setText("Welcome and practice…");
      welcome.addListener(SWT.Selection, e -> new WelcomeDialog(getShell()).open());
      Button diagnostics = new Button(getFieldEditorParent(), SWT.PUSH); diagnostics.setText("Installation diagnostics…");
      diagnostics.addListener(SWT.Selection, e -> Diagnostics.show(getShell()));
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
