package dev.sqlghost;

import java.util.List;

/** The compact column list opens after {@code qualifier.} without depending on learned history. */
public class AutomaticColumnPickerTest {
   private static SqlCompletionContext.Analysis analysis(String sql) {
      var statement = SqlCompletionContext.activeStatement(sql, sql.length());
      String active = sql.substring(statement.start(), sql.length());
      return SqlCompletionContext.analyzeStatement(active, active.length(), false);
   }

   private static String line(String sql) {
      return sql.substring(Math.max(sql.lastIndexOf('\n'), sql.lastIndexOf('\r')) + 1);
   }

   private static void opens(String sql, boolean expected, List<String> localColumns) {
      for (String text : List.of(sql, sql.replace("\n", "\r\n"))) {
         var analysis = analysis(text);
         boolean actual = EditorPredictionEligibility.automaticColumnPicker(false, false, true, analysis, line(text), false);
         if (actual != expected) throw new AssertionError("Automatic column list " + (expected ? "missing" : "unexpected")
            + " for " + text.replace("\r", "\\r").replace("\n", "\\n") + ": " + analysis);
         if (localColumns != null && !localColumns.equals(analysis.target().localColumns()))
            throw new AssertionError("Columns for " + text + ": " + analysis.target().localColumns());
      }
   }

   public static void main(String[] args) {
      // Owner's regression: alias, table, CTE and derived-table qualifiers open the list from metadata or local columns.
      opens("SELECT * FROM Album al\nWHERE al.", true, null);
      opens("SELECT * FROM Album\nWHERE Album.", true, null);
      opens("SELECT * FROM Album al JOIN Artist ar ON ar.", true, null);
      opens("WITH recent AS (SELECT AlbumId, Title FROM Album) SELECT * FROM recent r WHERE r.", true, List.of("AlbumId", "Title"));
      opens("SELECT * FROM (SELECT AlbumId, Title FROM Album) x WHERE x.", true, List.of("AlbumId", "Title"));

      // Not a column position: relation or schema qualifier, unknown alias, or a name already started.
      opens("SELECT * FROM main.", false, null);
      opens("SELECT * FROM Album al WHERE al.Ti", false, null);

      var owner = analysis("SELECT * FROM Album al\nWHERE al.");
      check(!EditorPredictionEligibility.automaticColumnPicker(true, false, true, owner, "WHERE al.", false), "explicit picker owns the list");
      check(!EditorPredictionEligibility.automaticColumnPicker(false, true, true, owner, "WHERE al.", false), "native autocomplete is open");
      check(!EditorPredictionEligibility.automaticColumnPicker(false, false, false, owner, "WHERE al.", false), "caret move without typing");
      check(EditorPredictionEligibility.automaticColumnPicker(false, false, true, analysis("SELECT * FROM Album al WHERE al.Ti"),
         "WHERE al.Ti", true), "continued typing keeps filtering the open list");

      // One execution trains an exact replay at this position; the list must open anyway (it used to be hidden by it).
      var index = new HistoryIndex();
      index.observe(new PredictionHistoryFile.Entry("db", "sqlite", "run", "SELECT * FROM Album al\nWHERE al.Title = 'Jackson'",
         1L, HistoryIndex.ObservationType.EXECUTION, "", ""), true);
      String sql = "SELECT * FROM Album al\nWHERE al.";
      var context = PredictionEngine.scopedContext("db", "sqlite", "", "", sql, sql.length(), "picker");
      var replay = new PredictionEngine(index).latestExact(context, (state, expected) -> PredictionEngine.candidates(state,
            List.of("AlbumId", "Title", "ArtistId").stream().filter(name -> HistoryIndex.key(name).equals(expected)).toList(),
            List.of(), List.of(), true), Long.MAX_VALUE, true, "", "");
      check(!replay.insertionText().isEmpty(), "fixture must reproduce the competing history replay");

      // #33: a typed name in a relation slot or a column of a single known source opens the list, without history.
      for (String marked : List.of("SELECT * FROM A|", "SELECT * FROM Album al JOIN A|", "SELECT * FROM main.Al|",
            "SELECT T| FROM Album al", "SELECT Ti| FROM Album al", "SELECT * FROM Album al WHERE T|",
            "SELECT * FROM Album al\nORDER BY T|", "SELECT AlbumId, T| FROM Album"))
         check(nameList(marked), "name list missing: " + marked);
      // Keywords, values, ambiguous or unknown sources and a caret move without typing keep Ghost Text only.
      for (String marked : List.of("SEL|", "SELECT * F|", "SELECT * FROM Album al W|", "SELECT * FROM Album al WHERE al.Title L|",
            "SELECT * FROM Album al WHERE al.Title = 'x' A|", "SELECT * FROM Album al ORDER BY al.Title D|",
            "SELECT * FROM Album al G|", "SELECT T|", "SELECT T| FROM Album al, Artist ar", "SELECT * FROM Album al WHERE al.Title = 'J|",
            "SELECT * FROM Album al WHERE al.Title = 1|", "SELECT * FROM Album al -- T|", "SELECT * FROM |"))
         check(!nameList(marked), "unexpected name list: " + marked);
      check(!EditorPredictionEligibility.automaticNameList(false, false, false, resolved("SELECT * FROM A|"), "SELECT * FROM A"),
         "caret move without typing");
      check(!EditorPredictionEligibility.automaticNameList(false, true, true, resolved("SELECT * FROM A|"), "SELECT * FROM A"),
         "native autocomplete is open");

      System.out.println("Automatic column list routing passed");
   }

   private static SqlCompletionContext.Analysis resolved(String marked) {
      int caret = marked.indexOf('|');
      return SqlCompletionContext.analyzeStatement(marked.replace("|", ""), caret, true);
   }

   /** {@code |} marks the caret: at the end, or before " FROM …" for projections written before their source. */
   private static boolean nameList(String marked) {
      return EditorPredictionEligibility.automaticNameList(false, false, true, resolved(marked), marked.substring(0, marked.indexOf('|')));
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }
}
