package dev.sqlghost;

import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import dev.sqlghost.EvalMetrics.Inline;
import dev.sqlghost.EvalMetrics.Row;

/** #152, #158: the evaluation metrics on a hand-computed log, and proof that the replay notices a worse engine. */
public final class EvaluationTest {
   private static Row row(String group, boolean abstain, boolean generated, int rank, Inline inline, int saved) {
      return new Row(group, "x", 0, "WHERE", abstain, generated, rank, inline, saved);
   }

   public static void main(String[] args) throws Exception {
      // Four expected positions (ranks 1, 4, generated but not listed, not generated) and one abstention.
      var log = List.of(row("a", false, true, 1, Inline.CORRECT, 6), row("a", false, true, 4, Inline.WRONG, 0),
         row("b", false, true, 0, Inline.NONE, 0), row("b", false, false, 0, Inline.NONE, 0), row("b", true, false, 0, Inline.NONE, 0));
      near(EvalMetrics.RECALL.of(log), .75);
      near(EvalMetrics.R1.of(log), .25);
      near(EvalMetrics.R5.of(log), .5);
      near(EvalMetrics.MRR.of(log), (1 + .25) / 4);
      near(EvalMetrics.INLINE_CORRECT.of(log), .25);
      near(EvalMetrics.INLINE_WRONG.of(log), .2);
      near(EvalMetrics.ABSTAINED.of(log), 1);
      near(EvalMetrics.SAVED.of(log), 1.2);
      check(log.stream().map(Row::miss).toList().equals(List.of("", "ranking", "ranking", "generation", "")), "attribution");
      check(row("a", false, true, 1, Inline.NONE, 0).miss().equals("gating"), "gating");
      var same = EvalMetrics.compare(EvalMetrics.MRR, log, log, 1);
      check(same.difference() == 0 && same.low() == 0 && same.high() == 0, "identical logs " + same);
      // Two groups, B better by 1 in each: every resample differs by exactly 1.
      var worse = List.of(row("a", false, true, 0, Inline.NONE, 0), row("b", false, true, 0, Inline.NONE, 0));
      var better = List.of(row("a", false, true, 1, Inline.NONE, 0), row("b", false, true, 1, Inline.NONE, 0));
      var delta = EvalMetrics.compare(EvalMetrics.MRR, worse, better, 1);
      check(delta.low() == 1 && delta.high() == 1, "paired " + delta);

      var edit = new Recommendation("i", "ount > 10", 0, Recommendation.Type.SEQUENCE, "", Set.of(),
         Recommendation.Verification.VERIFIED, Recommendation.Freshness.CURRENT, Recommendation.Signals.NONE, null);
      check(EvalHarness.matches(edit, "am", "amount>10 AND x", "amount"), "equivalent edit");
      check(!EvalHarness.matches(edit, "am", "amount > 100", "amount"), "stops inside a number");
      check(!EvalHarness.matches(edit, "am", "amounts", "amounts"), "another name");

      var train = EvalHarness.load("train");
      var dev = EvalHarness.load("dev");
      var names = new java.util.HashSet<String>();
      train.forEach(g -> names.add(g.name()));
      dev.forEach(g -> names.add(g.name()));
      check(names.size() == train.size() + dev.size() && names.size() >= 30, "independent groups " + names.size());

      var production = EvalHarness.replay(dev, EvalHarness.Variant.PRODUCTION);
      UnaryOperator<List<Recommendation>> reverse = ranked -> ranked.reversed();
      var reversed = EvalHarness.replay(dev, new EvalHarness.Variant(Set.of(), reverse));
      for (var metric : List.of(EvalMetrics.MRR, EvalMetrics.R1)) {
         var drop = EvalMetrics.compare(metric, production, reversed, 152);
         System.out.println("reversed " + metric.name() + " " + drop);
         check(drop.high() < 0, "reversed order not detected: " + metric.name());
      }
      near(EvalMetrics.RECALL.of(reversed), EvalMetrics.RECALL.of(production));
      var unnamed = EvalHarness.replay(dev, new EvalHarness.Variant(Set.of("names"), UnaryOperator.identity()));
      var lost = EvalMetrics.compare(EvalMetrics.RECALL, production, unnamed, 152);
      System.out.println("without names " + lost);
      check(lost.high() < 0, "removed source not detected");
      auditPrintsNoFixtureText();
      System.out.println("EvaluationTest passed");
   }

   /** The auditor run must not echo any fixture text, file name or path, on success or failure. */
   private static void auditPrintsNoFixtureText() throws Exception {
      String canary = "zzcanary";
      var root = java.nio.file.Files.createTempDirectory(canary);
      var good = java.nio.file.Files.createDirectory(root.resolve("good"));
      java.nio.file.Files.writeString(good.resolve(canary + ".sql"), "== " + canary + "_group\ntable " + canary + "_s." + canary
         + "_t " + canary + "_a " + canary + "_b\nSELECT " + canary + "_a FROM " + canary + "_s." + canary + "_t WHERE " + canary
         + "_b = '" + canary + "'\n;\n?ONE_OF " + canary + "_a SELECT " + canary + "\n");
      var bad = java.nio.file.Files.createDirectory(root.resolve("bad"));
      java.nio.file.Files.writeString(bad.resolve(canary + ".sql"), "table " + canary + ".t " + canary + "\n");
      var ok = audit(good.toString());
      check(ok.startsWith("0\n") && ok.contains("fixture manifest sha256") && ok.contains("candRecall"), "audit run " + ok);
      var broken = audit(bad.toString());
      var missing = audit(root.resolve(canary + "-missing").toString());
      var inside = audit("tests/eval");
      check(broken.startsWith("1\n") && missing.startsWith("1\n"), "audit failures " + broken + missing);
      check(inside.startsWith("1\n") && inside.contains("inside the repository"), "in-repo fixture accepted " + inside);
      for (var out : List.of(ok, broken, missing)) check(!out.toLowerCase().contains(canary), "fixture text printed: " + out);
      try (var files = java.nio.file.Files.walk(root)) {
         files.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
      }
   }

   /** Exit code, a newline, then standard output and error together. */
   private static String audit(String directory) throws Exception {
      var process = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp", System.getProperty("java.class.path"),
         CorpusEval.class.getName(), "audit", directory).redirectErrorStream(true).start();
      var out = new String(process.getInputStream().readAllBytes());
      return process.waitFor() + "\n" + out;
   }

   private static void near(double actual, double expected) {
      check(Math.abs(actual - expected) < 1e-9, "expected " + expected + " got " + actual);
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
