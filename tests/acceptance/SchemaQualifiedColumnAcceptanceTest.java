package dev.sqlghost;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** #55: column completion after `schema.table.` through {@link PredictionPipeline}, with empty history. */
final class SchemaQualifiedColumnAcceptanceTest {
   private static final Map<String, List<String>> METADATA = new LinkedHashMap<>();
   static {
      METADATA.put("reporting.daily_sales", List.of("sale_id", "gross_total"));
      METADATA.put("staging.daily_sales", List.of("sale_id", "loaded_at"));
   }

   private static String predict(String marked) throws Exception {
      try (var state = new GoldenScenarioAcceptanceTest.State(null)) {
         String result = state.predict(GoldenScenarioAcceptanceTest.scenario("schema-qualified", "sqlite", "a", "main", marked, true,
            METADATA, List.of()));
         return result.substring(result.indexOf('\0') + 1);
      }
   }

   @Test
   void completesTheColumnSegmentOfItsOwnRelation() throws Exception {
      assertEquals("otal", predict("SELECT * FROM reporting.daily_sales WHERE reporting.daily_sales.gross_t|"));
      String both = "SELECT * FROM reporting.daily_sales r JOIN staging.daily_sales ON 1 = 1 WHERE ";
      assertEquals("ed_at", predict(both + "staging.daily_sales.load|"));
      assertEquals("", predict(both + "staging.daily_sales.gross|"), "another schema's column leaked");
   }

   @Test
   void hiddenOrUnknownQualifiersOfferNothing() throws Exception {
      for (String marked : List.of("SELECT * FROM reporting.daily_sales s WHERE reporting.daily_sales.gross|",
            "SELECT * FROM reporting.daily_sales WHERE staging.daily_sales.load|",
            "SELECT * FROM daily_sales WHERE reporting.daily_sales.gross|",
            "SELECT * FROM reporting.daily_sales WHERE x.reporting.daily_sales.gross|"))
         assertEquals("", predict(marked), marked);
   }
}
