package dev.sqlghost;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.widgets.Shell;

final class Diagnostics {
   static void show(Shell shell) {
      var bundle = Platform.getBundle("dev.sqlghost.dbeaver");
      String configuration = System.getProperty("osgi.configuration.area", "unavailable");
      MessageDialog.openInformation(shell, "SQL Ghost Text diagnostics",
         "Active plugin: " + (bundle == null ? "unavailable" : bundle.getVersion()) +
         "\nDBeaver: " + System.getProperty("eclipse.buildId", "unavailable") +
         "\nConfiguration area: " + configuration +
         "\n\nIf the plugin is listed as installed but its preferences are missing, compare this configuration area with the p2 profile in Installation Details. See DIAGNOSTICS-WINDOWS.md alongside the installation archive. Never replace bundles.info with a partial list.");
   }
}
