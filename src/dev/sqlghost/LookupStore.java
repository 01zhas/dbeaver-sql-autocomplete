package dev.sqlghost;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The table, schema and column name lists (the whole column list of a relation) a datasource answered, kept on disk (names only, one file per datasource) so the
 * first list after a restart or in a new script is not empty while the server is asked again. Saved names are never
 * proof: they are loaded as stale, incomplete entries that the next lookup revalidates. A damaged file is ignored.
 */
final class LookupStore implements AutoCloseable {
   // A real identifier "null" must never collide with an unspecified catalog or schema.
   record Key(String catalog, String schema, String explicitText, boolean explicitQuoted, String bucket) {}
   record Entry(String catalog, String schema, String explicitText, boolean explicitQuoted, String bucket, List<String> names) {
      Entry { names = List.copyOf(names); }
      Key id() { return new Key(catalog, schema, explicitText, explicitQuoted, bucket); }
   }

   private static final int MAX_ENTRIES = 256, MAX_COLUMN_ENTRIES = 96, FLUSH_SECONDS = 3;
   private final Path directory;
   private final Map<String, Page> byConnection = new java.util.HashMap<>();
   private final java.util.Set<String> dirty = new java.util.HashSet<>();
   private final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor(task -> {
      Thread thread = new Thread(task, "SQL Ghost lookup store");
      thread.setDaemon(true);
      return thread;
   });
   private ScheduledFuture<?> scheduled;
   private boolean closed;
   private final java.util.function.BiConsumer<String, Throwable> warn;

   /** Guarded by the store monitor. Only the writer touches the filesystem. */
   private static final class Page {
      final Map<Key, Entry> entries = new LinkedHashMap<>();
      final java.util.Set<Runnable> waiters = new java.util.LinkedHashSet<>();
      final CountDownLatch loaded = new CountDownLatch(1);
      List<Entry> snapshot;

      void trim() {
         // Column lists (bucket starts with \u0004) never push out table lists or function catalogs: their own quota, oldest first.
         int columns = (int) entries.values().stream().filter(e -> e.bucket().startsWith("\u0004")).count();
         for (var it = entries.entrySet().iterator(); it.hasNext() && columns > MAX_COLUMN_ENTRIES;)
            if (it.next().getValue().bucket().startsWith("\u0004")) { it.remove(); columns--; }
         while (entries.size() > MAX_ENTRIES) entries.remove(entries.keySet().iterator().next());
      }

      List<Entry> snapshot() {
         if (snapshot == null) snapshot = List.copyOf(entries.values());
         return snapshot;
      }
   }

   LookupStore(Path directory) {
      this(directory, (message, error) -> System.getLogger("SQL Ghost").log(System.Logger.Level.WARNING, message, error));
   }

   LookupStore(Path directory, java.util.function.BiConsumer<String, Throwable> warn) {
      this.warn = warn;
      this.directory = directory;
   }

   private Page page(String connection) {
      return byConnection.computeIfAbsent(connection, name -> {
         Page page = new Page();
         writer.execute(() -> restore(name, page));
         return page;
      });
   }

   private void restore(String connection, Page page) {
      long started = System.nanoTime();
      var disk = new LinkedHashMap<Key, Entry>();
      try {
         for (Entry entry : load(file(connection), connection)) disk.put(entry.id(), entry);
      } catch (java.nio.file.NoSuchFileException absent) {
         // First use of this datasource.
      } catch (IOException | RuntimeException error) {
         warn.accept("SQL Ghost cache read failed", error);
         keepUnreadable(file(connection));
      }
      List<Runnable> callbacks;
      synchronized (this) {
         if (page != byConnection.get(connection)) return; // invalidated while reading
         // A response received during the read always wins, including a successful empty answer.
         for (var change : page.entries.entrySet()) {
            disk.remove(change.getKey());
            if (!change.getValue().names().isEmpty()) disk.put(change.getKey(), change.getValue());
         }
         page.entries.clear();
         page.entries.putAll(disk);
         page.trim();
         page.snapshot = null;
         page.loaded.countDown();
         callbacks = closed || page.entries.isEmpty() ? List.of() : List.copyOf(page.waiters);
         page.waiters.clear();
      }
      long elapsed = System.nanoTime() - started;
      if (LatencyLog.slow(elapsed)) LatencyLog.event("disk-read", 0, connection, elapsed,
         "entries=" + disk.size() + " waiters=" + callbacks.size());
      for (var callback : callbacks) {
         try { callback.run(); }
         catch (RuntimeException error) { warn.accept("SQL Ghost cache notification failed", error); }
      }
   }

