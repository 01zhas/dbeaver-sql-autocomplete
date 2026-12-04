package dev.sqlghost;

import java.sql.DriverManager;
import java.util.List;

public class PostgresSchemaDiscoveryTest {
   public static void main(String[] args) throws Exception {
      try (var connection = DriverManager.getConnection(args[0]); var sql = connection.createStatement()) {
         connection.setAutoCommit(false);
         try {
            for (int i = 0; i < 100; i++) sql.execute("CREATE SCHEMA sg_schema_" + i);
            sql.execute("CREATE SCHEMA \"Zzz_Audit_Reporting\"");
            sql.execute("CREATE SCHEMA \"ZzzXAuditYReporting\"");
            sql.execute("CREATE TEMP TABLE sg_ephemeral(id integer)");
            var metadata = connection.getMetaData();
            String query = "SELECT * FROM zzz_audit_rep";
            var target = SqlCompletionContext.analyze(query, query.length(), false).target();
            var browse = JdbcNames.load(metadata, connection.getCatalog(), "public", target, JdbcNames.SCHEMAS);
            if (browse.complete() || browse.names().size() != CompletionCache.MAX_NAMES)
               throw new AssertionError("expected a bounded incomplete browse page: " + browse);
            var match = JdbcNames.load(metadata, connection.getCatalog(), "public", target, JdbcNames.SCHEMAS + target.prefix());
            if (!match.complete() || !match.names().equals(List.of("\"Zzz_Audit_Reporting\"")))
               throw new AssertionError("expected the quoted literal-fragment match: " + match);
            var otherCatalog = JdbcNames.load(metadata, "sg_different_database", "public", target,
               JdbcNames.SCHEMAS + target.prefix());
            if (!otherCatalog.names().isEmpty()) throw new AssertionError("cross-catalog candidates: " + otherCatalog);
            var system = JdbcNames.load(metadata, connection.getCatalog(), "public", target, JdbcNames.SCHEMAS + "pg_temp");
            if (!system.names().isEmpty()) throw new AssertionError("temporary schemas must remain hidden: " + system);
         } finally {
            connection.rollback();
         }
      }
      System.out.println("PostgreSQL schema discovery after a full browse page passed");
   }
}
