import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

/** Disposable component comparison. All identifiers are generated; no server or workspace is read. */
public final class MetadataIndexProbe {
    private static final int LIMIT = 21; // Includes the next-page sentinel.
    private static final int SAMPLES = 200;
    private static final long MIB = 1024 * 1024;
    private static volatile int consumed;

    enum Mode { MEM, BTREE, FTS }
    record Query(String shape, int scope, String pattern) {}
    interface Search { List<String> find(Query query) throws Exception; }

    static String key(int id) {
        String digits = Integer.toString(id);
        return "fact_" + (id % 4 == 0 ? "orders_" : "events_")
            + "0".repeat(8 - digits.length()) + digits + (id % 17 == 0 ? "_west_archive" : "_east_daily");
    }

    static Connection connect(Path file) throws Exception {
        var connection = DriverManager.getConnection("jdbc:sqlite:" + file);
        try (var statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout=2000");
            statement.execute("PRAGMA cache_size=-4096");
            statement.execute("PRAGMA mmap_size=0");
        }
        return connection;
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ROOT);
        if ("CRASH".equals(args[0])) {
            try (var c = connect(Path.of(args[1])); var s = c.createStatement()) {
                s.executeUpdate("INSERT INTO objects VALUES (190000001,0,'crash_committed')");
                c.setAutoCommit(false);
                s.executeUpdate("INSERT INTO objects VALUES (190000002,0,'crash_uncommitted')");
                Runtime.getRuntime().halt(66);
            }
            return;
        }
        if ("RECOVER".equals(args[0])) {
            try (var c = connect(Path.of(args[1])); var s = c.createStatement();
                 var r = s.executeQuery("SELECT k FROM objects WHERE id BETWEEN 190000001 AND 190000002 ORDER BY id")) {
                if (!r.next() || !"crash_committed".equals(r.getString(1)) || r.next()) throw new AssertionError("transaction recovery");
                System.out.println("recovery,committed-visible,uncommitted-absent");
            }
            return;
        }
        var mode = Mode.valueOf(args[0]);
        int size = Integer.parseInt(args[1]), scopes = Integer.parseInt(args[2]);
        Path path = Path.of(args[3]).toAbsolutePath();
        long heap0 = heap(), began = System.nanoTime();
        if (mode == Mode.MEM) {
            var names = new ArrayList<List<String>>();
            for (int scope = 0; scope < scopes; scope++) names.add(new ArrayList<>());
            var exact = new Object2IntOpenHashMap<String>(size);
            exact.defaultReturnValue(-1);
            for (int id = 0; id < size; id++) {
                String key = key(id);
                names.get(id % scopes).add(key);
                exact.put(key, id % scopes);
            }
            names.forEach(list -> list.sort(String::compareTo));
            phase(mode, size, scopes, "build_ms", ms(began), "heap_delta_mib", (heap() - heap0) / (double) MIB,
                "rss_mib", rss() / (double) MIB, "disk_bytes", 0);
            measure(mode, size, scopes, query -> {
                if ("exact".equals(query.shape())) return exact.getInt(query.pattern()) == query.scope() ? List.of(query.pattern()) : List.of();
                var scope = names.get(query.scope());
                if ("prefix".equals(query.shape())) {
                    int from = java.util.Collections.binarySearch(scope, query.pattern());
                    if (from < 0) from = -from - 1;
                    int end = from;
                    while (end < scope.size() && end - from < LIMIT && scope.get(end).startsWith(query.pattern())) end++;
                    return scope.subList(from, end);
                }
                var found = new ArrayList<String>();
                for (String key : scope) {
                    if (key.contains(query.pattern())) found.add(key);
                    if (found.size() == LIMIT) break;
                }
                return found;
            });
            long change = System.nanoTime();
            for (int i = 0; i < 100; i++) {
                String added = key(size + i);
                int scope = i % scopes;
                var sorted = names.get(scope);
                sorted.add(-java.util.Collections.binarySearch(sorted, added) - 1, added);
                exact.put(added, scope);
                String removed = key(i);
                sorted.remove(java.util.Collections.binarySearch(sorted, removed));
                exact.removeInt(removed);
            }
            phase(mode, size, scopes, "replace_100_ms", ms(change));
            return;
        }
        if (Files.exists(path)) throw new IllegalArgumentException("provide a new database path");
        try (var c = connect(path); var s = c.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("PRAGMA synchronous=NORMAL");
            s.execute("CREATE TABLE objects(id INTEGER PRIMARY KEY, scope INTEGER NOT NULL, k TEXT NOT NULL)");
            s.execute("CREATE INDEX scope_name ON objects(scope,k)");
            if (mode == Mode.FTS) {
                s.execute("CREATE VIRTUAL TABLE tokens USING fts5(k, content='objects', content_rowid='id', tokenize='trigram case_sensitive 1')");
            }
            c.setAutoCommit(false);
            try (var insert = c.prepareStatement("INSERT INTO objects VALUES (?,?,?)")) {
                for (int id = 0; id < size; id++) {
                    insert(insert, id, id % scopes, key(id));
                    if ((id + 1) % 1024 == 0) insert.executeBatch();
                    if ((id + 1) % 8192 == 0) c.commit();
                }
                insert.executeBatch();
            }
            if (mode == Mode.FTS) s.executeUpdate("INSERT INTO tokens(tokens) VALUES ('rebuild')");
            c.commit();
            c.setAutoCommit(true);
            s.execute("PRAGMA wal_checkpoint(TRUNCATE)");
        }
        double build = ms(began);
        long disk = Files.size(path), restart = System.nanoTime();
        try (var reader = connect(path);
             var exact = reader.prepareStatement("SELECT k FROM objects WHERE scope=? AND k=? ORDER BY k LIMIT 21");
             var prefix = reader.prepareStatement("SELECT k FROM objects WHERE scope=? AND k>=? AND k<? ORDER BY k LIMIT 21");
             var contains = reader.prepareStatement(mode == Mode.FTS
                 ? "SELECT o.k FROM tokens JOIN objects o ON o.id=tokens.rowid WHERE tokens MATCH ? AND o.scope=? ORDER BY o.k LIMIT 21"
                 : "SELECT k FROM objects WHERE scope=? AND instr(k,?)>0 ORDER BY k LIMIT 21")) {
            try (var health = reader.createStatement(); var first = health.executeQuery("SELECT k FROM objects WHERE id=0")) {
                if (!first.next() || !key(0).equals(first.getString(1))) throw new AssertionError("reopen");
            }
            double reopen = ms(restart);
            phase(mode, size, scopes, "build_ms", build, "heap_delta_mib", (heap() - heap0) / (double) MIB,
                "rss_mib", rss() / (double) MIB, "disk_bytes", disk, "reopen_first_ms", reopen);
            Search search = query -> {
                PreparedStatement statement;
                switch (query.shape()) {
                    case "exact" -> {
                        statement = exact;
                        statement.setInt(1, query.scope());
                        statement.setString(2, query.pattern());
                    }
                    case "prefix" -> {
                        statement = prefix;
                        statement.setInt(1, query.scope());
                        statement.setString(2, query.pattern());
                        statement.setString(3, query.pattern() + "\u007f"); // ASCII fixture only.
                    }
                    default -> {
                        statement = contains;
                        if (mode == Mode.FTS) {
                            statement.setString(1, "\"" + query.pattern().replace("\"", "\"\"") + "\"");
                            statement.setInt(2, query.scope());
                        } else {
                            statement.setInt(1, query.scope());
                            statement.setString(2, query.pattern());
                        }
                    }
                }
                var result = new ArrayList<String>();
                try (var rows = statement.executeQuery()) {
                    while (rows.next()) result.add(rows.getString(1));
                }
                return result;
            };
            measure(mode, size, scopes, search);
            concurrentWrite(path, mode, size, scopes, search);
        }
    }

    private static void insert(PreparedStatement statement, int id, int scope, String key) throws Exception {
        statement.setInt(1, id);
        statement.setInt(2, scope);
        statement.setString(3, key);
        statement.addBatch();
    }

    private static void concurrentWrite(Path path, Mode mode, int size, int scopes, Search search) throws Exception {
        var executor = Executors.newSingleThreadExecutor();
        try (var writer = connect(path); var s = writer.createStatement();
             var insert = writer.prepareStatement("INSERT INTO objects VALUES (?,?,?)");
             var delete = writer.prepareStatement("DELETE FROM objects WHERE id=?");
             var addFts = mode == Mode.FTS ? writer.prepareStatement("INSERT INTO tokens(rowid,k) VALUES (?,?)") : null;
             var deleteFts = mode == Mode.FTS ? writer.prepareStatement("INSERT INTO tokens(tokens,rowid,k) VALUES ('delete',?,?)") : null) {
            s.execute("PRAGMA synchronous=NORMAL");
            writer.setAutoCommit(false);
            long began = System.nanoTime();
            for (int i = 0; i < 100; i++) {
                int newId = size + i;
                insert(insert, newId, i % scopes, key(newId));
                delete.setInt(1, i);
                delete.addBatch();
                if (addFts != null) {
                    addFts.setInt(1, newId);
                    addFts.setString(2, key(newId));
                    addFts.addBatch();
                    deleteFts.setInt(1, i);
                    deleteFts.setString(2, key(i));
                    deleteFts.addBatch();
                }
            }
            insert.executeBatch();
            if (addFts != null) {
                addFts.executeBatch();
                deleteFts.executeBatch();
            }
            delete.executeBatch();
            double beforeWait = ms(began);
            long read = System.nanoTime();
            var stillVisible = executor.submit(() -> search.find(new Query("exact", 0, key(0)))).get();
            double during = ms(read);
            if (!stillVisible.equals(List.of(key(0)))) throw new AssertionError("dirty read");
            long commit = System.nanoTime();
            writer.commit();
            double update = beforeWait + ms(commit);
            if (!search.find(new Query("exact", 0, key(0))).isEmpty()
                || !search.find(new Query("exact", 0, key(size))).equals(List.of(key(size)))) {
                throw new AssertionError("committed replacement");
            }
            if (mode == Mode.FTS) {
                String id = idFragment(size);
                if (!search.find(new Query("rare", 0, id)).contains(key(size))
                    || search.find(new Query("rare", 0, idFragment(0))).contains(key(0))) {
                    throw new AssertionError("FTS update");
                }
            }
            phase(mode, size, scopes, "replace_100_ms", update, "reader_during_write_ms", during,
                "wal_bytes", Files.size(Path.of(path + "-wal")));
        } finally {
            executor.shutdownNow();
        }
    }

    private static String idFragment(int id) {
        return "0".repeat(8 - Integer.toString(id).length()) + id;
    }

    private static void measure(Mode mode, int size, int scopes, Search search) throws Exception {
        for (String shape : List.of("exact", "prefix", "rare", "broad", "miss")) {
            var samples = new long[SAMPLES];
            int checksum = 1;
            for (int i = -40; i < samples.length; i++) {
                int id = (int) Math.floorMod(i * 16411L + 317, size);
                String key = key(id);
                String query = switch (shape) {
                    case "exact" -> key;
                    case "prefix" -> key.substring(0, 14);
                    case "rare" -> idFragment(id);
                    case "broad" -> "_archive";
                    default -> "zxq_absent";
                };
                long start = System.nanoTime();
                var results = search.find(new Query(shape, id % scopes, query));
                if (i >= 0) {
                    samples[i] = System.nanoTime() - start;
                    checksum = 31 * checksum + results.hashCode();
                }
                if ((shape.equals("exact") || shape.equals("rare")) && !results.contains(key)) throw new AssertionError(shape + " miss");
                if (shape.equals("miss") && !results.isEmpty()) throw new AssertionError("false hit");
                consumed ^= results.size();
            }
            Arrays.sort(samples);
            phase(mode, size, scopes, "query", shape, "p50_ms", samples[99] / 1e6, "p95_ms", samples[189] / 1e6,
                "p99_ms", samples[197] / 1e6, "n", SAMPLES, "result_checksum", checksum);
        }
    }

    private static void phase(Mode mode, int size, int scopes, Object... fields) {
        System.out.printf("%s,%d,%d", mode, size, scopes);
        for (Object field : fields) {
            if (field instanceof Double d) System.out.printf(",%.4f", d);
            else System.out.print("," + field);
        }
        System.out.println();
    }

    private static double ms(long start) { return (System.nanoTime() - start) / 1e6; }
    private static long heap() throws Exception {
        System.gc();
        Thread.sleep(80);
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }
    private static long rss() throws Exception {
        for (String row : Files.readAllLines(Path.of("/proc/self/status"))) {
            if (row.startsWith("VmRSS:")) return Long.parseLong(row.strip().split("\\s+")[1]) * 1024;
        }
        throw new IllegalStateException("VmRSS unavailable");
    }
}
