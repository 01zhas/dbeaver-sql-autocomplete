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
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The table and schema name lists a datasource answered, kept on disk (names only, one file per datasource) so the
 * first list after a restart or in a new script is not empty while the server is asked again. Saved names are never
 * proof: they are loaded as stale, incomplete entries that the next lookup revalidates. A damaged file is ignored.
 */
final class LookupStore implements AutoCloseable {
   record Entry(String catalog, String schema, String explicitText, boolean explicitQuoted, String bucket, List<String> names) {
      String id() {
         return catalog + "\u0000" + schema + "\u0000" + explicitText + "\u0000" + explicitQuoted + "\u0000" + bucket;
      }
   }

   private static final int MAX_ENTRIES = 256, FLUSH_SECONDS = 3;
   private final Path directory;
   private final Map<String, Map<String, Entry>> byConnection = new java.util.HashMap<>();
   private final Map<String, Boolean> dirty = new java.util.HashMap<>();
   private final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor(task -> {
      Thread thread = new Thread(task, "SQL Ghost lookup store");
      thread.setDaemon(true);
      return thread;
   });
   private boolean flushScheduled, closed;

   private final java.util.function.BiConsumer<String, Throwable> warn;

   LookupStore(Path directory) {
      this(directory, (message, error) -> System.getLogger("SQL Ghost").log(System.Logger.Level.WARNING, message, error));
   }

   LookupStore(Path directory, java.util.function.BiConsumer<String, Throwable> warn) {
      this.warn = warn;
      this.directory = directory;
   }

   synchronized void put(String connection, Entry entry) {
      if (closed || connection == null) return;
      var entries = entries(connection);
      entries.remove(entry.id());
      // A successful empty result retires its prior hint. A row without names is invalid in v1.
      if (!entry.names().isEmpty()) entries.put(entry.id(), entry);
      while (entries.size() > MAX_ENTRIES) entries.remove(entries.keySet().iterator().next());
      dirty.put(connection, true);
      if (!flushScheduled) {
         flushScheduled = true;
         writer.schedule(this::flush, FLUSH_SECONDS, TimeUnit.SECONDS);
      }
   }

   synchronized List<Entry> read(String connection) {
      return connection == null ? List.of() : List.copyOf(entries(connection).values());
   }

   void preload(String connection) {
      try {
         writer.execute(() -> read(connection));
      } catch (java.util.concurrent.RejectedExecutionException closing) {
         // Shutting down: nothing to seed.
      }
   }

   /** Never touches the disk on the caller's thread: null while the file is still being read in the background. */
   synchronized List<Entry> readLoaded(String connection) {
      if (connection == null) return List.of();
      var loaded = byConnection.get(connection);
      if (loaded != null) return List.copyOf(loaded.values());
      if (!closed) preload(connection);
      return null;
   }

   /** The datasource's structure changed (DDL, refresh, a new login): what was saved may be wrong. */
   synchronized void forget(String connection) {
      if (connection == null) return;
      byConnection.put(connection, new LinkedHashMap<>());
      dirty.put(connection, true);
      if (!flushScheduled && !closed) {
         flushScheduled = true;
         writer.schedule(this::flush, FLUSH_SECONDS, TimeUnit.SECONDS);
      }
   }

   private Map<String, Entry> entries(String connection) {
      return byConnection.computeIfAbsent(connection, name -> {
         var loaded = new LinkedHashMap<String, Entry>();
         for (Entry entry : load(file(name), name)) loaded.put(entry.id(), entry);
         return loaded;
      });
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
         flushScheduled = false;
         for (String connection : dirty.keySet()) writes.put(connection, List.copyOf(entries(connection).values()));
         dirty.clear();
      }
      for (var write : writes.entrySet()) {
         try {
            save(file(write.getKey()), write.getKey(), write.getValue());
         } catch (IOException | RuntimeException failure) {
            synchronized (this) {
               dirty.put(write.getKey(), true); // retry with the next batch or on close
            }
            warn.accept("SQL Ghost cache save failed datasource=" + write.getKey(), failure);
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

   static List<Entry> load(Path file, String connection) {
      var out = new ArrayList<Entry>();
      try {
         List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
         if (lines.isEmpty()) return List.of();
         String[] head = lines.get(0).split("\t", -1);
         if (head.length != 2 || !head[0].equals("v1") || !unesc(head[1]).equals(connection)) return List.of();
         for (int i = 1; i < lines.size() && out.size() < MAX_ENTRIES; i++) {
            String[] f = lines.get(i).split("\t", -1);
            if (f.length == 5) continue; // old empty answer: preserve other buckets
            if (f.length < 6) return List.of();
            var names = new ArrayList<String>();
            for (int n = 5; n < f.length && names.size() < CompletionCache.MAX_NAMES; n++) names.add(unesc(f[n]));
            out.add(new Entry(unescNull(f[0]), unescNull(f[1]), unescNull(f[2]), f[3].equals("1"), unesc(f[4]), List.copyOf(names)));
         }
         return out;
      } catch (IOException | RuntimeException unreadable) {
         return List.of();
      }
   }

   @Override
   public void close() {
      synchronized (this) {
         if (closed) return;
         closed = true;
      }
      writer.shutdown();
      try {
         writer.awaitTermination(2, TimeUnit.SECONDS);
      } catch (InterruptedException interrupted) {
         Thread.currentThread().interrupt();
      }
      flush();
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
