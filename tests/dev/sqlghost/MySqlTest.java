package dev.sqlghost;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

/** End-to-end JDBC integration against an isolated MySQL database. */
public class MySqlTest {
   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   public static void main(String[] args) throws Exception {
      String url = System.getenv("MYSQL_URL");
      String user = System.getenv().getOrDefault("MYSQL_USER", "root");
      String password = System.getenv().getOrDefault("MYSQL_PASSWORD", "");
      String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
      String parent = "sg_parent_" + suffix;
      String child = "sg_child_" + suffix;
      try (Connection db = DriverManager.getConnection(url, user, password); Statement statement = db.createStatement()) {
         var metadata = db.getMetaData();
         check("MySQL".equalsIgnoreCase(metadata.getDatabaseProductName()), "Expected MySQL: " + metadata.getDatabaseProductName());
         check(db.getCatalog() != null && !db.getCatalog().isBlank(), "MYSQL_URL must select a test database");
         System.out.println("MySQL " + metadata.getDatabaseProductVersion() + ", JDBC " + metadata.getDriverVersion());
         try {
            statement.execute("CREATE TABLE " + parent + " (id BIGINT NOT NULL PRIMARY KEY, name VARCHAR(80) NOT NULL, status VARCHAR(20))");
            statement.execute("CREATE TABLE " + child + " (id BIGINT NOT NULL PRIMARY KEY, parent_id BIGINT, CONSTRAINT fk_" + suffix + " FOREIGN KEY (parent_id) REFERENCES " + parent + "(id))");
            statement.execute("INSERT INTO " + parent + " VALUES (1,'UPPER','ACTIVE'),(2,'lower','active'),(3,'MiXeD',NULL)");
            String sql = "select * from " + parent + " as t where t.";
            var target = SqlCompletionContext.detect(sql, sql.length());
            check(target != null && target.relation() != null && target.relation().table().text().equals(parent), "Alias resolution: " + target);
            List<String> names = JdbcNames.read(metadata, db.getCatalog(), null, target, "");
            check(names.stream().anyMatch(name -> name.equalsIgnoreCase("name")), "Column completion: " + names);
            var ref = new ColumnInspector.Ref(target.relation(), "name");
            var info = ColumnInspector.read(metadata, ref);
            check(info.text().contains("name") && info.text().contains("Type:") && info.text().contains("NULL: No"), "Column details: " + info.text());
            String examples = ColumnInspector.sample(metadata, ref, info.type(), 5, 10);
            check(examples.contains("UPPER") && examples.contains("lower") && examples.contains("MiXeD"), "Example values: " + examples);
            check(examples.split("\\n", -1).length <= 5, "Example limit: " + examples);
            String qualifiedSql = "select * from " + db.getCatalog() + "." + parent + " as t where t.";
            var qualified = SqlCompletionContext.detect(qualifiedSql, qualifiedSql.length());
            check(qualified != null && qualified.relation() != null, "Qualified alias resolution");
            List<String> qualifiedNames = JdbcNames.read(metadata, db.getCatalog(), null, qualified, "");
            check(qualifiedNames.stream().anyMatch(name -> name.equalsIgnoreCase("name")), "Qualified column completion: " + qualifiedNames);
            var qualifiedRef = new ColumnInspector.Ref(qualified.relation(), "name");
            var qualifiedInfo = ColumnInspector.read(metadata, qualifiedRef);
            check(qualifiedInfo.text().contains("NULL: No"), "Qualified metadata: " + qualifiedInfo.text());
            check(ColumnInspector.sample(metadata, qualifiedRef, qualifiedInfo.type(), 5, 10).contains("MiXeD"), "Qualified examples");
            String query = "select * from " + parent + " p join " + child + " c on ";
            var site = JoinSuggestions.detect(query, query.length());
            check(site != null, "JOIN position");
            List<String> keys = JoinSuggestions.read(metadata, db.getCatalog(), null, site);
            check(keys.stream().anyMatch(value -> value.contains("parent_id") && value.contains("id")), "Foreign key JOIN: " + keys);
            var history = new SqlHistory();
            history.remember("mysql", query + "p.id = c.parent_id");
            check(history.suggestions("mysql", "on p.id = c.parent_id").stream().noneMatch(value -> value.suffix().stripLeading().startsWith("=")), "Duplicate JOIN equality");
            ContextIntelligenceJdbcChecks.indexNote(db, parent, child);
            ContextIntelligenceJdbcChecks.dayRange(db, "mysql", "sg_day_" + suffix, "");
            ContextIntelligenceJdbcChecks.databaseFragments(db, suffix);
         } finally {
            try { statement.execute("DROP TABLE IF EXISTS " + child); }
            finally { statement.execute("DROP TABLE IF EXISTS " + parent); }
         }
      }
      System.out.println("MySQL metadata, examples, JOIN and 3.2.0 context scenarios passed");
   }
}
