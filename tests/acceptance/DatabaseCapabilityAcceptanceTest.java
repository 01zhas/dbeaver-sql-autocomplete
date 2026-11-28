package dev.sqlghost;

import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class DatabaseCapabilityAcceptanceTest {
   @Test
   @DisplayName("DBK-002 cold-start StarRocks function in a SELECT expression")
   void starRocksFunctionWithoutHistory() throws Exception {
      String sql = "SELECT get_json_s";
      assertEquals("tring(", complete("StarRocks", "3.5.8", "mysql", sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-011 and DBK-012 server product wins over compatible protocol")
   void separatesStarRocksAndMySql() throws Exception {
      String sql = "SELECT get_json_s";
      assertEquals("", complete("MySQL", "8.0.44", "mysql", sql, sql.length()));
      assertEquals("", complete("MariaDB", "11.4.5", "mysql", sql, sql.length()));
      assertEquals("tring(", complete("StarRocks", "3.5.8", "mysql", sql, sql.length()));
      assertEquals("", complete("MySQL", "8.0.44", "mysql", sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-011 product identity wins over driver, dialect, and version text")
   void actualProductIdentityWins() throws Exception {
      String sql = "SELECT get_json_s";
      assertEquals("", complete("MySQL", "3.5.8", "starrocks", sql, sql.length()));
      assertEquals("", complete("MariaDB", "11.4.5", "starrocks", sql, sql.length()));
      assertEquals("", complete("Doris", "2.1.0", "starrocks", sql, sql.length()));
      assertEquals("tring(", complete("", "3.5.8", "starrocks", sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-011 and DBK-013 capability cache identities separate products, schemas, and versions")
   void capabilityCacheIdentityIncludesDatabaseScope() {
      var base = new DatabaseCapabilities.DatabaseIdentity("same", "starrocks", "3.5.8", "mysql", "mysql", "db", "schema_a");
      assertNotEquals(base, new DatabaseCapabilities.DatabaseIdentity("same", "mysql", "3.5.8", "mysql", "mysql", "db", "schema_a"));
      assertNotEquals(base, new DatabaseCapabilities.DatabaseIdentity("same", "starrocks", "3.5.9", "mysql", "mysql", "db", "schema_a"));
      assertNotEquals(base, new DatabaseCapabilities.DatabaseIdentity("same", "starrocks", "3.5.8", "mysql", "mysql", "db", "schema_b"));
      assertNotEquals(base, new DatabaseCapabilities.DatabaseIdentity("other", "starrocks", "3.5.8", "mysql", "mysql", "db", "schema_a"));
   }

   @Test
   @DisplayName("DBK-059 incomplete catalog cannot establish automatic uniqueness")
   void incompleteFunctionCatalogDoesNotClaimUniqueMatch() {
      String sql = "SELECT get_json_s";
      var context = PredictionEngine.context("candidate", "mysql", "", sql, sql.length(), "capability-test");
      var incomplete = new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "ge", List.of(), List.of(), false);
      assertEquals("", incomplete.best(context, Long.MAX_VALUE));
      var complete = new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "ge", List.of(), List.of(), true);
      assertEquals("tring(", complete.best(context, Long.MAX_VALUE));
   }

   @ParameterizedTest
   @CsvSource({
      "StarRocks,3.5.8,mysql,SELECT get_json_s,tring(",
      "StarRocks,3.5.8,starrocks,SELECT parse_js,on(",
      "StarRocks,3.5.8,mysql,SELECT json_obj,ect(",
      "MySQL,8.0.44,mysql,SELECT get_json_s,EMPTY",
      "PostgreSQL,16.4,postgresql,SELECT get_json_s,EMPTY"
   })
   @DisplayName("DBK-001/015 prefix lookup resolves different pinned functions")
   void resolvesDifferentFunctionPrefixes(String product, String version, String dialect, String sql, String expected) throws Exception {
      assertEquals("EMPTY".equals(expected) ? "" : expected, complete(product, version, dialect, sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-013 and DBK-014 unverified server versions abstain")
   void refusesUnsupportedOrUnknownVersions() throws Exception {
      String sql = "SELECT get_json_s";
      assertEquals("", complete("StarRocks", "", "mysql", sql, sql.length()));
      assertEquals("", complete("StarRocks", "90.0.1", "mysql", sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-015 rendering respects the prefix case")
   void completesUppercaseFunction() throws Exception {
      String sql = "SELECT GET_JSON_S";
      assertEquals("TRING(", complete("StarRocks", "3.5.8", "mysql", sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-021 existing opening parentheses and arguments survive")
   void preservesExistingFunctionCallRightSide() throws Exception {
      String left = "SELECT get_json_s";
      String right = "(e.payload, '$.id') FROM events e";
      String suffix = complete("StarRocks", "3.5.8", "mysql", left + right, left.length());
      assertEquals("tring", suffix);
      assertEquals("SELECT get_json_string(e.payload, '$.id') FROM events e", left + suffix + right);
   }

   @Test
   @DisplayName("DBK-022 verified names never invent a JSONPath or enter quoted SQL")
   void functionProviderRespectsExpressionContext() throws Exception {
      for (String sql : List.of("SELECT 'get_json_s", "SELECT * FROM get_json_s", "SELECT e.get_json_s",
            "SELECT 1 -- get_json_s", "SELECT get_json_s FROM events")) {
         assertEquals("", complete("StarRocks", "3.5.8", "mysql", sql, sql.length()), sql);
      }
   }

   @Test
   @DisplayName("QA-DBK-003 QA-DBK-004 QA-DBK-006 structured pack overloads")
   void structuredPackOverloads() {
      var snapshot = new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "", List.of(), List.of(), false);
      for (String name : List.of("pi", "get_json_string", "json_array")) {
         String sql = "SELECT " + name;
         var context = PredictionEngine.context("db", "mysql", "", sql, sql.length(), "test");
         var overloads = snapshot.popup(context, Long.MAX_VALUE).getFirst().function().overloads();
         switch (name) {
            case "pi" -> assertEquals(List.of(), overloads.getFirst().structured().arguments());
            case "get_json_string" -> {
               assertEquals(2, overloads.size());
               assertEquals(2, overloads.getFirst().structured().arguments().size());
            }
            case "json_array" -> assertEquals(true, overloads.stream()
               .flatMap(value -> value.structured().arguments().stream()).anyMatch(DatabaseCapabilities.Argument::variadic));
         }
      }
      assertEquals(DatabaseCapabilities.SignatureCompleteness.UNKNOWN,
         DatabaseCapabilities.decode("example\t\tUNKNOWN\t?\tUnknown\tJDBC").structured().signatureCompleteness());
   }

   private static String complete(String product, String version, String dialect, String sql, int cursor) throws Exception {
      return DatabaseCapabilities.builtInCompletion(product, version, dialect, sql, cursor);
   }
}
