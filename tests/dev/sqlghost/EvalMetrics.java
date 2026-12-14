package dev.sqlghost;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/** Metrics over the opportunity log of {@link EvalHarness}, and the paired bootstrap over corpus groups. */
final class EvalMetrics {
   enum Inline { CORRECT, WRONG, NONE }

   /**
    * One caret position. {@code rank} is 1-based in the requested list, 0 when absent; {@code generated} says the expected
    * edit was in the ranked pool. {@code saved} is characters saved by accepting the ghost (accept cost already taken).
    */
   record Row(String group, String id, int state, String clause, boolean abstain, boolean generated, int rank, Inline inline,
         int saved) {
      /** Why the ghost did not show the expected edit; "" when it did or nothing was expected. */
      String miss() {
         if (abstain || inline == Inline.CORRECT) return "";
         return !generated ? "generation" : rank != 1 ? "ranking" : "gating";
      }
   }

   /** A ratio of sums, so a bootstrap resample of groups pools their opportunities. */
   record Metric(String name, Predicate<Row> counted, ToDoubleFunction<Row> value) {
      double[] sums(List<Row> rows) {
         double sum = 0, count = 0;
         for (var row : rows) if (counted.test(row)) {
            sum += value.applyAsDouble(row);
            count++;
         }
         return new double[] {sum, count};
      }

      double of(List<Row> rows) {
         var s = sums(rows);
         return s[1] == 0 ? 0 : s[0] / s[1];
      }
   }

   private static Metric expected(String name, ToDoubleFunction<Row> value) {
      return new Metric(name, row -> !row.abstain(), value);
   }

   static final Metric RECALL = expected("candRecall", r -> r.generated() ? 1 : 0),
      R1 = expected("r@1", r -> within(r, 1)), R5 = expected("r@5", r -> within(r, 5)), R10 = expected("r@10", r -> within(r, 10)),
      MRR = expected("MRR", r -> r.rank() == 0 ? 0 : 1.0 / r.rank()),
      INLINE_CORRECT = expected("inlineOK", r -> r.inline() == Inline.CORRECT ? 1 : 0),
      INLINE_WRONG = new Metric("inlineWrong", r -> true, r -> r.inline() == Inline.WRONG ? 1 : 0),
      ABSTAINED = new Metric("abstainOK", Row::abstain, r -> r.inline() == Inline.NONE ? 1 : 0),
      SAVED = new Metric("saved/opp", r -> true, Row::saved);
   static final List<Metric> ALL = List.of(RECALL, R1, R5, R10, MRR, INLINE_CORRECT, INLINE_WRONG, ABSTAINED, SAVED);

   private static double within(Row row, int k) {
      return row.rank() > 0 && row.rank() <= k ? 1 : 0;
   }

   /** B minus A with a 95% percentile interval. */
   record Delta(double a, double b, double low, double high) {
      double difference() {
         return b - a;
      }
   }

   static final int RESAMPLES = 10_000;

   /** Both logs must cover the same groups; groups are resampled together, so the comparison is paired. */
   static Delta compare(Metric metric, List<Row> a, List<Row> b, long seed) {
      var left = byGroup(a);
      var right = byGroup(b);
      if (!left.keySet().equals(right.keySet())) throw new IllegalArgumentException("The two logs cover different groups");
      var names = new ArrayList<>(left.keySet());
      int n = names.size();
      var x = new double[n][];
      var y = new double[n][];
      for (int i = 0; i < n; i++) {
         x[i] = metric.sums(left.get(names.get(i)));
         y[i] = metric.sums(right.get(names.get(i)));
      }
      var random = new Random(seed);
      var differences = new double[RESAMPLES];
      for (int s = 0; s < RESAMPLES; s++) {
         double as = 0, an = 0, bs = 0, bn = 0;
         for (int i = 0; i < n; i++) {
            int g = random.nextInt(n);
            as += x[g][0];
            an += x[g][1];
            bs += y[g][0];
            bn += y[g][1];
         }
         differences[s] = (bn == 0 ? 0 : bs / bn) - (an == 0 ? 0 : as / an);
      }
      Arrays.sort(differences);
      return new Delta(metric.of(a), metric.of(b), differences[(int) (RESAMPLES * .025)], differences[(int) (RESAMPLES * .975) - 1]);
   }

   private static Map<String, List<Row>> byGroup(List<Row> rows) {
      var result = new LinkedHashMap<String, List<Row>>();
      for (var row : rows) result.computeIfAbsent(row.group(), key -> new ArrayList<>()).add(row);
      return result;
   }

   static String table(List<Row> rows) {
      var out = new StringBuilder(String.format("%-14s %6s", "slice", "n"));
      for (var metric : ALL) out.append(String.format(" %11s", metric.name()));
      out.append("  inline miss gen/rank/gate\n");
      line(out, "all", rows);
      for (int state = 0; state <= 2; state++) {
         int s = state;
         line(out, "executions=" + s, rows.stream().filter(r -> r.state() == s).toList());
      }
      for (String clause : rows.stream().map(Row::clause).distinct().sorted().toList())
         line(out, clause, rows.stream().filter(r -> r.clause().equals(clause)).toList());
      return out.toString();
   }

   private static void line(StringBuilder out, String name, List<Row> rows) {
      out.append(String.format("%-14s %6d", name, rows.size()));
      for (var metric : ALL) out.append(metric.sums(rows)[1] == 0 ? String.format(" %11s", "-") : String.format(Locale.ROOT, " %11.3f", metric.of(rows)));
      out.append("  ").append(rows.stream().filter(r -> r.miss().equals("generation")).count()).append('/')
         .append(rows.stream().filter(r -> r.miss().equals("ranking")).count()).append('/')
         .append(rows.stream().filter(r -> r.miss().equals("gating")).count()).append('\n');
   }

   static void write(Path path, List<Row> rows) throws IOException {
      Files.write(path, rows.stream().map(r -> String.join("\t", r.group(), r.id(), "" + r.state(), r.clause(), "" + r.abstain(),
         "" + r.generated(), "" + r.rank(), r.inline().name(), "" + r.saved())).toList());
   }

   static List<Row> read(Path path) throws IOException {
      return Files.readAllLines(path).stream().map(line -> line.split("\t")).map(f -> new Row(f[0], f[1], Integer.parseInt(f[2]),
         f[3], Boolean.parseBoolean(f[4]), Boolean.parseBoolean(f[5]), Integer.parseInt(f[6]), Inline.valueOf(f[7]),
         Integer.parseInt(f[8]))).toList();
   }
}
