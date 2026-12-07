package dev.sqlghost;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Map;
import org.osgi.framework.Version;

/**
 * #125: every offered template, with its fields filled, runs on a real engine:
 * {@code java … SnippetEngineChecks <jdbc-url> <dialect> <server-version>}. Disposable databases only (table sqlghost_sn).
 */
public class SnippetEngineChecks {
   public static void main(String[] args) throws Exception {
      String dialect = args[1];
      var version = Version.parseVersion(args[2]);
      try (Connection db = DriverManager.getConnection(args[0]); Statement s = db.createStatement()) {
         boolean starRocks = dialect.equals("starrocks"), postgres = dialect.equals("postgresql"), sqlite = dialect.equals("sqlite");
         s.execute("DROP TABLE IF EXISTS sqlghost_sn");
         s.execute("CREATE TABLE sqlghost_sn (id INT, grp INT, amount INT, d DATE, j " + (postgres ? "JSON" : sqlite ? "TEXT" : "JSON") + ")"
            + (starRocks ? " DUPLICATE KEY(id) DISTRIBUTED BY HASH(id) BUCKETS 1 PROPERTIES ('replication_num' = '1')" : ""));
         var failures = new ArrayList<String>();
         int ran = 0;
         try {
            for (var site : new SqlSyntax.Site[] {new SqlSyntax.Site("", SqlSyntax.Slot.SELECT_LIST), new SqlSyntax.Site("", SqlSyntax.Slot.START)}) {
               for (var choice : SqlSnippets.choices(site, dialect, version, "", false)) {
                  String body = choice.suffix();
                  boolean query = site.slot() == SqlSyntax.Slot.START;
                  String sql = body;
                  var values = Map.ofEntries(Map.entry("group_expression", "grp"), Map.entry("sort_expression", "amount"),
                     Map.entry("condition", body.contains(" JOIN ") ? "a.id = b.id" : "amount > 0"),
                     Map.entry("result", body.startsWith("EXTRACT") || body.startsWith("DATE(") ? "d" : body.contains("JSON") ? "j"
                        : body.contains(" JOIN ") ? "a.id" : body.startsWith("WITH") ? "*" : "amount"),
                     Map.entry("fallback", "0"), Map.entry("target_type", "CHAR(8)"), Map.entry("cte_name", "c"),
                     Map.entry("query_expression", "SELECT id FROM sqlghost_sn"), Map.entry("source_relation", "sqlghost_sn a"),
                     Map.entry("joined_relation", "sqlghost_sn b"), Map.entry("anchor_query", "SELECT 1 AS n"),
                     Map.entry("recursive_query", "SELECT n + 1 FROM c WHERE n < 3"), Map.entry("date_part", "YEAR"),
                     Map.entry("date_modifier", "'+1 day'"), Map.entry("json_path", postgres ? "'a'" : "'$.a'"));
                  for (var value : values.entrySet()) sql = sql.replaceAll("\\b" + value.getKey() + "\\b", java.util.regex.Matcher.quoteReplacement(value.getValue()));
                  if (!query) sql = "SELECT " + sql + " FROM sqlghost_sn";
                  try (var rows = s.executeQuery(sql)) {
                     while (rows.next()) { }
                     ran++;
                  } catch (SQLException e) {
                     failures.add(sql + "  ->  " + e.getMessage().lines().findFirst().orElse(""));
                  }
               }
            }
         } finally {
            s.execute("DROP TABLE IF EXISTS sqlghost_sn");
         }
         System.out.println(dialect + " " + args[2] + ": " + ran + " templates ran, " + failures.size() + " failed");
         failures.forEach(failure -> System.out.println("  " + failure));
         if (!failures.isEmpty()) System.exit(1);
      }
   }
}
