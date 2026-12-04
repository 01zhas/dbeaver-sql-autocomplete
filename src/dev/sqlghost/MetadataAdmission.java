package dev.sqlghost;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * #84 (ADR-001): what may enter the persistent metadata index. Searches, shown rows and speculative candidates never do;
 * only a verified permanent object in the right scope, after an accepted completion or an explicit inspection, or
 * after successful executions in two distinct activity turns within 24 hours. Continued typing is one turn. At most
 * {@value #MAX_PENDING} pending names are remembered, in memory only.
 */
final class MetadataAdmission {
   static final int MAX_PENDING = 256;
   static final long WINDOW = 86_400_000L;

   enum Event { ACCEPTED, INSPECTED, EXECUTED }

   private record Pending(long turn, long at) {}

   private final Map<MetadataStore.Name, Pending> pending = new LinkedHashMap<>(16, 0.75F, true) {
      @Override
      protected boolean removeEldestEntry(Map.Entry<MetadataStore.Name, Pending> eldest) {
         return size() > MAX_PENDING;
      }
   };

   /** True when {@code name} should be admitted now. {@code verified}: live metadata confirmed it in this scope. */
   synchronized boolean observe(MetadataStore.Name name, Event event, boolean verified, long turn, long now) {
      if (name == null || !verified || MetadataStore.temporary(name.schema())) return false;
      if (event != Event.EXECUTED) {
         pending.remove(name);
         return true;
      }
      Pending first = pending.get(name);
      if (first == null || now - first.at() > WINDOW) {
         pending.put(name, new Pending(turn, now));
         return false;
      }
      if (first.turn() == turn) return false;
      pending.remove(name);
      return true;
   }

   synchronized int pending() {
      return pending.size();
   }

   synchronized void clear() {
      pending.clear();
   }
}
