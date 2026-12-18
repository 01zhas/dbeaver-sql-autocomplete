package dev.sqlghost;

/**
 * #132: PredictionEngine refuses to replay a qualifier that visibleQualifier does not bind, and also requires the
 * qualified text to parse as a column target. The first guard is redundant as long as this property holds: an unbound
 * qualifier never yields a column target.
 */
public class ReplayGuardRedundancyTest {
   private static final String[] STATEMENTS = {
      "SELECT %s", "SELECT * FROM Album al WHERE %s", "SELECT * FROM main.Album al WHERE %s", "SELECT * FROM Album WHERE %s",
      "SELECT * FROM Album al JOIN Artist ar ON al.ArtistId = ar.ArtistId WHERE %s",
      "SELECT * FROM Album al WHERE EXISTS (SELECT 1 FROM Artist ar) AND %s",
      "SELECT * FROM Album al WHERE EXISTS (SELECT 1 FROM Artist ar WHERE %s",
      "WITH c AS (SELECT 1 AS x) SELECT * FROM Album al WHERE %s", "WITH c AS (SELECT * FROM Artist ar) SELECT %s",
      "SELECT * FROM Artist ar UNION SELECT * FROM Album al WHERE %s", "SELECT * FROM (SELECT 1 AS x) d WHERE %s",
      "UPDATE Album SET Title = 'a' WHERE %s", "DELETE FROM Album WHERE %s", "SELECT * FROM Album al GROUP BY %s",
      "SELECT * FROM Album al ORDER BY al.Title, %s", "SELECT CASE WHEN %s", "SELECT * FROM Album al; SELECT * FROM Artist WHERE %s"};
   private static final String[] QUALIFIERS = {"al", "ar", "c", "d", "x", "album", "artist", "main", "title", "zz"};

   public static void main(String[] args) {
      int unbound = 0, bound = 0;
      for (String dialect : new String[] {"sqlite", "postgresql", "mysql", "starrocks"})
         for (String statement : STATEMENTS)
            for (String qualifier : QUALIFIERS) {
               String before = String.format(statement, ""), sql = String.format(statement, qualifier + ".");
               var context = PredictionEngine.context("c", dialect, "main", sql, sql.length(), "editor");
               if (context == null) continue;
               var target = context.parser().target();
               boolean column = target != null && !target.tableSearch();
               if (SqlCompletionContext.visibleQualifier(before, before.length(), HistoryIndex.key(qualifier)) != null) {
                  if (column) bound++;
                  continue;
               }
               unbound++;
               if (column) throw new AssertionError(dialect + ": unbound qualifier is a column target: " + sql);
            }
      if (unbound < 100 || bound < 20) throw new AssertionError("Property barely exercised: " + unbound + " unbound, " + bound + " bound");
      System.out.println("Replay guard redundancy passed: " + unbound + " unbound, " + bound + " bound");
   }
}
