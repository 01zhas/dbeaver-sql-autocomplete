package dev.sqlghost;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.dialogs.PreferencesUtil;
import org.eclipse.ui.keys.IBindingService;

/**
 * First-run welcome (#88) with the completion provider choice (#89). Shown once per workspace: in full to new users,
 * and as a provider-only prompt to existing users who have not chosen a provider yet. "Not now" leaves only native
 * completion running. No network access: links open the browser only when clicked.
 */
final class WelcomeDialog extends TitleAreaDialog {
   private static final String SEEN = "welcomeSeen";
   static final String PROVIDER_PROMPTED = "providerPrompted";
   static final String REPOSITORY = "https://github.com/01zhas/dbeaver-sql-autocomplete";
   /** Verified official project pages; opened only on an explicit click. */
   static final String[][] PROJECT_LINKS = {
      {"Star on GitHub", REPOSITORY},
      {"Watch releases", REPOSITORY + "/releases"},
      {"Follow the maintainer", "https://github.com/01zhas"},
      {"Report an issue", REPOSITORY + "/issues"},
   };
   private static boolean shownThisSession;
   private final boolean full;
   private Button ghost, nativeAssist;

   WelcomeDialog(Shell shell) { this(shell, true); }

   private WelcomeDialog(Shell shell, boolean full) {
      super(shell);
      this.full = full;
      setBlockOnOpen(false);
   }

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
      if (!Platform.isRunning() || shownThisSession) return; // the lightweight SWT fixture has no instance scope
      var prefs = org.eclipse.core.runtime.preferences.InstanceScope.INSTANCE.getNode("dev.sqlghost.dbeaver");
      boolean existing = prefs.get(SEEN, null) != null || prefs.get(GhostPreferences.MODE, null) != null
         || prefs.get(GhostPreferences.RECORD, null) != null;
      try {
         var bundle = Platform.getBundle("dev.sqlghost.dbeaver");
         existing |= Platform.getStateLocation(bundle).append("learned-sql.tsv").toFile().exists();
      } catch (IllegalStateException ignored) { }
      boolean newUser = !existing && prefs.get(SEEN, null) == null;
      boolean needsChoice = CompletionProvider.chosen().isEmpty() && prefs.get(PROVIDER_PROMPTED, null) == null;
      if (!newUser && !needsChoice) return;
      shownThisSession = true;
      prefs.putBoolean(SEEN, true);
      prefs.putBoolean(PROVIDER_PROMPTED, true);
      try { prefs.flush(); } catch (org.osgi.service.prefs.BackingStoreException ignored) { }
      if (!shell.isDisposed()) new WelcomeDialog(shell, newUser).open();
   }

   @Override protected void configureShell(Shell shell) {
      super.configureShell(shell);
      shell.setText("SQL Ghost Text");
   }

   @Override protected boolean isResizable() { return true; }

   @Override protected Control createDialogArea(Composite parent) {
      Composite area = (Composite) super.createDialogArea(parent);
      var bundle = Platform.getBundle("dev.sqlghost.dbeaver");
      setTitle(full ? "Welcome to SQL Ghost Text" : "Choose your SQL completion provider");
      setMessage("Version " + (bundle == null ? "?" : bundle.getVersion()) + " · one completion provider runs at a time");
      Composite body = new Composite(area, SWT.NONE);
      body.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
      GridLayout layout = new GridLayout();
      layout.marginWidth = 12; layout.marginHeight = 8; layout.verticalSpacing = 6;
      body.setLayout(layout);
      if (full) wrap(body, "SQL Ghost Text suggests the rest of your SQL as you type, from your own history and the "
         + "connected database: tables, columns, joins along keys, and values. Everything is learned and kept on this computer.");

      Group provider = new Group(body, SWT.NONE);
      provider.setText("Completion provider");
      provider.setLayout(new GridLayout());
      provider.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
      ghost = radio(provider, "SQL Ghost Text (recommended)",
         "Inline Ghost Text and a context-aware list. DBeaver's own automatic completion is turned off; Ctrl+Space and "
            + shortcut() + " open the SQL Ghost Text list.");
      nativeAssist = radio(provider, "Native DBeaver SQL Assist",
         "DBeaver completion as before. SQL Ghost Text completion stays off.");
      String chosen = CompletionProvider.chosen();
      (CompletionProvider.NATIVE.equals(chosen) ? nativeAssist : ghost).setSelection(true);
      wrap(provider, "You can switch any time in Preferences → SQL Ghost Text. \"Not now\" keeps native completion only.");

      if (full) {
         wrap(body, "Ghost Text: Tab accepts all · Right Arrow accepts one SQL token · Esc dismisses.");
         Group support = new Group(body, SWT.NONE);
         support.setText("Support the project (optional)");
         support.setLayout(new GridLayout());
         support.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
         wrap(support, "If SQL Ghost Text helps you, a star or a follow helps others find it. Nothing here is required, "
            + "and nothing is sent anywhere unless you click a link. These links stay in Preferences → SQL Ghost Text.");
         projectLinks(support);
      }
      Composite more = new Composite(body, SWT.NONE);
      more.setLayout(new GridLayout(2, false));
      Button settings = new Button(more, SWT.PUSH); settings.setText("Open settings…");
      settings.addListener(SWT.Selection, e -> PreferencesUtil.createPreferenceDialogOn(getShell(), "dev.sqlghost.preferences", null, null).open());
      Button diagnostics = new Button(more, SWT.PUSH); diagnostics.setText("Installation diagnostics…");
      diagnostics.addListener(SWT.Selection, e -> Diagnostics.show(getShell()));
      return area;
   }

   /** A row of links to the verified project pages; the browser opens only on click. */
   static void projectLinks(Composite parent) {
      Link links = new Link(parent, SWT.WRAP);
      StringBuilder text = new StringBuilder();
      for (String[] link : PROJECT_LINKS) text.append(text.isEmpty() ? "" : "   ·   ").append("<a href=\"").append(link[1]).append("\">").append(link[0]).append("</a>");
      links.setText(text.toString());
      GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false);
      if (parent.getLayout() instanceof GridLayout grid) data.horizontalSpan = grid.numColumns;
      links.setLayoutData(data);
      links.addListener(SWT.Selection, e -> open(e.text));
   }

   static void open(String url) {
      boolean known = false;
      for (String[] link : PROJECT_LINKS) known |= link[1].equals(url);
      if (!known) return;
      try {
         PlatformUI.getWorkbench().getBrowserSupport().getExternalBrowser().openURL(new java.net.URL(url));
      } catch (Exception unavailable) {
         org.eclipse.swt.program.Program.launch(url);
      }
   }

   private static Button radio(Composite parent, String text, String description) {
      Button button = new Button(parent, SWT.RADIO);
      button.setText(text);
      Label label = new Label(parent, SWT.WRAP);
      label.setText(description);
      GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false);
      data.horizontalIndent = 20; data.widthHint = 520;
      label.setLayoutData(data);
      return button;
   }

   private static void wrap(Composite parent, String text) {
      Label label = new Label(parent, SWT.WRAP);
      label.setText(text);
      GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false);
      data.widthHint = 540;
      label.setLayoutData(data);
   }

   @Override protected void createButtonsForButtonBar(Composite parent) {
      createButton(parent, IDialogConstants.OK_ID, "Use selected provider", true);
      createButton(parent, IDialogConstants.CANCEL_ID, "Not now", false);
   }

   @Override protected void okPressed() {
      CompletionProvider.choose(ghost.getSelection() ? CompletionProvider.GHOST : CompletionProvider.NATIVE);
      super.okPressed();
   }
}
