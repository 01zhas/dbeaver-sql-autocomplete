package dev.sqlghost;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.navigator.DBNDataSource;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseFolder;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.navigator.DBNModel;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.navigator.DBNProject;
import org.jkiss.dbeaver.model.runtime.DefaultProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSEntityAttribute;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedure;
import org.jkiss.dbeaver.runtime.DBWorkbench;

/**
 * Database object names of every connection, from DBeaver's own navigator model (the tree the Database Navigator
 * shows), never straight from JDBC. A connection that is not connected is served from its names-only snapshot on disk
 * and is never connected by this plug-in. A connected one is walked on a background job: nodes DBeaver has already
 * loaded are read for free; with {@code deepIndex} the walk also loads schemas and table lists (what expanding the
 * tree does), but never columns or other details of an entity. Navigator events re-walk only the touched connection,
 * debounced. Nothing runs on the UI thread.
 */
final class SearchDbIndexer {
   static final int MAX_ITEMS = 100_000, MAX_LOADS = 2_000, MAX_DEPTH = 8;
   private static final Set<String> dirty = ConcurrentHashMap.newKeySet();
   private static final Set<String> snapshotsLoaded = ConcurrentHashMap.newKeySet();
   private static final java.util.Map<String, Integer> saved = new ConcurrentHashMap<>();
   private static boolean started;
   private static volatile boolean allDirty = true;
   private static final Job JOB = new Job("Search Everywhere: index databases") {
      @Override
      protected IStatus run(IProgressMonitor monitor) {
         try {
            runPass(monitor);
         } catch (RuntimeException e) {
            // an indexing failure must never surface as a DBeaver error; the next event retries
         }
         return Status.OK_STATUS;
      }
   };

   private SearchDbIndexer() {}

   static synchronized void start() {
      if (started) return;
      started = true;
      JOB.setSystem(true);
      JOB.setPriority(Job.DECORATE);
      try {
         DBWorkbench.getPlatform().getNavigatorModel().addListener(event -> {
            DBNNode node = event.getNode();
            if (node instanceof DBNDatabaseNode dn && dn.getDataSourceContainer() != null) {
               dirty.add(dn.getDataSourceContainer().getId());
               JOB.schedule(1500);
            }
         });
      } catch (RuntimeException e) {
         return; // no navigator model (headless): nothing to index
      }
      JOB.schedule(3000);
   }

   /** Re-walk connected databases now, e.g. when the popup opens; cheap if nothing changed. */
   static void refreshConnected() {
      allDirty = true;
      JOB.schedule(200);
   }

   static String source(DBPDataSourceContainer c) {
      return "db:" + c.getId();
   }

   private static Path snapshotFile(DBPDataSourceContainer c) {
      return SearchState.stateDir().resolve("db-" + c.getId().replaceAll("[^A-Za-z0-9_.-]", "_") + ".tsv");
   }

   private static void runPass(IProgressMonitor ipm) {
      DBNModel model = DBWorkbench.getPlatform().getNavigatorModel();
      var mon = new DefaultProgressMonitor(ipm);
      boolean all = allDirty;
      allDirty = false;
      boolean deep = SearchState.deepIndex();
      for (DBNProject p : model.getRoot().getProjects()) {
         if (p.getDatabases() == null) continue;
         for (DBNDataSource ds : p.getDatabases().getDataSources()) {
            if (ipm.isCanceled()) return;
            DBPDataSourceContainer c = ds.getDataSourceContainer();
            String src = source(c);
            if (snapshotsLoaded.add(c.getId())) {
               List<SearchItem> snap = SearchSnapshot.load(snapshotFile(c));
               if (!snap.isEmpty() && SearchState.INDEX.size(src) == 0) SearchState.INDEX.replace(src, snap);
               saved.put(c.getId(), snap.size());
            }
            boolean touched = dirty.remove(c.getId()) || all;
            if (!touched) continue;
            if (!c.isConnected()) {
               if (SearchState.INDEX.size(src) == 0) SearchState.INDEX.replace(src, List.of(connectionItem(ds)));
               continue;
            }
            List<SearchItem> items = new ArrayList<>();
            items.add(connectionItem(ds));
            int[] budget = {MAX_LOADS};
            walk(ds, ds.getNodeDisplayName(), 0, deep, SearchState.indexColumns(), budget, items, mon, ipm);
            if (ipm.isCanceled()) return;
            SearchState.INDEX.replace(src, items);
            if (saved.getOrDefault(c.getId(), -1) != items.size()) {
               try {
                  SearchSnapshot.save(snapshotFile(c), items);
                  saved.put(c.getId(), items.size());
               } catch (Exception ignored) {
                  // snapshot is optional
               }
            }
         }
      }
   }

