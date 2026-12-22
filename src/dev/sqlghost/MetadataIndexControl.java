package dev.sqlghost;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.eclipse.jface.preference.IPreferenceStore;

/**
 * #83 (ADR-001): controls of the persistent metadata index. On by default for every datasource whose identity can be verified
 * (PostgreSQL), with a per-datasource opt-out;
 * per-connection and global reset; cache epochs so that work started before a reset, opt-out or identity change can
 * never write or show its result afterwards; a workspace-private directory (POSIX 0700, no symbolic links, owned by
 * this user) or no index at all.
 */
final class MetadataIndexControl {
   static final String OPT_OUT = "metadataIndex.optOut";
   static final String SALT = "metadataIndex.salt";
   private static final Set<PosixFilePermission> PRIVATE_DIRECTORY = PosixFilePermissions.fromString("rwx------");

   /** A snapshot of the epochs a piece of work started under; stale once any of them moves. */
   record Ticket(String datasource, long global, long local) {}

   private final IPreferenceStore settings;
   private final Path root;
   private final AtomicLong global = new AtomicLong();
   private final Map<String, AtomicLong> local = new ConcurrentHashMap<>();

   MetadataIndexControl(IPreferenceStore settings, Path root) {
      this.settings = settings;
      this.root = root;
   }

   /** True unless the user turned the index off for this datasource. */
   boolean optedIn(String datasource) {
      return datasource != null && !optedOut().contains(datasource);
   }

   synchronized void optIn(String datasource, boolean enabled) {
      Set<String> all = optedOut();
      if (enabled ? all.remove(datasource) : all.add(datasource)) settings.setValue(OPT_OUT, String.join(" ", all));
      if (!enabled) reset(datasource);
   }

   private Set<String> optedOut() {
      Set<String> all = new LinkedHashSet<>();
      for (String id : settings.getString(OPT_OUT).split(" ")) if (!id.isBlank()) all.add(id);
      return all;
   }

   Ticket ticket(String datasource) {
      return new Ticket(datasource, global.get(), epoch(datasource).get());
   }

   /** True while nothing reset, disabled or re-identified the datasource since {@code ticket} was taken. */
   boolean current(Ticket ticket) {
      return ticket != null && ticket.global() == global.get() && ticket.local() == epoch(ticket.datasource()).get()
         && optedIn(ticket.datasource());
   }

   /** A known identity change (reconnect, role or catalog switch) without deleting what the new identity may reuse. */
   void invalidate(String datasource) {
      epoch(datasource).incrementAndGet();
   }

   /** Per-connection clear: cancels its work and deletes its shards and their SQLite sidecars. */
   synchronized void reset(String datasource) {
      epoch(datasource).incrementAndGet();
      delete(MetadataScope.datasourceDigest(salt(), datasource) + "-*");
   }

   /** Global reset: cancels all work and deletes every shard. */
   synchronized void resetAll() {
      global.incrementAndGet();
      delete("*");
   }

   /** The shard file of a verified scope, or null when the index is off or no private directory is available. */
   Path shard(Ticket ticket, MetadataScope scope) {
      if (scope == null || !current(ticket) || !ticket.datasource().equals(scope.datasource())) return null;
      Path directory = directory();
      return directory == null ? null : directory.resolve(scope.shard(salt()) + ".db");
   }

   /** The private index directory, created on first use; null (index unavailable) when it cannot be made private. */
   Path directory() {
      try {
         if (Files.isSymbolicLink(root)) return null;
         if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            Files.createDirectories(root.getParent());
            if (Files.getFileAttributeView(root.getParent(), PosixFileAttributeView.class) != null) {
               Files.createDirectory(root, PosixFilePermissions.asFileAttribute(PRIVATE_DIRECTORY));
            } else {
               Files.createDirectory(root); // Windows: the workspace state folder's own ACL applies (no POSIX view)
            }
         }
         if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return null;
         var posix = Files.getFileAttributeView(root, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
         if (posix != null) {
            var attributes = posix.readAttributes();
            if (!attributes.owner().getName().equals(System.getProperty("user.name"))) return null;
            if (!attributes.permissions().equals(PRIVATE_DIRECTORY)) posix.setPermissions(PRIVATE_DIRECTORY);
         }
         return root;
      } catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
         return null;
      }
   }

   synchronized byte[] salt() {
      String value = settings.getString(SALT);
      if (value.isEmpty()) {
         byte[] salt = new byte[32];
         new SecureRandom().nextBytes(salt);
         value = Base64.getEncoder().encodeToString(salt);
         settings.setValue(SALT, value);
      }
      return Base64.getDecoder().decode(value);
   }

   private AtomicLong epoch(String datasource) {
      return local.computeIfAbsent(datasource, ignored -> new AtomicLong());
   }

   /** Deletes every match; one that cannot be deleted does not stop the rest, and the failure is reported to the caller. */
   private void delete(String glob) {
      if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return;
      IOException failure = null;
      try (DirectoryStream<Path> files = Files.newDirectoryStream(root, glob)) {
         for (Path file : files) {
            try {
               Files.deleteIfExists(file);
            } catch (IOException e) {
               if (failure == null) failure = e; // a file still open by a reader; its epoch is already stale
               else failure.addSuppressed(e);
            }
         }
      } catch (IOException e) {
         if (failure == null) failure = e;
         else failure.addSuppressed(e);
      }
      if (failure != null) throw new java.io.UncheckedIOException("Saved names could not be deleted", failure);
   }
}
