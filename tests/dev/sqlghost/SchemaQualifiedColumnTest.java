package dev.sqlghost;

/** #55: columns after `schema.table.` resolve only to the visible, unaliased relation written with that schema. */
public class SchemaQualifiedColumnTest {
   private static String resolve(String marked) {
      int caret = marked.indexOf('|');
      var analysis = SqlCompletionContext.analyzeStatement(marked.replace("|", ""), caret, true);
      var target = analysis.target();
      if (target == null || target.tableSearch()) return null;
      var relation = target.relation();
      return (relation.schema() == null ? "" : relation.schema().text() + ".") + relation.table().text() + "|" + target.prefix();
   }

   private static void expect(String marked, String expected) {
      String actual = resolve(marked);
      if (!java.util.Objects.equals(actual, expected)) throw new AssertionError(marked + " -> " + actual + ", expected " + expected);
   }

   public static void main(String[] args) {
      String from = "SELECT * FROM reporting.daily_sales ";
      expect(from + "WHERE reporting.daily_sales.|", "reporting.daily_sales|");
      expect(from + "WHERE reporting.daily_sales.gross_t|", "reporting.daily_sales|gross_t");
      expect("SELECT reporting.daily_sales.| FROM reporting.daily_sales", "reporting.daily_sales|");
      expect(from + "WHERE REPORTING.Daily_Sales.|", "reporting.daily_sales|");
      // Two same-named tables of different schemas: each path resolves to its own relation.
      String both = "SELECT * FROM reporting.daily_sales JOIN staging.daily_sales ON 1 = 1 WHERE ";
      expect(both + "staging.daily_sales.|", "staging.daily_sales|");
      expect(both + "reporting.daily_sales.|", "reporting.daily_sales|");
      // Rejected: an alias hides the original name, unknown or unwritten schemas, longer paths, relation slots.
      expect("SELECT * FROM reporting.daily_sales s WHERE reporting.daily_sales.|", null);
      expect(from + "WHERE other.daily_sales.|", null);
      expect("SELECT * FROM daily_sales WHERE reporting.daily_sales.|", null);
      expect(from + "WHERE db.reporting.daily_sales.|", null);
      expect(from + "WHERE .reporting.daily_sales.|", null);
      expect("SELECT * FROM reporting.daily_sales.|", null);
      expect(from + "JOIN reporting.daily_sales.|", null);
      // Quoted spelling must match exactly.
      String quoted = "SELECT * FROM \"Reporting\".\"Daily\" WHERE ";
      expect(quoted + "\"Reporting\".\"Daily\".|", "Reporting.Daily|");
      expect(quoted + "reporting.\"Daily\".|", null);
      // Nested scope sees the outer relation; existing alias and table dots are unchanged.
      expect(from + "WHERE 1 IN (SELECT 1 FROM staging.other o WHERE reporting.daily_sales.|)", "reporting.daily_sales|");
      expect("SELECT * FROM reporting.daily_sales s WHERE s.|", "reporting.daily_sales|");
      expect(from + "WHERE daily_sales.gr|", "reporting.daily_sales|gr");
      expect("SELECT * FROM reporting.da|", null);
      System.out.println("Schema-qualified column paths passed");
   }
}
