package dev.sqlghost;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.TrayDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.PlatformUI;

/** "Report issue": shows a short editable report (plug-in, versions, platform) and copies it to the clipboard. */
final class ReportIssue {
   private ReportIssue() {
   }

   static void open(Shell shell) {
      String dbeaver = Platform.getProduct() == null ? "?" : Platform.getProduct().getDefiningBundle().getVersion().toString();
      String platform = System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch");
      var bundle = Platform.getBundle("dev.sqlghost.dbeaver");
      String version = bundle == null ? "?" : bundle.getVersion().toString();
      new ReportDialog(shell, IssueReport.text("SQL Ghost Text", version, dbeaver, platform)).open();
   }

   private static final class ReportDialog extends TrayDialog {
      private final String initial;
      private Text text;

      ReportDialog(Shell parent, String initial) {
         super(parent);
         this.initial = initial;
         setShellStyle(getShellStyle() | SWT.RESIZE);
      }

      @Override
      protected void configureShell(Shell shell) {
         super.configureShell(shell);
         shell.setText("Report issue");
      }

      @Override
      protected Control createDialogArea(Composite parent) {
         Composite area = (Composite) super.createDialogArea(parent);
         ((GridLayout) area.getLayout()).numColumns = 1;
         text = new Text(area, SWT.MULTI | SWT.WRAP | SWT.BORDER | SWT.V_SCROLL);
         text.setText(initial);
         text.setSelection(initial.length());
         GridData td = new GridData(SWT.FILL, SWT.FILL, true, true);
         td.widthHint = 420;
         td.heightHint = 180;
         text.setLayoutData(td);
         return area;
      }

      @Override
      protected void createButtonsForButtonBar(Composite parent) {
         createButton(parent, IDialogConstants.OK_ID, "Copy", true);
         createButton(parent, IDialogConstants.CANCEL_ID, IDialogConstants.CANCEL_LABEL, false);
      }

      @Override
      protected void okPressed() {
         Clipboard clipboard = new Clipboard(getShell().getDisplay());
         try {
            clipboard.setContents(new Object[] { text.getText() }, new Transfer[] { TextTransfer.getInstance() });
         } finally {
            clipboard.dispose();
         }
         super.okPressed();
      }
   }
}
