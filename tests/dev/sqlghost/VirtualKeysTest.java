package dev.sqlghost;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.jkiss.dbeaver.model.virtual.DBVContainer;
import org.jkiss.dbeaver.model.virtual.DBVEntityForeignKey;
import org.jkiss.dbeaver.model.virtual.DBVEntityForeignKeyColumn;
import org.jkiss.dbeaver.model.virtual.DBVModel;

/**
 * #8: DBeaver virtual foreign keys as JOIN evidence, with a real DBeaver virtual model built in memory (the classes
 * DBeaver persists in data-sources.json) and real JDBC metadata. Synthetic tables only. The model is only read.
 */
public class VirtualKeysTest {
   private static final List<String> failures = new ArrayList<>();
   private static final String DS = "postgres-jdbc-sg-test";

   private static void check(boolean condition, String message) {
      if (!condition) failures.add(message);
   }

   private static DBVEntityForeignKey key(DBVContainer container, String table, String refId, String... pairs) {
      var entity = container.getEntity(table, true);
      var key = new DBVEntityForeignKey(entity);
      key.setRefEntityId(refId);
      var columns = new ArrayList<DBVEntityForeignKeyColumn>();
      for (int i = 0; i < pairs.length; i += 2) columns.add(new DBVEntityForeignKeyColumn(key, pairs[i], pairs[i + 1]));
      key.setAttributes(columns);
      entity.addForeignKey(key);
      return key;
   }

   private static List<JoinSuggestions.ForeignKey> keys(Connection db, String catalog, String schema, String sql, DBVModel model, String ds)
         throws Exception {
      var site = JoinSuggestions.detect(sql, sql.length());
      if (site == null) throw new AssertionError("no JOIN site: " + sql);
      return JoinSuggestions.readNamed(db.getMetaData(), catalog, schema, site, model, ds);
   }

