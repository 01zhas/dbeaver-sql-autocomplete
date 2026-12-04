package dev.sqlghost;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/**
 * #84 (ADR-001): one bounded SQLite shard of admitted object names for one verified identity
 * ({@link MetadataScope}). Names only: no SQL, rows, values, credentials or descriptions. Never used on the SWT thread.
 *
 * <p>Exact and prefix lookups use a B-tree over a case-folded UTF-8 search key (stored as a BLOB, so a prefix range is
 * an exact byte range); a substring lookup scans one exact catalog/schema/parent scope, which the per-scope cap bounds.
 * Results are the first {@value #RESULTS} plus a truncation flag. Writes are batched transactions; least recently used
 * names are evicted to the low-water mark when a cap is reached, and names unused for {@value #EXPIRE_DAYS} days
 * expire. Unknown formats and corrupt files are quarantined and never read.
 */
final class MetadataStore implements AutoCloseable {
   static final int FORMAT = 1;
   static final int MAX_NAMES = 5_000, MAX_PER_SCOPE = 2_000, RESULTS = 20;
   static final long MAX_BYTES = 8L << 20;
   static final int EXPIRE_DAYS = 30;
   private static final long DAY = 86_400_000L;

   enum Kind { SCHEMA, TABLE, VIEW, COLUMN }

   /** An admitted name: exact catalog/schema (empty when the dialect has none), optional parent relation, kind, name. */
   record Name(String catalog, String schema, String parent, Kind kind, String name) {
      Name {
         catalog = catalog == null ? "" : catalog;
         schema = schema == null ? "" : schema;
         parent = parent == null ? "" : parent;
         if (kind == null || name == null || name.isEmpty()) throw new IllegalArgumentException("incomplete name");
      }
   }

   record Result(List<String> names, boolean truncated) {}

   private final Connection db;
   private final Path file;

   private MetadataStore(Connection db, Path file) {
      this.db = db;
      this.file = file;
   }

   /** Opens or creates the shard; null (index unavailable here) when SQLite or the file cannot be used safely. */
   static MetadataStore open(Path file) {
      if (Files.isSymbolicLink(file)) return null; // never follow or replace a link planted in the index directory
      try {
         return openChecked(file);
      } catch (SQLException | RuntimeException | LinkageError unusable) {
         quarantine(file);
         try {
            return openChecked(file);
         } catch (SQLException | RuntimeException | LinkageError still) {
            return null;
         }
      }
   }

   private static MetadataStore openChecked(Path file) throws SQLException {
      if (Files.isSymbolicLink(file)) throw new SQLException("symbolic link");
      Properties properties = new Properties();
      Connection db = new org.sqlite.JDBC().connect("jdbc:sqlite:" + file.toAbsolutePath(), properties);
      if (db == null) throw new SQLException("SQLite driver unavailable");
      try {
         try (Statement sql = db.createStatement()) {
            sql.execute("PRAGMA busy_timeout = 250");
            sql.execute("PRAGMA journal_mode = WAL");
            sql.execute("PRAGMA synchronous = NORMAL");
            sql.execute("PRAGMA cache_size = -2048");
            sql.execute("PRAGMA mmap_size = 0");
            sql.execute("PRAGMA temp_store = MEMORY");
            sql.execute("PRAGMA foreign_keys = ON");
            int version;
            try (ResultSet row = sql.executeQuery("PRAGMA user_version")) {
               version = row.next() ? row.getInt(1) : 0;
            }
            if (version == 0) {
               sql.execute("CREATE TABLE IF NOT EXISTS scope (id INTEGER PRIMARY KEY, catalog TEXT NOT NULL, schema TEXT NOT NULL,"
                  + " parent TEXT NOT NULL, UNIQUE (catalog, schema, parent))");
               sql.execute("CREATE TABLE IF NOT EXISTS object (id INTEGER PRIMARY KEY, scope INTEGER NOT NULL REFERENCES scope (id)"
                  + " ON DELETE CASCADE, kind INTEGER NOT NULL, name TEXT NOT NULL, search BLOB NOT NULL, used INTEGER NOT NULL,"
                  + " UNIQUE (scope, kind, name))");
               sql.execute("CREATE INDEX IF NOT EXISTS object_search ON object (scope, kind, search, id)");
               sql.execute("CREATE INDEX IF NOT EXISTS object_used ON object (used)");
               sql.execute("PRAGMA user_version = " + FORMAT);
            } else if (version != FORMAT) {
               throw new SQLException("unknown index format " + version);
            }
            try (ResultSet check = sql.executeQuery("PRAGMA quick_check")) {
               if (!check.next() || !"ok".equals(check.getString(1))) throw new SQLException("corrupt index");
            }
         }
         db.setAutoCommit(false);
         return new MetadataStore(db, file);
      } catch (SQLException | RuntimeException e) {
         try { db.close(); } catch (SQLException ignored) { }
         throw e;
      }
   }

