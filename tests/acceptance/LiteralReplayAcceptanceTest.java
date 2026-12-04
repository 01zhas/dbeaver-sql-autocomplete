package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * #50 (on by default, preference "replayLearnedValues"): exact history continues through a literal only with the single learned value for that comparison,
 * learned at or after the remembered statement's latest run. Everything goes through production ingestion
 * (FeedbackCollector, journal, restart) and {@link PredictionPipeline}. With the preference off, or with value
 * learning off, the original literal abstention holds.
 */
final class LiteralReplayAcceptanceTest {
   private static final Map<String, List<String>> METADATA = new LinkedHashMap<>();
   static {
      METADATA.put("main.Customer", List.of("CustomerId", "FirstName", "LastName", "City", "Country", "Email", "Password", "SupportRepId"));
      METADATA.put("archive.Customer", METADATA.get("main.Customer"));
   }
   private static final String CANADA = "SELECT * FROM Customer c WHERE c.Country = 'Canada' ORDER BY c.Email";
   private static final String TYPED = "SELECT * FROM Customer c WHERE |";

   private static GoldenScenarioAcceptanceTest.State state(Path directory) throws Exception {
      var state = new GoldenScenarioAcceptanceTest.State(directory);
      state.feedback.learnValues = true;
      state.valueReplay = true;
      return state;
   }

   private static void exec(GoldenScenarioAcceptanceTest.State state, String connection, String schema, String sql) throws Exception {
      state.ingest(new GoldenScenarioAcceptanceTest.Event(HistoryIndex.ObservationType.EXECUTION, 1, connection, null, schema, sql), "sqlite");
   }

   private static void exec(GoldenScenarioAcceptanceTest.State state, String sql) throws Exception {
      exec(state, "a", "main", sql);
   }

   private static String predict(GoldenScenarioAcceptanceTest.State state, String connection, String schema, String marked) throws Exception {
      state.settle();
      String result = state.predict(GoldenScenarioAcceptanceTest.scenario("literal-replay", "sqlite", connection, schema, marked, true,
         METADATA, List.of()));
      return result.substring(result.indexOf('\0') + 1);
   }

   private static String predict(GoldenScenarioAcceptanceTest.State state, String marked) throws Exception {
      return predict(state, "a", "main", marked);
   }

   private static void abstains(String insertion, String message) {
      assertFalse(insertion.contains("'") || insertion.matches(".*=\\s*[0-9].*"), message + ": " + insertion);
   }

   @Test
   void singleValueContinuesOnlyWhenEnabled() throws Exception {
      try (var state = state(null)) {
         exec(state, CANADA);
         exec(state, CANADA);
         assertTrue(predict(state, TYPED).contains("c.Country = 'Canada' ORDER BY c.Email"), predict(state, TYPED));
         state.valueReplay = false;
         abstains(predict(state, TYPED), "preference off must keep the literal abstention");
         state.valueReplay = true;
         state.feedback.learnValues = false;
         abstains(predict(state, TYPED), "value learning off must abstain");
      }
   }

   @Test
   void learningDisabledAndClearedHistory() throws Exception {
      try (var state = state(null)) {
         state.feedback.learnValues = false;
         exec(state, CANADA);
         state.settle();
         state.feedback.learnValues = true;
         abstains(predict(state, TYPED), "a run without value learning taught no value");

         exec(state, CANADA);
         assertTrue(predict(state, TYPED).contains("'Canada'"), "learned after re-enabling");
         state.feedback.setLearnValues(false);
         state.settle();
         state.feedback.learnValues = true;
         abstains(predict(state, TYPED), "switching learning off deletes the values");

         exec(state, CANADA);
         assertTrue(state.feedback.clear("a"), "clear accepted");
         state.sqlHistory.clear("a");
         abstains(predict(state, TYPED), "cleared history");
      }
   }

