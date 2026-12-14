package dev.sqlghost;

/** Text of a bug report: which plug-in, its version, DBeaver version and platform. Nothing else, nothing sensitive. */
final class IssueReport {
   private IssueReport() {
   }

   static String text(String plugin, String pluginVersion, String dbeaver, String platform) {
      return "Plugin: " + plugin + " " + pluginVersion + "\nDBeaver: " + dbeaver + "\nPlatform: " + platform
            + "\n\nWhat happened:\n";
   }
}
