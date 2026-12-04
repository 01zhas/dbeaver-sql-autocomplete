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
            sql.execute("CREATE SCHEMA zzz_audit_reporting_l");
            sql.execute("CREATE SCHEMA zzzxauditxreporting_l");
            sql.execute("CREATE TEMP TABLE sg_ephemeral(id integer)");
            var metadata = connection.getMetaData();
            String query = "SELECT * FROM zzz_audit_rep";
            var target = SqlCompletionContext.analyze(query, query.length(), false).target();
            var browse = JdbcNames.load(metadata, connection.getCatalog(), "public", target, JdbcNames.SCHEMAS);
            if (browse.complete() || browse.names().size() != CompletionCache.MAX_NAMES)
               throw new AssertionError("expected a bounded incomplete browse page: " + browse);
            var match = JdbcNames.load(metadata, connection.getCatalog(), "public", target, JdbcNames.SCHEMAS + target.prefix());
            if (!match.complete() || !match.names().equals(List.of("\"Zzz_Audit_Reporting\"", "zzz_audit_reporting_l")))
               throw new AssertionError("expected the quoted literal-fragment match: " + match);
            var otherCatalog = JdbcNames.load(metadata, "sg_different_database", "public", target,
               JdbcNames.SCHEMAS + target.prefix());
            if (!otherCatalog.names().isEmpty()) throw new AssertionError("cross-catalog candidates: " + otherCatalog);
            var system = JdbcNames.load(metadata, connection.getCatalog(), "public", target, JdbcNames.SCHEMAS + "pg_temp");
            if (!system.names().isEmpty()) throw new AssertionError("temporary schemas must remain hidden: " + system);
            generic(metadata, connection.getCatalog(), target);
            // #96 (guard): a partitioned parent table is offered, as are its partitions (pg_class relkind 'p').
            sql.execute("CREATE TABLE public.sg_part_events (d date) PARTITION BY RANGE (d)");
            sql.execute("CREATE TABLE public.sg_part_events_2026 PARTITION OF public.sg_part_events FOR VALUES FROM ('2026-01-01') TO ('2027-01-01')");
            String tables = "SELECT * FROM sg_part";
            var relations = JdbcNames.load(metadata, connection.getCatalog(), "public",
               SqlCompletionContext.analyze(tables, tables.length(), false).target(), "sg_part");
            if (!relations.names().containsAll(List.of("sg_part_events", "sg_part_events_2026")))
               throw new AssertionError("#96 partitioned parent missing: " + relations);
         } finally {
            connection.rollback();
         }
      }
      System.out.println("PostgreSQL schema discovery after a full browse page passed");
   }

   /**
    * #68 beyond PostgreSQL: the same server behind a generic driver identity. The browse page stays bounded and the
    * typed fragment still finds the schema beyond it, with "_" literal. An identifier-folding driver filters on the
    * server (a quoted mixed-case schema is then out of reach); a mixed-case driver is scanned case-insensitively.
    */
   private static void generic(java.sql.DatabaseMetaData real, String catalog, SqlCompletionContext.Target target) throws Exception {
      for (String mode : List.of("folding", "mixed")) {
         var metadata = generic(real, mode);
         var browse = JdbcNames.load(metadata, catalog, "public", target, JdbcNames.SCHEMAS);
         if (browse.complete() || browse.names().size() != CompletionCache.MAX_NAMES || browse.names().contains("zzz_audit_reporting_l"))
            throw new AssertionError(mode + ": expected a bounded browse page without the target: " + browse);
         var match = JdbcNames.load(metadata, catalog, "public", target, JdbcNames.SCHEMAS + target.prefix());
         var expected = mode.equals("folding") ? List.of("zzz_audit_reporting_l") : List.of("Zzz_Audit_Reporting", "zzz_audit_reporting_l");
         if (!match.complete() || !match.names().equals(expected)) throw new AssertionError(mode + ": expected " + expected + ", got " + match);
      }
      var catalogs = generic(real, "catalogs");
      var own = JdbcNames.load(catalogs, null, null, target, JdbcNames.SCHEMAS + catalog.substring(1));
      if (!own.complete() || !own.names().equals(List.of(catalog))) throw new AssertionError("catalog by fragment: " + own);
      var none = JdbcNames.load(catalogs, null, null, target, JdbcNames.SCHEMAS + "zzz_audit");
      if (!none.complete() || !none.names().isEmpty()) throw new AssertionError("no catalog match: " + none);
   }

   private static java.sql.DatabaseMetaData generic(java.sql.DatabaseMetaData real, String mode) {
      return (java.sql.DatabaseMetaData) java.lang.reflect.Proxy.newProxyInstance(PostgresSchemaDiscoveryTest.class.getClassLoader(),
         new Class<?>[]{java.sql.DatabaseMetaData.class}, (proxy, method, arguments) -> switch (method.getName()) {
            case "getDatabaseProductName" -> "GenericDB";
            case "storesLowerCaseIdentifiers" -> mode.equals("folding");
            case "storesUpperCaseIdentifiers" -> false;
            case "storesMixedCaseIdentifiers" -> !mode.equals("folding");
            case "supportsSchemasInTableDefinitions" -> !mode.equals("catalogs");
            case "supportsCatalogsInTableDefinitions" -> true;
            default -> {
               try {
                  yield method.invoke(real, arguments);
               } catch (java.lang.reflect.InvocationTargetException e) {
                  throw e.getCause();
               }
            }
         });
   }
}
