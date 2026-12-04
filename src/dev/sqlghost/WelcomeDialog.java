package dev.sqlghost;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.dialogs.PreferencesUtil;
import org.eclipse.ui.keys.IBindingService;

final class WelcomeDialog extends TitleAreaDialog {
   private static final String SEEN = "welcomeSeen";
   WelcomeDialog(Shell shell) { super(shell); setBlockOnOpen(false); }
   static String shortcut() {
      IBindingService bindings = PlatformUI.getWorkbench().getService(IBindingService.class);
      String value = bindings == null ? null : bindings.getBestActiveBindingFormattedFor("dev.sqlghost.show");
      if (value != null) return value;
      if (bindings != null) {
         org.eclipse.jface.bindings.Binding best = null;
         for (var binding : bindings.getBindings()) {
            var command = binding.getParameterizedCommand();
            if (command != null && "dev.sqlghost.show".equals(command.getId())
                  && (best == null || binding.getType() == org.eclipse.jface.bindings.Binding.USER)) best = binding;
         }
         if (best != null) return best.getTriggerSequence().format();
      }
      return "unassigned";
   }
   static void showOnce(Shell shell) {
      if (!Platform.isRunning()) return; // the lightweight SWT fixture has no instance scope
      var prefs = org.eclipse.core.runtime.preferences.InstanceScope.INSTANCE.getNode("dev.sqlghost.dbeaver");
      if (prefs.get(SEEN, null) != null) return;
      boolean existing = prefs.get(GhostPreferences.MODE, null) != null || prefs.get(GhostPreferences.RECORD, null) != null;
      try {
         var bundle = Platform.getBundle("dev.sqlghost.dbeaver");
         existing |= Platform.getStateLocation(bundle).append("learned-sql.tsv").toFile().exists();
      } catch (IllegalStateException ignored) { }
      prefs.putBoolean(SEEN, true);
      try { prefs.flush(); } catch (org.osgi.service.prefs.BackingStoreException ignored) { }
      if (!existing && !shell.isDisposed()) new WelcomeDialog(shell).open();
   }
   protected Control createDialogArea(Composite parent) {
      Composite area = (Composite) super.createDialogArea(parent);
      setTitle("Welcome to SQL Ghost Text");
      var bundle = Platform.getBundle("dev.sqlghost.dbeaver");
      setMessage("Version " + bundle.getVersion() + " · Open suggestions with " + shortcut());
      Composite body = new Composite(area, SWT.NONE);
      body.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true)); body.setLayout(new GridLayout());
      Label label = new Label(body, SWT.WRAP); label.setText("Try completion locally. Type a. and select a column with arrows and Enter.");
      Text sql = new Text(body, SWT.BORDER | SWT.SINGLE); sql.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false)); sql.setText("select "); sql.setSelection(sql.getCharCount());
      org.eclipse.swt.widgets.List choices = new org.eclipse.swt.widgets.List(body, SWT.BORDER | SWT.SINGLE | SWT.V_SCROLL);
      GridData listData = new GridData(SWT.FILL, SWT.FILL, true, true); listData.heightHint = 85; choices.setLayoutData(listData);
      sql.addModifyListener(e -> { choices.setItems(sql.getText().endsWith("a.") ? new String[]{"id", "name", "status"} : new String[0]); if (choices.getItemCount() > 0) choices.setSelection(0); });
      sql.addListener(SWT.KeyDown, e -> { if (e.keyCode == SWT.ARROW_DOWN && choices.getItemCount() > 0) { choices.setFocus(); e.doit = false; } });
      choices.addListener(SWT.DefaultSelection, e -> { int i = choices.getSelectionIndex(); if (i >= 0) { sql.append(choices.getItem(i)); sql.setFocus(); } });
      Button settings = new Button(body, SWT.PUSH); settings.setText("Open settings");
      settings.addListener(SWT.Selection, e -> PreferencesUtil.createPreferenceDialogOn(getShell(), "dev.sqlghost.preferences", null, null).open());
      Button diagnostics = new Button(body, SWT.PUSH); diagnostics.setText("Installation diagnostics…");
      diagnostics.addListener(SWT.Selection, e -> Diagnostics.show(getShell()));
      return area;
   }
   protected void createButtonsForButtonBar(Composite parent) { createButton(parent, OK, "Close", true); }
}
