package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class AutomationAcceptanceTest {
   private static final String QUERY = "SELECT * FROM Album al WHERE al.Title = 'Big Ones'";
   private static final long NOW = 40_000_000L;
   private static final Map<String,List<String>> SCHEMA = Map.of("album", List.of("AlbumId", "Title"));

   @Test
   @DisplayName("AUTO-001 AUTO-002 AUTO-016")
   void twoExecutionsAutomaticallyReplayAliasDeclaration() {
      var history = executed(QUERY);
      assertTrue(replay(history, "a", "SELECT * FROM Album ", SCHEMA).startsWith("al"));
   }

   @Test
   @DisplayName("AUTO-006 AUTO-008 AUTO-012")
   void replayReturnsWhereAndColumnWithoutCopyingLiteral() {
      var history = executed(QUERY);
      assertEquals(" WHERE al.Title =", replay(history, "a", "SELECT * FROM Album al", SCHEMA));
      assertEquals("itle =", replay(history, "a", "SELECT * FROM Album al WHERE al.T", SCHEMA));
   }

   @Test
   @DisplayName("AUTO-007 AUTO-015")
   void replayMovesAcrossProviderTargets() {
      assertEquals("bum al WHERE al.Title =", replay(executed(QUERY), "a", "SELECT * FROM Al", SCHEMA));
   }

   @Test
   @DisplayName("AUTO-004 AUTO-013 AUTO-014")
   void exactReplayHonorsConnectionAndMetadataInventory() {
      var history = executed(QUERY);
      assertEquals("", replay(history, "b", "SELECT * FROM Al", SCHEMA));
      assertEquals("", replay(history, "a", "SELECT * FROM Al", Map.of()));
      assertEquals(" WHERE al.", replay(history, "a", "SELECT * FROM Album al", Map.of("album", List.of())));
   }

   @Test
   @DisplayName("AUTO-005")
   void exactReplayDoesNotRedeclareAnOccupiedAlias() {
      var history = executed("SELECT * FROM Artist a JOIN Album al ON al.ArtistId = a.ArtistId");
      assertEquals("", replay(history, "a", "SELECT * FROM Artist a JOIN Album  ON EXISTS (SELECT 1) JOIN Label al",
         Map.of("album", List.of("ArtistId"), "artist", List.of("ArtistId"), "label", List.of())));
   }

   @Test
   @DisplayName("AUTO-001 AUTO-002 AUTO-004 AUTO-005 AUTO-017")
   void learnedAliasProviderUsesConfirmedSqlHistoryBeforeStatisticalPrediction() {
      var history = new SqlHistory();
      String query = "SELECT * FROM Album al WHERE al.Title = 'Big Ones'";
      history.remember("connection-a", query);
      var site = AliasSuggestions.detect("SELECT * FROM Album ", "SELECT * FROM Album ".length());
      assertNotNull(site);
      assertTrue(history.learnedAliases("connection-a", site.relation()).isEmpty(), "one execution must remain one observation");

      history.remember("connection-a", query);
      var learned = history.learnedAliases("connection-a", site.relation());
      assertEquals(List.of("al"), AliasSuggestions.learned(site, learned, List.of(), List.of("Album"), true));
      assertTrue(AliasSuggestions.learned(site, history.learnedAliases("connection-b", site.relation()),
         List.of(), List.of("Album"), true).isEmpty(), "history cannot cross connections");
      assertTrue(AliasSuggestions.learned(site, learned, List.of(), List.of("Album"), false).isEmpty(),
         "unverified or incomplete metadata cannot authorize alias");

      var occupied = AliasSuggestions.detect("SELECT * FROM Artist al JOIN Album ", "SELECT * FROM Artist al JOIN Album ".length());
      assertNotNull(occupied);
      assertTrue(AliasSuggestions.learned(occupied, learned, List.of(), List.of("Album"), true).isEmpty(),
         "alias already in scope cannot be redeclared");

      history.remember("connection-a", "SELECT * FROM Album al\nWHERE al.Title = 'Big Ones'");
      var singleExecution = new SqlHistory();
      singleExecution.remember("connection-a", "SELECT * FROM Album al\nWHERE al.Title = 'Big Ones'");
      assertTrue(singleExecution.learnedAliases("connection-a", "album").isEmpty(),
         "multiple persisted fragments from one execution do not meet two-execution threshold");
      assertEquals(List.of("al"), history.learnedAliases("connection-a", "album"),
         "new observations are visible immediately without restart");
   }

   @Test
   void exactReplayPreservesIdentifierSpellingAcrossKeywordCase() {
      var engine = new PredictionEngine(executed("select * from invoice ix where ix.InvoiceTotal >= 9"));
      var schema = Map.of("Invoice", List.of("InvoiceTotal"));
      assertEquals("voice ix where ix.InvoiceTotal >=", replayCached(engine, "select * from In|", schema));
      assertEquals("voice ix WHERE ix.InvoiceTotal >=", replayCached(engine, "SELECT * FROM IN|", schema));
      assertEquals(" WHERE ix.InvoiceTotal >=", replayCached(engine, "SeLeCt * FrOm Invoice ix|", schema));
   }

   @Test
   void exactReplayDoesNotDuplicateRightTextOrBorrowAnotherTablesColumns() {
      var schema = Map.of("Invoice", List.of("InvoiceTotal"), "OrderLog", List.of("Status"));
      var engine = new PredictionEngine(executed("SELECT * FROM Invoice inv WHERE inv.InvoiceTotal = 9"));
      String left = "SELECT * FROM Invoice inv";
      String right = " WHERE inv.InvoiceTotal = 9";
      assertEquals("", replayCached(engine, left + "|" + right, schema));

      var join = new PredictionEngine(executed("SELECT * FROM Invoice inv JOIN OrderLog ol ON ol.Status = 9"));
      assertEquals("rLog ol ON ol.", replayCached(join, "SELECT * FROM Invoice inv JOIN Orde|",
         Map.of("Invoice", List.of("Status"), "OrderLog", List.of())));
      assertEquals("rLog ol ON ol.Status =", replayCached(join, "SELECT * FROM Invoice inv JOIN Orde|", schema));
   }

   @Test
   void deadlineReturnsLastValidatedPrefix() {
      var engine = new PredictionEngine(executed(QUERY));
      String sql = "SELECT * FROM Al";
      var context = PredictionEngine.context("a", "sqlite", "main", sql, sql.length(), "editor");
      long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(1);
      var result = engine.latestExact(context, (state, expected) -> {
         if (expected.equals("TITLE")) {
            long remaining;
            while ((remaining = deadline - System.nanoTime()) > 0)
               java.util.concurrent.locks.LockSupport.parkNanos(remaining);
         }
         return cachedCandidates(state, expected, Map.of("Album", List.of("Title")));
      }, deadline, true, null, null);
      assertEquals("bum al WHERE al.", result.insertionText());
   }

   private static String replayCached(PredictionEngine engine, String markedSql, Map<String,List<String>> schema) {
      int cursor = markedSql.indexOf('|');
      var context = PredictionEngine.context("a", "sqlite", "main", markedSql.replace("|", ""), cursor, "editor");
      assertNotNull(context);
      return engine.latestExact(context, (state, expected) -> cachedCandidates(state, expected, schema),
         Long.MAX_VALUE, true, null, null).insertionText();
   }

   private static List<PredictionEngine.Candidate> cachedCandidates(PredictionEngine.SQLContext state, String expected,
         Map<String,List<String>> schema) {
      var target = state.parser().target();
      List<String> names = target == null ? List.of() : target.tableSearch() ? List.copyOf(schema.keySet())
         : schema.entrySet().stream().filter(entry -> entry.getKey().equalsIgnoreCase(target.relation().table().text()))
            .findFirst().map(Map.Entry::getValue).orElse(List.of());
      return PredictionEngine.candidates(state, names.stream().filter(name -> HistoryIndex.key(name).equals(expected)).toList(),
         List.of(), List.of(), true);
   }

   private static HistoryIndex executed(String sql) {
      var history = new HistoryIndex();
      for (int i = 0; i < 2; i++)
         history.observe("a", "sqlite", "execution-" + i, sql, NOW - i, HistoryIndex.ObservationType.EXECUTION);
      return history;
   }

   private static String replay(HistoryIndex history, String connection, String sql, Map<String,List<String>> schema) {
      int cursor = sql.indexOf("  ON ");
      if (cursor < 0) cursor = sql.length();
      else cursor++;
      var ctx = PredictionEngine.context(connection, "sqlite", "main", sql, cursor, "editor");
      assertNotNull(ctx);
      var engine = new PredictionEngine(history);
      Function<PredictionEngine.SQLContext,List<PredictionEngine.Ranked>> rank = state -> {
         var target = state.parser().target();
         var names = new ArrayList<String>();
         if (target != null && target.tableSearch()) {
            if (schema.containsKey("album")) names.add("Album");
            if (schema.containsKey("artist")) names.add("Artist");
            if (schema.containsKey("label")) names.add("Label");
         } else if (target != null && target.relation() != null) {
            names.addAll(schema.getOrDefault(target.relation().table().key(), List.of()));
         }
         return engine.distribution(state, PredictionEngine.candidates(state, names, List.of(), List.of(), true), Map.of(), NOW);
      };
      return engine.latestExact(ctx, rank, Long.MAX_VALUE).insertionText();
   }
}
