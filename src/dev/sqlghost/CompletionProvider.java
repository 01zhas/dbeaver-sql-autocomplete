package dev.sqlghost;

import org.eclipse.core.runtime.Platform;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.runtime.DBWorkbench;

/**
 * #89: exactly one completion provider, SQL Ghost Text or native DBeaver SQL Assist.
 *
 * <p>In Ghost mode DBeaver's own preference {@value #AUTO_ACTIVATION} is turned off only in memory (#92): its default
 * value in DBeaver's store is set to false for this session, and an explicit "true" in the saved preferences, which
 * equals DBeaver's default, is removed. Nothing that disables native completion is written to DBeaver's preference
 * file, so a crash, a killed process or an uninstall leaves native completion as the user had it. An explicit "false"
 * stays as it is. A value written to the file by 3.2.5 Beta 1 and 2 is put back at the next start. DBeaver applies
 * the change to open editors through its preference listener, and each editor routes the content-assist command
 * (Ctrl+Space) to the Ghost list. An editor whose effective store still enables native auto-activation (a
 * connection-specific override, #93) is not exclusive: Ghost stays inactive there and the editor says why.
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
   /** #93: shown in the status line of an editor where a connection setting keeps Ghost inactive. */
   static final String OVERRIDE_MESSAGE = "SQL Ghost Text is inactive in this editor: the connection's own SQL completion "
      + "settings turn on DBeaver auto-activation (Edit Connection → Editors → SQL Editor → Code Completion).";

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
         if (!"false".equals(GhostPreferences.STORE.getString(SAVED))) suppress(dbeaver);
      } else {
         restore(dbeaver);
      }
   }

   /** DBeaver's own default, read before the first in-memory change; null until then. */
   private static Boolean nativeDefault;

   /**
    * #92: native automatic completion off for this session without persisting it. A saved "false" written by an earlier
    * beta, or an explicit "true", is removed from the file (the user's value is in {@link #SAVED}), then the in-memory
    * default is set to false.
    */
   private static void suppress(DBPPreferenceStore dbeaver) {
      boolean before = dbeaver.getBoolean(AUTO_ACTIVATION);
      if (nativeDefault == null) nativeDefault = dbeaver.getDefaultBoolean(AUTO_ACTIVATION);
      if (!dbeaver.isDefault(AUTO_ACTIVATION)) {
         dbeaver.setToDefault(AUTO_ACTIVATION);
         saveDbeaver(dbeaver);
      }
      dbeaver.setDefault(AUTO_ACTIVATION, false);
      if (before) dbeaver.firePropertyChangeEvent(AUTO_ACTIVATION, true, false);
   }

   /** Puts back the user's native value (bundle stop, switch to native); the choice itself is kept. */
   static synchronized void restoreNative() {
      DBPPreferenceStore dbeaver = dbeaver();
      if (dbeaver != null) restore(dbeaver);
   }

   private static void restore(DBPPreferenceStore dbeaver) {
      String saved = GhostPreferences.STORE.getString(SAVED);
      if (saved.isEmpty()) return;
      boolean before = dbeaver.getBoolean(AUTO_ACTIVATION);
      if (nativeDefault != null) dbeaver.setDefault(AUTO_ACTIVATION, nativeDefault);
      nativeDefault = null;
      if (saved.equals(DEFAULT)) {
         if (!dbeaver.isDefault(AUTO_ACTIVATION)) dbeaver.setToDefault(AUTO_ACTIVATION);
      } else if (Boolean.parseBoolean(saved) != dbeaver.getBoolean(AUTO_ACTIVATION)) {
         dbeaver.setValue(AUTO_ACTIVATION, Boolean.parseBoolean(saved));
      }
      saveDbeaver(dbeaver);
      boolean after = dbeaver.getBoolean(AUTO_ACTIVATION);
      if (before != after) dbeaver.firePropertyChangeEvent(AUTO_ACTIVATION, before, after);
      GhostPreferences.STORE.setToDefault(SAVED);
      save();
   }

   /**
    * #93: names of connections whose own settings turn native auto-activation on while it is off globally, so Ghost
    * stays inactive in their editors. Empty when Ghost is not chosen or nothing overrides it.
    */
   static java.util.List<String> overridingConnections() {
      var names = new java.util.ArrayList<String>();
      DBPPreferenceStore global = dbeaver();
      if (global == null || !ghostChosen() || !nativeSuppressed(global)) return names;
      try {
         for (var project : DBWorkbench.getPlatform().getWorkspace().getProjects()) {
            var registry = project.getDataSourceRegistry();
            if (registry == null) continue;
            for (var container : registry.getDataSources())
               if (!nativeSuppressed(container.getPreferenceStore())) names.add(container.getName());
         }
      } catch (RuntimeException | LinkageError unavailable) {
         // no workspace yet: nothing to report
      }
      return names;
   }

   /** The Diagnostics line: the chosen provider and, #93, connections that keep Ghost inactive in their editors. */
   static String describe() {
      String chosen = chosen();
      var overriding = overridingConnections();
      return "Completion provider: " + (chosen.isEmpty() ? "not chosen (native)" : chosen)
         + (overriding.isEmpty() ? "" : "; Ghost inactive in editors of " + String.join(", ", overriding)
            + " (their own SQL completion settings turn on DBeaver auto-activation)");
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
