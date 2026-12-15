package dev.sqlghost;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * How often and how recently each search item was used (picked, or first seen in the navigator). It decides what is
 * forgotten: an item expires {@code days * (1 + uses)} days after its last use, so what you use often stays much
 * longer than what merely appeared once. It also nudges ranking. Names and counters only; one line per item.
 */
public final class SearchUseStats {
   private static final long DAY = 86_400_000L;
   private final Map<String, long[]> stats = new HashMap<>(); // id -> {uses, lastMillis}
   private final LongSupplier clock;

   public SearchUseStats() { this(System::currentTimeMillis); }

   SearchUseStats(LongSupplier clock) { this.clock = clock; }

   /** Seen by the indexer: starts the clock for a new item, never counts as a use. */
   public synchronized void touch(String id) {
      stats.computeIfAbsent(id, k -> new long[] {0, clock.getAsLong()});
   }

   public synchronized void picked(String id) {
      long[] s = stats.computeIfAbsent(id, k -> new long[] {0, 0});
      s[0]++;
      s[1] = clock.getAsLong();
   }

   /** {@code days <= 0} means never. */
   public synchronized boolean expired(String id, int days) {
      long[] s = stats.get(id);
      if (days <= 0 || s == null) return false;
      return clock.getAsLong() - s[1] > (long) days * (1 + Math.min(s[0], 50)) * DAY;
   }

   /** Ranking bonus: frequency (capped) plus recency of the last use. */
   public synchronized int boost(String id) {
      long[] s = stats.get(id);
      if (s == null || s[0] == 0) return 0;
      long age = (clock.getAsLong() - s[1]) / DAY;
      return (int) Math.min(s[0], 20) * 8 + (age < 1 ? 40 : age < 7 ? 20 : age < 30 ? 8 : 0);
   }

   public synchronized void forget(String id) { stats.remove(id); }

   public synchronized int size() { return stats.size(); }

   /** Drops counters of expired items nobody listed any more. */
   public synchronized void prune(int days) {
      stats.keySet().removeIf(id -> expired(id, days));
   }

   public synchronized void save(Path file) throws IOException {
      Files.createDirectories(file.getParent());
      List<String> lines = new ArrayList<>();
      for (var e : stats.entrySet()) lines.add(e.getKey().replace("\\", "\\\\").replace("\n", "\\n") + "\t" + e.getValue()[0] + "\t" + e.getValue()[1]);
      Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
      Files.write(tmp, String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
      Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
   }

   public synchronized void load(Path file) {
      try {
         if (!Files.exists(file)) return;
         // The id itself contains a tab (kind TAB key): split from the right.
         for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            int b = line.lastIndexOf('\t'), a = line.lastIndexOf('\t', b - 1);
            if (a <= 0) continue;
            String id = line.substring(0, a).replace("\\n", "\n").replace("\\\\", "\\");
            stats.put(id, new long[] {Long.parseLong(line.substring(a + 1, b)), Long.parseLong(line.substring(b + 1))});
         }
      } catch (IOException | RuntimeException e) {
         stats.clear(); // only a lost convenience: everything restarts its clock
      }
   }
}
