package dev.sqlghost;

import java.sql.Types;
import java.util.List;

/** Picker rows: kind icon, typed part highlighted, type or kind on the right; width follows content within bounds. */
public class PickerRowTest {
   private static void expect(SuggestionPicker.Row row, String name, String meta, SuggestionPicker.Kind kind, int start, int end) {
      var expected = new SuggestionPicker.Row(name, meta, kind, start, end);
      if (!row.equals(expected)) throw new AssertionError("Row " + row + ", expected " + expected);
   }

   private static CompletionChoices.Choice choice(String suffix, String label) {
      return new CompletionChoices.Choice(suffix, label, null, false);
   }

   public static void main(String[] args) {
      var relation = SqlCompletionContext.analyzeStatement("SELECT * FROM Album al WHERE al.", 32, false).target().relation();
      var column = new CompletionChoices.Choice("tle", "Title  ·  Column", null, true, new ColumnInspector.Ref(relation, "Title"));
      expect(SuggestionPicker.row(column, null, null), "Title", "Column", SuggestionPicker.Kind.COLUMN, 0, 2);
      var info = new ColumnInspector.Info("Column: main.Album.Title\nType: NVARCHAR  (size 160)\nNULL: No", Types.NVARCHAR, "NVARCHAR");
      expect(SuggestionPicker.row(column, info, null), "Title", "NVARCHAR", SuggestionPicker.Kind.TEXT, 0, 2);
      var key = new ColumnInspector.Info("Column: main.Album.AlbumId\nType: INTEGER\nNULL: No\nPrimary key", Types.INTEGER, "INTEGER");
      expect(SuggestionPicker.row(column, key, null), "Title", "INTEGER  ·  PK", SuggestionPicker.Kind.NUMBER, 0, 2);
      var foreign = new ColumnInspector.Info("Column: main.Album.ArtistId\nType: INTEGER\nForeign key → Artist.ArtistId", Types.INTEGER, "INTEGER");
      expect(SuggestionPicker.row(column, foreign, null), "Title", "INTEGER  ·  FK", SuggestionPicker.Kind.NUMBER, 0, 2);
      // #32: a leading or single-column index is marked; second positions, partial and expression indexes are not.
      var indexed = new ColumnInspector.Info(foreign.text() + "\nIndex album_artist (leading of 2)", Types.INTEGER, "INTEGER");
      expect(SuggestionPicker.row(column, indexed, null), "Title", "INTEGER  ·  FK  ·  indexed", SuggestionPicker.Kind.NUMBER, 0, 2);
      for (String line : List.of("Index a (position 2 of 2)", "Index b (single column, partial: applies only where its condition holds)",
            "Index c (leading of 2, contains expressions)"))
         expect(SuggestionPicker.row(column, new ColumnInspector.Info(info.text() + "\n" + line, Types.NVARCHAR, "NVARCHAR"), null),
            "Title", "NVARCHAR", SuggestionPicker.Kind.TEXT, 0, 2);
      // #140: partition-key evidence, and the data type's kind where the driver's code alone would mislead.
      expect(SuggestionPicker.row(column, new ColumnInspector.Info(info.text() + "\nPartition key", Types.NVARCHAR, "NVARCHAR"), null),
         "Title", "NVARCHAR  ·  partition key", SuggestionPicker.Kind.TEXT, 0, 2);
      for (var type : List.of(java.util.Map.entry("jsonb", SuggestionPicker.Kind.JSON), java.util.Map.entry("uuid", SuggestionPicker.Kind.UUID),
            java.util.Map.entry("_int4", SuggestionPicker.Kind.LIST), java.util.Map.entry("timestamptz", SuggestionPicker.Kind.DATE),
            java.util.Map.entry("bool", SuggestionPicker.Kind.BOOLEAN), java.util.Map.entry("tsvector", SuggestionPicker.Kind.COLUMN)))
         expect(SuggestionPicker.row(column, new ColumnInspector.Info("Column: t.c", Types.OTHER, type.getKey()), null),
            "Title", type.getKey(), type.getValue(), 0, 2);

      // Issue #2: Shift+Tab is taken from the editor only when the examples action applies.
      if (!SuggestionPicker.sampleable(column, true)) throw new AssertionError("A verified column must offer examples");
      if (SuggestionPicker.sampleable(column, false)) throw new AssertionError("Disabled examples must leave Shift+Tab to DBeaver");
      if (SuggestionPicker.sampleable(choice("ERE", "WHERE  ·  SQL"), true) || SuggestionPicker.sampleable(null, true)
            || SuggestionPicker.sampleable(new CompletionChoices.Choice("bum", "Album  ·  Table", null, true,
               new ColumnInspector.Ref(relation, null)), true))
         throw new AssertionError("A keyword, table or empty selection must leave Shift+Tab to DBeaver");
      expect(SuggestionPicker.row(choice("bum", "Album  ·  Table"), null, null), "Album", "Table", SuggestionPicker.Kind.TABLE, 0, 2);
      var tableRef = new ColumnInspector.Ref(relation, null);
      var table = new CompletionChoices.Choice("bum", "Album  ·  Table", null, true, tableRef);
      var tableInfo = new ColumnInspector.Info("Table: main.Album\nType: TABLE\nPrimary key columns: AlbumId", Types.OTHER, "TABLE");
      expect(SuggestionPicker.row(table, tableInfo, null), "Album", "table", SuggestionPicker.Kind.TABLE, 0, 2);
      var viewInfo = new ColumnInspector.Info("Table: main.Recent\nType: VIEW", Types.OTHER, "VIEW");
      expect(SuggestionPicker.row(table, viewInfo, null), "Album", "view", SuggestionPicker.Kind.VIEW, 0, 2);
      expect(SuggestionPicker.row(choice("l.", "al.  ·  Alias"), null, null), "al.", "Alias", SuggestionPicker.Kind.ALIAS, 0, 1);
      expect(SuggestionPicker.row(choice("ERE", "WHERE  ·  SQL"), null, null), "WHERE", "SQL", SuggestionPicker.Kind.KEYWORD, 0, 2);
      expect(SuggestionPicker.row(choice("kson", "'Jackson'  ·  Value"), null, null), "'Jackson'", "Value", SuggestionPicker.Kind.TEXT, 0, 4);
      expect(SuggestionPicker.row(choice("kson'", "'Jackson'  ·  Value"), null, null), "'Jackson'", "Value", SuggestionPicker.Kind.TEXT, 0, 4);
      expect(SuggestionPicker.row(choice("2", "42  ·  Value"), null, null), "42", "Value", SuggestionPicker.Kind.NUMBER, 0, 1);
      expect(SuggestionPicker.row(choice("NULL", "NULL  ·  Value"), null, null), "NULL", "Value", SuggestionPicker.Kind.NULL, 0, 0);
      expect(SuggestionPicker.row(choice("TRUE", "TRUE  ·  Value"), null, null), "TRUE", "Value", SuggestionPicker.Kind.BOOLEAN, 0, 0);
      expect(SuggestionPicker.row(choice("2024-01-01'", "DATE '2024-01-01'  ·  Value"), null, null), "DATE '2024-01-01'", "Value",
         SuggestionPicker.Kind.DATE, 0, 6);
      expect(SuggestionPicker.row(choice("'A', 'B'", "'A', 'B'  ·  Value"), null, null), "'A', 'B'", "Value", SuggestionPicker.Kind.LIST, 0, 0);
      expect(SuggestionPicker.row(choice("10 AND 20", "10 AND 20  ·  Value"), null, null), "10 AND 20", "Value", SuggestionPicker.Kind.LIST, 0, 0);
      expect(SuggestionPicker.row(choice(" ORDER BY x", "…ORDER BY x  ·  History"), null, null), "…ORDER BY x", "History",
         SuggestionPicker.Kind.HISTORY, 0, 0);
      // Explicit filter text is highlighted wherever it occurs.
      expect(SuggestionPicker.row(choice("Title", "Title  ·  Column"), null, "it"), "Title", "Column", SuggestionPicker.Kind.COLUMN, 1, 3);

      var function = new DatabaseCapabilities.Descriptor("fixture", "mock_fn", "", DatabaseCapabilities.Kind.SCALAR_FUNCTION,
         "text, integer", "text", DatabaseCapabilities.Source.NATIVE, DatabaseCapabilities.Verification.VERIFIED, "");
      var parameter = new DatabaseCapabilities.FunctionInfo(List.of(function), 1);
      var summary = new CompletionChoices.Choice("", parameter.summary(), null, false, null, 0, parameter);
      var row = SuggestionPicker.row(summary, null, null);
      if (row.kind() != SuggestionPicker.Kind.FUNCTION || !row.name().equals(parameter.summary()) || !row.meta().isEmpty())
         throw new AssertionError("Parameter summary must stay one function row: " + row);

      check(SuggestionPicker.fitWidth(100, 1920, 0) == SuggestionPicker.MIN_WIDTH, "narrow content uses the minimum width");
      check(SuggestionPicker.fitWidth(420, 1920, 0) == 420, "width follows content");
      check(SuggestionPicker.fitWidth(2000, 1920, 0) == SuggestionPicker.MAX_WIDTH, "wide content is capped");
      check(SuggestionPicker.fitWidth(2000, 400, 0) == 384, "small screens bound the width");
      check(SuggestionPicker.fitWidth(300, 1920, 450) == 450, "width does not shrink while filtering");
      // #147: a queried column stays ahead of a matching function; without columns the function leads.
      var fn = choice("validate(", "amvalidate(oid)  ·  Function");
      var keyword = choice("D", "AND  ·  SQL");
      check(CompletionChoices.afterColumns(List.of(column, keyword), List.of(fn), 8).equals(List.of(column, fn, keyword)), "column before function");
      check(CompletionChoices.afterColumns(List.of(keyword), List.of(fn), 8).equals(List.of(fn, keyword)), "function leads without columns");
      check(CompletionChoices.afterColumns(List.of(column, keyword), List.of(), 8).equals(List.of(column, keyword)), "no functions, no change");
      System.out.println("Picker row model passed");
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }
}
