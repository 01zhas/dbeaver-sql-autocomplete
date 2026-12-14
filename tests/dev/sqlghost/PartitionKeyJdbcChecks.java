package dev.sqlghost;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

/**
 * #140 against a live server: {@code java … PartitionKeyJdbcChecks <jdbc-url>} on a disposable database only. Creates and
 * drops tables named sqlghost_pk_*; checks the partition key from the engine's catalog, never from the distribution key.
 */
public class PartitionKeyJdbcChecks {
   public static void main(String[] args) throws Exception {
      try (Connection db = DriverManager.getConnection(args[0]); Statement s = db.createStatement()) {
         var md = db.getMetaData();
         boolean postgres = md.getDatabaseProductName().equals("PostgreSQL");
         boolean starRocks = false;
         if (!postgres) {
            try (var rows = s.executeQuery("SELECT current_version()")) { starRocks = rows.next(); }
            catch (java.sql.SQLException mysql) { /* MySQL has no current_version() */ }
         }
         s.execute("DROP TABLE IF EXISTS sqlghost_pk_part");
         s.execute("DROP TABLE IF EXISTS sqlghost_pk_plain");
         String columns = "(id BIGINT NOT NULL, dt DATE NOT NULL, note VARCHAR(20))";
         if (postgres) {
            s.execute("CREATE TABLE sqlghost_pk_part " + columns + " PARTITION BY RANGE (dt)");
            s.execute("CREATE TABLE sqlghost_pk_plain " + columns);
         } else if (starRocks) {
            String layout = " DISTRIBUTED BY HASH(id) BUCKETS 1 PROPERTIES ('replication_num' = '1')";
            s.execute("CREATE TABLE sqlghost_pk_part " + columns + " DUPLICATE KEY(id) PARTITION BY RANGE(dt) (PARTITION p1 VALUES LESS THAN ('2030-01-01'))" + layout);
            s.execute("CREATE TABLE sqlghost_pk_plain " + columns + " DUPLICATE KEY(id)" + layout);
         } else {
            s.execute("CREATE TABLE sqlghost_pk_part " + columns + " PARTITION BY RANGE COLUMNS(dt) (PARTITION p1 VALUES LESS THAN ('2030-01-01'))");
            s.execute("CREATE TABLE sqlghost_pk_plain " + columns);
         }
         try {
            for (var check : new String[][] {{"sqlghost_pk_part", "dt", "yes"}, {"sqlghost_pk_part", "id", "no"}, {"sqlghost_pk_plain", "dt", "no"}}) {
               var relation = new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name(check[0], false));
               String text = ColumnInspector.read(md, new ColumnInspector.Ref(relation, check[1])).text();
               if (text.contains("\nPartition key") != check[2].equals("yes"))
                  throw new AssertionError(check[0] + "." + check[1] + ": " + text);
            }
            var plain = ColumnInspector.partitionKey(md, db.getCatalog(), db.getSchema(), "sqlghost_pk_plain");
            if (plain == null) throw new AssertionError("an unpartitioned table must read as empty, not as a failure");
            System.out.println("Partition key checks passed: " + md.getDatabaseProductName() + (starRocks ? " (StarRocks)" : "") + " " + md.getDatabaseProductVersion());
         } finally {
            s.execute("DROP TABLE IF EXISTS sqlghost_pk_part");
            s.execute("DROP TABLE IF EXISTS sqlghost_pk_plain");
         }
      }
   }
}
