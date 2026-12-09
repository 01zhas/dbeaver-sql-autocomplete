package dev.sqlghost;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Measurement of tests/eval/oracle-dialect.sql through {@link EvalHarness}: headless, no Oracle server, no DBeaver Oracle
 * keyword list. {@code ./test.sh fast OracleDialectEval}
 */
public final class OracleDialectEval {
   static DatabaseCapabilities.Snapshot snapshot(String product) {
      return new DatabaseCapabilities.Snapshot(product, product.equals("oracle") ? "19.0.0.0.0" : "", "", List.of(), List.of(), false);
   }

   /** Oracle words that other dialects must not receive, and words Oracle rejects. */
   private static final String[][] FORBIDDEN = {
      {"postgresql", "connect", "SELECT employee_id FROM hr.employees conn"},
      {"starrocks", "connect", "SELECT employee_id FROM hr.employees conn"},
      {"mysql", "prior", "SELECT employee_id FROM hr.employees WHERE pri"},
      {"sqlite", "sysdate", "SELECT employee_id FROM hr.employees WHERE hire_date < sysd"},
      {"postgresql", "nvl(", "SELECT nv"},
      {"mysql", "decode(", "SELECT deco"},
      {"postgresql", "minus", "SELECT employee_id FROM hr.employees minu"},
      {"postgresql", "matched", "MERGE INTO hr.employees t USING hr.staging s ON (1 = 1) WHEN MAT"},
      {"oracle", "limit", "SELECT employee_id FROM hr.employees lim"},
      {"oracle", "ilike", "SELECT employee_id FROM hr.employees WHERE last_name ili"},
      {"oracle", "recursive", "WITH recur"},
      {"oracle", "conflict", "INSERT INTO hr.employees (employee_id) VALUES (1) ON conf"},
      {"oracle", "filter", "SELECT count(*) fil"},
      {"oracle", "qualify", "SELECT employee_id FROM hr.employees qual"},
      {"oracle", "connect", "SELECT conn"},
      {"oracle", "matched", "SELECT employee_id FROM hr.employees WHERE mat"},
   };

   public static void main(String[] args) throws Exception {
      var groups = EvalHarness.load(Path.of("tests/eval/oracle-dialect.sql"));
      EvalHarness.ID = "oracle";
      EvalHarness.catalog = left -> snapshot("oracle");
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
         EvalHarness.catalog = left -> snapshot(probe[0]);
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