   @Test
   void connectionSchemaAndColumnIsolation() throws Exception {
      try (var state = state(null)) {
         exec(state, CANADA);
         state.settle();
         state.feedback.learnValues = false;
         exec(state, "b", "main", CANADA);
         exec(state, "a", "archive", CANADA);
         exec(state, "SELECT * FROM Customer c WHERE c.City = 'Paris' ORDER BY c.Email");
         state.settle();
         state.feedback.learnValues = true;
         abstains(predict(state, "b", "main", TYPED), "another connection");
         abstains(predict(state, "a", "archive", TYPED), "another schema");
         abstains(predict(state, "SELECT * FROM Customer c WHERE c.City = |"), "another column");
         String sql = "SELECT * FROM Customer c WHERE c.Country = ";
         assertEquals(List.of("'Canada'"), LiteralValues.suggestions(state.index, "a", "sqlite", null, "main", sql, sql.length(),
            System.currentTimeMillis()).stream().map(LiteralValues.Suggestion::insertion).toList(), "own column keeps its value");
      }
   }

   @Test
   void sensitiveStatementsNeverReplayValues() throws Exception {
      try (var state = state(null)) {
         String secret = "SELECT * FROM Customer c WHERE c.Password = 'hunter2' ORDER BY c.Email";
         exec(state, secret);
         exec(state, secret);
         for (String marked : List.of(TYPED, "SELECT * FROM Customer c WHERE c.Password = |"))
            assertFalse(predict(state, marked).contains("hunter2"), marked);
      }
   }

   @Test
   void conflictingAndStaleValues() throws Exception {
      try (var state = state(null)) {
         exec(state, CANADA);
         exec(state, CANADA.replace("Canada", "Brazil"));
         abstains(predict(state, TYPED), "two learned values");
      }
      try (var state = state(null)) {
         exec(state, CANADA);
         // The statement's latest run taught no value: the remaining value is older than that run.
         state.settle();
         state.feedback.learnValues = false;
         exec(state, CANADA.replace("Canada", "Brazil"));
         state.settle();
         state.feedback.learnValues = true;
         abstains(predict(state, TYPED), "value older than the remembered statement's latest run");
      }
   }

   @Test
   void quotingAndNumbers() throws Exception {
      try (var state = state(null)) {
         exec(state, "SELECT * FROM Customer c WHERE c.LastName = 'O''Brien' ORDER BY c.Email");
         assertTrue(predict(state, TYPED).contains("c.LastName = 'O''Brien' ORDER BY c.Email"), predict(state, TYPED));
      }
      try (var state = state(null)) {
         exec(state, "SELECT * FROM Customer c WHERE c.SupportRepId = 3 ORDER BY c.Email");
         assertTrue(predict(state, TYPED).contains("c.SupportRepId = 3 ORDER BY c.Email"), predict(state, TYPED));
      }
   }

   @Test
   void rightContextAndChangedOperators() throws Exception {
      try (var state = state(null)) {
         exec(state, CANADA);
         String right = predict(state, "SELECT * FROM Customer c WHERE |\nORDER BY c.Email");
         assertFalse(right.contains("ORDER BY"), "existing right context must not be duplicated: " + right);
         for (String operator : List.of("<>", "!=", ">", "LIKE", "IN ("))
            assertFalse(predict(state, "SELECT * FROM Customer c WHERE c.Country " + operator + " |").contains("Canada"), operator);
      }
   }

   @Test
   void persistsAcrossRestartAndForgetting() throws Exception {
      Path directory = Files.createTempDirectory("sqlghost-literal-replay");
      try {
         String before;
         try (var state = state(directory)) {
            exec(state, CANADA);
            exec(state, CANADA);
            before = predict(state, TYPED);
            assertTrue(before.contains("'Canada'"), before);
         }
         try (var restarted = state(directory)) {
            restarted.settle();
            assertEquals(before, predict(restarted, TYPED), "restart changed the replay");
            restarted.feedback.forgetValues().get(10, java.util.concurrent.TimeUnit.SECONDS);
         }
         try (var forgotten = state(directory)) {
            forgotten.settle();
            abstains(predict(forgotten, TYPED), "forgotten values replayed after restart");
         }
      } finally {
         try (var files = Files.walk(directory)) {
            for (var file : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
         }
      }
   }
}
