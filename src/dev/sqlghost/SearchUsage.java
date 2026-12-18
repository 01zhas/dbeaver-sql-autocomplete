package dev.sqlghost;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Search Everywhere: tables the user actually worked with. Every executed statement names the relations it reads or
 * changes; those names are remembered per connection (names only, bounded) and are searchable at once, without any
 * metadata request. This is the lazy half of the catalog snapshot: what the user touches is kept, nothing is preloaded.
 */
final class SearchUsage {
   static final int MAX_PER_CONNECTION = 2_000;
   private static final String ID = "(?:\"[^\"]+\"|`[^`]+`|\\[[^\\]]+\\]|[\\p{L}_][\\p{L}\\p{N}_$]*)";
   private static final Pattern RELATION = Pattern.compile("(?i)\\b(?:from|join|update|into|table)\\s+(?:only\\s+|if\\s+(?:not\\s+)?exists\\s+)?(" + ID + "(?:\\s*\\.\\s*" + ID + "){0,2})");
   private static final Pattern CTE = Pattern.compile("(?i)(?:\\bwith\\s+(?:recursive\\s+)?|,\\s*)(" + ID + ")\\s*(?:\\([^)]*\\)\\s*)?as\\s*\\(");
   private static final Set<String> NOT_TABLES = Set.of("select", "lateral", "unnest", "values", "dual", "table", "set", "only", "generate_series");
   private static final Map<String, LinkedHashSet<String>> USED = new ConcurrentHashMap<>();

   private SearchUsage() {}

   /** Dotted relation names a statement refers to, as typed (quotes stripped), without CTE names. Pure. */
   static List<String> relations(String sql) {
      // Escape rules differ across drivers. Skip ambiguous statements rather than recording literal text.
      if (sql == null || sql.indexOf('\\') >= 0 || sql.contains("q'") || sql.contains("Q'")
            || sql.indexOf('#') >= 0 || sql.indexOf("/*") != sql.lastIndexOf("/*")) return List.of();
      // Use the editor lexer to exclude comments, strings and dollar-quoted bodies.
      var tokens = SqlCompletionContext.TOKEN.matcher(sql);
      var masked = new StringBuilder(sql);
      var words = new java.util.BitSet();
      while (tokens.find()) {
         if (tokens.group("ignored") != null)
            for (int i = tokens.start(); i < tokens.end(); i++) masked.setCharAt(i, ' ');
         else if (tokens.group("word") != null) words.set(tokens.start());
      }
      String text = masked.toString();
      Set<String> ctes = new LinkedHashSet<>();
      Matcher c = CTE.matcher(text);
      while (c.find()) ctes.add(unquote(c.group(1)).toLowerCase(Locale.ROOT));
      Set<String> out = new LinkedHashSet<>();
      Matcher m = RELATION.matcher(text);
      while (m.find()) {
         if (!words.get(m.start())) continue;
         String dotted = m.group(1).replaceAll("\\s*\\.\\s*", ".");
         List<String> parts = new ArrayList<>();
         Matcher p = Pattern.compile(ID).matcher(dotted);
         while (p.find()) parts.add(unquote(p.group()));
         if (parts.isEmpty()) continue;
         String last = parts.get(parts.size() - 1).toLowerCase(Locale.ROOT);
         if (NOT_TABLES.contains(last) || parts.size() == 1 && ctes.contains(last)) continue;
         out.add(String.join(".", parts));
      }
      return List.copyOf(out);
   }

   private static String unquote(String s) {
      return s.length() > 1 && (s.charAt(0) == '"' || s.charAt(0) == '`' || s.charAt(0) == '[') ? s.substring(1, s.length() - 1) : s;
   }

   static String source(String datasource) {
      return "used:" + datasource;
   }

   private static Path file(String datasource) {
      return SearchState.stateDir().resolve("used-" + datasource.replaceAll("[^A-Za-z0-9_.-]", "_") + ".tsv");
   }

   private static SearchItem item(String datasource, String connection, String dotted) {
      int dot = dotted.lastIndexOf('.');
      String name = dotted.substring(dot + 1);
      String where = dot < 0 ? connection : connection + " / " + dotted.substring(0, dot).replace(".", " / ");
      return new SearchItem(SearchItem.Kind.OBJECT, name, "Table · " + where + " · used", "used\t" + datasource + "\t" + dotted);
   }

   /** Called after a user statement ran. Never blocks the caller for long: set arithmetic and one small atomic write. */
   static void executed(String datasource, String connection, String sql) {
      if (!SearchState.enabled() || datasource == null) return;
      try {
         List<String> names = relations(sql);
         if (names.isEmpty()) return;
         var set = load(datasource, connection);
         boolean changed = false;
         synchronized (set) {
            for (String n : names) {
               boolean known = set.remove(n); // re-insert at the end: most recently used last
               set.add(n);
               changed |= !known;
            }
            while (set.size() > MAX_PER_CONNECTION) set.remove(set.iterator().next());
            publish(datasource, connection, set);
            if (changed) save(datasource, set);
         }
      } catch (RuntimeException | LinkageError ignored) {
         // a usage hint must never disturb the statement
      }
   }

   private static LinkedHashSet<String> load(String datasource, String connection) {
      return USED.computeIfAbsent(datasource, ds -> {
         LinkedHashSet<String> set = new LinkedHashSet<>();
         for (SearchItem i : SearchSnapshot.load(file(ds))) set.add(i.key().substring(i.key().lastIndexOf('\t') + 1));
         return set;
      });
   }

   /** Startup: make remembered tables searchable. */
   static void restore(String datasource, String connection) {
      var set = load(datasource, connection);
      synchronized (set) {
         publish(datasource, connection, set);
      }
   }

   /** After a navigator walk found real nodes, drop the remembered names that are now listed there. */
   static void resolved(String datasource, String connection, java.util.Collection<String> lowerCaseNames) {
      var set = USED.get(datasource);
      if (set == null) return;
      synchronized (set) {
         // Keep the remembered names (they are the user's history); only hide duplicates in the search results.
         List<SearchItem> items = new ArrayList<>();
         for (String n : set) if (!lowerCaseNames.contains(n.substring(n.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT))) items.add(item(datasource, connection, n));
         SearchState.INDEX.replace(source(datasource), items);
      }
   }

   private static void publish(String datasource, String connection, LinkedHashSet<String> set) {
      List<SearchItem> items = new ArrayList<>();
      for (String n : set) items.add(item(datasource, connection, n));
      SearchState.INDEX.replace(source(datasource), items);
   }

   private static void save(String datasource, LinkedHashSet<String> set) {
      try {
         List<SearchItem> items = new ArrayList<>();
         for (String n : set) items.add(item(datasource, "", n));
         SearchSnapshot.save(file(datasource), items);
      } catch (IOException ignored) {
         // optional
      }
   }
}
