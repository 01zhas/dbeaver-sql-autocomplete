package dev.sqlghost;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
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
      long started;
      long elapsed;
      try (var recording = new Recording(Configuration.getConfiguration("profile"))) {
         recording.setToDisk(true);
         recording.setMaxSize(32L * 1024 * 1024);
         recording.enable("jdk.GCPhasePause");
         recording.start();
         var journal = new PredictionHistoryFile(journalPath);
         for (int i = 0; i < profile.observations; i++) {
            journal.remember(new PredictionHistoryFile.Entry("qa-" + i % profile.contexts, "sqlite",
               "q-" + i, "SELECT * FROM catalog_" + i, 1_800_000_000_000L + i, HistoryIndex.ObservationType.EXECUTION));
         }
         journal.write();
         var restored = new PredictionHistoryFile(journalPath).read();
         retained = restored.size();
         int expected = Math.min(profile.observations, 10_000);
         if (retained != expected || !restored.getFirst().id().equals("q-" + (profile.observations - expected))
               || !restored.getLast().id().equals("q-" + (profile.observations - 1))) {
            throw new AssertionError("Journal did not preserve the newest " + expected + " observations");
         }
         var workload = new PredictionWorkload(retained, profile.catalog);
         // Warm the parser and index lookups before allocating per-operation measurements.
         for (int i = 0; i < 100; i++) workload.suggest(false, false);
         started = System.nanoTime();
         long duration = TimeUnit.SECONDS.toNanos(durationSeconds);
         long nextHeapSample = started;
         do {
            for (int i = 0; i < profile.contexts; i++) {
               long before = threads.getCurrentThreadAllocatedBytes();
               String suggestion = workload.suggest(i % 2 == 0, i % 3 == 0);
               allocatedBytes += threads.getCurrentThreadAllocatedBytes() - before;
               if (!suggestion.isEmpty()) useful++;
               total++;
            }
            if (System.nanoTime() >= nextHeapSample) {
               peakThreads = Math.max(peakThreads, threads.getThreadCount());
               maxObservedHeap = Math.max(maxObservedHeap, heapAfterCooldown());
               nextHeapSample = System.nanoTime() + Duration.ofMinutes(1).toNanos();
            }
            Thread.sleep(40);
         } while (System.nanoTime() - started < duration);
         elapsed = System.nanoTime() - started;
         java.lang.ref.Reference.reachabilityFence(workload);
         java.lang.ref.Reference.reachabilityFence(journal);
         recording.stop();
         recording.dump(flight);
      } finally {
         Files.deleteIfExists(journalPath);
      }
      double maxPauseMs = 0;
      long pauseCount = 0;
      try (var events = new RecordingFile(flight)) {
         while (events.hasMoreEvents()) {
            var event = events.readEvent();
            if (event.getEventType().getName().equals("jdk.GCPhasePause")) {
               maxPauseMs = Math.max(maxPauseMs, event.getDuration().toNanos() / 1e6);
               pauseCount++;
            }
         }
      }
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
           "heapBeforeWorkloadBytes": %d,
           "peakObservedPostGcHeapBytes": %d,
           "peakObservedThreads": %d,
           "gcPausesInRecording": %d,
           "maxGcPauseInRecordingMs": %.3f
         }
         """, status, profile, durationSeconds, elapsed / 1e9, profile.observations, retained, profile.catalog,
         profile.contexts, total, useful, (double) allocatedBytes / total, heapBefore,
         maxObservedHeap, peakThreads, pauseCount, maxPauseMs);
      Files.writeString(output.resolve("headless-" + name + "-memory.json"), json);
      if (!status.equals("PASS")) throw new AssertionError("Useful predictions: " + useful + "/" + total);
   }

   private static long heapAfterCooldown() throws InterruptedException {
      System.gc();
      Thread.sleep(100);
      return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
   }
}
