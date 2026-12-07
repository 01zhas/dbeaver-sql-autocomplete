package dev.sqlghost;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.TypedRegion;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;

/**
 * 4.0 measurement: completion context and prediction cost as one console document grows. Follows the production path
 * (editor window, statement, analysis, PredictionPipeline) with warm synthetic metadata. DBeaver's own partitioner,
 * semantic model, JDBC and painting are not included. Allocation bounds are asserted; timings are only reported.
 */
public class DocumentGrowthTest {
   private static final int[] LINES = {100, 1000, 5000, 10000, 50000};
   private static final int WARMUP = 1000, SAMPLES = 2000;
   private static final List<String> COLUMNS = List.of("customer_id", "amount", "status", "created_at", "region");
   private static final String BLOCK = """
      SELECT o.customer_id,
             sum(o.amount) AS total
      FROM sales.orders o
      WHERE o.status = 'paid'
        AND o.region = 'north'
      GROUP BY o.customer_id
      ORDER BY total DESC;

      """;
   private static final String ACTIVE = "SELECT o.customer_id,\n       sum(o.amount) AS total\nFROM sales.orders o\nWHERE o.sta";
   private static final com.sun.management.ThreadMXBean THREADS =
      (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();

   private static final class Step {
      final long[] nanos = new long[SAMPLES], bytes = new long[SAMPLES];
      int count;
   }

   private static final Map<String, Step> steps = new LinkedHashMap<>();
   private static boolean recording;
   private static long began, allocated;

   private static void start() {
      allocated = THREADS.getCurrentThreadAllocatedBytes();
      began = System.nanoTime();
   }

   private static void stop(String name) {
      record(name, System.nanoTime() - began, THREADS.getCurrentThreadAllocatedBytes() - allocated);
   }

   private static void record(String name, long nanos, long bytes) {
      if (!recording) return;
      var step = steps.computeIfAbsent(name, ignored -> new Step());
      step.nanos[step.count] = nanos;
      step.bytes[step.count++] = bytes;
   }

   public static void main(String[] args) throws Exception {
      var index = new HistoryIndex();
      String executed = BLOCK.substring(0, BLOCK.indexOf(';'));
      for (int i = 0; i < 5; i++)
         index.observe("db", "mysql", "run-" + i, executed, 1_800_000_000_000L + i, HistoryIndex.ObservationType.EXECUTION);
      var engine = new PredictionEngine(index);
      Map<Integer, Long> medianBytes = new LinkedHashMap<>();
      for (int i = 0; i < 20 * WARMUP; i++) complete(new Document(ACTIVE), ACTIVE.length(), engine);
      for (int lines : LINES) {
         String filler = BLOCK.repeat(lines / (int) BLOCK.lines().count() + 1);
         filler = String.join("\n", Arrays.asList(filler.split("\n", -1)).subList(0, lines - (int) ACTIVE.lines().count() - 1));
         var document = new Document(filler + ";\n\n" + ACTIVE);
         check(document.getNumberOfLines() == lines, "lines " + document.getNumberOfLines());
         for (boolean middle : new boolean[]{false, true}) {
            // The caret ends the document, or sits in the same statement placed in the middle of it.
            var target = document;
            int caret = document.getLength();
            if (middle) {
               int at = filler.indexOf(";\n\n", filler.length() / 2) + 3;
               if (at < 3) at = filler.length() + 3;
               target = new Document(document.get(0, at) + ACTIVE + "\n\n" + document.get(at, document.getLength() - at));
               caret = at + ACTIVE.length();
            }
            steps.clear();
            recording = false;
            for (int i = 0; i < WARMUP; i++) complete(target, caret, engine);
            recording = true;
            for (int i = 0; i < SAMPLES; i++) {
               long bytes = THREADS.getCurrentThreadAllocatedBytes(), nanos = System.nanoTime();
               complete(target, caret, engine);
               record("total (incl. step timers)", System.nanoTime() - nanos, THREADS.getCurrentThreadAllocatedBytes() - bytes);
            }
            report(lines, target.getLength(), middle ? "middle" : "end");
            if (!middle) medianBytes.put(lines, median(steps.get("total (incl. step timers)").bytes));
         }
         // Full-document work that exists in production outside the per-keystroke path.
         steps.clear();
         recording = true;
         for (int i = 0; i < 200; i++) {
            // An unedited Document returns its original string; an edit makes get() copy, as in a live editor.
            document.replace(0, 1, "S");
            start();
            String copy = document.get();
            stop("full document copy (PostgresPartitions.java:50, GhostTextAddIn.java:1431)");
            check(copy.length() == document.getLength(), "copy");
            String edited = copy.substring(0, copy.length() - 1) + "x";
            start();
            boolean same = document.get().equals(edited);
            stop("one undo-loop iteration (GhostTextAddIn.java:1492)");
            check(!same, "compare");
         }
         report(lines, document.getLength(), "full-document");
      }
      long small = medianBytes.get(1000), large = medianBytes.get(50000);
      check(large < small * 3 / 2, "per-completion allocation grows with the document: " + small + " -> " + large);
      System.out.println("Document growth: per-completion allocation is bounded by the editor window");
   }

   private static void complete(IDocument document, int caret, PredictionEngine engine) throws Exception {
      start();
      int from = Math.max(0, caret - SqlCompletionContext.WINDOW);
      String window = document.get(from, Math.min(document.getLength(), caret + SqlCompletionContext.WINDOW) - from);
      int safeAfter = 0;
      if (from > 0) {
         var guarded = WindowPartition.protect(window, caret - from, from,
            new TypedRegion(from, 1, IDocument.DEFAULT_CONTENT_TYPE));
         window = guarded.text();
         safeAfter = guarded.safeAfter();
      }
      stop("1 window");
      start();
      var statement = PredictionPipeline.statement(window, caret - from, from == 0, safeAfter, BasicSQLDialect.INSTANCE);
      stop("2 statement boundaries");
      start();
      var analysis = SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), false);
      stop("3 analysis");
      start();
      var response = PredictionPipeline.predict(new PredictionPipeline.Request("db", "mysql", null, null, statement.sql(),
         statement.cursor(), statement.completeStart(), "0", analysis, COLUMNS, true, null, List.of(),
         new DatabaseCapabilities.Snapshot("", "", "", List.of(), List.of(), true),
         other -> new MetadataSuggestions.Result(List.of(), other.tableSearch() ? List.of("orders") : COLUMNS, null, true),
         SchemaGraph.asGraph(Map.of()), engine, null, System.nanoTime() + 1_000_000_000L, false, 1_800_000_000_010L, 0, 0, 0));
      stop("4 prediction pipeline");
      check(response.result().insertionText().startsWith("tus"), "unexpected: " + response.result().insertionText());
   }

   private static long median(long[] values) {
      long[] sorted = values.clone();
      Arrays.sort(sorted);
      return sorted[sorted.length / 2];
   }

   private static void report(int lines, int characters, String caret) {
      for (var entry : steps.entrySet()) {
         var step = entry.getValue();
         long[] times = Arrays.copyOf(step.nanos, step.count);
         Arrays.sort(times);
         System.out.printf(Locale.ROOT, "lines=%d chars=%d caret=%s | %s | n=%d p50=%.3fms p95=%.3fms p99=%.3fms alloc-p50=%.1fKB%n",
            lines, characters, caret, entry.getKey(), step.count, times[step.count / 2] / 1e6,
            times[(int) Math.ceil(step.count * .95) - 1] / 1e6, times[(int) Math.ceil(step.count * .99) - 1] / 1e6,
            median(Arrays.copyOf(step.bytes, step.count)) / 1024.0);
      }
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }
}
