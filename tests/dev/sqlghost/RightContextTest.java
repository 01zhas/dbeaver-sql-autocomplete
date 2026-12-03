package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Ghost Text must stay compatible with SQL that already follows the caret in the same statement scope. */
public class RightContextTest {
   private static final List<String> failures = new ArrayList<>();

   /** Caret is marked by '|'; the document after it already exists, as after a caret move without typing. */
   private static PredictionEngine.SQLContext at(String marked) {
      int caret = marked.indexOf('|');
      String doc = marked.substring(0, caret) + marked.substring(caret + 1);
      var statement = SqlCompletionContext.activeStatement(doc, caret);
      return PredictionEngine.context("db", "sqlite", "main", doc.substring(statement.start(), statement.end()),
         caret - statement.start(), "right");
   }

   private static void expect(String marked, String insertion, String expected) {
      for (String doc : List.of(marked, marked.replace("\n", "\r\n"))) {
         String actual = PredictionEngine.validatedInsertion(at(doc), insertion);
         if (!expected.equals(actual)) failures.add(show(doc) + " + [" + show(insertion) + "] -> [" + show(actual)
            + "], expected [" + show(expected) + "]");
      }
   }

   private static void rejects(String marked, String insertion) { expect(marked, insertion, ""); }
   private static void allows(String marked, String insertion) { expect(marked, insertion, insertion); }

   private static String show(String text) { return text.replace("\r", "\\r").replace("\n", "\\n"); }

   private static void replayNeverDuplicates(String history, String marked) {
      long now = System.currentTimeMillis();
      var index = new HistoryIndex();
      var engine = new PredictionEngine(index);
      for (int i = 0; i < 3; i++) index.observe("db", "sqlite", "h" + i, history, now, HistoryIndex.ObservationType.EXECUTION);
      var context = at(marked);
      java.util.function.BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> offered = (state, expected) ->
         PredictionEngine.candidates(state, List.of("Album", "Artist", "AlbumId", "ArtistId", "Title"), List.of(), List.of(), true);
      long deadline = System.nanoTime() + 2_000_000_000L;
      for (var result : List.of(engine.latestExact(context, offered, deadline, true, null, null),
            engine.predictTemplate(context, offered, deadline, null, null),
            engine.predict(context, state -> engine.distribution(state, offered.apply(state, ""), Map.of(), now), deadline))) {
         String text = result.insertionText();
         if (!text.equals(PredictionEngine.validatedInsertion(context, text)))
            failures.add("replay of " + history + " at " + show(marked) + " offered incompatible [" + show(text) + "]");
      }
   }

