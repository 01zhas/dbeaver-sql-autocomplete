package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import org.apache.commons.collections4.trie.PatriciaTrie;

/** A privately owned, read-only view of one verified metadata population. */
final class IdentifierIndex {
   private final PatriciaTrie<List<String>> names = new PatriciaTrie<>();
   private volatile List<String> allNames;

   IdentifierIndex(List<String> verified) {
      for (String name : verified) {
         var group = names.computeIfAbsent(HistoryIndex.key(name), ignored -> new ArrayList<>());
         if (!group.contains(name)) group.add(name);
      }
   }

   List<String> matching(String prefix, long deadline) {
      if (prefix.isEmpty()) {
         List<String> cached = allNames;
         if (cached != null) return expired(deadline) && !cached.isEmpty() ? null : cached;
      }
      var view = prefix.isEmpty() ? names : names.prefixMap(HistoryIndex.key(prefix));
      var matches = new ArrayList<String>();
      for (var group : view.values()) {
         if (expired(deadline)) return null;
         for (int i = 0; i < group.size(); i++) matches.add(group.get(i));
      }
      var result = List.copyOf(matches);
      if (prefix.isEmpty()) allNames = result;
      return result;
   }

   private static boolean expired(long deadline) {
      return System.nanoTime() >= deadline || Thread.currentThread().isInterrupted();
   }
}
