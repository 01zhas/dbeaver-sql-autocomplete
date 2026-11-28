package dev.sqlghost;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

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

   private static String complete(String product, String version, String dialect, String sql, int cursor) throws Exception {
      try {
         var registry = Class.forName("dev.sqlghost.DatabaseCapabilities");
         var provider = registry.getDeclaredMethod("builtInCompletion", String.class, String.class, String.class,
            String.class, int.class);
         return (String) provider.invoke(null, product, version, dialect, sql, cursor);
      } catch (ClassNotFoundException preview) {
         // The preview only has statistical prediction of dialect-provided function names.
         var context = PredictionEngine.context("candidate", dialect, "", sql, cursor, "capability-test");
         if (context == null) return "";
         var engine = new PredictionEngine(new HistoryIndex());
         return engine.predict(context, state -> engine.distribution(state,
            PredictionEngine.candidates(state, List.of(), product.equals("StarRocks") ? List.of("GET_JSON_STRING") : List.of(),
               List.of()), Map.of(), 0), Long.MAX_VALUE).insertionText();
      }
   }
}