   /** Moves an unusable shard and its sidecars aside (never read again) so a new one can start. */
   static void quarantine(Path file) {
      for (String suffix : new String[] {"", "-wal", "-shm", "-journal"}) {
         Path part = file.resolveSibling(file.getFileName() + suffix);
         try {
            if (Files.exists(part)) Files.move(part, part.resolveSibling(part.getFileName() + ".corrupt"), StandardCopyOption.REPLACE_EXISTING);
         } catch (IOException ignored) {
            // left for the next reset
         }
      }
   }

   /**
    * Admits names after a verified use, in one transaction, then enforces the caps. Temporary schemas are refused.
    * Returns false, changing nothing, when the shard is at its disk budget or the write fails.
    */
   synchronized boolean admit(List<Name> names, long now) {
      if (names.isEmpty()) return true;
      if (bytes() > MAX_BYTES) return false;
      try (PreparedStatement scope = db.prepareStatement("INSERT INTO scope (catalog, schema, parent) VALUES (?, ?, ?)"
               + " ON CONFLICT (catalog, schema, parent) DO UPDATE SET catalog = excluded.catalog RETURNING id");
           PreparedStatement object = db.prepareStatement("INSERT INTO object (scope, kind, name, search, used) VALUES (?, ?, ?, ?, ?)"
               + " ON CONFLICT (scope, kind, name) DO UPDATE SET used = max(used, excluded.used)")) {
         for (Name name : names) {
            if (temporary(name.schema())) continue;
            scope.setString(1, name.catalog());
            scope.setString(2, name.schema());
            scope.setString(3, name.parent());
            long id;
            try (ResultSet row = scope.executeQuery()) {
               row.next();
               id = row.getLong(1);
            }
            object.setLong(1, id);
            object.setInt(2, name.kind().ordinal());
            object.setString(3, name.name());
            object.setBytes(4, key(name.name()));
            object.setLong(5, now);
            object.executeUpdate();
         }
         evict(now);
         db.commit();
         return true;
      } catch (SQLException e) {
         rollback();
         return false;
      }
   }

   /** Exact matches first, then prefix, then substring within the exact scope; most recently used first in each. */
   synchronized Result lookup(String catalog, String schema, String parent, Kind kind, String query) throws SQLException {
      Set<String> found = new LinkedHashSet<>();
      byte[] key = key(query == null ? "" : query);
      Long scope = scope(catalog, schema, parent);
      if (scope == null) return new Result(List.of(), false);
      if (key.length > 0) {
         collect(found, "SELECT name FROM object WHERE scope = ? AND kind = ? AND search = ? ORDER BY used DESC, id LIMIT ?", scope, kind, key, null);
      }
      if (found.size() <= RESULTS) {
         byte[] upper = successor(key);
         if (upper == null) {
            collect(found, "SELECT name FROM object WHERE scope = ? AND kind = ? AND search >= ? ORDER BY used DESC, id LIMIT ?", scope, kind, key, null);
         } else {
            collect(found, "SELECT name FROM object WHERE scope = ? AND kind = ? AND search >= ? AND search < ? ORDER BY used DESC, id LIMIT ?",
               scope, kind, key, upper);
         }
      }
      if (found.size() <= RESULTS && key.length > 0) {
         collect(found, "SELECT name FROM object WHERE scope = ? AND kind = ? AND instr(search, ?) > 0 ORDER BY used DESC, id LIMIT ?",
            scope, kind, key, null);
      }
      List<String> names = new ArrayList<>(found);
      boolean truncated = names.size() > RESULTS;
      return new Result(List.copyOf(truncated ? names.subList(0, RESULTS) : names), truncated);
   }

