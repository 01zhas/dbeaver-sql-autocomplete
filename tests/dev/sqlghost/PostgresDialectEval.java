package dev.sqlghost;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Measurement of tests/eval/postgresql-dialect.sql through {@link EvalHarness} (headless; no DBeaver dialect keyword list,
 * no JDBC). The argument is a tab-separated export of the loader's {@code pg_proc} query without its prefix condition
 * (argument types and names joined by '|', {@code provariadic} as its oid), read through the production catalog loader:
 * {@code ./test.sh fast PostgresDialectEval} without it uses no server catalog.
 */
public final class PostgresDialectEval {
   private static final Pattern PREFIX = Pattern.compile("[A-Za-z_][A-Za-z0-9_]+$");

   static Connection catalogConnection(List<String[]> functions) {
      return proxy(Connection.class, (method, args) -> {
         if (!method.equals("prepareStatement")) return null;
         var rows = new ArrayList<String[]>();
         return proxy(PreparedStatement.class, (m, a) -> {
            if (m.equals("setString")) functions.stream()
               .filter(row -> row[1].toLowerCase(Locale.ROOT).startsWith((String) a[1])).forEach(rows::add);
            if (!m.equals("executeQuery")) return null;
            int[] at = {-1};
            return proxy(ResultSet.class, (r, column) -> switch (r) {
               case "next" -> ++at[0] < rows.size();
               case "getString" -> rows.get(at[0])[(int) column[0] - 1];
               case "getInt" -> Integer.parseInt(rows.get(at[0])[(int) column[0] - 1]);
               case "getBoolean" -> !List.of("f", "0").contains(rows.get(at[0])[(int) column[0] - 1]);
               case "getArray" -> {
                  String joined = rows.get(at[0])[(int) column[0] - 1];
                  Object[] values = joined.isEmpty() ? new Object[0] : joined.split("\\|", -1);
                  yield proxy(Array.class, (x, y) -> x.equals("getArray") ? values : null);
               }
               default -> null;
            });
         });
      });
   }

   private interface Call { Object call(String method, Object[] args) throws Exception; }

