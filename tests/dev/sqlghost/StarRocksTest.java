package dev.sqlghost;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

/** Integration scenarios against a disposable StarRocks database. */
public class StarRocksTest {
   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   public static void main(String[] args) throws Exception {
      String url = System.getenv("STARROCKS_URL");
      String user = System.getenv().getOrDefault("STARROCKS_USER", "root");
      String password = System.getenv().getOrDefault("STARROCKS_PASSWORD", "");
      String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
      String customers = "sg_customers_" + suffix;
      String orders = "sg_orders_" + suffix;
      try (Connection db = DriverManager.getConnection(url, user, password); Statement statement = db.createStatement()) {
         String product = db.getMetaData().getDatabaseProductName();
         String version = db.getMetaData().getDatabaseProductVersion();
         System.out.println("StarRocks integration: " + product + " " + version + ", JDBC " + db.getMetaData().getDriverVersion());
         // StarRocks may advertise itself as MySQL through the wire protocol.
         try (var rows = statement.executeQuery("SELECT current_version()")) {
            check(rows.next() && rows.getString(1) != null, "StarRocks current_version() is unavailable");
            System.out.println("StarRocks server version: " + rows.getString(1));
         }
         check(db.getCatalog() != null && !db.getCatalog().isBlank(), "URL must select a disposable test database");
         try {
            String distribution = " DUPLICATE KEY(id) DISTRIBUTED BY HASH(id) BUCKETS 1 PROPERTIES (\"replication_num\"=\"1\")";
            statement.execute("CREATE TABLE " + customers + " (id BIGINT NOT NULL, name VARCHAR(80) NOT NULL, status VARCHAR(20), customer_id BIGINT)" + distribution);
            statement.execute("CREATE TABLE " + orders + " (id BIGINT NOT NULL, customer_id BIGINT, amount DECIMAL(12,2))" + distribution);
            statement.execute("INSERT INTO " + customers + " VALUES (1, 'UPPER', 'ACTIVE', 1), (2, 'lower', 'active', 2), (3, 'MiXeD', NULL, 3)");

            String sql = "select * from " + customers + " as t where t.";
            var target = SqlCompletionContext.detect(sql, sql.length());
            check(target != null && target.relation() != null && target.relation().table().text().equals(customers), "Alias resolution: " + target);
            List<String> names = JdbcNames.read(db.getMetaData(), db.getCatalog(), null, target, "");
            check(names.stream().anyMatch(name -> name.equalsIgnoreCase("name")), "Column completion: " + names);
            var ref = new ColumnInspector.Ref(target.relation(), "name");
            var info = ColumnInspector.read(db.getMetaData(), ref);
            check(info.text().contains("name") && info.text().contains("Type:") && info.text().contains("NULL: No"), "Column details: " + info.text());
            String examples = ColumnInspector.sample(db.getMetaData(), ref, info.type(), 5, 10);
            check(examples.contains("UPPER") && examples.contains("lower") && examples.contains("MiXeD"), "Examples preserve case: " + examples);
            check(examples.split("\\n", -1).length <= 5, "Example row limit: " + examples);

            String join = "select * from " + customers + " c join " + orders + " o on ";
            var site = JoinSuggestions.detect(join, join.length());
            check(site != null, "JOIN position");
            var similar = JoinSuggestions.similar(db.getMetaData(), db.getCatalog(), null, site);
            check(similar.stream().anyMatch(candidate -> candidate.toLowerCase().contains("customer_id") && candidate.toLowerCase().contains("id")), "Related JOIN columns: " + similar);
            var history = new SqlHistory();
            history.remember("starrocks", join + "c.id = o.customer_id");
            check(history.suggestions("starrocks", "on c.id = o.customer_id").stream().noneMatch(s -> s.suffix().stripLeading().startsWith("=")), "Repeated JOIN equality");
            ContextIntelligenceJdbcChecks.dayRange(db, "starrocks", "sg_day_" + suffix, distribution);
            ContextIntelligenceJdbcChecks.databaseFragments(db, suffix);
         } finally {
            try { statement.execute("DROP TABLE IF EXISTS " + orders); }
            finally { statement.execute("DROP TABLE IF EXISTS " + customers); }
         }
      }
      System.out.println("StarRocks metadata, examples, JOIN and 3.2.0 context scenarios passed");
   }
}