   /** Records a meaningful use of names already admitted (an accepted selection or a confirmed execution). */
   synchronized void touch(String catalog, String schema, String parent, Kind kind, String name, long now) {
      try (PreparedStatement update = db.prepareStatement("UPDATE object SET used = max(used, ?) WHERE kind = ? AND name = ? AND scope ="
            + " (SELECT id FROM scope WHERE catalog = ? AND schema = ? AND parent = ?)")) {
         update.setLong(1, now);
         update.setInt(2, kind.ordinal());
         update.setString(3, name);
         update.setString(4, catalog == null ? "" : catalog);
         update.setString(5, schema == null ? "" : schema);
         update.setString(6, parent == null ? "" : parent);
         update.executeUpdate();
         db.commit();
      } catch (SQLException e) {
         rollback();
      }
   }

   /** Exact authorized absence of one object (never a partial or failed lookup). */
   synchronized void forget(String catalog, String schema, String parent, Kind kind, String name) {
      try (PreparedStatement delete = db.prepareStatement("DELETE FROM object WHERE kind = ? AND name = ? AND scope ="
            + " (SELECT id FROM scope WHERE catalog = ? AND schema = ? AND parent = ?)")) {
         delete.setInt(1, kind.ordinal());
         delete.setString(2, name);
         delete.setString(3, catalog == null ? "" : catalog);
         delete.setString(4, schema == null ? "" : schema);
         delete.setString(5, parent == null ? "" : parent);
         delete.executeUpdate();
         db.commit();
      } catch (SQLException e) {
         rollback();
      }
   }

   /**
    * Installed qualification (#84): the bundled SQLite driver and its native library work in this process (inside the
    * OSGi bundle class loader). "ok SQLite x.y.z" or the reason it is unavailable. Uses a temporary directory only.
    */
   static String selfTest() {
      Path directory = null;
      try {
         directory = Files.createTempDirectory("sqlghost-index-selftest");
         Path file = directory.resolve("selftest.db");
         try (MetadataStore store = open(file)) {
            if (store == null) return "unavailable: the shard could not be opened";
            store.admit(List.of(new Name("catalog", "schema", null, Kind.TABLE, "selftest_orders")), System.currentTimeMillis());
         }
         try (MetadataStore store = open(file)) {
            if (store == null) return "unavailable: the shard could not be reopened";
            List<String> names = store.lookup("catalog", "schema", null, Kind.TABLE, "SELF").names();
            return names.equals(List.of("selftest_orders")) ? "ok SQLite " + store.db.getMetaData().getDatabaseProductVersion()
               : "wrong result " + names;
         }
      } catch (Exception | LinkageError unavailable) {
         return "unavailable: " + unavailable;
      } finally {
         if (directory != null) {
            try (var files = Files.walk(directory)) {
               files.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            } catch (IOException ignored) {
               // temporary directory
            }
         }
      }
   }

   /** Test hook: SQLite's page limit on this connection, to provoke SQLITE_FULL. */
   synchronized void limitPages(long pages) throws SQLException {
      try (Statement sql = db.createStatement()) {
         sql.execute("PRAGMA max_page_count = " + pages);
      }
   }

   synchronized int count() throws SQLException {
      try (Statement sql = db.createStatement(); ResultSet row = sql.executeQuery("SELECT count(*) FROM object")) {
         return row.next() ? row.getInt(1) : 0;
      }
   }

   /** Database plus write-ahead log, as the disk budget counts them. */
   long bytes() {
      long total = 0;
      for (String suffix : new String[] {"", "-wal", "-shm"}) {
         try {
            Path part = file.resolveSibling(file.getFileName() + suffix);
            if (Files.exists(part)) total += Files.size(part);
         } catch (IOException ignored) {
            // counted as zero; the next write measures again
         }
      }
      return total;
   }

