package dev.sqlghost;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.widgets.Shell;

final class Diagnostics {
   /** The SQLite self-test (#84) runs on a worker; the dialog opens on the UI thread when it is done. */
   static void show(Shell shell) {
      var display = shell.getDisplay();
      Thread worker = new Thread(() -> {
         String index = MetadataStore.selfTest();
         display.asyncExec(() -> { if (!shell.isDisposed()) show(shell, index); });
      }, "SQL Ghost diagnostics");
      worker.setDaemon(true);
      worker.start();
   }

   private static void show(Shell shell, String index) {
      var bundle = Platform.getBundle("dev.sqlghost.dbeaver");
      String configuration = System.getProperty("osgi.configuration.area", "unavailable");
      var traces = PredictionDiagnostics.snapshot();
      String predictions = PredictionDiagnostics.enabled()
         ? "\n\nRecent prediction events (last 10; count -1 means unavailable):\n" +
            String.join("\n", traces.subList(Math.max(0, traces.size() - 10), traces.size()).stream().map(Object::toString).toList())
         : "\n\nPrediction diagnostics are off. To opt in for this session, start DBeaver with -Dsqlghost.predictionDiagnostics=true.";
      MessageDialog.openInformation(shell, "SQL Ghost Text diagnostics",
         "Active plugin: " + (bundle == null ? "unavailable" : bundle.getVersion()) +
         "\nDBeaver: " + System.getProperty("eclipse.buildId", "unavailable") +
         "\nConfiguration area: " + configuration +
         "\nMetadata index (on by default for PostgreSQL; per-connection opt-out): " + index +
         "\n" + CompletionProvider.describe() +
         "\n\nIf the plugin is listed as installed but its preferences are missing, compare this configuration area with the p2 profile in Installation Details. See DIAGNOSTICS-WINDOWS.md alongside the installation archive. Never replace bundles.info with a partial list." + predictions);
   }
}
