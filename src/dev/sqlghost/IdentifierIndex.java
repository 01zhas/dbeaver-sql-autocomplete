package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import org.apache.commons.collections4.trie.PatriciaTrie;

/** A privately owned, read-only view of one verified metadata population. */
final class IdentifierIndex {
   private final PatriciaTrie<List<String>> names = new PatriciaTrie<>();
   IdentifierIndex(List<String> verified) {
      for (String name : verified) {
         var group = names.computeIfAbsent(HistoryIndex.key(name), ignored -> new ArrayList<>());
         if (!group.contains(name)) group.add(name);
      }
   }

   List<String> matching(String prefix, long deadline) {
      var view = prefix.isEmpty() ? names : names.prefixMap(HistoryIndex.key(prefix));
      var matches = new ArrayList<String>();
      for (var group : view.values()) {
         if (System.nanoTime() >= deadline || Thread.currentThread().isInterrupted()) return null;
         matches.addAll(group);
      }
      return List.copyOf(matches);
   }
}