   /**
    * A file that could not be read (another format, a damaged header) is moved aside, never overwritten by the next save:
    * the lists in it may be readable by the version that wrote it, and a restart must not turn one bad read into a loss.
    */
   private void keepUnreadable(Path file) {
      try {
         Files.move(file, file.resolveSibling(file.getFileName() + ".unreadable"), StandardCopyOption.REPLACE_EXISTING);
      } catch (IOException | RuntimeException ignored) {
         // Nothing to keep, or the folder is not writable: the save fails the same way.
      }
   }

   synchronized void put(String connection, Entry entry) {
      if (closed || connection == null) return;
      var page = page(connection);
      var id = entry.id();
      var previous = page.entries.get(id);
      boolean loading = page.loaded.getCount() != 0;
      if (entry.equals(previous)) { // unchanged: only its recency, so a big list is not the first to go
         page.entries.remove(id);
         page.entries.put(id, previous);
         return;
      }
      if (!loading && previous == null && entry.names().isEmpty()) return;
      page.entries.remove(id);
      // While restoring, keep an empty answer as a tombstone until the merge.
      if (loading || !entry.names().isEmpty()) page.entries.put(id, entry);
      page.trim();
      page.snapshot = null;
      changed(connection);
   }

   private void changed(String connection) {
      dirty.add(connection);
      if (scheduled == null) scheduled = writer.schedule(this::flush, FLUSH_SECONDS, TimeUnit.SECONDS);
   }

