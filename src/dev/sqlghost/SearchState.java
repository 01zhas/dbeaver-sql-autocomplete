package dev.sqlghost;

import java.nio.file.Path;
import org.eclipse.core.runtime.Platform;

/** Search Everywhere: process-wide state (index, recents, state directory). Nothing here touches a database. */
final class SearchState {
   static final SearchIndex INDEX = new SearchIndex();
   static final SearchRecents RECENTS = new SearchRecents();
   static final SearchUseStats STATS = new SearchUseStats();
   private static volatile boolean loaded;

   static {
      INDEX.setBoost(STATS::boost);
   }

   private SearchState() {}

   static boolean enabled() {
      return GhostPreferences.STORE.getBoolean(GhostPreferences.SEARCH);
   }

   static boolean doubleShift() {
      return GhostPreferences.STORE.getBoolean(GhostPreferences.SEARCH_SHIFT);
   }

   /** Also load the columns of every table of connected databases (extra metadata queries). Default off. */
   static boolean indexColumns() {
      return GhostPreferences.STORE.getBoolean(GhostPreferences.SEARCH_COLUMNS);
   }

   /** Preload schemas, tables and views of connected databases in the background. Default off: the index grows from use. */
   static boolean deepIndex() {
      return GhostPreferences.STORE.getBoolean(GhostPreferences.SEARCH_DEEP);
   }

   /** Remember the words of the code of routines, views and tables the user opens. Default on. */
   static boolean indexCode() {
      return GhostPreferences.STORE.getBoolean(GhostPreferences.SEARCH_CODE);
   }

   /** Days after which an unused item is forgotten (multiplied by 1 + uses); 0 = never. */
   static int retentionDays() {
      return GhostPreferences.STORE.getInt(GhostPreferences.SEARCH_DAYS);
   }

   /** The catalog snapshots live next to the other SQL Ghost state, in the workspace. */
   static Path stateDir() {
      return Platform.getStateLocation(Platform.getBundle("dev.sqlghost.dbeaver")).toFile().toPath().resolve("catalog");
   }

   static synchronized void loadRecents() {
      if (loaded) return;
      loaded = true;
      RECENTS.load(stateDir().resolve("recents.txt"));
      STATS.load(stateDir().resolve("usage.tsv"));
   }

   static void saveRecents() {
      try {
         RECENTS.save(stateDir().resolve("recents.txt"));
         STATS.save(stateDir().resolve("usage.tsv"));
      } catch (Exception ignored) {
         // recents are a convenience; losing a write is harmless
      }
   }
}