   private static SearchItem connectionItem(DBNDataSource ds) {
      return new SearchItem(SearchItem.Kind.OBJECT, ds.getNodeDisplayName(), "Connection", ds.getNodeUri());
   }

   private static void walk(DBNDatabaseNode node, String path, int depth, boolean deep, boolean columns, int[] budget, List<SearchItem> out,
         DefaultProgressMonitor mon, IProgressMonitor ipm) {
      if (depth > MAX_DEPTH || out.size() >= MAX_ITEMS || ipm.isCanceled() || node.isDisposed()) return;
      boolean leaf = isLeaf(node);
      boolean column = node instanceof DBNDatabaseFolder f && DBSEntityAttribute.class.isAssignableFrom(
            f.getChildrenClass() == null ? Object.class : f.getChildrenClass());
      // Not loaded yet: only the user's own expanding loads it, except what the settings allow the walker to load.
      boolean mayLoad = deep && budget[0] > 0 && (!leaf || columns) && (!insideEntity(node) || (columns && column));
      if (node.needsInitialization()) {
         if (!mayLoad) return;
         budget[0]--;
      }
      DBNNode[] kids;
      try {
         kids = node.getChildren(mon);
      } catch (DBException | RuntimeException e) {
         return;
      }
      if (kids == null) return;
      for (DBNNode k : kids) {
         if (!(k instanceof DBNDatabaseNode kid) || kid.isDisposed()) continue;
         if (kid instanceof DBNDatabaseFolder) {
            walk(kid, path, depth + 1, deep, columns, budget, out, mon, ipm);
            continue;
         }
         if (!searchable(kid)) { // data types, privileges and similar: not what anyone searches for
            walk(kid, path, depth + 1, deep, columns, budget, out, mon, ipm);
            continue;
         }
         String type = kid.getNodeTypeLabel();
         out.add(new SearchItem(SearchItem.Kind.OBJECT, kid.getNodeDisplayName(), (type == null ? "" : type + " · ") + path, kid.getNodeUri()));
         walk(kid, path + " / " + kid.getNodeDisplayName(), depth + 1, deep, columns, budget, out, mon, ipm);
      }
   }

   private static boolean searchable(DBNDatabaseNode node) {
      DBSObject o = node.getObject();
      return o instanceof DBSEntity || o instanceof DBSEntityAttribute || o instanceof DBSProcedure
         || o instanceof org.jkiss.dbeaver.model.struct.DBSObjectContainer || o instanceof org.jkiss.dbeaver.model.struct.rdb.DBSSequence;
   }

   private static boolean insideEntity(DBNDatabaseNode n) {
      for (DBNNode p = n.getParentNode(); p instanceof DBNDatabaseNode d; p = d.getParentNode()) if (isLeaf(d)) return true;
      return false;
   }

   /** Tables, views and routines: their children (columns, ...) are read only if already loaded, never forced. */
   private static boolean isLeaf(DBNDatabaseNode node) {
      DBSObject o = node.getObject();
      return o instanceof DBSEntity || o instanceof DBSProcedure;
   }
}
