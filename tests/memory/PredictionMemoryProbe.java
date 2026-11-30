package dev.sqlghost;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import jdk.jfr.Configuration;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;

/** Headless JVM diagnostics. SWT editor ownership and retained heap require an installed host. */
public final class PredictionMemoryProbe {
   private enum Profile {
      SMALL(1_000, 1_000, 1), MEDIUM(10_000, 10_000, 5), LARGE(100_000, 100_000, 20);

      final int observations;
      final int catalog;
      final int contexts;

      Profile(int observations, int catalog, int contexts) {
         this.observations = observations;
         this.catalog = catalog;
         this.contexts = contexts;
      }
   }

   public static void main(String[] args) throws Exception {
      boolean continuous = "1".equals(System.getenv("SQL_GHOST_CONTINUOUS_INGEST"));
      String replaySchema = continuous ? "main" : null;
      Profile profile = Profile.valueOf(args[0]);
      long durationSeconds = Long.parseLong(args[1]);
      if (durationSeconds <= 0) throw new IllegalArgumentException("Duration must be positive");
      Path output = Path.of(args[2]);
      Files.createDirectories(output);
      String name = profile.name().toLowerCase(Locale.ROOT);
      Path flight = output.resolve("headless-" + name + ".jfr");
      Path journalPath = Files.createTempFile("sqlghost-memory-observations-", ".tsv");
      long heapBefore = heapAfterCooldown();
      var threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
      threads.setThreadAllocatedMemoryEnabled(true);
      int peakThreads = threads.getThreadCount();
      long useful = 0;
      long exact = 0, exactUseful = 0, statistical = 0, statisticalUseful = 0;
      boolean exactAfterDrain = false, statisticalAfterDrain = false;
      long total = 0;
      long allocatedBytes = 0;
      long maxObservedHeap = 0;
      int retained;
      HistoryIndex.Stats indexStats;
      int graphVertices = 0, graphEdges = 0;
      int maxCacheEntries = 0, maxPending = 0, maxQueued = 0;
      long journalBytes, totalAllocated;
      int peakFeedbackQueue = 0;
      long submitted = 0;
      long executions = 0;
      long refusals = 0;
      var heapSamples = new ArrayList<Long>();
      long started;
      long elapsed;
      try (var recording = new Recording(Configuration.getConfiguration("profile"));
            var cache = new CompletionCache<Integer>(128, 6, System::nanoTime)) {
         recording.setToDisk(true);
         recording.setMaxSize(32L * 1024 * 1024);
         recording.enable("jdk.GCPhasePause");
         recording.start();
         var journal = new PredictionHistoryFile(journalPath);
         for (int i = 0; i < profile.observations; i++) {
            String table = i == profile.observations - profile.contexts ? "qa_invoice_summary" : "catalog_" + i;
            journal.remember(new PredictionHistoryFile.Entry("qa-" + i % profile.contexts, "sqlite",
               "q-" + i, "SELECT * FROM " + table, 1_800_000_000_000L + i, HistoryIndex.ObservationType.EXECUTION,
               null, replaySchema));
         }
         journal.write();
         journalBytes = Files.size(journalPath);
         var restored = new PredictionHistoryFile(journalPath).read();
         retained = restored.size();
         int expected = Math.min(profile.observations, 10_000);
         if (retained != expected || !restored.getFirst().id().equals("q-" + (profile.observations - expected))
               || !restored.getLast().id().equals("q-" + (profile.observations - 1))) {
            throw new AssertionError("Journal did not preserve the newest " + expected + " observations");
         }
         var history = new HistoryIndex();
         var graphs = new SchemaGraph();
         var feedback = new FeedbackCollector(history, graphs);
         var failures = new java.util.concurrent.ConcurrentLinkedQueue<Exception>();
         if (continuous) {
            feedback.open(journalPath, failures::add);
            feedback.barrier().get(30, TimeUnit.SECONDS);
         } else for (var entry : restored) history.observe(entry, false);
         indexStats = history.stats();
         if (indexStats.observations() != retained || indexStats.exactStatements() != retained)
            throw new AssertionError("Restored index must match bounded journal");
         var workload = new PredictionWorkload(history, profile.observations, profile.catalog, false, replaySchema);
         for (int i = 0; i < profile.contexts; i++) {
            String connection = "qa-" + i;
            graphs.foreignKey(connection, "items", "catalog");
            var graph = graphs.snapshotGraph(connection);
            graphVertices += graph.vertexSet().size();
            graphEdges += graph.edgeSet().size();
         }
         // Warm the parser and index lookups before allocating per-operation measurements.
         for (int i = 0; i < 100; i++) workload.suggest(false, false);
         started = System.nanoTime();
         long duration = TimeUnit.SECONDS.toNanos(durationSeconds);
         long nextHeapSample = started;
         long allocationStart = threads.getTotalThreadAllocatedBytes();
         int batch = 0;
         do {
            for (int i = 0; i < profile.contexts; i++) {
               cache.request((batch * profile.contexts + i) % 256, () -> List.of("catalog"), () -> {});
            }
            if (continuous && feedback.stats().queued() < 64) {
               for (int i = 0; i < 4; i++) {
                  String connection = "qa-" + (batch * 4 + i) % profile.contexts;
                  String editor = "editor-" + (batch * 4 + i) % profile.contexts;
                  String table = i == 0 && connection.equals("qa-0") ? "qa_invoice_summary" : "live_table_" + (batch * 4 + i);
                  String sql = "SELECT * FROM " + table;
                  graphs.verifyTables(connection, "main", List.of(table, "catalog"));
                  if (batch % 32 == 0) graphs.foreignKey(connection, "main." + table, "main.catalog");
                  if (i == 1) {
                     if (feedback.confirmed(editor, connection, "sqlite", "main", sql, HistoryIndex.ObservationType.ACCEPTANCE)) submitted++;
                     else refusals++;
                  }
                  var type = i == 3 ? HistoryIndex.ObservationType.MANUAL_INPUT : HistoryIndex.ObservationType.EXECUTION;
                  if (feedback.confirmed(editor, connection, "sqlite", "main", sql, type)) {
                     submitted++;
                     executions++;
                  } else refusals++;
                  if (i == 3) feedback.finish(editor);
                  if (i == 2 && batch % 512 == 0) {
                     cache.invalidate(key -> key % profile.contexts == 2 % profile.contexts);
                     graphs.clear(connection);
                  }
                  if (i == 2 && profile.contexts > 1 && batch % 2048 == 0 && !feedback.clear(connection))
                     throw new AssertionError("Clear history did not enter the queue");
               }
            }
            peakFeedbackQueue = Math.max(peakFeedbackQueue, feedback.stats().queued());
            batch++;
            var cacheStats = cache.stats();
            maxCacheEntries = Math.max(maxCacheEntries, cacheStats.entries());
            maxPending = Math.max(maxPending, cacheStats.pending());
            maxQueued = Math.max(maxQueued, cacheStats.queued());
            if (cacheStats.entries() > 128 || cacheStats.pending() > 7 || cacheStats.queued() > 6)
               throw new AssertionError("Metadata cache bounds exceeded");
            for (int i = 0; i < profile.contexts; i++) {
               long before = threads.getCurrentThreadAllocatedBytes();
               boolean replay = i % 2 == 0;
               String suggestion = workload.suggest(replay, i % 3 == 0);
               allocatedBytes += threads.getCurrentThreadAllocatedBytes() - before;
               if (replay) exact++;
               else statistical++;
               if (!suggestion.isEmpty()) {
                  useful++;
                  if (replay) exactUseful++;
                  else statisticalUseful++;
               }
               total++;
            }
            if (System.nanoTime() >= nextHeapSample) {
               peakThreads = Math.max(peakThreads, threads.getThreadCount());
               long sampledHeap = heapAfterCooldown();
               heapSamples.add(sampledHeap);
               maxObservedHeap = Math.max(maxObservedHeap, sampledHeap);
               nextHeapSample = System.nanoTime() + Duration.ofMinutes(1).toNanos();
            }
            Thread.sleep(40);
         } while (System.nanoTime() - started < duration);
         elapsed = System.nanoTime() - started;
         totalAllocated = threads.getTotalThreadAllocatedBytes() - allocationStart;
         if (continuous) {
            feedback.flush().get(60, TimeUnit.SECONDS);
            feedback.close();
            if (!feedback.awaitClosed(60, TimeUnit.SECONDS)) throw new AssertionError("Feedback worker did not stop");
            if (!failures.isEmpty()) throw new AssertionError("Feedback worker failures", failures.peek());
            if (refusals != 0 || feedback.stats().rejected() != 0) throw new AssertionError("Unexpected event refusal");
            var finalEntries = new PredictionHistoryFile(journalPath).read();
            retained = finalEntries.size();
            indexStats = history.stats();
            journalBytes = Files.size(journalPath);
            if (indexStats.observations() != retained || retained > RankingConfig.MAX_HISTORY_STATEMENTS)
               throw new AssertionError("Index and bounded journal diverged");
            if (executions > 0 && finalEntries.stream().noneMatch(entry -> entry.sql().contains("live_table_")))
               throw new AssertionError("Live feedback was not published");
            graphVertices = graphEdges = 0;
            for (int i = 0; i < profile.contexts; i++) {
               var graph = graphs.snapshotGraph("qa-" + i);
               graphVertices += graph.vertexSet().size();
               graphEdges += graph.edgeSet().size();
            }
         } else feedback.close();
         exactAfterDrain = !workload.suggest(true, false, Long.MAX_VALUE).isEmpty();
         statisticalAfterDrain = !workload.suggest(false, false, Long.MAX_VALUE).isEmpty();
         long finalHeap = heapAfterCooldown();
         heapSamples.add(finalHeap);
         maxObservedHeap = Math.max(maxObservedHeap, finalHeap);
         if ("1".equals(System.getenv("SQL_GHOST_HEAP_DUMP"))) {
            Path dump = output.resolve("headless-" + name + ".hprof").toAbsolutePath();
            var command = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "jcmd").toString(),
               Long.toString(ProcessHandle.current().pid()), "GC.heap_dump", dump.toString()).inheritIO().start();
            if (!command.waitFor(120, TimeUnit.SECONDS)) {
               command.destroyForcibly();
               throw new IllegalStateException("jcmd heap dump timed out for " + profile);
            }
            if (command.exitValue() != 0) throw new IllegalStateException("jcmd heap dump failed for " + profile);
         }
         java.lang.ref.Reference.reachabilityFence(workload);
         java.lang.ref.Reference.reachabilityFence(graphs);
         java.lang.ref.Reference.reachabilityFence(journal);
         recording.stop();
         recording.dump(flight);
      } finally {
         Files.deleteIfExists(journalPath);
      }
      var pauses = new ArrayList<Double>();
      try (var events = new RecordingFile(flight)) {
         while (events.hasMoreEvents()) {
            var event = events.readEvent();
            if (event.getEventType().getName().equals("jdk.GCPhasePause")) {
               pauses.add(event.getDuration().toNanos() / 1e6);
            }
         }
      }
      pauses.sort(Double::compare);
      boolean passed = useful >= total * 0.8 && (!continuous || exactAfterDrain && statisticalAfterDrain);
      String status = passed ? "PASS" : "FAIL";
      String json = String.format(Locale.ROOT, """
         {
           "scope": "headless JVM diagnostic",
           "diagnosticStatus": "%s",
           "releaseStatus": "BLOCKED",
           "releaseBlocker": "Needs installed SWT host, editor lifecycle, task queue and retained-heap measurements",
           "profile": "%s",
           "requestedSeconds": %d,
           "elapsedSeconds": %.3f,
           "observationsReceived": %d,
           "continuousIngest": %s,
           "feedbackEventsSubmitted": %d,
           "executionOrManualEventsSubmitted": %d,
           "peakFeedbackQueue": %d,
           "journalEntriesRetained": %d,
           "metadataObjects": %d,
           "consecutiveRequestsPerBatch": %d,
           "measuredPredictions": %d,
           "usefulPredictions": %d,
           "perPredictionAllocatedBytes": %.3f,
           "journalBytes": %d,
           "indexedObservations": %d,
           "indexedTokens": %d,
           "ngramRows": %d,
           "exactStatements": %d,
           "templateStatements": %d,
           "graphVertices": %d,
           "graphEdges": %d,
           "peakMetadataCacheEntries": %d,
           "peakPendingMetadataLoads": %d,
           "peakQueuedMetadataTasks": %d,
           "usefulResponseRate": %.9f,
           "exactUsefulResponseRate": %.9f,
           "statisticalUsefulResponseRate": %.9f,
           "exactUsefulAfterDrainWithoutDeadline": %s,
           "statisticalUsefulAfterDrainWithoutDeadline": %s,
           "errors": 0,
           "allThreadAllocationBytesPerSecond": %.3f,
           "heapBeforeWorkloadBytes": %d,
           "postGcHeapSamplesBytes": %s,
           "retainedPluginHeapBytes": null,
           "peakObservedPostGcHeapBytes": %d,
           "peakObservedThreads": %d,
           "gcPausesInRecording": %d,
           "gcPauseP50Ms": %.3f,
           "gcPauseP95Ms": %.3f,
           "gcPauseP99Ms": %.3f,
           "maxGcPauseInRecordingMs": %.3f
         }
         """, status, profile, durationSeconds, elapsed / 1e9, profile.observations, continuous, submitted, executions, peakFeedbackQueue, retained, profile.catalog,
         profile.contexts, total, useful, (double) allocatedBytes / total, journalBytes,
         indexStats.observations(), indexStats.tokens(), indexStats.ngramRows(), indexStats.exactStatements(),
         indexStats.templateStatements(), graphVertices, graphEdges, maxCacheEntries, maxPending, maxQueued,
         (double) useful / total, (double) exactUseful / exact, (double) statisticalUseful / statistical,
         exactAfterDrain, statisticalAfterDrain, totalAllocated / (elapsed / 1e9), heapBefore, heapSamples,
         maxObservedHeap, peakThreads, pauses.size(), percentile(pauses, .50), percentile(pauses, .95), percentile(pauses, .99), percentile(pauses, 1));
      Files.writeString(output.resolve("headless-" + name + "-memory.json"), json);
      if (!passed)
         throw new AssertionError("Useful predictions: " + useful + "/" + total
            + ", exact after drain: " + exactAfterDrain + ", statistical after drain: " + statisticalAfterDrain);
   }

   private static double percentile(List<Double> sorted, double fraction) {
      return sorted.isEmpty() ? 0 : sorted.get((int) Math.ceil(fraction * sorted.size()) - 1);
   }

   private static long heapAfterCooldown() throws InterruptedException {
      System.gc();
      Thread.sleep(100);
      return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
   }
}
