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

      ambiguousSources();
      emptySlots();
      System.out.println("Automatic column list routing passed");
   }

   private static boolean emptySlot(String marked) {
      int caret = marked.indexOf('|');
      String sql = marked.replace("|", "");
      return EditorPredictionEligibility.automaticEmptySlot(false, false, true, SqlCompletionContext.analyzeStatement(sql, caret, true),
         SqlCompletionContext.columnSources(sql, caret), sql.substring(0, caret), SqlCompletionContext.projectionStart(sql, caret));
   }

   /** #33: a space or comma entering an empty name slot opens the list (3.1.1, #68: also `FROM schema.`); a slot without a source invents nothing. */
   private static void emptySlots() {
      for (String marked : List.of("SELECT | FROM Album al", "SELECT AlbumId, | FROM Album al", "SELECT AlbumId,| FROM Album al",
            "SELECT DISTINCT | FROM Album", "SELECT | FROM Album al, Artist ar", "SELECT al.Title, | FROM Album al JOIN Artist ar ON 1 = 1",
            "SELECT |\nFROM Album al", "SELECT * FROM |", "SELECT * FROM Album al JOIN |", "SELECT * FROM Album al LEFT JOIN |", "SELECT * FROM main.|", "SELECT * FROM Album al JOIN main.|",
            "WITH r AS (SELECT AlbumId FROM Album) SELECT | FROM r", "SELECT x.k FROM (SELECT | FROM Album) x"))
         check(emptySlot(marked), "empty slot list missing: " + marked);
      for (String marked : List.of("SELECT |", "SELECT AlbumId, |", "SELECT coalesce(AlbumId, | FROM Album",
            "SELECT * FROM Album al GROUP BY AlbumId, |", "SELECT * FROM Album al ORDER BY Title, |", "SELECT * FROM Album al WHERE |",
            "SELECT * FROM Album, |", "SELECT * FROM Album al WHERE main.|", "SELECT AlbumId | FROM Album", "SELECT 'a, |' FROM Album",
            "SELECT /* | */ 1 FROM Album", "INSERT INTO |", "SELECT * FROM Album al WHERE al.Title = |", "SELECT AlbumId FROM Album al |"))
         check(!emptySlot(marked), "unexpected empty slot list: " + marked);
      String sql = "SELECT | FROM Album al";
      int caret = sql.indexOf('|');
      String plain = sql.replace("|", "");
      var resolved = SqlCompletionContext.analyzeStatement(plain, caret, true);
      check(!EditorPredictionEligibility.automaticEmptySlot(false, false, false, resolved, null, plain.substring(0, caret), true),
         "caret move without typing");
      check(!EditorPredictionEligibility.automaticEmptySlot(false, true, true, resolved, null, plain.substring(0, caret), true),
         "native autocomplete is open");
      check(!EditorPredictionEligibility.automaticEmptySlot(true, false, true, resolved, null, plain.substring(0, caret), true),
         "explicit list owns the slot");
   }

   private static SqlCompletionContext.Sources sources(String marked) {
      int caret = marked.indexOf('|');
      return SqlCompletionContext.columnSources(marked.replace("|", ""), caret);
   }

   /** Applies a choice the way the editor does: replace the typed prefix, insert the text at the caret. */
   private static String accept(String marked, CompletionChoices.Choice choice) {
      int caret = marked.indexOf('|');
      return marked.substring(0, caret - choice.replace()) + choice.suffix() + marked.substring(caret + 1);
   }

   /** #33: a partial quoted identifier in the ambiguous case, with and without an auto-closed quote. */
   private static void quotedSources() {
      var metadata = List.of(List.of("AlbumId", "Title", "ArtistId", "artistNote"), List.of("ArtistId", "Name"));
      for (String marked : List.of("SELECT \"Art| FROM Album al JOIN Artist ar ON ar.ArtistId = al.ArtistId",
            "SELECT \"Art|\" FROM Album al JOIN Artist ar ON ar.ArtistId = al.ArtistId")) {
         int caret = marked.indexOf('|');
         String sql = marked.replace("|", "");
         check(SqlCompletionContext.columnSources(sql, caret) == null, "unquoted analysis stays null: " + marked);
         var site = SqlCompletionContext.quotedColumnSources(sql, caret, null);
         check(site != null && site.prefix().equals("\"Art") && site.sources().size() == 2, "quoted sources: " + site);
         var choices = CompletionChoices.sourceColumns(site, metadata, 96);
         // Case-sensitive: "Art matches ArtistId in both relations, not artistNote.
         check(choices.stream().map(CompletionChoices.Choice::suffix).toList().equals(List.of("al.\"ArtistId\"", "ar.\"ArtistId\"")),
            "quoted choices: " + choices);
         check(choices.stream().allMatch(choice -> choice.replace() == 4 && !choice.identifier()), "replace the quote and prefix, list only");
         // The editor also consumes an auto-closed quote right of the caret.
         String accepted = marked.substring(0, caret - 4) + choices.get(1).suffix()
            + marked.substring(caret + 1).replaceFirst("^\"", "");
         check(accepted.equals("SELECT ar.\"ArtistId\" FROM Album al JOIN Artist ar ON ar.ArtistId = al.ArtistId"), "accepted: " + accepted);
      }
      var single = SqlCompletionContext.quotedColumnSources("SELECT \"Ti FROM Album al JOIN Artist ar ON 1 = 1", 10, null);
      check(single != null && CompletionChoices.sourceColumns(single, metadata, 96).stream().map(CompletionChoices.Choice::suffix).toList()
         .equals(List.of("\"Title\"")), "unique quoted name without qualifier");
      for (String marked : List.of("SELECT al.\"Art| FROM Album al JOIN Artist ar ON 1 = 1", "SELECT x\"Art| FROM Album al JOIN Artist ar ON 1 = 1",
            "SELECT \"Art| FROM Album al", "SELECT * FROM Album al WHERE al.Title = '\"Art|' AND 1 = 1",
            "SELECT \"a\"\"Art| FROM Album al JOIN Artist ar ON 1 = 1"))
         check(SqlCompletionContext.quotedColumnSources(marked.replace("|", ""), marked.indexOf('|'), null) == null, "quoted abstains: " + marked);
   }

   /** #33: two visible relations list both sources' columns; a shared name is inserted qualified by its owner. */
   private static void ambiguousSources() {
      String marked = "SELECT A| FROM Album al JOIN Artist ar ON ar.ArtistId = al.ArtistId";
      var site = sources(marked);
      check(site != null && site.prefix().equals("A") && site.sources().stream().map(SqlCompletionContext.Source::qualifier).toList()
         .equals(List.of("al", "ar")) && site.sources().get(1).relation().table().text().equals("Artist"), "sources: " + site);
      check(EditorPredictionEligibility.automaticSourceList(false, false, true, site, marked.substring(0, marked.indexOf('|'))),
         "ambiguous column opens the list");
      check(!nameList(marked), "single-source routing still abstains");
      var choices = CompletionChoices.sourceColumns(site, List.of(List.of("AlbumId", "Title", "ArtistId"), List.of("ArtistId", "Name")), 96);
      check(choices.stream().map(CompletionChoices.Choice::label).toList().equals(List.of("AlbumId  ·  al", "al.ArtistId  ·  Album",
         "ar.ArtistId  ·  Artist")), "labels: " + choices);
      check(accept(marked, choices.get(0)).startsWith("SELECT AlbumId FROM") && choices.get(0).replace() == 0, "unique name in place");
      String qualified = accept(marked, choices.get(2));
      check(qualified.equals("SELECT ar.ArtistId FROM Album al JOIN Artist ar ON ar.ArtistId = al.ArtistId"), "qualified: " + qualified);
      check(CompletionChoices.sourceColumns(sources("SELECT x| FROM Album al, Artist ar"),
         List.of(List.of("AlbumId"), List.of("Name")), 96).isEmpty(), "no matching column, no list rows");
      try (var db = java.sql.DriverManager.getConnection("jdbc:sqlite::memory:"); var statement = db.createStatement()) {
         statement.execute("CREATE TABLE Artist (ArtistId INTEGER PRIMARY KEY, Name TEXT)");
         statement.execute("CREATE TABLE Album (AlbumId INTEGER PRIMARY KEY, Title TEXT, ArtistId INTEGER)");
         statement.execute("INSERT INTO Artist VALUES (1, 'A'); INSERT INTO Album VALUES (1, 'T', 1)");
         statement.executeQuery(qualified).close();
         boolean ambiguous = false;
         try { statement.executeQuery(marked.replace("A|", "ArtistId")).close(); }
         catch (java.sql.SQLException expected) { ambiguous = expected.getMessage().contains("ambiguous"); }
         check(ambiguous, "fixture must show the unqualified name is ambiguous");
      } catch (java.sql.SQLException e) {
         throw new AssertionError(e);
      }
      quotedSources();
      // CTE and derived sources carry their projected columns; schema-qualified relations keep their table.
      var local = sources("WITH r AS (SELECT AlbumId, Title FROM Album) SELECT T| FROM r JOIN (SELECT ArtistId, Name FROM Artist) a ON 1 = 1");
      check(local != null && List.of("AlbumId", "Title").equals(local.sources().get(0).localColumns())
         && List.of("ArtistId", "Name").equals(local.sources().get(1).localColumns()), "local columns: " + local);
      var schema = sources("SELECT * FROM main.Album al, main.Artist ar WHERE N|");
      check(schema != null && "main".equals(schema.sources().get(0).relation().schema().text()), "schema: " + schema);
      // One source, a qualifier, comments, a complete operand and a caret move keep the existing behavior.
      check(sources("SELECT T| FROM Album al") == null, "single source is not ambiguous");
      check(sources("SELECT al.T| FROM Album al, Artist ar") == null, "qualified column");
      check(sources("SELECT * FROM Album al, Artist ar -- T|") == null, "comment");
      for (String negative : List.of("SELECT * FROM Album al, Artist ar WHERE al.Title L|", "SELECT * FROM Album al, Artist ar W|",
            "SELECT * FROM Album al, Artist ar WHERE al.Title = 1|"))
         check(!EditorPredictionEligibility.automaticSourceList(false, false, true, sources(negative),
            negative.substring(0, negative.indexOf('|'))), "unexpected list: " + negative);
      check(!EditorPredictionEligibility.automaticSourceList(false, false, false, site, "SELECT A"), "caret move without typing");
      check(!EditorPredictionEligibility.automaticSourceList(false, true, true, site, "SELECT A"), "native autocomplete is open");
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
