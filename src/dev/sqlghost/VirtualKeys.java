package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BinaryOperator;
import org.jkiss.dbeaver.model.virtual.DBVContainer;
import org.jkiss.dbeaver.model.virtual.DBVEntity;
import org.jkiss.dbeaver.model.virtual.DBVEntityForeignKey;
import org.jkiss.dbeaver.model.virtual.DBVModel;

/**
 * #8: DBeaver virtual foreign keys ("Logical structure → Add virtual foreign key") as JOIN evidence. Reads only the
 * in-memory virtual model of the editor's data source: no SQL, no progress monitor, no change to the model or the
 * database. A key is used only when its child relation and its referenced relation are both the joined relations in the
 * same data source, catalog and schema; anything incomplete or ambiguous is skipped.
 */
final class VirtualKeys {
   /** Separates a key's name from the suffix that keeps same-named roles apart; see {@link #name}. */
   private static final char ROLE = '\u0000';

   private VirtualKeys() {}

   static String name(String key) {
      int role = key.indexOf(ROLE);
      return role < 0 ? key : key.substring(0, role);
   }

   /**
    * Adds the virtual keys from {@code childTable} to {@code parentTable} as {@code alias/name} → columns in key order.
    * {@code condition} renders one column pair (child column, parent column) or returns null when it cannot.
    */
   static void collect(DBVModel model, String dataSourceId, String catalog, String childSchema, String parentSchema,
         String childTable, String parentTable, BinaryOperator<String> condition, String childAlias,
         Map<String, List<JoinSuggestions.Column>> keys) {
      List<DBVEntity> entities = new ArrayList<>();
      List<List<String>> paths = new ArrayList<>();
      entities(model, catalog, childSchema, childTable, new ArrayList<>(), entities, paths);
      for (int index = 0; index < entities.size(); index++) {
         DBVEntity entity = entities.get(index);
         // Without a known catalog or schema the reference must sit in the child's own container.
         List<String> sameScope = catalog == null && parentSchema == null ? paths.get(index) : null;
         List<DBVEntityForeignKey> foreignKeys = entity.getForeignKeys();
         if (foreignKeys == null) continue;
         for (DBVEntityForeignKey key : List.copyOf(foreignKeys)) {
            if (!references(key.getRefEntityId(), dataSourceId, catalog, parentSchema, parentTable, sameScope)) continue;
            var attributes = key.getAttributes();
            if (attributes == null || attributes.isEmpty()) continue;
            List<JoinSuggestions.Column> columns = new ArrayList<>();
            for (var attribute : attributes) {
               String child = attribute.getAttributeName(), parent = attribute.getRefAttributeName();
               if (child == null || child.isBlank() || parent == null || parent.isBlank()) {
                  columns = null;
                  break;
               }
               columns.add(new JoinSuggestions.Column(columns.size() + 1, condition.apply(child, parent), child, parent));
            }
            if (columns == null) continue;
            String name = key.getName() == null || key.getName().isBlank() ? "virtual" : key.getName();
            // DBeaver names keys after the two tables, so several roles share a name: keep each one.
            keys.put(childAlias + "/" + name + ROLE + keys.size(), columns);
         }
      }
   }

   /** Entities named {@code table} whose container path (outermost first) ends in {@code schema} and then {@code catalog}. */
   private static void entities(DBVContainer container, String catalog, String schema, String table, List<String> path,
         List<DBVEntity> found, List<List<String>> paths) {
      var entities = container.getEntities();
      if (entities != null) for (DBVEntity entity : List.copyOf(entities))
         if (same(entity.getName(), table) && scoped(path, catalog, schema)) {
            found.add(entity);
            paths.add(List.copyOf(path));
         }
      var containers = container.getContainers();
      if (containers == null || path.size() >= 3) return;
      for (DBVContainer child : List.copyOf(containers)) {
         path.add(child.getName());
         entities(child, catalog, schema, table, path, found, paths);
         path.removeLast();
      }
   }

   /** {@code DBUtils.getObjectFullId}: data source id, then object names separated by "/". */
   static boolean references(String id, String dataSourceId, String catalog, String schema, String table, List<String> sameScope) {
      if (id == null) return false;
      String[] parts = id.split("/", -1);
      if (parts.length < 2 || !parts[0].equals(dataSourceId) || !same(parts[parts.length - 1], table)) return false;
      List<String> path = List.of(parts).subList(1, parts.length - 1);
      if (sameScope != null) {
         if (path.size() != sameScope.size()) return false;
         for (int i = 0; i < path.size(); i++) if (!same(path.get(i), sameScope.get(i))) return false;
         return true;
      }
      return scoped(path, catalog, schema);
   }

   /** The innermost name is the schema and the one before it the catalog; a missing level or side is not compared. */
   private static boolean scoped(List<String> path, String catalog, String schema) {
      if (path.size() > 2) return false;
      if (path.isEmpty()) return true;
      String innermost = path.getLast();
      if (schema != null) {
         if (same(innermost, schema)) return path.size() == 1 || catalog == null || same(path.getFirst(), catalog);
         // A catalog-only hierarchy (MySQL databases, SQLite attached files): one level that names the catalog.
         return path.size() == 1 && catalog != null && same(innermost, catalog);
      }
      return catalog == null || same(path.getFirst(), catalog);
   }

   private static boolean same(String a, String b) {
      return a != null && b != null && a.toLowerCase(Locale.ROOT).equals(b.toLowerCase(Locale.ROOT));
   }
}
