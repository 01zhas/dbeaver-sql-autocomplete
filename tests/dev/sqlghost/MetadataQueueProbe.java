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

   public static void main(String[] args) throws Exception {
      boolean speculative = System.getProperty("sqlghost.qa.metadata", "baseline").equals("baseline");
      try (var db = DriverManager.getConnection("jdbc:sqlite::memory:"); var inspector = new ColumnInspector()) {
         try (var sql = db.createStatement()) {
            sql.execute("CREATE TABLE probe (speculative INTEGER, requested TEXT)");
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
                  yield session;
               }
               default -> throw new UnsupportedOperationException(method.getName());
            });
         var relation = new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("probe", false));
         var requested = new ColumnInspector.Ref(relation, "requested");
         var details = new CountDownLatch(1);
         var result = new java.util.concurrent.atomic.AtomicReference<ColumnInspector.Info>();
         if (speculative) {
            inspector.inspect(context, new ColumnInspector.Ref(relation, "speculative"), ignored -> {});
            await(started);
         }
         long submitted = System.nanoTime();
         try {
            inspector.inspect(context, requested, info -> { result.set(info); details.countDown(); });
            if (speculative && (details.await(100, TimeUnit.MILLISECONDS) || opens.get() != 1))
               throw new AssertionError("Selected details bypassed the running speculative lookup");
         } finally {
            release.countDown();
         }
         await(details);
         double coldMs = (System.nanoTime() - submitted) / 1_000_000.0;
         if (!result.get().text().contains("probe.requested")) throw new AssertionError(result.get());
         long warmStart = System.nanoTime();
         inspector.inspect(context, requested, result::set);
         double warmMs = (System.nanoTime() - warmStart) / 1_000_000.0;
         if (opens.get() != (speculative ? 2 : 1) || inspector.cachedInfo(context, requested) == null) throw new AssertionError("Expected cache hit");
         System.out.printf(java.util.Locale.ROOT, "worker-only %s: cold %.2f ms, warm %.2f ms, sessions %d%n", speculative ? "baseline" : "on demand", coldMs, warmMs, opens.get());
      }
   }
}
