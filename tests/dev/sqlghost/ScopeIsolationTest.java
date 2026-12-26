package dev.sqlghost;

import java.util.List;

/** Learned history of one default catalog/schema must not train or starve another one on the same connection. */
public class ScopeIsolationTest {
   private static final long NOW = 1_800_000_000_000L;
   private static final String SQL = "SELECT * FROM Album WHERE AlbumId = ArtistId";
   private static int ids;

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static void observe(HistoryIndex index, String catalog, String schema, String sql, long timestamp) {
      index.observe(new PredictionHistoryFile.Entry("db", "sqlite", "o" + ids++, sql, timestamp,
         HistoryIndex.ObservationType.EXECUTION, catalog, schema), false);
   }

   private static List<HistoryIndex.HistoryRecord> latest(HistoryIndex index, String catalog, String schema) {
      return index.latest("db", "sqlite", catalog, schema, List.of("SELECT", "*", "FROM"), "", Long.MAX_VALUE);
   }

   private static String exact(PredictionEngine engine, String catalog, String schema) {
      String sql = "SELECT * FROM Album";
      var context = PredictionEngine.scopedContext("db", "sqlite", catalog, schema, sql, sql.length(), "scope");
      java.util.function.BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> offered = (state, expected) ->
         PredictionEngine.candidates(state, List.of("Album", "AlbumId", "ArtistId"), List.of(), List.of(), true);
      long deadline = System.nanoTime() + 2_000_000_000L;
      String replay = engine.latestExact(context, offered, deadline, true, catalog, schema).insertionText();
      String template = engine.predictTemplate(context, offered, deadline, catalog, schema).insertionText();
      return replay + "|" + template;
   }

   public static void main(String[] args) {
      var index = new HistoryIndex();
      var engine = new PredictionEngine(index);
      for (int i = 0; i < 3; i++) observe(index, "", "chinook", SQL, NOW);
      observe(index, "", "sales", SQL, NOW + 1);

      // Identical SQL in two schemas keeps separate counts and its own scope.
      var own = latest(index, "", "chinook");
      check(own.size() == 1 && own.getFirst().observations() == 3 && "chinook".equals(own.getFirst().schema()),
         "Same statement in another schema overwrote this schema's record: " + own);
      check(latest(index, "", "sales").getFirst().observations() == 1, "Other schema must keep its own count");

      // Exact and template replay use the active schema's statements; a schema with none of its own falls back to the
      // connection's (weak fallback, owner decision 2026-12-25), but never over history it has itself.
      check(!exact(engine, "", "chinook").equals("|"), "Own schema must replay its exact history");
      check(!exact(engine, "", "empty").equals("|"), "A schema with no history must fall back to the connection's");
      check(exact(new PredictionEngine(new HistoryIndex()), "", "empty").equals("|"), "Nothing learned, nothing replayed");
      var ownHabits = new HistoryIndex();
      for (int i = 0; i < 3; i++) observe(ownHabits, "", "chinook", SQL, NOW);
      for (int i = 0; i < 3; i++) observe(ownHabits, "", "sales", "SELECT * FROM Album ORDER BY ArtistId", NOW);
      check(!latest(ownHabits, "", "sales").isEmpty() && latest(ownHabits, "", "sales").stream().noneMatch(r -> r.schema() != null && r.schema().equals("chinook")),
         "A schema with history of its own must not be served another schema's statements");

      // Many recent statements in another schema must not push this schema out of the bounded candidate list.
      var crowded = new HistoryIndex();
      observe(crowded, "", "chinook", SQL, NOW);
      for (int i = 0; i < 200; i++) observe(crowded, "", "sales", "SELECT * FROM Invoice" + i, NOW + 10 + i);
      check(latest(crowded, "", "chinook").size() == 1, "Another schema's recent statements starved this schema");

      // Statistical n-grams and prefix counts are scoped as well.
      var site = HistoryIndex.site("SELECT * FROM Album ", 20);
      var keys = List.of("WHERE");
      var tokens = List.of("SELECT", "*", "FROM", "ALBUM");
      long ownNgrams = index.lookup("db", "sqlite", "", "chinook", site, tokens, tokens, keys, keys, NOW).exact().raw()[0];
      long foreign = index.lookup("db", "sqlite", "", "empty", site, tokens, tokens, keys, keys, NOW).ngrams().stream()
         .mapToLong(level -> level.raw()[0]).sum();
      check(ownNgrams > 0 && foreign > 0, "Own counts and the connection's fallback: own=" + ownNgrams + " foreign=" + foreign);
      check(index.lookup("other-connection", "sqlite", "", "empty", site, tokens, tokens, keys, keys, NOW).exact().raw()[0] == 0,
         "The fallback must stay inside one connection");

      // Unknown legacy scope (pre-2.0 journal rows) is kept but not attributed to a known schema.
      var legacy = new HistoryIndex();
      for (int i = 0; i < 3; i++) legacy.observe("db", "sqlite", "legacy" + i, SQL, NOW, HistoryIndex.ObservationType.EXECUTION);
      check(latest(legacy, null, null).size() == 1, "Legacy history must remain stored");
      check(latest(legacy, "", "chinook").isEmpty() && latest(legacy, "", "").isEmpty(),
         "Unknown legacy scope was attributed to a known schema");
      check(exact(new PredictionEngine(legacy), "", "chinook").equals("|"), "Legacy history replayed in a known schema");

      // Catalog participates in the scope too.
      var catalogs = new HistoryIndex();
      for (int i = 0; i < 3; i++) observe(catalogs, "north", "main", SQL, NOW);
      for (int i = 0; i < 3; i++) observe(catalogs, "south", "main", "SELECT * FROM Artist", NOW);
      check(latest(catalogs, "south", "main").stream().allMatch(r -> "south".equals(r.catalog())), "History leaked across catalogs with the same schema name");
      check(latest(catalogs, "east", "main").stream().allMatch(r -> HistoryIndex.ANY.equals(r.catalog())) && !latest(catalogs, "east", "main").isEmpty(),
         "A catalog with no history falls back to the connection's");

      System.out.println("Catalog/schema history isolation passed");
   }
}
