package dev.sqlghost;

import java.util.Arrays;
import java.util.Locale;

/** Synthetic execution-history ingestion; compare identical workloads and JDKs. */
public class AliasIngestionBenchmark {
   public static void main(String[] args) throws Exception {
      var history = new SqlHistory();
      var scoped = Arrays.stream(SqlHistory.class.getDeclaredMethods())
         .filter(method -> method.getName().equals("rememberScopedAliases")).findFirst().orElse(null);
      var combined = Arrays.stream(SqlHistory.class.getDeclaredMethods())
         .filter(method -> method.getName().equals("remember") && method.getParameterCount() == 5).findFirst().orElse(null);
      StringBuilder sql = new StringBuilder("SELECT * FROM table_0 t0");
      for (int i = 1; i < 20; i++) sql.append(" JOIN table_").append(i).append(" t").append(i).append(" ON t0.id = t").append(i).append(".id");
      Runnable run = () -> {
         try {
            if (combined != null) combined.invoke(history, "fixture", sql.toString(), "postgresql", "db", "public");
            else { history.remember("fixture", sql.toString()); scoped.invoke(history, "fixture", sql.toString(), "postgresql", "db", "public"); }
         } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
      };
      for (int i = 0; i < 100; i++) run.run();
      long[] samples = new long[300];
      for (int i = 0; i < samples.length; i++) { long start = System.nanoTime(); run.run(); samples[i] = System.nanoTime() - start; }
      Arrays.sort(samples);
      System.out.printf(Locale.ROOT, "%s: %d samples, 20 joined tables, p50=%.3f ms p95=%.3f ms%n",
         args.length == 0 ? "candidate" : args[0], samples.length,
         samples[samples.length / 2] / 1e6, samples[(samples.length * 95 / 100) - 1] / 1e6);
   }
}