   private static <T> T proxy(Class<T> type, Call call) {
      return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
         (self, method, args) -> call.call(method.getName(), args)));
   }

   /** What the editor holds after the 2-letter lookup of {@code left}'s last word has finished. */
   static DatabaseCapabilities.Snapshot snapshot(List<String[]> functions, String left) {
      var word = PREFIX.matcher(left);
      var rows = new ArrayList<String>();
      boolean complete = false;
      String bucket = word.find() ? word.group().substring(0, 2).toLowerCase(Locale.ROOT) : "";
      if (!bucket.isEmpty()) try {
         complete = DatabaseCapabilities.nativeFunctions(catalogConnection(functions), "postgresql", "", "", bucket, rows);
      } catch (java.sql.SQLException e) {
         throw new IllegalStateException(e);
      }
      return new DatabaseCapabilities.Snapshot("postgresql", "16.16", bucket, List.copyOf(rows), List.of(), complete);
   }

   /** Words that the named dialect rejects at the caret: offering one is a false positive. */
   private static final String[][] FORBIDDEN = {
      {"mysql", "conflict", "INSERT INTO sales.product (product_id) VALUES (1) ON conf"},
      {"starrocks", "conflict", "INSERT INTO sales.product (product_id) VALUES (1) ON conf"},
      {"mysql", "filter", "SELECT count(*) fil"},
      {"starrocks", "filter", "SELECT count(*) fil"},
      {"mysql", "on", "SELECT DISTINCT o"},
      {"sqlite", "on", "SELECT DISTINCT o"},
      {"starrocks", "recursive", "WITH recur"},
      {"mysql", "nulls", "SELECT order_id FROM sales.orders ORDER BY shipped_date nu"},
      {"mysql", "returning", "DELETE FROM sales.product WHERE product_id = 1 retu"},
      {"starrocks", "unbounded", "SELECT sum(total_amount) OVER (ORDER BY order_date ROWS BETWEEN unbo"},
      {"postgresql", "row_number(", "SELECT order_id FROM sales.orders WHERE row_n"},
      {"postgresql", "row_number(", "SELECT count(*) FROM sales.orders GROUP BY row_n"},
      {"postgresql", "row_number(", "SELECT count(*) FROM sales.orders GROUP BY customer_id HAVING row_n"},
      {"postgresql", "row_number(", "SELECT count(*) FROM sales.orders GROUP BY customer_id, row_n"},
      {"postgresql", "filter", "SELECT total_amount fil"},
      {"postgresql", "filter", "SELECT lower(status) fil"},
      {"postgresql", "conflict", "SELECT order_id FROM sales.orders o JOIN sales.customer c ON conf"},
      {"postgresql", "conflict", "UPDATE sales.product SET list_price = 1 ON conf"},
      {"postgresql", "recursive", "SELECT recur"},
      {"postgresql", "excluded", "SELECT order_id FROM sales.orders WHERE status = excl"},
      {"postgresql", "nothing", "SELECT order_id FROM sales.orders WHERE status = noth"},
      {"postgresql", "lateral", "SELECT lat"},
      {"postgresql", "qualify", "SELECT order_id FROM sales.orders qu"},
   };

   public static void main(String[] args) throws Exception {
      var functions = args.length == 0 ? List.<String[]>of()
         : Files.readAllLines(Path.of(args[0])).stream().map(line -> line.split("\t", -1)).toList();
      var groups = EvalHarness.load(Path.of("tests/eval/postgresql-dialect.sql"));
      EvalHarness.ID = "postgresql";
      EvalHarness.catalog = left -> snapshot(functions, left);
      var times = new ArrayList<Long>();
      EvalHarness.replay(groups, EvalHarness.Variant.PRODUCTION, 0); // warm-up
      EvalHarness.timing = times::add;
      var rows = EvalHarness.replay(groups, EvalHarness.Variant.PRODUCTION, 0);
      var totals = new LinkedHashMap<String, int[]>();
      int at = 0;
      for (var group : groups) for (var step : group.steps()) {
         var row = rows.get(at++);
         var probe = (EvalHarness.Probe) step;
         for (String name : List.of(group.name(), "ALL")) {
            var total = totals.computeIfAbsent(name, key -> new int[6]);
            total[0]++;
            if (row.generated()) total[1]++;
            if (row.rank() == 1) total[2]++;
            if (row.rank() > 0 && row.rank() <= 5) total[3]++;
            if (row.inline() == EvalMetrics.Inline.CORRECT) total[4]++;
            if (row.inline() == EvalMetrics.Inline.WRONG) total[5]++;
         }
         if (!row.generated() || row.inline() == EvalMetrics.Inline.WRONG)
            System.out.println((row.generated() ? "WRONG-GHOST " : "MISS ") + group.name() + " " + probe.oneOf().getFirst() + " | " + probe.sql());
      }
      System.out.println("category   probes generated top1 top5 ghost-correct ghost-wrong");
      totals.forEach((name, t) -> System.out.printf(Locale.ROOT, "%-10s %6d %9d %4d %4d %5d %5d%n", name, t[0], t[1], t[2], t[3], t[4], t[5]));

      EvalHarness.timing = nanos -> {};
      int wrong = 0;
      for (String[] probe : FORBIDDEN) {
         EvalHarness.ID = probe[0];
         EvalHarness.catalog = probe[0].equals("postgresql") ? left -> snapshot(functions, left)
            : left -> new DatabaseCapabilities.Snapshot(probe[0], "", "", List.of(), List.of(), false);
         var one = new EvalHarness.Group("fp", groups.getFirst().tables(), List.of(),
            List.of(new EvalHarness.Probe(false, List.of(probe[1]), probe[2])));
         var row = EvalHarness.replay(List.of(one), EvalHarness.Variant.PRODUCTION, 0).getFirst();
         if (row.generated() || row.inline() == EvalMetrics.Inline.CORRECT) {
            wrong++;
            System.out.println("FALSE-POSITIVE " + probe[0] + " " + probe[1] + " | " + probe[2]);
         }
      }
      System.out.println("false positives " + wrong + "/" + FORBIDDEN.length);
      long[] sorted = times.stream().mapToLong(Long::longValue).toArray();
      Arrays.sort(sorted);
      System.out.printf(Locale.ROOT, "engine ms per request (n=%d): p50 %.2f p95 %.2f max %.2f%n", sorted.length,
         sorted[sorted.length / 2] / 1e6, sorted[sorted.length * 95 / 100] / 1e6, sorted[sorted.length - 1] / 1e6);
   }
}
