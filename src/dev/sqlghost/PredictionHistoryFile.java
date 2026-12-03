package dev.sqlghost;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

final class PredictionHistoryFile {
   private static final String VERSION = "# sqlghost-history-v3";
   private final java.util.Map<String,Integer> counts = new java.util.HashMap<>();
   private final Path path;
   private final ArrayDeque<Entry> entries = new ArrayDeque<>();

   record Entry(String connection, String dialect, String id, String sql, long timestamp, HistoryIndex.ObservationType type,
         String catalog, String schema) {
      Entry(String connection, String dialect, String id, String sql, long timestamp, HistoryIndex.ObservationType type) {
         this(connection, dialect, id, sql, timestamp, type, null, null);
      }
      /** Rows whose SQL kept literal values; the id prefix keeps the 2.0 journal format readable after a downgrade. */
      boolean literals() { return id.startsWith(LITERAL_ID); }
   }
   static final String LITERAL_ID = "L-";

   PredictionHistoryFile(Path path) { this.path = path; }

   List<Entry> read() throws IOException {
      if (path == null || !Files.isRegularFile(path)) return List.of();
      try (var reader = new BufferedReader(new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8))) {
         for (int read = 0; read <= RankingConfig.MAX_HISTORY_STATEMENTS; read++) {
            String line = reader.readLine();
            if (line == null) break;
            // A torn UTF-8 row must not discard complete records elsewhere in the journal.
            if (line.indexOf('\ufffd') >= 0) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length != 6 && parts.length != 8) continue;
            try {
               remember(new Entry(decode(parts[0]), decode(parts[1]), parts[2], decode(parts[5]),
                  Long.parseLong(parts[3]), HistoryIndex.ObservationType.valueOf(parts[4]),
                  parts.length == 8 ? nullable(parts[6]) : null, parts.length == 8 ? nullable(parts[7]) : null));
            } catch (IllegalArgumentException ignored) { }
         }
      }
      return List.copyOf(entries);
   }

   List<Entry> remember(Entry entry) {
      entries.addLast(entry);
      var affected = new ArrayList<Entry>(2);
      if (counts.merge(entry.connection(), 1, Integer::sum) > RankingConfig.MAX_HISTORY_PER_CONNECTION) {
         var iterator = entries.iterator();
         while (iterator.hasNext()) {
            Entry oldest = iterator.next();
            if (oldest.connection().equals(entry.connection())) {
               iterator.remove();
               removed(oldest, affected);
               break;
            }
         }
      }
      if (entries.size() > RankingConfig.MAX_HISTORY_STATEMENTS) removed(entries.removeFirst(), affected);
      return affected;
   }

   private void removed(Entry entry, List<Entry> affected) {
      counts.computeIfPresent(entry.connection(), (key, count) -> count > 1 ? count-1 : null);
      affected.add(entry);
   }

   java.util.Set<String> ids() {
      return entries.stream().map(Entry::id).collect(java.util.stream.Collectors.toSet());
   }

   List<String> connections() {
      return entries.stream().map(Entry::connection).distinct().toList();
   }

   List<Entry> connection(String connection) {
      return entries.stream().filter(entry -> entry.connection().equals(connection)).toList();
   }

   void clear(String connection) {
      entries.removeIf(entry -> entry.connection().equals(connection));
      counts.remove(connection);
   }

   void write() throws IOException {
      if (path == null) return;
      var rows = new ArrayList<String>();
      rows.add(VERSION);
      for (Entry entry : entries) rows.add(String.join("\t", encode(entry.connection()), encode(entry.dialect()),
         entry.id(), Long.toString(entry.timestamp()), entry.type().name(), encode(entry.sql()),
         entry.catalog() == null ? "-" : encode(entry.catalog()), entry.schema() == null ? "-" : encode(entry.schema())));
      HistoryFile.writeRows(path, rows);
   }

   private static String encode(String value) {
      return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
   }

   private static String decode(String value) {
      return new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
   }

   private static String nullable(String value) {
      return value.equals("-") ? null : decode(value);
   }
}