   @Override
   public synchronized void close() {
      try {
         rollback();
         try (Statement sql = db.createStatement()) {
            sql.execute("PRAGMA wal_checkpoint(TRUNCATE)");
         }
      } catch (SQLException ignored) {
         // closing anyway
      }
      try {
         db.close();
      } catch (SQLException ignored) {
         // nothing else to release
      }
   }

   /** Expiry, then least-recently-used eviction to 85 % of each cap (per scope, then per shard). */
   private void evict(long now) throws SQLException {
      try (Statement sql = db.createStatement()) {
         sql.executeUpdate("DELETE FROM object WHERE used < " + (now - EXPIRE_DAYS * DAY));
         try (ResultSet full = sql.executeQuery("SELECT scope FROM object GROUP BY scope HAVING count(*) > " + MAX_PER_SCOPE)) {
            List<Long> scopes = new ArrayList<>();
            while (full.next()) scopes.add(full.getLong(1));
            for (long scope : scopes) {
               sql.executeUpdate("DELETE FROM object WHERE id IN (SELECT id FROM object WHERE scope = " + scope
                  + " ORDER BY used, id LIMIT (SELECT count(*) FROM object WHERE scope = " + scope + ") - " + MAX_PER_SCOPE * 85 / 100 + ")");
            }
         }
         int total;
         try (ResultSet row = sql.executeQuery("SELECT count(*) FROM object")) {
            total = row.next() ? row.getInt(1) : 0;
         }
         if (total > MAX_NAMES) {
            sql.executeUpdate("DELETE FROM object WHERE id IN (SELECT id FROM object ORDER BY used, id LIMIT " + (total - MAX_NAMES * 85 / 100) + ")");
         }
         sql.executeUpdate("DELETE FROM scope WHERE NOT EXISTS (SELECT 1 FROM object WHERE object.scope = scope.id)");
      }
   }

   private Long scope(String catalog, String schema, String parent) throws SQLException {
      try (PreparedStatement find = db.prepareStatement("SELECT id FROM scope WHERE catalog = ? AND schema = ? AND parent = ?")) {
         find.setString(1, catalog == null ? "" : catalog);
         find.setString(2, schema == null ? "" : schema);
         find.setString(3, parent == null ? "" : parent);
         try (ResultSet row = find.executeQuery()) {
            return row.next() ? row.getLong(1) : null;
         }
      }
   }

   private void collect(Set<String> found, String query, long scope, Kind kind, byte[] key, byte[] upper) throws SQLException {
      try (PreparedStatement select = db.prepareStatement(query)) {
         int i = 1;
         select.setLong(i++, scope);
         select.setInt(i++, kind.ordinal());
         select.setBytes(i++, key);
         if (upper != null) select.setBytes(i++, upper);
         select.setInt(i, RESULTS + 1);
         try (ResultSet rows = select.executeQuery()) {
            while (rows.next() && found.size() <= RESULTS) found.add(rows.getString(1));
         }
      }
   }

   private void rollback() {
      try {
         db.rollback();
      } catch (SQLException ignored) {
         // the connection is closing or already clean
      }
   }

   /** The search key: Unicode case folding is not locale dependent here; original spelling stays in {@code name}. */
   static byte[] key(String name) {
      return name.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
   }

   /** The smallest byte string greater than every string starting with {@code prefix}; null when none exists. */
   static byte[] successor(byte[] prefix) {
      byte[] upper = Arrays.copyOf(prefix, prefix.length);
      for (int i = upper.length - 1; i >= 0; i--) {
         if ((upper[i] & 0xFF) != 0xFF) {
            upper[i]++;
            return Arrays.copyOf(upper, i + 1);
         }
      }
      return null;
   }

   /** Temporary relations and their schemas never enter the index (#38). */
   static boolean temporary(String schema) {
      String s = schema == null ? "" : schema.toLowerCase(Locale.ROOT);
      return s.startsWith("pg_temp") || s.startsWith("pg_toast_temp") || s.equals("temp") || s.equals("temporary");
   }
}
