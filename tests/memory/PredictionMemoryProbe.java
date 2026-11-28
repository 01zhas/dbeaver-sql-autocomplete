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
      long total = 0;
      long allocatedBytes = 0;
      long maxObservedHeap = 0;
      int retained;
      HistoryIndex.Stats indexStats;
      int graphVertices = 0, graphEdges = 0;
      int maxCacheEntries = 0, maxPending = 0, maxQueued = 0;
      long journalBytes, totalAllocated;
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
               "q-" + i, "SELECT * FROM " + table, 1_800_000_000_000L + i, HistoryIndex.ObservationType.EXECUTION));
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
         for (var entry : restored) history.observe(entry, false);
         indexStats = history.stats();
         if (indexStats.observations() != retained || indexStats.exactStatements() != retained)
            throw new AssertionError("Restored index must match bounded journal");
         var workload = new PredictionWorkload(history, profile.observations, profile.catalog, false);
         var graphs = new SchemaGraph();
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
            batch++;
            var cacheStats = cache.stats();
            maxCacheEntries = Math.max(maxCacheEntries, cacheStats.entries());
            maxPending = Math.max(maxPending, cacheStats.pending());
            maxQueued = Math.max(maxQueued, cacheStats.queued());
            if (cacheStats.entries() > 128 || cacheStats.pending() > 7 || cacheStats.queued() > 6)
               throw new AssertionError("Metadata cache bounds exceeded");
            for (int i = 0; i < profile.contexts; i++) {
               long before = threads.getCurrentThreadAllocatedBytes();
               String suggestion = workload.suggest(i % 2 == 0, i % 3 == 0);
               allocatedBytes += threads.getCurrentThreadAllocatedBytes() - before;
               if (!suggestion.isEmpty()) useful++;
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
      String status = useful >= total * 0.8 ? "PASS" : "FAIL";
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
           "errors": 0,
           "allThreadAllocationBytesPerSecond": %.3f,
           "heapBeforeWorkloadBytes": %d,
           "postGcHeapSamplesBytes": %s,
           "retainedPluginHeapBytes": null,
           "peakObservedPostGcHeapBytes": %d,
           "peakObservedThreads": %d,
           "gcPausesInRecording": %d,
           "gcPauseP95Ms": %.3f,
           "gcPauseP99Ms": %.3f,
           "maxGcPauseInRecordingMs": %.3f
         }
         """, status, profile, durationSeconds, elapsed / 1e9, profile.observations, retained, profile.catalog,
         profile.contexts, total, useful, (double) allocatedBytes / total, journalBytes,
         indexStats.observations(), indexStats.tokens(), indexStats.ngramRows(), indexStats.exactStatements(),
         indexStats.templateStatements(), graphVertices, graphEdges, maxCacheEntries, maxPending, maxQueued,
         (double) useful / total, totalAllocated / (elapsed / 1e9), heapBefore, heapSamples,
         maxObservedHeap, peakThreads, pauses.size(), percentile(pauses, .95), percentile(pauses, .99), percentile(pauses, 1));
      Files.writeString(output.resolve("headless-" + name + "-memory.json"), json);
      if (!status.equals("PASS")) throw new AssertionError("Useful predictions: " + useful + "/" + total);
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
