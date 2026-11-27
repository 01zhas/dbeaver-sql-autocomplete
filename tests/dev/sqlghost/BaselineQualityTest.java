package dev.sqlghost;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Chronological, synthetic replay. The first block trains; the second block is held out. */
public class BaselineQualityTest {
   static final List<String> TRAIN = List.of(
      "SELECT * FROM Album a WHERE a.Title IS NULL",
      "SELECT * FROM Album a WHERE a.Title IS NULL",
      "SELECT * FROM Album a WHERE a.Title IS NOT NULL",
      "SELECT * FROM artist ar WHERE ar.Name IS NULL",
      "SELECT * FROM Album a WHERE a.Title IS NULL");
   private record Example(String prefix, String expected, boolean allow) {}
   private static final List<Example> HOLDOUT = List.of(
      new Example("S", "ELECT", true),
      new Example("SELECT", " * FROM ", true),
      new Example("SELECT *", " FROM ", true),
      new Example("SELECT * FROM Album a WHERE", " a.", true),
      new Example("SELECT * FROM Album a WHERE a.Title IS ", "NULL", true),
      new Example("SELECT * FROM artist ar WHERE ar.Name IS ", "NULL", true),
      new Example("SELECT * FROM Album a WHERE wrong.", "", false),
      new Example("SELECT * FROM Album a -- S", "", false),
      new Example("SELECT * FROM Album a WHERE a.Title = 'S", "", false),
      new Example(" ", "", false));
   private static final class Baseline {
      final SqlHistory history = new SqlHistory();
      Baseline() { TRAIN.forEach(sql -> history.remember("sample", sql)); }
      String predict(String prefix) {
         var context = SqlCompletionContext.analyze(prefix, prefix.length(), false);
         var opening = SqlSyntax.openingChoices(context == null ? null : context.syntax(), prefix, false,
            List.of("SHOW"), history.statementStarts("sample"));
         if (opening != null) return opening.isEmpty() ? "" : opening.getFirst().suffix();
         if (context == null || context.syntax() == null && context.target() == null) return "";
         var aliases = CompletionChoices.predicateAliases(context);
         if (!aliases.isEmpty()) return aliases.getFirst().suffix();
         var matches = history.recentContinuations("sample", SqlCompletionContext.statementPrefix(prefix, true));
         return matches.isEmpty() ? "" : matches.getFirst().suffix();
      }
   }
   public static void main(String[] args) {
      var baseline = new Baseline();
      report("1.6.3 baseline (synthetic, headless)", baseline::predict);
   }
   static void report(String name, java.util.function.Function<String, String> predict) {
      for (int i = 0; i < 100; i++) for (Example e : HOLDOUT) predict.apply(e.prefix());
      long[] times = new long[100 * HOLDOUT.size()];
      int offered = 0, correct = 0, invalid = 0, saved = 0, eligible = 0;
      for (int i = 0; i < times.length; i++) {
         var e = HOLDOUT.get(i % HOLDOUT.size());
         long start = System.nanoTime();
         String suffix = predict.apply(e.prefix());
         times[i] = System.nanoTime() - start;
         if (i >= HOLDOUT.size()) continue;
         if (suffix.isEmpty()) continue;
         offered++;
         if (!e.allow()) invalid++;
         if (e.allow() && e.expected().startsWith(suffix)) {
            correct++;
            saved += Math.max(0, suffix.length() - 1);
         }
      }
      for (Example e : HOLDOUT) if (e.allow()) eligible += e.expected().length();
      Arrays.sort(times);
      System.out.printf(java.util.Locale.ROOT,
         "%s: Top-1=%d/%d offered, coverage=%d/%d, invalid=%d/%d offered, keystrokes saved=%d/%d, p95=%.3f ms p99=%.3f ms%n",
         name, correct, offered, offered, HOLDOUT.size(), invalid, offered, saved, eligible,
         times[(int)(times.length * .95)-1]/1e6, times[(int)(times.length * .99)-1]/1e6);
   }
}
