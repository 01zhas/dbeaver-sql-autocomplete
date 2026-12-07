package dev.sqlghost;

/** #72: recognises a plug-in JAR that P2 stored in the OSGi cache, which -clean deletes. */
public class OsgiCacheInstallTest {
   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   public static void main(String[] args) {
      check(HistoryCapture.runsFromOsgiCache("reference:file:/Users/a/Applications/DBeaver.app/Contents/Eclipse/configuration/org.eclipse.osgi/105/data/ab12/plugins/dev.sqlghost.dbeaver_3.2.5.jar"),
         "macOS cache install");
      check(HistoryCapture.runsFromOsgiCache("file:C:\\Users\\a\\AppData\\Local\\DBeaver\\configuration\\org.eclipse.osgi\\108\\data\\x\\p.jar"), "Windows cache install");
      check(!HistoryCapture.runsFromOsgiCache("reference:file:plugins/dev.sqlghost.dbeaver_3.2.5.jar"), "bundle pool, relative path");
      check(!HistoryCapture.runsFromOsgiCache("initial@reference:file:/opt/dbeaver/plugins/dev.sqlghost.dbeaver_3.2.5.jar"), "plugins directory");
      check(!HistoryCapture.runsFromOsgiCache("reference:file:/opt/dbeaver/dropins/dev.sqlghost.dbeaver_3.2.5.jar"), "dropins");
      check(!HistoryCapture.runsFromOsgiCache(null), "unknown location");
      System.out.println("OSGi cache install detection passed");
   }
}
