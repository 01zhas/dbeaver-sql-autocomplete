package dev.sqlghost;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import dev.sqlghost.EvalMetrics.Metric;
import dev.sqlghost.EvalMetrics.Row;

/**
 * Replays a directory of fixtures in the tests/eval format and prints aggregates only (#152).
 * {@code corpus DIR [log.tsv]} for the public corpora made by tests/eval/corpora.py;
 * {@code audit DIR} for the owner's fixtures (qa/4.0/AUDITOR.md): outside the repository, nothing of them printed.
 */
public final class CorpusEval {
   private static final int[] STATES = {0, 1, 2, 5, 10};

   private static Metric generated(String name, Metric of) {
      return new Metric(name, row -> !row.abstain() && row.generated(), of.value());
   }

   /** "g:" is ranking quality given that the expected edit was generated. */
   private static final List<Metric> METRICS = List.of(EvalMetrics.RECALL,
      generated("g:r@1", EvalMetrics.R1), generated("g:r@5", EvalMetrics.R5), generated("g:MRR", EvalMetrics.MRR),
      EvalMetrics.R1, EvalMetrics.R5, EvalMetrics.MRR,
      EvalMetrics.INLINE_CORRECT, EvalMetrics.INLINE_WRONG, EvalMetrics.ABSTAINED, EvalMetrics.SAVED);

   public static void main(String[] args) {
      if (args.length < 2 || !args[0].equals("corpus") && !args[0].equals("audit"))
         throw new IllegalArgumentException("corpus DIR [log.tsv] | audit DIR");
      boolean audit = args[0].equals("audit");
      var out = System.out;
      if (audit) {
         // Production code, DBeaver logging and stack traces must not reach the console.
         var nothing = new PrintStream(java.io.OutputStream.nullOutputStream());
         System.setOut(nothing);
         System.setErr(nothing);
         Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {});
      }
      int exit = 0;
      String stage = "directory";
      try {
         Path directory = Path.of(args[1]).toRealPath();
         if (audit && insideRepository(directory)) {
            out.println("AUDIT REFUSED: the fixture directory is inside the repository");
            exit = 1;
         } else {
            stage = "load";
            List<Path> files;
            try (var walk = Files.walk(directory)) {
               files = walk.filter(f -> Files.isRegularFile(f) && f.toString().endsWith(".sql")).sorted().toList();
            }
            var groups = new ArrayList<EvalHarness.Group>();
            var manifest = MessageDigest.getInstance("SHA-256");
            for (var file : files) {
               manifest.update((sha256(file) + "  " + directory.relativize(file) + "\n").getBytes(StandardCharsets.UTF_8));
               groups.addAll(EvalHarness.load(file));
            }
            long statements = 0, characters = 0, probes = 0;
            for (var group : groups) for (var step : group.steps()) {
               if (step instanceof String sql) {
                  statements++;
                  characters += sql.length();
               } else probes++;
            }
            if (statements + probes == 0) throw new IllegalStateException();
            stage = "replay";
            var nanos = new ArrayList<Long>();
            EvalHarness.timing = nanos::add;
            var rows = EvalHarness.replay(groups, EvalHarness.Variant.PRODUCTION, STATES);
            stage = "report";
            out.println("candidate sha256 " + sha256(Path.of(Recommendation.class.getProtectionDomain().getCodeSource()
               .getLocation().toURI())));
            out.println("fixture manifest sha256 " + HexFormat.of().formatHex(manifest.digest()));
            out.println("files " + files.size() + ", groups " + groups.size() + ", statements " + statements + ", probes " + probes);
            out.print(table(rows, characters));
            Collections.sort(nanos);
            out.printf(Locale.ROOT, "engine latency ms (headless; excludes UI and JDBC; n=%d) P50=%.2f P95=%.2f P99=%.2f%n",
               nanos.size(), percentile(nanos, .50), percentile(nanos, .95), percentile(nanos, .99));
            out.println("JDBC requests: NOT MEASURED (headless, synthetic metadata)");
            if (!audit && args.length > 2) EvalMetrics.write(Path.of(args[2]), rows);
         }
      } catch (Throwable error) {
         exit = 1;
         // The class name only: messages and traces can quote the fixture.
         out.println((audit ? "AUDIT" : "RUN") + " FAILED at " + stage + ": " + error.getClass().getSimpleName());
         if (!audit) error.printStackTrace();
      }
      System.exit(exit);
   }

   /** This checkout, or any other checkout of this project. */
   private static boolean insideRepository(Path directory) throws java.io.IOException {
      if (directory.startsWith(Path.of("").toRealPath())) return true;
      for (var parent = directory; parent != null; parent = parent.getParent())
         if (Files.exists(parent.resolve(".git")) && Files.exists(parent.resolve("test.sh"))) return true;
      return false;
   }

   /** Of a file; of nothing when the candidate is a class directory. */
   private static String sha256(Path file) throws Exception {
      if (Files.isDirectory(file)) return "(class directory)";
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
   }

   private static double percentile(List<Long> sorted, double p) {
      return sorted.get(Math.max(0, (int) Math.ceil(sorted.size() * p) - 1)) / 1e6;
   }

   /** By executions of the statement so far, then by clause for never-executed statements. */
   private static String table(List<Row> rows, long characters) {
      var out = new StringBuilder(String.format("%-14s %7s", "slice", "n"));
      for (var metric : METRICS) out.append(String.format(" %11s", metric.name()));
      out.append(String.format(" %11s%n", "keysSaved%"));
      for (int state : STATES) line(out, "executions=" + state, rows.stream().filter(r -> r.state() == state).toList(), characters);
      var cold = rows.stream().filter(r -> r.state() == 0).toList();
      for (String clause : cold.stream().map(Row::clause).distinct().sorted().toList())
         line(out, "0:" + clause, cold.stream().filter(r -> r.clause().equals(clause)).toList(), 0);
      return out.toString();
   }

   private static void line(StringBuilder out, String name, List<Row> rows, long characters) {
      out.append(String.format("%-14s %7d", name, rows.size()));
      for (var metric : METRICS) out.append(metric.sums(rows)[1] == 0 ? String.format(" %11s", "-")
         : String.format(Locale.ROOT, " %11.3f", metric.of(rows)));
      out.append(characters == 0 ? String.format(" %11s", "-")
         : String.format(Locale.ROOT, " %11.2f", 100.0 * rows.stream().mapToLong(Row::saved).sum() / characters)).append('\n');
   }
}
