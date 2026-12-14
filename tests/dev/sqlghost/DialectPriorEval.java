package dev.sqlghost;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import dev.sqlghost.EvalMetrics.Row;

/**
 * {@code DialectPriorEval DIR development|evaluation}: cold replay of the fixtures of tests/eval/dialect_prior.py (DIR) and
 * of the dialect workloads. Aggregates only. For the figure without the prior, put a SharedRanker class built from the
 * commit before it first on the classpath. See qa/research/pretrained-prior/RESULT.md.
 */
public final class DialectPriorEval {
   public static void main(String[] args) throws Exception {
      for (String dialect : List.of("postgresql", "starrocks")) {
         EvalHarness.ID = dialect;
         for (boolean workload : new boolean[] {false, true}) {
            var groups = EvalHarness.load(workload ? Path.of("tests/eval", dialect + "-dialect.sql")
               : Path.of(args[0], dialect + "-" + args[1] + ".sql"));
            EvalHarness.catalog = left -> !workload ? new DatabaseCapabilities.Snapshot(dialect, "", "", List.of(), List.of(), true)
               : dialect.equals("starrocks") ? StarRocksDialectEval.snapshot(List.of(), left)
               : PostgresDialectEval.snapshot(List.of(), left);
            EvalHarness.replay(groups, EvalHarness.Variant.PRODUCTION, 0); // warm-up
            var nanos = new ArrayList<Long>();
            EvalHarness.timing = nanos::add;
            var rows = EvalHarness.replay(groups, EvalHarness.Variant.PRODUCTION, 0);
            EvalHarness.timing = n -> {};
            Collections.sort(nanos);
            String name = dialect + " " + (workload ? "workload" : args[1]);
            print(name, rows, nanos);
            if (!workload) print(name + " kw/function", keywords(dialect, groups, rows), nanos);
         }
      }
      System.exit(0);
   }

   /** The positions whose expected token is a keyword or function name of the pack. */
   private static List<Row> keywords(String dialect, List<EvalHarness.Group> groups, List<Row> rows) {
      var known = DialectPrior.of(dialect).words();
      var sql = new HashMap<String, String>();
      for (var group : groups) sql.put(group.name(), (String) group.steps().getFirst());
      return rows.stream().filter(row -> {
         String text = sql.get(row.group());
         int cursor = Integer.parseInt(row.id().substring(row.id().indexOf(':') + 1));
         for (var token : HistoryIndex.tokenize(text)) {
            if (token.start() != cursor && token.start() != cursor - 2) continue;
            String word = text.substring(token.start(), token.end()).toUpperCase(Locale.ROOT);
            return Character.isLetter(word.charAt(0)) && known.contains(word) || text.startsWith("(", token.end()) && known.contains(word + "(");
         }
         return false;
      }).toList();
   }

   private static void print(String name, List<Row> rows, List<Long> nanos) {
      System.out.printf(Locale.ROOT, "%-36s n=%6d recall=%.3f r@1=%.3f r@5=%.3f MRR=%.3f ghostOK=%d ghostWrong=%d p50=%.2f p95=%.2f%n",
         name, rows.size(), EvalMetrics.RECALL.of(rows), EvalMetrics.R1.of(rows), EvalMetrics.R5.of(rows),
         EvalMetrics.MRR.of(rows), rows.stream().filter(r -> r.inline() == EvalMetrics.Inline.CORRECT).count(),
         rows.stream().filter(r -> r.inline() == EvalMetrics.Inline.WRONG).count(),
         nanos.get(nanos.size() / 2) / 1e6, nanos.get(nanos.size() * 95 / 100) / 1e6);
   }
}
