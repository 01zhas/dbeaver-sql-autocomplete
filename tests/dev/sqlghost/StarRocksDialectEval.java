package dev.sqlghost;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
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
 * Measurement of tests/eval/starrocks-dialect.sql through {@link EvalHarness} (headless; no DBeaver dialect keyword list,
 * no JDBC). The argument is the output of {@code SHOW FULL BUILTIN FUNCTIONS} as tab-separated rows, read through the
 * production catalog loader: {@code ./test.sh fast StarRocksDialectEval} without it uses no server catalog.
 */
public final class StarRocksDialectEval {
   private static final Pattern PREFIX = Pattern.compile("[A-Za-z_][A-Za-z0-9_]+$");

   static Connection catalogConnection(List<String[]> functions) {
      return proxy(Connection.class, (method, args) -> method.equals("prepareStatement") ? proxy(PreparedStatement.class, (m, a) -> {
         if (!m.equals("executeQuery")) return null;
         int[] at = {-1};
         return proxy(ResultSet.class, (r, column) -> switch (r) {
            case "next" -> ++at[0] < functions.size();
            case "getString" -> functions.get(at[0])[(int) column[0] - 1];
            default -> null;
         });
      }) : null);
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
         complete = DatabaseCapabilities.nativeFunctions(catalogConnection(functions), "starrocks", "", "", bucket, rows);
      } catch (java.sql.SQLException e) {
         throw new IllegalStateException(e);
      }
      return new DatabaseCapabilities.Snapshot("starrocks", "3.3.22", bucket,
         List.copyOf(rows.subList(0, Math.min(rows.size(), CompletionCache.MAX_NAMES))), List.of(),
         complete && rows.size() <= CompletionCache.MAX_NAMES);
   }

   /** Words that the named dialect rejects at the caret: offering one is a false positive. */
   private static final String[][] FORBIDDEN = {
      {"mysql", "qualify", "SELECT row_number() OVER (ORDER BY id) FROM shopq.order_item_ledger qu"},
      {"postgresql", "qualify", "SELECT row_number() OVER (ORDER BY id) FROM shopq.order_item_ledger qu"},
      {"sqlite", "qualify", "SELECT row_number() OVER (ORDER BY id) FROM shopq.order_item_ledger qu"},
      {"mysql", "anti", "SELECT o.id FROM shopq.order_item_ledger o LEFT an"},
      {"postgresql", "semi", "SELECT o.id FROM shopq.order_item_ledger o LEFT se"},
      {"starrocks", "qualify", "SELECT id FROM shopq.order_item_ledger WHERE qu"},
      {"starrocks", "ilike", "SELECT id FROM shopq.order_item_ledger WHERE channel_code il"},
      {"starrocks", "returning", "DELETE FROM shopq.order_item_ledger WHERE id = 1 retu"},
      {"starrocks", "row_number(", "SELECT id FROM shopq.order_item_ledger WHERE row_n"},
      {"starrocks", "row_number(", "SELECT id, count(*) FROM shopq.order_item_ledger GROUP BY id HAVING row_n"},
      {"starrocks", "max_by(", "SELECT id FROM shopq.order_item_ledger WHERE amount_net > 0, max_b"},
   };

   public static void main(String[] args) throws Exception {
      var functions = args.length == 0 ? List.<String[]>of()
         : Files.readAllLines(Path.of(args[0])).stream().map(line -> line.split("\t", -1)).toList();
      var groups = EvalHarness.load(Path.of("tests/eval/starrocks-dialect.sql"));
      EvalHarness.ID = "starrocks";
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
            var total = totals.computeIfAbsent(name, key -> new int[5]);
            total[0]++;
            if (row.generated()) total[1]++;
            if (row.rank() == 1) total[2]++;
            if (row.rank() > 0 && row.rank() <= 5) total[3]++;
            if (row.inline() == EvalMetrics.Inline.CORRECT) total[4]++;
         }
         if (!row.generated()) System.out.println("MISS " + group.name() + " " + probe.oneOf().getFirst() + " | " + probe.sql());
      }
      System.out.println("category   probes generated top1 top5 ghost-correct");
      totals.forEach((name, t) -> System.out.printf(Locale.ROOT, "%-10s %6d %9d %4d %4d %5d%n", name, t[0], t[1], t[2], t[3], t[4]));

      EvalHarness.timing = nanos -> {};
      int wrong = 0;
      for (String[] probe : FORBIDDEN) {
         EvalHarness.ID = probe[0];
         EvalHarness.catalog = probe[0].equals("starrocks") ? left -> snapshot(functions, left)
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
