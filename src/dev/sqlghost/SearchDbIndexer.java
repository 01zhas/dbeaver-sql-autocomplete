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
   /** A node that changed ({@code node} null: it was removed) and the URI it had. */
   private record Change(String datasource, String uri, DBNDatabaseNode node) {}

   private static final java.util.Queue<Change> EVENTS = new java.util.concurrent.ConcurrentLinkedQueue<>();
   private static final java.util.Map<String, String> CONNECTION_NAMES = new ConcurrentHashMap<>();
   private static boolean started;
   private static volatile boolean allDirty = true;
   private static final Job JOB = new Job("Search Everywhere: index databases") {
      @Override
      protected IStatus run(IProgressMonitor monitor) {
         try {
            runPass(monitor);
            saveDirty();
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
            if (node instanceof DBNDatabaseNode dn && dn.getDataSourceContainer() != null && !(dn instanceof DBNDataSource)) {
               // Event-driven, like a file index fed by a change journal: only the touched subtree is updated.
               EVENTS.add(new Change(dn.getDataSourceContainer().getId(), dn.getNodeUri(),
                  event.getAction() == org.jkiss.dbeaver.model.navigator.DBNEvent.Action.REMOVE ? null : dn));
               JOB.schedule(1000);
            } else if (node instanceof DBNDataSource ds) { // connect, disconnect, refresh of the whole connection
               dirty.add(ds.getDataSourceContainer().getId());
               JOB.schedule(1500);
            }
         });
      } catch (RuntimeException e) {
         return; // no navigator model (headless): nothing to index
      }
      JOB.schedule(3000);
      org.eclipse.swt.widgets.Display.getDefault().asyncExec(SearchDbIndexer::watchUserWork);
   }

   /**
    * What the user works with is remembered: a node expanded in a tree, or an editor opened on an object (table, view,
    * procedure DDL). DBeaver loads those nodes itself; this only reads them a moment later (no request of ours).
    */
   private static void watchUserWork() {
      try {
         org.eclipse.swt.widgets.Display.getDefault().addFilter(org.eclipse.swt.SWT.Expand, e -> {
            if (e.item != null && e.item.getData() instanceof DBNDatabaseNode dn) { touchLater(dn); readFolderCodeLater(dn); }
         });
         var window = org.eclipse.ui.PlatformUI.getWorkbench().getActiveWorkbenchWindow();
         if (window == null) return;
         window.getPartService().addPartListener(new org.eclipse.ui.IPartListener2() {
            @Override
            public void partOpened(org.eclipse.ui.IWorkbenchPartReference ref) {
               if (!(ref instanceof org.eclipse.ui.IEditorReference er)) return;
               try {
                  var input = er.getEditorInput();
                  DBNDatabaseNode node = input instanceof org.jkiss.dbeaver.ui.editors.IDatabaseEditorInput die ? die.getNavigatorNode()
                     : input == null ? null : input.getAdapter(DBNDatabaseNode.class);
                  if (node == null && input != null) node = input.getAdapter(org.jkiss.dbeaver.model.navigator.DBNNode.class) instanceof DBNDatabaseNode n ? n : null;
                  if (node != null) { touchLater(node); readCodeLater(node); }
               } catch (Exception | LinkageError ignored) {
                  // not an object editor
               }
            }
         });
      } catch (RuntimeException | LinkageError ignored) {
         // best effort
      }
   }

   /**
    * An editor was opened on a routine, view or table: read its definition (DBeaver's DDL text, the same the DDL tab
    * shows) in the background and remember its words. Never for a bulk of objects; only what the user opens.
    */
   private static void readCodeLater(DBNDatabaseNode node) {
      if (!SearchState.indexCode() || !(node.getObject() instanceof org.jkiss.dbeaver.model.DBPScriptObject script)) return;
      var container = node.getDataSourceContainer();
      if (container == null || !container.isConnected()) return;
      Job job = new Job("Search Everywhere: remember code") {
         @Override
         protected IStatus run(IProgressMonitor monitor) {
            if (readCode(node, container.getId(), new DefaultProgressMonitor(monitor))) {
               dirtySaves.add(container.getId());
               JOB.schedule(1000);
            }
            return Status.OK_STATUS;
         }
      };
      job.setSystem(true);
      job.setPriority(Job.DECORATE);
      job.schedule(2500);
   }

   /**
    * The user expanded a folder of routines or views: remember the words of their code too, a few at a time in the
    * background (at most {@value #FOLDER_CODE_MAX} objects per expansion, only those not read yet; tables give their column names).
    */
   private static final int FOLDER_CODE_MAX = 300;

   private static void readFolderCodeLater(DBNDatabaseNode folder) {
      if (!SearchState.indexCode() || !(folder instanceof DBNDatabaseFolder) || folder.getDataSourceContainer() == null) return;
      var container = folder.getDataSourceContainer();
      if (!container.isConnected()) return;
      Job job = new Job("Search Everywhere: remember routine code") {
         @Override
         protected IStatus run(IProgressMonitor monitor) {
            try {
               DefaultProgressMonitor mon = new DefaultProgressMonitor(monitor);
               java.util.Set<String> known = new java.util.HashSet<>();
               for (SearchItem i : SearchState.INDEX.items(SearchCode.source(container.getId()))) known.add(SearchCode.objectUri(i.key()));
               DBNNode[] kids = folder.getChildren(mon); // already loaded when the user expanded it
               int done = 0;
               for (DBNNode kid : kids == null ? new DBNNode[0] : kids) {
                  if (monitor.isCanceled() || done >= FOLDER_CODE_MAX) break;
                  if (!(kid instanceof DBNDatabaseNode dn) || known.contains(dn.getNodeUri())) continue;
                  if (codeBearing(dn) ? readCode(dn, container.getId(), mon) : readColumns(dn, container.getId(), mon)) done++;
               }
               if (done > 0) { dirtySaves.add(container.getId()); JOB.schedule(1000); }
            } catch (Exception | LinkageError e) {
               // folder not readable now: the next expansion retries
            }
            return Status.OK_STATUS;
         }
      };
      job.setSystem(true);
      job.setPriority(Job.DECORATE);
      job.schedule(2000);
   }

   /** Routines and views have a body worth searching (tables: columns only, or the DDL when their editor is opened). */
   private static boolean codeBearing(DBNDatabaseNode n) {
      DBSObject o = n.getObject();
      if (o instanceof DBSProcedure) return true;
      return o instanceof DBSEntity e && e.getEntityType() != null && e.getEntityType().toString().toUpperCase(java.util.Locale.ROOT).contains("VIEW");
   }

   /** A table's column names (one batched metadata read per schema in DBeaver), stored like words of code. */
   private static boolean readColumns(DBNDatabaseNode node, String datasource, DefaultProgressMonitor mon) {
      if (!(node.getObject() instanceof DBSEntity entity) || codeBearing(node)) return false;
      try {
         var attrs = entity.getAttributes(mon);
         if (attrs == null) return false;
         StringBuilder sb = new StringBuilder();
         for (DBSEntityAttribute a : attrs) sb.append(a.getName()).append(' ');
         if (sb.length() == 0) return false;
         SearchCode.store(datasource, node.getNodeUri(), node.getNodeDisplayName(), node.getNodeTypeLabel(), SearchCode.identifierWords(sb, node.getNodeDisplayName()));
         return true;
      } catch (Exception | LinkageError e) {
         return false;
      }
   }

   private static boolean readCode(DBNDatabaseNode node, String datasource, DefaultProgressMonitor mon) {
      if (!(node.getObject() instanceof org.jkiss.dbeaver.model.DBPScriptObject script)) return false;
      try {
         String text = script.getObjectDefinitionText(mon, java.util.Map.of());
         if (text == null || text.isBlank()) return false;
         var db = node.getDataSourceContainer().getDataSource();
         String dialect = db == null ? "" : db.getSQLDialect().getDialectId().toLowerCase(java.util.Locale.ROOT);
         boolean quotedIdentifiers = dialect.contains("postgres") || dialect.contains("oracle");
         SearchCode.store(datasource, node.getNodeUri(), node.getNodeDisplayName(), node.getNodeTypeLabel(), SearchCode.words(text, node.getNodeDisplayName(), quotedIdentifiers));
         return true;
      } catch (Exception | LinkageError e) {
         return false;
      }
   }

   private static void touchLater(DBNDatabaseNode node) {
      if (node instanceof DBNDataSource || node.getDataSourceContainer() == null) return;
      Change change = new Change(node.getDataSourceContainer().getId(), node.getNodeUri(), node);
      EVENTS.add(change);
      JOB.schedule(1500);
      // Children load in DBeaver's own job after the click; read again once they have arrived.
      org.eclipse.swt.widgets.Display.getDefault().timerExec(5000, () -> { EVENTS.add(change); JOB.schedule(0); });
   }

   /** Re-walk connected databases now, e.g. when the popup opens; cheap if nothing changed. */
   static void refreshConnected() {
      allDirty = true;
      JOB.schedule(200);
   }

   /** A stale entry was removed from this source: save the snapshot soon so it does not come back after a restart. */
   static void forgot(String source) {
      if (source != null && (source.startsWith("db:") || source.startsWith("code:"))) {
         dirtySaves.add(source.substring(source.indexOf(':') + 1));
         JOB.schedule(500);
      }
   }

   static String source(DBPDataSourceContainer c) {
      return "db:" + c.getId();
   }

   private static Path snapshotFile(DBPDataSourceContainer c) {
      return snapshotFile(c.getId());
   }

   private static Path snapshotFile(String id) {
      return SearchState.stateDir().resolve("db-" + id.replaceAll("[^A-Za-z0-9_.-]", "_") + ".tsv");
   }

   /** Writes the snapshots of connections whose names changed, once per pass (atomic file, names only). */
   private static void saveDirty() {
      for (String id : new ArrayList<>(dirtySaves)) {
         dirtySaves.remove(id);
         // Tables now listed from the navigator no longer need their "used" twin in the results.
         java.util.Set<String> listed = new java.util.HashSet<>();
         for (SearchItem i : SearchState.INDEX.items("db:" + id)) listed.add(i.name().toLowerCase(java.util.Locale.ROOT));
         SearchUsage.resolved(id, CONNECTION_NAMES.getOrDefault(id, ""), listed);
         // Forget by disuse (days x (1 + uses)); new items start their clock now.
         int days = SearchState.retentionDays();
         List<SearchItem> current = SearchState.INDEX.items("db:" + id);
         for (SearchItem i : current) SearchState.STATS.touch(i.id());
         java.util.Set<String> expired = new java.util.HashSet<>();
         for (SearchItem i : current) if (SearchState.STATS.expired(i.id(), days)) expired.add(i.key());
         if (!expired.isEmpty()) SearchState.INDEX.patch("db:" + id, i -> expired.contains(i.key()), List.of());
         SearchCode.save(id, days);
         SearchState.STATS.prune(days);
         SearchState.saveRecents();
         try {
            SearchSnapshot.save(snapshotFile(id), SearchState.INDEX.items("db:" + id));
         } catch (Exception ignored) {
            // snapshot is optional
         }
      }
   }

   /** Applies queued node changes to the index: remove the subtree by URI prefix, add what is loaded under the node now. */
   private static void applyChanges(DefaultProgressMonitor mon, IProgressMonitor ipm) {
      Change c;
      java.util.Set<String> touched = new java.util.HashSet<>();
      while ((c = EVENTS.poll()) != null && !ipm.isCanceled()) {
         String src = "db:" + c.datasource();
         String uri = c.uri();
         List<SearchItem> add = new ArrayList<>();
         if (c.node() != null && !c.node().isDisposed()) {
            DBNDatabaseNode n = c.node();
            if (!(n instanceof DBNDatabaseFolder) && searchable(n)) {
               add.add(new SearchItem(SearchItem.Kind.OBJECT, n.getNodeDisplayName(), detail(n, pathOf(n.getParentNode())), uri));
            }
            walk(n, pathOf(n), 0, false, SearchState.indexColumns(), new int[] {0}, add, mon, ipm);
         }
         if (c.node() == null) SearchCode.drop(c.datasource(), uri);
         if (c.node() == null) SearchState.INDEX.patch(src, i -> i.key().equals(uri) || i.key().startsWith(uri + "/"), add);
         else SearchState.INDEX.merge(src, add);
         touched.add(c.datasource());
      }
      dirtySaves.addAll(touched);
   }

   private static final java.util.Set<String> dirtySaves = ConcurrentHashMap.newKeySet();

   private static String detail(DBNDatabaseNode n, String path) {
      String type = n.getNodeTypeLabel();
      return (type == null ? "" : type + " · ") + path;
   }

   /** "connection / schema / table" of a node's ancestors (folders skipped). */
   private static String pathOf(DBNNode node) {
      java.util.ArrayDeque<String> names = new java.util.ArrayDeque<>();
      for (DBNNode p = node; p instanceof DBNDatabaseNode d; p = d.getParentNode()) {
         if (!(d instanceof DBNDatabaseFolder)) names.addFirst(d.getNodeDisplayName());
      }
      return String.join(" / ", names);
   }

   private static void runPass(IProgressMonitor ipm) {
      DBNModel model = DBWorkbench.getPlatform().getNavigatorModel();
      var mon = new DefaultProgressMonitor(ipm);
      applyChanges(mon, ipm);
      boolean all = allDirty;
      allDirty = false;
      boolean deep = SearchState.deepIndex();
      for (DBNProject p : model.getRoot().getProjects()) {
         if (p.getDatabases() == null) continue;
         for (DBNDataSource ds : p.getDatabases().getDataSources()) {
            if (ipm.isCanceled()) return;
            DBPDataSourceContainer c = ds.getDataSourceContainer();
            CONNECTION_NAMES.put(c.getId(), c.getName());
            String src = source(c);
            if (snapshotsLoaded.add(c.getId())) {
               List<SearchItem> snap = SearchSnapshot.load(snapshotFile(c));
               if (!snap.isEmpty() && SearchState.INDEX.size(src) == 0) SearchState.INDEX.replace(src, snap);
               SearchUsage.restore(c.getId(), c.getName());
               SearchCode.restore(c.getId());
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
            SearchState.INDEX.merge(src, items);
            dirtySaves.add(c.getId());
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
