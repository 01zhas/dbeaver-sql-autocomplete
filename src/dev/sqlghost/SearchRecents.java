package dev.sqlghost;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The last {@value #MAX} picked item ids, most recent last; persisted as plain text, one id per line. */
public final class SearchRecents {
   public static final int MAX = 200;
   private final LinkedHashMap<String, Boolean> ids = new LinkedHashMap<>(16, 0.75f, true);

   public synchronized void used(SearchItem item) {
      ids.put(item.id(), Boolean.TRUE);
      while (ids.size() > MAX) ids.remove(ids.keySet().iterator().next());
   }

   /** id to rank, 1..MAX, larger is more recent; one copy per search, never per item. */
   public synchronized Map<String, Integer> ranks() {
      Map<String, Integer> r = new java.util.HashMap<>();
      int i = 0;
      for (String id : ids.keySet()) r.put(id, ++i);
      return r;
   }

   public synchronized List<String> idsNewestFirst() {
      List<String> l = new ArrayList<>(ids.keySet());
      java.util.Collections.reverse(l);
      return l;
   }

   public synchronized void load(Path file) {
      try {
         if (!Files.exists(file)) return;
         for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) if (!line.isBlank()) ids.put(line, Boolean.TRUE);
         while (ids.size() > MAX) ids.remove(ids.keySet().iterator().next());
      } catch (IOException | RuntimeException e) {
         ids.clear(); // a damaged recents file is only a lost convenience
      }
   }

   public synchronized void save(Path file) throws IOException {
      Files.createDirectories(file.getParent());
      Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
      Files.write(tmp, String.join("\n", ids.keySet()).getBytes(StandardCharsets.UTF_8));
      Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
   }
}
