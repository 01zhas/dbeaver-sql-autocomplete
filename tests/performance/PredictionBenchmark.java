package dev.sqlghost;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

@State(Scope.Thread)
@BenchmarkMode(Mode.SampleTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(value = 2, jvmArgsAppend = {"-Xms256m", "-Xmx1024m"})
public class PredictionBenchmark {
   @Param({"1000", "10000"})
   public int observations;

   @Param({"1000", "10000", "100000"})
   public int catalogSize;

   @Param({"false", "true"})
   public boolean longDocument;

   private PredictionWorkload workload;
   private long requests;
   private long useful;

   @Setup
   public void setup() {
      workload = new PredictionWorkload(observations, catalogSize);
      // Confirm the deterministic fixture before measuring deadline misses.
      for (String result : new String[]{workload.suggest(false, longDocument, Long.MAX_VALUE),
            workload.suggest(true, longDocument, Long.MAX_VALUE),
            workload.normalized(Long.MAX_VALUE), workload.function()}) {
         if (result.isEmpty()) throw new AssertionError("Missing required continuation");
      }
   }

   @Setup(Level.Iteration)
   public void resetCoverage() {
      requests = useful = 0;
   }

   @Benchmark
   public String longActive100KB() {
      return record(workload.longActive(false));
   }

   @Benchmark
   public String longActive1MB() {
      return record(workload.longActive(true));
   }

   @Benchmark
   public String exactReplay() {
      return suggest(true);
   }

   @Benchmark
   public String metadataPrediction() {
      return suggest(false);
   }

   @Benchmark
   public String normalizedReplay() {
      return record(workload.normalized());
   }

   @Benchmark
   public String functionCompletion() {
      return record(workload.function());
   }

   // This measures the response before metadata arrives, separate from useful warm completions.
   @Benchmark
   public String coldMetadataPrediction() {
      return record(workload.coldMetadata());
   }

   private String record(String result) {
      requests++;
      if (!result.isEmpty()) useful++;
      return result;
   }

   private String suggest(boolean exact) {
      return record(workload.suggest(exact, longDocument));
   }

   @TearDown(Level.Iteration)
   public void verifyWorkload() {
      System.out.printf(java.util.Locale.ROOT, " Useful responses %d/%d%n", useful, requests);
   }
}
