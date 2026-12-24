package dev.sqlghost;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory name index, partitioned by source id ("db:<datasource>", "scripts", ...). A source is replaced atomically
 * as a whole array, so readers (the popup, UI thread) never see a half-built source and writers (background jobs)
 * never block them. Search is a linear scan: measured well under 20 ms for 200k names, no I/O.
 */
public final class SearchIndex {
   /** Hard upper bound per source; when exceeded the oldest entries (front of the array) are dropped. */
   public static final int MAX_PER_SOURCE = 200_000; // emergency fuse only; normal size control is expiry by disuse (SearchUseStats)
   private volatile java.util.function.ToIntFunction<String> boost = id -> 0;
   private final Map<String, SearchItem[]> sources = new ConcurrentHashMap<>();

   private static SearchItem[] capped(List<SearchItem> l) {
      int from = Math.max(0, l.size() - MAX_PER_SOURCE);
      return (from == 0 ? l : l.subList(from, l.size())).toArray(new SearchItem[0]);
   }

   /** Drops the item with this key from whichever source holds it (stale entry found at open time); returns that source id. */
   public String removeKey(String key) {
      for (String src : sourceIds()) {
         boolean[] hit = {false};
         patch(src, i -> {
            if (!i.key().equals(key)) return false;
            hit[0] = true;
            return true;
         }, List.of());
         if (hit[0]) return src;
      }
      return null;
   }

   /** Extra score by item id (frequency and recency of use). */
   public void setBoost(java.util.function.ToIntFunction<String> boost) { this.boost = boost; }

   public void replace(String source, Collection<SearchItem> items) {
      if (items.isEmpty()) sources.remove(source);
      else sources.put(source, capped(new ArrayList<>(items)));
   }

   /**
    * Incremental update of one source (an event, not a rescan): drops the items {@code remove} selects, appends
    * {@code add}. Copy-on-write, so concurrent searches keep reading the old array.
    */
   public void patch(String source, java.util.function.Predicate<SearchItem> remove, Collection<SearchItem> add) {
      sources.compute(source, (k, old) -> {
         List<SearchItem> next = new ArrayList<>(old == null ? 0 : old.length + add.size());
         if (old != null) for (SearchItem i : old) if (!remove.test(i)) next.add(i);
         next.addAll(add);
         return next.isEmpty() ? null : capped(next);
      });
   }

   /** Merge: items with the same key are replaced, everything else stays (the index grows from use, it is not rebuilt). */
   public void merge(String source, Collection<SearchItem> add) {
      java.util.Set<String> keys = new java.util.HashSet<>();
      for (SearchItem i : add) keys.add(i.key());
      patch(source, i -> keys.contains(i.key()), add);
   }

   public List<SearchItem> items(String source) {
      SearchItem[] a = sources.get(source);
      return a == null ? List.of() : List.of(a);
   }

   public void remove(String source) {
      sources.remove(source);
   }

   public int size() {
      int n = 0;
      for (SearchItem[] a : sources.values()) n += a.length;
      return n;
   }

   public int size(String source) {
      SearchItem[] a = sources.get(source);
      return a == null ? 0 : a.length;
   }

   public List<String> sourceIds() {
      return new ArrayList<>(sources.keySet());
   }

   /** Query syntax: an optional leading kind prefix (@ > / ?) narrows the kind; words are all required. */
   public List<Hit> search(String rawQuery, int limit, Map<String, Integer> recents, Collection<SearchItem> extra) {
      return search(rawQuery, limit, recents, extra, null, "");
   }

   /** Result filter of the popup: chosen groups (empty = all) and, optionally, only the active connection's names. */
   public record Filter(java.util.Set<String> groups, boolean activeOnly) {
      public static final Filter NONE = new Filter(java.util.Set.of(), false);

      boolean allows(String source, SearchItem it) {
         return groups.isEmpty() || groups.contains(group(source, it));
      }
   }

   /** objects, code (words from definitions), scripts, open (editors), commands (commands, settings, templates), text. */
   static String group(String source, SearchItem it) {
      if (source != null && source.startsWith("code:")) return "code";
      return switch (it.kind()) {
         case OBJECT -> "objects";
         case SCRIPT -> "scripts";
         case EDITOR -> "open";
         case TEXT -> "open";
         default -> "commands";
      };
   }

