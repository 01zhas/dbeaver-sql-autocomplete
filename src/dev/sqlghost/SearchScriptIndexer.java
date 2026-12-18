package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceChangeEvent;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;

/** Script files (*.sql) of all workspace projects, re-scanned (debounced) after resource changes. File names only. */
final class SearchScriptIndexer {
   static final String SOURCE = "scripts";
   static final int MAX = 50_000;
   private static boolean started;
   private static final Job JOB = new Job("Search Everywhere: index scripts") {
      @Override
      protected IStatus run(IProgressMonitor monitor) {
         List<SearchItem> items = new ArrayList<>();
         try {
            ResourcesPlugin.getWorkspace().getRoot().accept(r -> {
               if (monitor.isCanceled() || items.size() >= MAX) return false;
               if (r.getType() == IResource.FILE && "sql".equalsIgnoreCase(r.getFileExtension())) {
                  IResource parent = r.getParent();
                  items.add(new SearchItem(SearchItem.Kind.SCRIPT, r.getName(), parent.getFullPath().toString(),
                        r.getFullPath().toString()));
               }
               return !r.isHidden() && !r.isTeamPrivateMember();
            });
         } catch (Exception e) {
            return Status.OK_STATUS; // a failed scan keeps the previous list
         }
         if (!monitor.isCanceled()) SearchState.INDEX.replace(SOURCE, items);
         return Status.OK_STATUS;
      }
   };

   private SearchScriptIndexer() {}

   static synchronized void start() {
      if (started) return;
      started = true;
      JOB.setSystem(true);
      JOB.setPriority(Job.DECORATE);
      ResourcesPlugin.getWorkspace().addResourceChangeListener(e -> {
         if (e.getType() == IResourceChangeEvent.POST_CHANGE && e.getDelta() != null) apply(e.getDelta());
      }, IResourceChangeEvent.POST_CHANGE);
      JOB.schedule(1500);
   }

   /** Resource delta: only the changed *.sql files are added or dropped (rename = drop + add); no rescan. */
   private static void apply(org.eclipse.core.resources.IResourceDelta delta) {
      List<SearchItem> add = new ArrayList<>();
      java.util.Set<String> drop = new java.util.HashSet<>();
      try {
         delta.accept(d -> {
            IResource r = d.getResource();
            if (r.getType() != IResource.FILE || !"sql".equalsIgnoreCase(r.getFileExtension())) return true;
            int k = d.getKind();
            if (k == org.eclipse.core.resources.IResourceDelta.REMOVED) drop.add(r.getFullPath().toString());
            else if (k == org.eclipse.core.resources.IResourceDelta.ADDED)
               add.add(new SearchItem(SearchItem.Kind.SCRIPT, r.getName(), r.getParent().getFullPath().toString(), r.getFullPath().toString()));
            return false;
         });
      } catch (Exception e) {
         JOB.schedule(2000); // fall back to a full scan
         return;
      }
      if (!add.isEmpty() || !drop.isEmpty()) SearchState.INDEX.patch(SOURCE, i -> drop.contains(i.key()), add);
   }

   static IFile file(String path) {
      var r = ResourcesPlugin.getWorkspace().getRoot().findMember(path);
      return r instanceof IFile f && f.exists() ? f : null;
   }
}
