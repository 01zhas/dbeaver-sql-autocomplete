package dev.sqlghost;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;

/**
 * StarRocks behind the MySQL driver: DBeaver picks the MySQL dialect and the JDBC metadata says "MySQL 5.1.0", which is what
 * StarRocks reports for MySQL clients. Only that combination is asked once, in the background, with
 * {@code SELECT current_version()}, a StarRocks function that MySQL and MariaDB lack; real MySQL and MariaDB are never queried.
 * After a positive answer the connection's dialect reads as "starrocks" for syntax decisions, while history, feedback and graph
 * keys keep the id DBeaver gave ({@link #stored}), so what was learned before stays found.
 */
final class ServerFlavor {
   private ServerFlavor() {}

   private static final String STARROCKS = "starrocks";
   private static final Pattern VERSION = Pattern.compile("\\d+\\.\\d+\\.\\d+.*");
   /** Connection id to the dialect id DBeaver reported, for connections found to be StarRocks. */
   private static final Map<String, String> RAW = new ConcurrentHashMap<>();
   private static final Map<String, Boolean> ASKED = new ConcurrentHashMap<>();
   private static final ExecutorService PROBE = Executors.newSingleThreadExecutor(task -> {
      Thread thread = new Thread(task, "SQL Ghost server check");
      thread.setDaemon(true);
      return thread;
   });

   /** The dialect id to decide syntax by. Never waits: the first call on a MySQL-driver connection starts the check. */
   static String dialectId(String connection, DBCExecutionContext execution, String dialectId) {
      if (connection == null || dialectId == null || !dialectId.toLowerCase(Locale.ROOT).contains("mysql")) return dialectId;
      if (RAW.containsKey(connection)) return STARROCKS;
      if (execution == null || !execution.isConnected() || ASKED.putIfAbsent(connection, Boolean.TRUE) != null) return dialectId;
      try {
         var info = execution.getDataSource().getInfo();
         if (!candidate(info.getDatabaseProductName(), info.getDatabaseProductVersion())) return dialectId;
      } catch (RuntimeException unavailable) {
         return dialectId;
      }
      PROBE.execute(() -> ask(connection, execution, dialectId));
      return dialectId;
   }

   /** True once the server itself answered as StarRocks for this connection. */
   static boolean confirmed(String connection) {
      return connection != null && RAW.containsKey(connection);
   }

   /** The id history, feedback and graph keys were stored under before the check changed the dialect. */
   static String stored(String connection, String dialectId) {
      String raw = connection == null ? null : RAW.get(connection);
      return raw != null && STARROCKS.equals(dialectId) ? raw : dialectId;
   }

   static boolean candidate(String product, String version) {
      return product != null && product.toLowerCase(Locale.ROOT).contains("mysql") && version != null && version.startsWith("5.1.0");
   }

   static boolean answers(String reply) {
      return reply != null && VERSION.matcher(reply.strip()).matches();
   }

   private static void ask(String connection, DBCExecutionContext execution, String dialectId) {
      try (var session = execution.openSession(new VoidProgressMonitor(), DBCExecutionPurpose.META, "SQL Ghost server check")) {
         if (!(session instanceof JDBCSession jdbc)) return;
         try (var statement = jdbc.prepareStatement("SELECT current_version()")) {
            statement.setQueryTimeout(3);
            try (var result = statement.executeQuery()) {
               if (result.next() && answers(result.getString(1))) RAW.put(connection, dialectId);
            }
         }
      } catch (Exception notStarRocks) {
         // The function is missing on other servers, or the session is gone: the MySQL dialect stays.
      }
   }
}