   public static void main(String[] args) {
      // Owner's P0: the caret moved to the end of the first line; WHERE already exists below.
      rejects("SELECT * FROM Album|\nWHERE Album", " WHERE");
      rejects("SELECT * FROM Album|\nWHERE Album", " WHERE AlbumId = ArtistId");
      rejects("SELECT *\n  FROM Album|\n    \tWHERE Album", " WHERE");
      rejects("SELECT * FROM Album|\n-- filter\nWHERE Album", " WHERE");
      rejects("SELECT * FROM Album|\n/* filter */ WHERE Album", " WHERE");

      // The same clause later in the same scope, or a clause that cannot precede the existing one.
      rejects("SELECT * FROM Album a|\nJOIN Artist r ON r.ArtistId = a.ArtistId\nWHERE a.AlbumId = 1", " WHERE");
      rejects("SELECT * FROM Album a|\nJOIN Artist r ON r.ArtistId = a.ArtistId", " WHERE a.AlbumId = r.ArtistId");
      rejects("SELECT * FROM Album|\nWHERE Title = 'x'", " ORDER BY Title");
      rejects("SELECT AlbumId|\n, Title FROM Album", " FROM Album");
      rejects("SELECT ArtistId, count(*) FROM Album|\nGROUP BY ArtistId", " GROUP BY ArtistId");
      rejects("SELECT ArtistId, count(*) FROM Album GROUP BY ArtistId|\nHAVING count(*) > 1\nORDER BY 1", " HAVING count(*) > ArtistId");
      rejects("SELECT ArtistId, count(*) FROM Album GROUP BY ArtistId|\nHAVING count(*) > 1\nORDER BY 1", " ORDER BY ArtistId");
      rejects("SELECT * FROM Album WHERE AlbumId > 1|\n  ORDER BY Title", " ORDER BY AlbumId");
      rejects("SELECT * FROM Album ORDER BY Title|\nLIMIT 10", " LIMIT ALL");
      expect("SELECT * FROM Album|\nLIMIT 10", " WHERE AlbumId = ArtistId LIMIT ALL", " WHERE AlbumId = ArtistId");
      rejects("SELECT * FROM Album a JOIN Artist r|\nON r.ArtistId = a.ArtistId", " ON r.ArtistId = a.AlbumId");
      rejects("SELECT * FROM (SELECT * FROM Album|\nWHERE AlbumId > 1) x", " WHERE");
      rejects("SELECT * FROM (SELECT * FROM Album WHERE AlbumId > 1) x|\nWHERE x.Title <> ''", " ORDER BY x.Title");

      // Partial match: keep the compatible part before the existing construct.
      expect("SELECT AlbumId|\nFROM Album", ", Title FROM Album", ", Title");
      expect("SELECT * FROM Album a|\nWHERE a.AlbumId = 1", " JOIN Artist r ON r.ArtistId = a.ArtistId WHERE", " JOIN Artist r ON r.ArtistId = a.ArtistId");

      // Valid insertions before the right context remain available.
      allows("SELECT ArtistId, count(*) FROM Album|\nGROUP BY ArtistId", " WHERE AlbumId > ArtistId");
      allows("SELECT * FROM Album WHERE AlbumId > 1|\n  ORDER BY Title", " AND Title <> Name");
      allows("SELECT * FROM Album ORDER BY Title|\nLIMIT 10", " DESC");
      allows("SELECT * FROM Album a|\nJOIN Artist r ON r.ArtistId = a.ArtistId", " JOIN Track t ON t.AlbumId = a.AlbumId");
      allows("SELECT * FROM Album a|\nWHERE a.AlbumId = 1", " JOIN Artist r ON r.ArtistId = a.ArtistId");
      allows("SELECT * FROM Album|\n-- WHERE old filter\n", " WHERE AlbumId = ArtistId");
      allows("SELECT * FROM Album a|\nJOIN Artist r ON r.Name = 'WHERE'", " JOIN Track t ON t.AlbumId = a.AlbumId");
      allows("SELECT * FROM Album a WHERE a.AlbumId IN (SELECT AlbumId FROM Track|)\nORDER BY 1", " WHERE Milliseconds > Bytes");
      allows("SELECT * FROM Album|\n\nSELECT * FROM Artist WHERE ArtistId = 1", " WHERE AlbumId = ArtistId");
      allows("SELECT * FROM Album|;\nSELECT * FROM Artist WHERE ArtistId = 1", " WHERE AlbumId = ArtistId");
      allows("SELECT * FROM Album WHERE a IS DISTINCT FROM b|\nORDER BY 1", " AND c IS DISTINCT FROM d");

      // Rule templates keep their literal placeholders but still respect the right context.
      if (!PredictionEngine.fitsRight(at("SELECT * FROM Album WHERE Title LIKE|\nORDER BY Title"), " '%%'"))
         failures.add("literal template before ORDER BY must stay available");
      if (PredictionEngine.fitsRight(at("SELECT * FROM Album|\nWHERE Title = 'x'"), " ORDER BY Title"))
         failures.add("template ORDER BY before an existing WHERE must be rejected");

      // Every learning source respects the existing right context.
      replayNeverDuplicates("SELECT * FROM Album WHERE AlbumId = 1", "SELECT * FROM Album|\nWHERE Album");
      replayNeverDuplicates("SELECT * FROM Album a WHERE a.AlbumId = 1", "SELECT * FROM Album a|\nJOIN Artist r ON r.ArtistId = a.ArtistId");
      replayNeverDuplicates("SELECT * FROM Album ORDER BY Title", "SELECT * FROM Album|\nWHERE Title = 'x'");

      if (!failures.isEmpty()) throw new AssertionError(failures.size() + " right-context failures:\n" + String.join("\n", failures));
      System.out.println("Right-context compatibility passed");
   }
}
