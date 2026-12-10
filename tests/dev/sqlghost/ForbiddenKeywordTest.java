package dev.sqlghost;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** #183: a keyword the dialect rejects at the caret is not suggested; the same word where it is valid still is. */
public final class ForbiddenKeywordTest {
   public static void main(String[] args) throws Exception {
      var tables = EvalHarness.load(Path.of("tests/eval/postgresql-dialect.sql")).getFirst().tables();
      var wrong = new ArrayList<String>();
      for (String[] probe : new String[][] {
            {"postgresql", "filter", "SELECT total_amount fil"},
            {"postgresql", "filter", "SELECT lower(status) fil"},
            {"sqlite", "filter", "SELECT lower(status) fil"},
            {"postgresql", "filter", "SELECT count(*) OVER () fil"},
            {"mysql", "filter", "SELECT count(*) fil"},
            {"starrocks", "filter", "SELECT count(*) fil"},
            {"postgresql", "recursive", "SELECT recur"},
            {"postgresql", "recursive", "SELECT re"},
            {"starrocks", "recursive", "with re"},
            {"starrocks", "lateral", "SELECT order_id FROM lat"},
            {"starrocks", "lateral", "SELECT o.order_id FROM sales.orders o LEFT JOIN lat"},
            {"mysql", "lateral", "SELECT o.order_id FROM sales.orders o CROSS JOIN lat"},
            {"starrocks", "recursive", "WITH recur"},
            {"postgresql", "lateral", "SELECT lat"},
            {"mysql", "on", "SELECT DISTINCT o"},
            {"sqlite", "on", "SELECT DISTINCT o"},
            {"mysql", "nulls", "SELECT order_id FROM sales.orders ORDER BY shipped_date nu"},
            {"mysql", "returning", "DELETE FROM sales.product WHERE product_id = 1 retu"},
            {"starrocks", "returning", "DELETE FROM sales.product WHERE product_id = 1 retu"},
            {"starrocks", "qualify", "SELECT order_id FROM sales.orders WHERE qu"},
            {"postgresql", "conflict", "UPDATE sales.product SET list_price = 1 ON conf"},
            {"postgresql", "nothing", "SELECT order_id FROM sales.orders WHERE status = noth"},
         }) if (offered(tables, probe)) wrong.add("offered " + String.join(" | ", probe));
      for (String[] probe : new String[][] {
            {"postgresql", "filter", "SELECT count(*) fil"},
            {"postgresql", "filter", "SELECT percentile_cont(0.5) WITHIN GROUP (ORDER BY total_amount) fil"},
            {"sqlite", "filter", "SELECT group_concat(status) fil"},
            {"postgresql", "recursive", "WITH recur"},
            {"postgresql", "lateral", "SELECT c.customer_id FROM sales.customer c CROSS JOIN lat"},
            {"postgresql", "recursive", "with re"},
            {"starrocks", "lateral", "SELECT o.order_id FROM sales.orders o CROSS JOIN lat"},
            {"starrocks", "lateral", "SELECT o.order_id FROM sales.orders o, lat"},
            {"postgresql", "on", "SELECT DISTINCT o"},
            {"postgresql", "nulls", "SELECT order_id FROM sales.orders ORDER BY shipped_date nu"},
            {"starrocks", "nulls", "SELECT order_id FROM sales.orders ORDER BY shipped_date nu"},
            {"postgresql", "returning", "DELETE FROM sales.product WHERE product_id = 1 retu"},
            {"starrocks", "qualify", "SELECT order_id FROM sales.orders WHERE order_id > 0 qu"},
            {"postgresql", "conflict", "INSERT INTO sales.product (product_id) VALUES (1) ON conf"},
            {"postgresql", "nothing", "INSERT INTO sales.product (product_id) VALUES (1) ON CONFLICT DO noth"},
         }) if (!offered(tables, probe)) wrong.add("missing " + String.join(" | ", probe));
      // Window functions are not in the headless dialect's word list: the rule itself.
      for (String clause : List.of("WHERE", "GROUP BY", "HAVING"))
         if (SqlSyntax.offersHere("postgresql", words("SELECT 1 FROM t " + clause), "ROW_NUMBER", true)) wrong.add("row_number in " + clause);
      if (!SqlSyntax.offersHere("starrocks", words("SELECT id FROM t WHERE id > 0 QUALIFY"), "ROW_NUMBER", true)) wrong.add("row_number in QUALIFY");
      if (!wrong.isEmpty()) throw new AssertionError(String.join("\n", wrong));
      System.out.println("ForbiddenKeywordTest passed");
   }

   private static List<String> words(String sql) {
      return HistoryIndex.tokenize(sql).stream().map(HistoryIndex.Lexeme::token).toList();
   }

   private static boolean offered(java.util.Map<String, List<String>> tables, String[] probe) throws Exception {
      EvalHarness.ID = probe[0];
      EvalHarness.catalog = left -> new DatabaseCapabilities.Snapshot(probe[0], "", "", List.of(), List.of(), false);
      var group = new EvalHarness.Group("fk", tables, List.of(),
         List.of(new EvalHarness.Probe(false, List.of(probe[1]), probe[2])));
      var row = EvalHarness.replay(List.of(group), EvalHarness.Variant.PRODUCTION, 0).getFirst();
      return row.generated() || row.inline() == EvalMetrics.Inline.CORRECT;
   }
}