   /** {@code schemaPath}: the virtual containers of the fixture's schema, outermost first (catalog, schema). */
   private static void test(Connection db, String catalog, String schema, String... schemaPath) throws Exception {
      try (var sql = db.createStatement()) {
         sql.execute("CREATE TABLE sgv_customer (id INTEGER PRIMARY KEY, region INTEGER, UNIQUE (id, region))");
         sql.execute("CREATE TABLE sgv_order (id INTEGER PRIMARY KEY, billing_id INTEGER, shipping_id INTEGER, region INTEGER)");
         sql.execute("CREATE TABLE sgv_line (order_id INTEGER, line INTEGER, other_id INTEGER, "
            + "CONSTRAINT sgv_line_order FOREIGN KEY (order_id) REFERENCES sgv_order(id))");
         sql.execute("CREATE TABLE sgv_other (id INTEGER PRIMARY KEY)");
      }
      var model = new DBVModel(DS, new HashMap<>());
      DBVContainer container = model;
      for (String name : schemaPath) container = container.getContainer(name, true);
      String prefix = DS + "/" + String.join("/", schemaPath) + (schemaPath.length == 0 ? "" : "/");
      String join = "SELECT * FROM sgv_order o JOIN sgv_customer c ON ";
      var none = keys(db, catalog, schema, join, model, DS);
      check(none.isEmpty(), "no physical or virtual key yet: " + none);

      // Two roles and one composite key from the same child relation.
      var billing = key(container, "sgv_order", prefix + "sgv_customer", "billing_id", "id");
      key(container, "sgv_order", prefix + "sgv_customer", "shipping_id", "id", "region", "region");
      var found = keys(db, catalog, schema, join, model, DS);
      var conditions = found.stream().map(JoinSuggestions.ForeignKey::condition).toList();
      check(conditions.contains("o.\"billing_id\" = c.\"id\""), "billing role: " + conditions);
      check(conditions.contains("o.\"shipping_id\" = c.\"id\" AND o.\"region\" = c.\"region\""), "composite role in key order: " + conditions);
      check(found.size() == 2 && found.stream().allMatch(JoinSuggestions.ForeignKey::virtual), "two virtual keys: " + found);
      check(found.stream().allMatch(key -> "o".equals(key.child()) && "c".equals(key.parent())), "child and parent sides: " + found);
      check(JoinSuggestions.inlinePredicate(found.stream().map(key -> "F:" + key.condition() + "\t" + key.name()).toList(), null) == null,
         "several roles: no inline prediction");

      // Reversed JOIN order uses the same keys with the aliases swapped.
      var reversed = keys(db, catalog, schema, "SELECT * FROM sgv_customer c JOIN sgv_order o ON ", model, DS);
      check(reversed.stream().map(JoinSuggestions.ForeignKey::condition).toList().contains("o.\"billing_id\" = c.\"id\""), "reversed: " + reversed);

      // Scope: another data source, another schema or another table is never used.
      var otherDs = new DBVModel("another-ds", new HashMap<>());
      DBVContainer otherContainer = otherDs;
      for (String name : schemaPath) otherContainer = otherContainer.getContainer(name, true);
      key(otherContainer, "sgv_order", "another-ds/" + String.join("/", schemaPath) + (schemaPath.length == 0 ? "" : "/") + "sgv_customer", "billing_id", "id");
      check(keys(db, catalog, schema, join, otherDs, DS).isEmpty(), "a model of another data source is ignored");
      var foreign = new DBVModel(DS, new HashMap<>());
      DBVContainer foreignContainer = foreign;
      for (String name : schemaPath) foreignContainer = foreignContainer.getContainer(name, true);
      key(foreignContainer, "sgv_order", "another-ds/x/sgv_customer", "billing_id", "id");
      key(foreignContainer, "sgv_order", DS + "/elsewhere_schema/sgv_customer", "billing_id", "id");
      key(foreignContainer, "sgv_order", prefix + "sgv_other", "billing_id", "id");
      var elsewhere = new DBVModel(DS, new HashMap<>()).getContainer("elsewhere_schema", true);
      check(keys(db, catalog, schema, join, foreign, DS).isEmpty(), "references outside the data source, schema or table are ignored");
      key(elsewhere, "sgv_order", DS + "/elsewhere_schema/sgv_customer", "billing_id", "id");
      check(keys(db, catalog, schema, join, (DBVModel) elsewhere.getParentObject(), DS).isEmpty() || schemaPath.length == 0,
         "a key on a same-named table in another schema is ignored");

      // Deletion in the model takes effect on the next lookup.
      container.getEntity("sgv_order", false).removeForeignKey(billing);
      var afterDelete = keys(db, catalog, schema, join, model, DS);
      check(afterDelete.size() == 1 && afterDelete.getFirst().condition().startsWith("o.\"shipping_id\""), "after deletion: " + afterDelete);

      // Incomplete virtual keys are skipped; a virtual copy of a declared key is dropped in favour of the declared one.
      key(container, "sgv_order", prefix + "sgv_customer", "billing_id", null);
      check(keys(db, catalog, schema, join, model, DS).size() == 1, "a key without a referenced column is skipped");
      key(container, "sgv_line", prefix + "sgv_order", "order_id", "id");
      var line = keys(db, catalog, schema, "SELECT * FROM sgv_order o JOIN sgv_line l ON ", model, DS);
      check(line.size() == 1 && !line.getFirst().virtual(), "declared key wins over an identical virtual key: " + line);
      key(container, "sgv_line", prefix + "sgv_other", "other_id", "id");
      var other = keys(db, catalog, schema, "SELECT * FROM sgv_line l JOIN sgv_other x ON ", model, DS);
      check(other.size() == 1 && other.getFirst().virtual() && other.getFirst().condition().equals("l.\"other_id\" = x.\"id\""),
         "a virtual key alone: " + other);
      check(JoinSuggestions.inlinePredicate(other.stream().map(key -> "F:" + key.condition() + "\t" + key.name()).toList(), null)
         != null, "a single virtual key may be predicted inline");

      // Without a model (or data source id) the result is the declared keys only.
      check(keys(db, catalog, schema, join, null, DS).isEmpty() && keys(db, catalog, schema, join, model, null).isEmpty(), "no model");
   }

   public static void main(String[] args) throws Exception {
      try (var db = DriverManager.getConnection("jdbc:sqlite::memory:")) {
         test(db, null, null);
      }
      if (args.length > 0) try (var db = DriverManager.getConnection(args[0])) {
         db.setAutoCommit(false);
         try (var sql = db.createStatement()) {
            sql.execute("CREATE SCHEMA sgv_test");
            sql.execute("SET LOCAL search_path = sgv_test");
            test(db, db.getCatalog(), "sgv_test", db.getCatalog(), "sgv_test");
         } finally {
            db.rollback();
         }
      }
      if (!failures.isEmpty()) throw new AssertionError(failures.size() + " virtual key failures:\n" + String.join("\n", failures));
      System.out.println("Virtual foreign keys passed" + (args.length > 0 ? " (with PostgreSQL)" : ""));
   }
}