   public List<Hit> search(String rawQuery, int limit, Map<String, Integer> recents, Collection<SearchItem> extra,
         String datasource, String schema) {
      return search(rawQuery, limit, recents, extra, datasource, schema, Filter.NONE);
   }

   public List<Hit> search(String rawQuery, int limit, Map<String, Integer> recents, Collection<SearchItem> extra,
         String datasource, String schema, Filter filter) {
      String q = rawQuery.strip();
      SearchItem.Kind only = null;
      if (!q.isEmpty()) {
         for (SearchItem.Kind k : SearchItem.Kind.values()) {
            if (k.prefix == q.charAt(0)) {
               only = k == SearchItem.Kind.EDITOR ? SearchItem.Kind.SCRIPT : k;
               q = q.substring(1).strip();
               break;
            }
         }
      }
      String[] words = q.isEmpty() ? new String[0] : q.split("\\s+");
      Top top = new Top(limit);
      SearchItem.Kind scope = only;
      if (scope != SearchItem.Kind.TEMPLATE) {
         for (var entry : sources.entrySet()) {
            String id = entry.getKey();
            boolean local = datasource != null && (id.equals("db:" + datasource) || id.equals("code:" + datasource)
               || id.equals("used:" + datasource));
            boolean dbSource = id.startsWith("db:") || id.startsWith("code:") || id.startsWith("used:");
            if (filter.activeOnly() && dbSource && !local) continue;
            scan(entry.getValue(), words, scope, recents, top, boost, local, schema, id, filter);
         }
      }
      if (extra != null) scan(extra.toArray(new SearchItem[0]), words, scope, recents, top, boost, false, "", null, filter);
      List<Hit> all = top.sorted();
      // Noise cut: when something matches well (substring class, about 1000+), loose subsequence matches (under 1/5) are dropped.
      if (!all.isEmpty() && words.length > 0) {
         int floor = all.get(0).score() / 5;
         all = all.stream().filter(h -> h.score() >= floor).toList();
      }
      return all;
   }

   private static void scan(SearchItem[] arr, String[] words, SearchItem.Kind only, Map<String, Integer> recents, Top top,
         java.util.function.ToIntFunction<String> boost, boolean local, String schema, String source, Filter filter) {
      for (SearchItem it : arr) {
         if (!filter.allows(source, it)) continue;
         if (only != null && !(it.kind() == only || (only == SearchItem.Kind.SCRIPT && it.kind() == SearchItem.Kind.EDITOR))) continue;
         int rank = recents.getOrDefault(it.id(), 0);
         int score = 0;
         if (words.length == 0) {
            if (rank == 0 && only != SearchItem.Kind.TEMPLATE) continue; // empty query: recents only
         } else {
            for (String w : words) {
               int s = SearchFuzzy.score(w, it.name());
               if (s < 0 && !it.detail().isEmpty()) {
                  s = SearchFuzzy.substring(w, it.detail());
               }
               if (s < 0) { score = -1; break; }
               score += s;
            }
            if (score < 0) continue;
         }
         if (local && words.length > 0 && score >= 900) {
            score += 600;
            if (schema != null && !schema.isBlank() && SearchFuzzy.substring(schema, it.detail()) >= 0) score += 180;
         }
         top.offer(new Hit(it, score + rank * 6 + (rank > 0 ? 300 : 0) + weight(it.kind()) + (words.length == 0 ? 0 : boost.applyAsInt(it.id()))));
      }
   }

   private static int weight(SearchItem.Kind k) {
      return switch (k) { case EDITOR -> 30; case SCRIPT -> 10; case COMMAND, SETTING, TEMPLATE, TEXT -> 0; case OBJECT -> 5; };
   }

   public record Hit(SearchItem item, int score) {}

   /** Bounded best-N collector. */
   private static final class Top {
      private final int limit;
      private final java.util.PriorityQueue<Hit> heap;
      Top(int limit) {
         this.limit = limit;
         this.heap = new java.util.PriorityQueue<>(Math.max(limit, 1), Comparator.comparingInt(Hit::score));
      }
      void offer(Hit h) {
         if (heap.size() < limit) heap.add(h);
         else if (h.score() > heap.peek().score()) { heap.poll(); heap.add(h); }
      }
      List<Hit> sorted() {
         Hit[] a = heap.toArray(new Hit[0]);
         Arrays.sort(a, Comparator.comparingInt(Hit::score).reversed().thenComparing(h -> h.item().name()));
         return List.of(a);
      }
   }
}
