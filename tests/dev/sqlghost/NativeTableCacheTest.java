package dev.sqlghost;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;

/** #175: DBeaver's table cache of a schema is filled once, through its own API, and never while disconnected. */
public class NativeTableCacheTest {
   public static void main(String[] args) throws Exception {
      var loads = new LinkedBlockingQueue<String>();
      Object schema = proxy((method, arguments) -> {
         if (method.equals("getChildren")) loads.add("appgwx");
         return method.equals("getChildren") ? List.of() : null;
      }, DBSObjectContainer.class);
      Object source = proxy((method, arguments) -> method.equals("getChild") ? schema : null,
         DBPDataSource.class, DBSObjectContainer.class);
      boolean[] connected = {false};
      var context = (DBCExecutionContext) proxy((method, arguments) -> switch (method) {
         case "isConnected" -> connected[0];
         case "getDataSource" -> source;
         default -> null;
      }, DBCExecutionContext.class);
      var name = new SqlCompletionContext.Name("appgwx", false);
      try (var metadata = new MetadataSuggestions()) {
         var scope = new MetadataSuggestions.Scope("db", 1, null, null);
         metadata.fillNativeCache(scope, context, name);
         check(loads.poll(200, TimeUnit.MILLISECONDS) == null, "a disconnected context was asked");
         connected[0] = true;
         metadata.clear("db");
         for (int key = 0; key < 14; key++) metadata.fillNativeCache(scope, context, name);
         check(loads.poll(5, TimeUnit.SECONDS) != null, "the schema's tables were not loaded");
         check(loads.poll(200, TimeUnit.MILLISECONDS) == null, "loaded more than once while typing");
         metadata.clear("db");
         metadata.fillNativeCache(scope, context, name);
         check(loads.poll(5, TimeUnit.SECONDS) != null, "not loaded again after the datasource was cleared");
         metadata.warmAgainNanos = 0; // #177: after the interval a refreshed (emptied) cache is filled again
         metadata.fillNativeCache(scope, context, name);
         check(loads.poll(5, TimeUnit.SECONDS) != null, "not asked again after the interval");
      }
      System.out.println("NativeTableCacheTest passed");
   }

   private interface Answer {
      Object to(String method, Object[] arguments);
   }

   private static Object proxy(Answer answer, Class<?>... types) {
      return Proxy.newProxyInstance(NativeTableCacheTest.class.getClassLoader(), types,
         (self, method, arguments) -> answer.to(method.getName(), arguments));
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }
}
