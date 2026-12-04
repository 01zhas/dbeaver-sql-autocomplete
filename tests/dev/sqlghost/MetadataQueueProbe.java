package dev.sqlghost;

import java.lang.reflect.Proxy;
import java.sql.DriverManager;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;

/** Measures the production worker with a synthetic delay at the metadata session boundary. */
public class MetadataQueueProbe {
   private static void await(CountDownLatch latch) throws InterruptedException {
      if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("Metadata probe timed out");
   }

   private record Sample(double coldMs, double warmMs, int sessions) {}

   public static void main(String[] args) throws Exception {
      int repetitions = Integer.getInteger("sqlghost.qa.repetitions", 20);
      int delayMs = Integer.getInteger("sqlghost.qa.jdbcDelayMs", 30);
      for (int size : new int[]{1, 10, 100}) {
         var baseline = new java.util.ArrayList<Sample>();
         var demand = new java.util.ArrayList<Sample>();
         run(size, false, delayMs);
         for (int i = 0; i < repetitions; i++) {
            if (i % 2 == 0) {
               baseline.add(run(size, true, delayMs));
               demand.add(run(size, false, delayMs));
            } else {
               demand.add(run(size, false, delayMs));
               baseline.add(run(size, true, delayMs));
            }
         }
         report(size, "baseline", baseline);
         report(size, "on-demand", demand);
      }
   }

   private static void report(int size, String mode, java.util.List<Sample> samples) {
      double[] cold = samples.stream().mapToDouble(Sample::coldMs).sorted().toArray();
      double[] warm = samples.stream().mapToDouble(Sample::warmMs).sorted().toArray();
      System.out.printf(java.util.Locale.ROOT, "%d candidates, %s, n=%d, cold ms %s, warm ms %s, sessions %d%n",
         size, mode, samples.size(), percentiles(cold), percentiles(warm), samples.stream().mapToInt(Sample::sessions).sum());
   }

   private static String percentiles(double[] values) {
      return String.format(java.util.Locale.ROOT, "P50=%.3f P95=%.3f P99=%.3f",
         values[(int)Math.ceil(values.length * .50) - 1], values[(int)Math.ceil(values.length * .95) - 1], values[(int)Math.ceil(values.length * .99) - 1]);
   }

   private static Sample run(int size, boolean speculative, int delayMs) throws Exception {
      try (var db = DriverManager.getConnection("jdbc:sqlite::memory:"); var inspector = new ColumnInspector()) {
         try (var sql = db.createStatement()) {
            String columns = java.util.stream.IntStream.range(0, size)
               .mapToObj(i -> "candidate_" + i + " INTEGER").collect(java.util.stream.Collectors.joining(", "));
            sql.execute("CREATE TABLE probe (" + columns + ")");
         }
         var jdbcMetadata = db.getMetaData();
         var metadata = (JDBCDatabaseMetaData) Proxy.newProxyInstance(JDBCDatabaseMetaData.class.getClassLoader(),
            new Class<?>[]{JDBCDatabaseMetaData.class}, (proxy, method, params) -> {
               try {
                  return java.sql.DatabaseMetaData.class.getMethod(method.getName(), method.getParameterTypes())
                     .invoke(jdbcMetadata, params);
               } catch (java.lang.reflect.InvocationTargetException error) {
                  throw error.getCause();
               }
            });
         var opens = new AtomicInteger();
         var started = new CountDownLatch(1);
         var release = new CountDownLatch(1);
         var session = (JDBCSession) Proxy.newProxyInstance(JDBCSession.class.getClassLoader(),
            new Class<?>[]{JDBCSession.class}, (proxy, method, params) -> switch (method.getName()) {
               case "getMetaData" -> metadata;
               case "close" -> null;
               default -> throw new UnsupportedOperationException(method.getName());
            });
         var context = (DBCExecutionContext) Proxy.newProxyInstance(DBCExecutionContext.class.getClassLoader(),
            new Class<?>[]{DBCExecutionContext.class}, (proxy, method, params) -> switch (method.getName()) {
               case "hashCode" -> System.identityHashCode(proxy);
               case "equals" -> proxy == params[0];
               case "isConnected" -> true;
               case "getContextDefaults" -> null;
               case "openSession" -> {
                  if (opens.incrementAndGet() == 1 && speculative) {
                     started.countDown();
                     await(release);
                  }
                  Thread.sleep(delayMs);
                  yield session;
               }
               default -> throw new UnsupportedOperationException(method.getName());
            });
         var relation = new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("probe", false));
         var requested = new ColumnInspector.Ref(relation, "candidate_" + (size - 1));
         var details = new CountDownLatch(1);
         var result = new java.util.concurrent.atomic.AtomicReference<ColumnInspector.Info>();
         if (speculative) {
            inspector.inspect(context, new ColumnInspector.Ref(relation, "candidate_0"), ignored -> {});
            await(started);
         }
         long submitted = System.nanoTime();
         try {
            inspector.inspect(context, requested, info -> { result.set(info); details.countDown(); });
            if (speculative && (details.getCount() == 0 || opens.get() != 1))
               throw new AssertionError("Selected details bypassed the running speculative lookup");
         } finally {
            release.countDown();
         }
         await(details);
         double coldMs = (System.nanoTime() - submitted) / 1_000_000.0;
         if (!result.get().text().contains("probe." + requested.column())) throw new AssertionError(result.get());
         long warmStart = System.nanoTime();
         inspector.inspect(context, requested, result::set);
         double warmMs = (System.nanoTime() - warmStart) / 1_000_000.0;
         if (opens.get() != (speculative && size > 1 ? 2 : 1) || inspector.cachedInfo(context, requested) == null) throw new AssertionError("Expected cache hit");
         return new Sample(coldMs, warmMs, opens.get());
      }
   }
}
