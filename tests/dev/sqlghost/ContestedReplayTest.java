package dev.sqlghost;

import java.util.List;

/** #64, CT-044 revised: exact replay follows the latest statement only while its continuation is not contested. */
public class ContestedReplayTest {
   private static final long DAY = 86_400_000L, NOW = 1_800_000_000_000L;
   private static int ids;

   private static void run(HistoryIndex index, String sql, long time, int times) {
      for (int i = 0; i < times; i++)
         index.observe("db", "sqlite", "r" + ids++, sql, time + i, HistoryIndex.ObservationType.EXECUTION);
   }

   private static String replay(HistoryIndex index, String typed) {
      var context = PredictionEngine.context("db", "sqlite", "", typed, typed.length(), "contested");
      java.util.function.BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> offered = (state, expected) ->
         PredictionEngine.candidates(state, List.of("Album", "AlbumId", "Title", "ArtistId"), List.of(), List.of(), true);
      return new PredictionEngine(index).latestExact(context, offered, Long.MAX_VALUE, true, null, null, NOW).insertionText();
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   public static void main(String[] args) {
      String where = "SELECT * FROM Album al WHERE al.Title = 'x'", order = "SELECT * FROM Album al ORDER BY al.Title";

      var minority = new HistoryIndex();
      run(minority, where, NOW - 1000, 10);
      run(minority, order, NOW - 10, 1);
      check(!replay(minority, "SELECT * FROM Album al").contains("ORDER"), "a minority latest continuation must not be offered");

      var shared = new HistoryIndex();
      run(shared, "SELECT * FROM Album al WHERE al.Title = 'x'", NOW - 1000, 1);
      run(shared, "SELECT * FROM Album al WHERE al.ArtistId = 1", NOW - 10, 1);
      String common = replay(shared, "SELECT * FROM Album");
      check(common.equals(" al WHERE al."), "the agreed part is replayed up to the contested column: '" + common + "'");

      var dominant = new HistoryIndex();
      run(dominant, where, NOW - 1000, 1);
      run(dominant, order, NOW - 10, 4);
      check(replay(dominant, "SELECT * FROM Album al").startsWith(" ORDER BY al.Title"), "a dominant latest continuation is offered");

      // Decay: ten runs a month ago lose to six runs today (weights about 30% / 70%); three today are not yet enough.
      var changed = new HistoryIndex();
      run(changed, where, NOW - 30 * DAY, 10);
      run(changed, order, NOW - 3 * 3_600_000L, 6);
      check(replay(changed, "SELECT * FROM Album al").startsWith(" ORDER BY al.Title"), "a recent habit outweighs an old one after decay");
      var early = new HistoryIndex();
      run(early, where, NOW - 30 * DAY, 10);
      run(early, order, NOW - 3 * 3_600_000L, 3);
      check(replay(early, "SELECT * FROM Album al").isEmpty(), "three new runs against ten older ones are still contested");
      // ... and not when the old habit is just as recent.
      var same = new HistoryIndex();
      run(same, where, NOW - 3 * 3_600_000L - 100, 10);
      run(same, order, NOW - 3 * 3_600_000L, 3);
      check(replay(same, "SELECT * FROM Album al").isEmpty(), "an equally recent majority keeps the minority from being offered");

      System.out.println("Contested exact replay passed");
   }
}