   /** Blocking barrier for tests. Editor and metadata workers use the nonblocking methods below. */
   List<Entry> read(String connection) {
      Page page;
      synchronized (this) {
         if (closed || connection == null) return List.of();
         page = page(connection);
      }
      try { page.loaded.await(); }
      catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return List.of(); }
      synchronized (this) { return byConnection.get(connection).snapshot(); }
   }

   synchronized void preload(String connection) {
      if (!closed && connection != null) page(connection);
   }

   private Page current(String connection, Runnable ready) {
      if (closed || connection == null) return null;
      var page = page(connection);
      if (page.loaded.getCount() != 0 && ready != null && page.waiters.size() < 128) page.waiters.add(ready);
      return page;
   }

   synchronized List<Entry> readLoaded(String connection, Runnable ready) {
      var page = current(connection, ready);
      if (page == null) return List.of();
      return page.loaded.getCount() == 0 ? page.snapshot() : null;
   }

   synchronized Entry find(String connection, Key key, Runnable ready) {
      var page = current(connection, ready);
      return page == null ? null : page.entries.get(key);
   }

   /** DDL, refresh or a login change wins over a pending read. */
   synchronized void forget(String connection) {
      if (closed || connection == null) return;
      Page empty = new Page();
      empty.loaded.countDown();
      var old = byConnection.put(connection, empty);
      if (old != null) old.loaded.countDown();
      changed(connection);
   }

   private Path file(String connection) {
      try {
         var digest = MessageDigest.getInstance("SHA-256").digest(connection.getBytes(StandardCharsets.UTF_8));
         return directory.resolve(HexFormat.of().formatHex(digest, 0, 12) + ".tsv");
      } catch (java.security.NoSuchAlgorithmException impossible) {
         throw new IllegalStateException(impossible);
      }
   }

   private void flush() {
      try {
         flushDirty();
      } catch (RuntimeException failure) {
         warn.accept("SQL Ghost cache flush failed", failure);
      }
   }

   private void flushDirty() {
      Map<String, List<Entry>> writes = new LinkedHashMap<>();
      synchronized (this) {
         scheduled = null;
         for (String connection : dirty) {
            var page = byConnection.get(connection);
            // A flush scheduled for A may be ahead of B's restore in the writer queue.
            if (page.loaded.getCount() == 0) writes.put(connection, page.snapshot());
         }
         dirty.removeAll(writes.keySet());
         if (!closed && !dirty.isEmpty()) scheduled = writer.schedule(this::flush, FLUSH_SECONDS, TimeUnit.SECONDS);
      }
      for (var write : writes.entrySet()) {
         try {
            long started = System.nanoTime();
            save(file(write.getKey()), write.getKey(), write.getValue());
            long elapsed = System.nanoTime() - started;
            if (LatencyLog.slow(elapsed)) LatencyLog.event("disk-save", 0, write.getKey(), elapsed,
               "entries=" + write.getValue().size());
         } catch (IOException | RuntimeException failure) {
            synchronized (this) {
               dirty.add(write.getKey()); // retry with the next batch or on close
            }
            warn.accept("SQL Ghost cache save failed db=" + Integer.toHexString(write.getKey().hashCode()), failure);
         }
      }
   }

   static void save(Path file, String connection, List<Entry> entries) throws IOException {
      if (entries.isEmpty()) {
         Files.deleteIfExists(file);
         return;
      }
      Files.createDirectories(file.getParent());
      var out = new StringBuilder("v1\t").append(esc(connection)).append('\n');
      for (Entry entry : entries) {
         out.append(esc(entry.catalog())).append('\t').append(esc(entry.schema())).append('\t').append(esc(entry.explicitText())).append('\t')
            .append(entry.explicitQuoted() ? '1' : '0').append('\t').append(esc(entry.bucket()));
         for (String name : entry.names()) out.append('\t').append(esc(name));
         out.append('\n');
      }
      Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
      Files.write(tmp, out.toString().getBytes(StandardCharsets.UTF_8));
      try {
         Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
         Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
      }
   }

   static List<Entry> load(Path file, String connection) throws IOException {
      var out = new ArrayList<Entry>();
      try (var lines = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
         String header = lines.readLine();
         if (header == null) return List.of();
         String[] head = header.split("\t", -1);
         if (head.length != 2 || !head[0].equals("v1") || !unesc(head[1]).equals(connection))
            throw new IOException("Invalid SQL Ghost cache header");
         String line;
         while (out.size() < MAX_ENTRIES && (line = lines.readLine()) != null) {
            String[] f = line.split("\t", -1);
            if (f.length == 5) continue; // old empty answer: preserve other buckets
            if (f.length < 6) continue; // a damaged row costs that row, never the other lists of the file
            var names = new ArrayList<String>();
            int cap = f[4].isEmpty() ? JdbcNames.LISTING : CompletionCache.MAX_NAMES; // an empty bucket is a whole table list
            for (int n = 5; n < f.length && names.size() < cap; n++) names.add(unesc(f[n]));
            out.add(new Entry(unescNull(f[0]), unescNull(f[1]), unescNull(f[2]), f[3].equals("1"), unesc(f[4]), List.copyOf(names)));
         }
         return out;
      }
   }

   @Override
   public void close() {
      synchronized (this) {
         if (closed) return;
         closed = true;
         if (scheduled != null) scheduled.cancel(false);
         // Serialize the final save behind any in-flight restore/flush. Never race a second .tmp writer.
         writer.execute(this::flush);
         writer.shutdown();
      }
      try {
         if (!writer.awaitTermination(2, TimeUnit.SECONDS))
            warn.accept("SQL Ghost cache final save still pending", new java.util.concurrent.TimeoutException());
      } catch (InterruptedException interrupted) {
         Thread.currentThread().interrupt();
      }
   }

   /** Null is saved as a single NUL so it stays apart from an empty string. */
   private static String esc(String s) {
      if (s == null) return "\u0000";
      return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r").replace("\u0001", "\\1").replace("\u0002", "\\2");
   }

   private static String unescNull(String s) {
      return s.equals("\u0000") ? null : unesc(s);
   }

   private static String unesc(String s) {
      if (s.indexOf('\\') < 0) return s;
      var b = new StringBuilder();
      for (int i = 0; i < s.length(); i++) {
         char c = s.charAt(i);
         if (c == '\\' && i + 1 < s.length()) {
            char n = s.charAt(++i);
            b.append(n == 't' ? '\t' : n == 'n' ? '\n' : n == 'r' ? '\r' : n == '1' ? '\u0001' : n == '2' ? '\u0002' : n);
         } else b.append(c);
      }
      return b.toString();
   }
}
