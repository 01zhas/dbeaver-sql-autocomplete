package dev.sqlghost;

import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;

/** #36: ungrouped SELECT expressions offered at GROUP BY name positions, with empty history. */
public class GroupingExpressionsTest {
   private static final List<String> failures = new ArrayList<>();

   private static List<String> at(String marked) {
      int caret = marked.indexOf('|');
      return SqlCompletionContext.ungroupedExpressions(marked.substring(0, caret) + marked.substring(caret + 1), caret);
   }

   private static void expect(String marked, String... expected) {
      var actual = at(marked);
      if (!actual.equals(List.of(expected))) failures.add(marked.replace("\n", "\\n") + " -> " + actual + ", expected " + List.of(expected));
   }

   public static void main(String[] args) throws Exception {
      String base = "SELECT c.country, DATE(o.created_at), SUM(o.total) FROM customers c JOIN orders o ON o.customer_id = c.id GROUP BY ";
      expect(base + "|", "c.country", "DATE(o.created_at)");
      expect(base + "c.country, |", "DATE(o.created_at)");
      expect(base + "c.country, DATE( o.created_at ), |");
      // Multiline formatting and an item right of the caret.
      expect("SELECT\n  c.country,\n  DATE(o.created_at),\n  SUM(o.total)\nFROM customers c\nJOIN orders o ON o.customer_id = c.id\nGROUP BY\n  |", "c.country", "DATE(o.created_at)");
      expect(base + "|, c.country ORDER BY 1", "DATE(o.created_at)");
      expect(base + "| HAVING SUM(o.total) > 0", "c.country", "DATE(o.created_at)");
      // Aliases and ordinals count as grouped; aliases are not part of the inserted text.
      expect("SELECT c.country AS region, o.status st, COUNT(*) n FROM orders o JOIN customers c ON c.id = o.customer_id GROUP BY region, |", "o.status");
      expect("SELECT c.country, o.status, COUNT(*) FROM orders o JOIN customers c ON c.id = o.customer_id GROUP BY 1, |", "o.status");
      // Constants, aggregates (also wrapped), window, volatile, star and subquery expressions are left out.
      expect("SELECT 1, 'x', NULL, o.status, coalesce(max(o.total), 0), row_number() OVER (ORDER BY o.id), random(), now(), "
         + "(SELECT max(id) FROM items) FROM orders o GROUP BY |", "o.status");
      expect("SELECT * FROM orders o GROUP BY |");
      expect("SELECT o.*, count(*) FROM orders o GROUP BY |");
      // Quoted identifiers, CASE, casts and DISTINCT keep their spelling.
      expect("SELECT DISTINCT \"Order Status\", CASE WHEN o.total > 10 THEN 'big' ELSE 'small' END AS size, o.created_at::date, count(*) "
         + "FROM orders o GROUP BY |", "\"Order Status\"", "CASE WHEN o.total > 10 THEN 'big' ELSE 'small' END", "o.created_at::date");
      // Nested SELECT: only the block holding the caret.
      expect("SELECT x.k FROM (SELECT o.status AS k, o.kind, count(*) FROM orders o GROUP BY |", "o.status", "o.kind");
      // Each arm of a set operation has its own GROUP BY.
      expect("SELECT a FROM t GROUP BY a UNION SELECT o.status FROM orders o GROUP BY |", "o.status");
      expect("SELECT x.k, count(*) FROM (SELECT o.status AS k FROM orders o GROUP BY o.status) x GROUP BY |", "x.k");
      // Not a name position, unsupported grouping constructs, set operations, comments and strings abstain.
      for (String negative : List.of(base + "c.co|", base + "c.country |", base + "ROLLUP(|", base + "ROLLUP(c.country), |",
            base + "GROUPING SETS ((c.country), |", "SELECT o.status FROM orders o WHERE |", "SELECT o.status FROM orders o ORDER BY |",
            "SELECT o.status FROM orders o -- GROUP BY |",
            "SELECT o.status FROM orders o WHERE o.note = 'GROUP BY |"))
         expect(negative);

      // Executable on SQLite: accepting the combined choice yields a valid grouped query.
      try (var db = DriverManager.getConnection("jdbc:sqlite::memory:"); var statement = db.createStatement()) {
         statement.execute("CREATE TABLE customers (id INTEGER PRIMARY KEY, country TEXT)");
         statement.execute("CREATE TABLE orders (id INTEGER PRIMARY KEY, customer_id INTEGER, created_at TEXT, total REAL)");
         statement.execute("INSERT INTO customers VALUES (1, 'NO'), (2, 'SE')");
         statement.execute("INSERT INTO orders VALUES (1, 1, '2026-12-01 10:00', 10), (2, 1, '2026-12-01 12:00', 5), (3, 2, '2026-12-02 09:00', 7)");
         var choices = CompletionChoices.groupingExpressions(at(base + "|"));
         check(choices.getFirst().suffix().equals("c.country, DATE(o.created_at)") && choices.size() == 3, "choices: " + choices);
         int rows = 0;
         try (var result = statement.executeQuery(base + choices.getFirst().suffix())) { while (result.next()) rows++; }
         check(rows == 2, "grouped rows: " + rows);
      }

      if (!failures.isEmpty()) throw new AssertionError(failures.size() + " grouping failures:\n" + String.join("\n", failures));
      System.out.println("Grouping expressions passed");
   }

   private static void check(boolean condition, String message) {
      if (!condition) failures.add(message);
   }
}
