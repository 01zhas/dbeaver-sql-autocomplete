package dev.sqlghost;

import org.eclipse.core.runtime.Platform;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.runtime.DBWorkbench;

/**
 * #89: exactly one completion provider, SQL Ghost Text or native DBeaver SQL Assist.
 *
 * <p>In Ghost mode DBeaver's own preference {@value #AUTO_ACTIVATION} is turned off (DBeaver applies it to open editors
 * through its preference listener) and each editor routes the content-assist command (Ctrl+Space) to the Ghost list.
 * The user's previous value is saved and restored when switching to native, and before every workbench shutdown, so
 * an uninstall leaves DBeaver as it was (a crash or a killed process cannot restore it: switch to native first). An editor whose effective store still enables native auto-activation (for example a
 * connection-specific override) is not exclusive: Ghost stays inactive there instead of competing.
 * Until a provider is chosen only native completion runs.
 */
final class CompletionProvider {
   static final String KEY = "completionProvider";
   static final String GHOST = "ghost", NATIVE = "native";
   /** DBeaver's SQL editor preference for automatic content assist (SQLPreferenceConstants.ENABLE_AUTO_ACTIVATION). */
   static final String AUTO_ACTIVATION = "SQLEditor.ContentAssistant.auto.activation.enable";
   /** Our record of the user's value: "default", "true" or "false"; absent when nothing is suppressed. */
   static final String SAVED = "savedNativeAutoActivation";
   private static final String DEFAULT = "default";

   private CompletionProvider() {}

   /** "ghost", "native" or "" (not chosen yet). An old "Off" suggestion mode counts as a choice of native. */
   static String chosen() {
      String value = GhostPreferences.STORE.getString(KEY);
      if (value.isEmpty() && "off".equals(GhostPreferences.STORE.getString(GhostPreferences.MODE))) return NATIVE;
      return GHOST.equals(value) || NATIVE.equals(value) ? value : "";
   }

   static boolean ghostChosen() {
      return !Platform.isRunning() || GHOST.equals(chosen());
   }

   /** Records the choice, migrates "Off", and applies it to DBeaver's preferences. */
   static void choose(String provider) {
      GhostPreferences.STORE.setValue(KEY, provider);
      if ("off".equals(GhostPreferences.STORE.getString(GhostPreferences.MODE))) GhostPreferences.STORE.setValue(GhostPreferences.MODE, "auto");
      save();
      apply();
   }

   private static boolean shutdownHook;

   /** Brings DBeaver's native preference in line with the current choice. Safe to call repeatedly. */
   static synchronized void apply() {
      DBPPreferenceStore dbeaver = dbeaver();
      if (dbeaver == null) return;
      if (!shutdownHook && org.eclipse.ui.PlatformUI.isWorkbenchRunning()) {
         // Restore before DBeaver saves its preferences on exit, so an uninstall (effective at the next start) leaves
         // native completion as the user had it; the next start re-applies the Ghost choice.
         org.eclipse.ui.PlatformUI.getWorkbench().addWorkbenchListener(new org.eclipse.ui.IWorkbenchListener() {
            @Override public boolean preShutdown(org.eclipse.ui.IWorkbench workbench, boolean forced) {
               restoreNative();
               return true;
            }
            @Override public void postShutdown(org.eclipse.ui.IWorkbench workbench) {}
         });
         shutdownHook = true;
      }
      if (ghostChosen()) {
         if (GhostPreferences.STORE.getString(SAVED).isEmpty()) {
            GhostPreferences.STORE.setValue(SAVED, dbeaver.isDefault(AUTO_ACTIVATION) ? DEFAULT : Boolean.toString(dbeaver.getBoolean(AUTO_ACTIVATION)));
            save();
         }
         if (dbeaver.getBoolean(AUTO_ACTIVATION)) {
            dbeaver.setValue(AUTO_ACTIVATION, false);
            saveDbeaver(dbeaver);
         }
      } else {
         restore(dbeaver);
      }
   }

   /** Puts back the user's native value (bundle stop, switch to native); the choice itself is kept. */
   static synchronized void restoreNative() {
      DBPPreferenceStore dbeaver = dbeaver();
      if (dbeaver != null) restore(dbeaver);
   }

   private static void restore(DBPPreferenceStore dbeaver) {
      String saved = GhostPreferences.STORE.getString(SAVED);
      if (saved.isEmpty()) return;
      if (saved.equals(DEFAULT)) dbeaver.setToDefault(AUTO_ACTIVATION);
      else dbeaver.setValue(AUTO_ACTIVATION, Boolean.parseBoolean(saved));
      saveDbeaver(dbeaver);
      GhostPreferences.STORE.setToDefault(SAVED);
      save();
   }

   /** True when native automatic completion is off in {@code effective}, the store an editor actually reads. */
   static boolean nativeSuppressed(DBPPreferenceStore effective) {
      return effective == null ? !Platform.isRunning() : !effective.getBoolean(AUTO_ACTIVATION);
   }

   static DBPPreferenceStore dbeaver() {
      if (!Platform.isRunning()) return null;
      try {
         return DBWorkbench.getPlatform().getPreferenceStore();
      } catch (RuntimeException | LinkageError unavailable) {
         return null;
      }
   }

   private static void saveDbeaver(DBPPreferenceStore dbeaver) {
      try {
         dbeaver.save();
      } catch (java.io.IOException ignored) {
         // kept in memory; DBeaver saves its store again on exit
      }
   }

   private static void save() {
      try {
         GhostPreferences.STORE.save();
      } catch (java.io.IOException ignored) {
         // the in-memory value still applies to this session
      }
   }
}
