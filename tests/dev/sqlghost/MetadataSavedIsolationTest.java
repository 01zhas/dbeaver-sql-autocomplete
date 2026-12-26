package dev.sqlghost;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.eclipse.jface.preference.PreferenceStore;
import org.jkiss.dbeaver.model.exec.DBCCachedContextDefaults;
import org.jkiss.dbeaver.model.exec.DBCExecutionContextDefaults;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;

/**
 * #157: {@link MetadataSuggestions#saved} returns saved table names only to a JDBC session verified to the identity they
 * were saved under. The real index, identity query path and in-memory page cache; only JDBC and DBeaver are faked.
 */
public class MetadataSavedIsolationTest {
   private static final String DS = "pg";
   private static final List<String> NAMES = List.of("orders");
   private static final List<String> failures = new ArrayList<>();
   private static final AtomicLong now = new AtomicLong(1_000_000);
   private static final MetadataSuggestions suggestions = new MetadataSuggestions();
   private static MetadataIndex index;

   /** The editor's execution context; allocated without a constructor, so only the overrides below are used. */
   static class Editor extends JDBCExecutionContext {
      java.sql.Connection jdbc;
      String catalog, schema;
      AtomicInteger sessions;

      private Editor() {
         super(null, null);
      }

      @Override public java.sql.Connection getConnectionOrNull() { return jdbc; }
      @Override public boolean isConnected() { return true; }

      @Override public DBCExecutionContextDefaults<?, ?> getContextDefaults() {
         return proxy(DBCExecutionContextDefaults.class, "getCachedDefault", new DBCCachedContextDefaults(catalog, schema));
      }

      @Override public JDBCSession openSession(DBRProgressMonitor monitor, DBCExecutionPurpose purpose, String title) {
         sessions.incrementAndGet();
         var metadata = proxy(JDBCDatabaseMetaData.class, "getDatabaseProductName", "PostgreSQL");
         return (JDBCSession) Proxy.newProxyInstance(JDBCSession.class.getClassLoader(), new Class<?>[] {JDBCSession.class},
            (self, method, args) -> switch (method.getName()) {
               case "getMetaData" -> metadata;
               case "getOriginal" -> jdbc;
               default -> null;
            });
      }
   }

   private static <T> T proxy(Class<T> type, String name, Object value) {
      return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
         (self, method, args) -> method.getName().equals(name) ? value : null));
   }

   /** identity: server version, address, database, principal, role, search_path (the columns of the identity query). */
   private static java.sql.Connection connection(String[] identity, int[] pid) {
      var row = (java.sql.ResultSet) Proxy.newProxyInstance(java.sql.ResultSet.class.getClassLoader(),
         new Class<?>[] {java.sql.ResultSet.class}, (self, method, args) -> switch (method.getName()) {
            case "next" -> true;
            case "getString" -> identity[(Integer) args[0] - 1];
            default -> null;
         });
      var statement = proxy(java.sql.Statement.class, "executeQuery", row);
      return (java.sql.Connection) Proxy.newProxyInstance(MetadataIndexTest.PidConnection.class.getClassLoader(),
         new Class<?>[] {MetadataIndexTest.PidConnection.class}, (self, method, args) -> switch (method.getName()) {
            case "getBackendPID" -> pid[0];
            case "createStatement" -> statement;
            case "hashCode" -> System.identityHashCode(self);
            case "equals" -> self == args[0];
            default -> null;
         });
   }

   private static String[] identity() {
      return new String[] {"170004", "10.0.0.5:5432", "shop", "alice", "alice", "public"};
   }

   private static Editor editor(java.sql.Connection jdbc) throws Exception {
      var field = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
      field.setAccessible(true);
      Object unsafe = field.get(null);
      var editor = (Editor) unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, Editor.class);
      editor.jdbc = jdbc;
      editor.catalog = "shop";
      editor.schema = "public";
      editor.sessions = new AtomicInteger();
      return editor;
   }

   private static List<String> ask(String datasource, Editor editor) {
      return suggestions.saved(datasource, editor, new SqlCompletionContext.Target(null, null, "ord", null), () -> { });
   }

   /** What saved() answers once its identity check and its page load (both asynchronous) have finished. */
   private static List<String> settled(Editor editor) throws Exception {
      now.addAndGet(MetadataBudget.MINUTE);
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      List<String> first = ask(DS, editor);
      if (!first.isEmpty()) return first;
      while (!index.checked(DS, editor.jdbc)) {
         if (System.nanoTime() > end) throw new AssertionError("identity was never checked");
         Thread.sleep(5);
         ask(DS, editor);
      }
      ask(DS, editor); // starts the page load for a verified session
      index.onWorker(() -> { }).get(10, TimeUnit.SECONDS);
      return ask(DS, editor);
   }

   private static void check(boolean condition, String message) {
      if (!condition) failures.add(message);
   }

   public static void main(String[] args) throws Exception {
      Path root = Files.createTempDirectory("sqlghost-saved-isolation");
      var control = new MetadataIndexControl(new PreferenceStore(), root);
      index = new MetadataIndex(control, new MetadataBudget(now::get, backoff -> backoff), now::get);
      HistoryCapture.METADATA_INDEX = index;
      try {
         int[] pid = {41};
         String[] mine = identity();
         var verified = editor(connection(mine, pid));

         // Opted out (the index is on by default): nothing returned and no identity session opened, also not later.
         index.optIn(DS, false).get(10, TimeUnit.SECONDS);
         check(ask(DS, verified).isEmpty(), "names for a datasource that is not opted in");
         Thread.sleep(100); // an identity check would run on another thread
         check(verified.sessions.get() == 0, "work for a datasource that is not opted in");

         control.optIn(DS, true);
         check(settled(verified).isEmpty(), "names before any were saved");
         var name = new MetadataStore.Name("shop", "public", null, MetadataStore.Kind.TABLE, "orders");
         index.loaded(index.epoch(DS), verified.jdbc, List.of(name));
         check(index.used(DS, name, MetadataAdmission.Event.ACCEPTED, 1).get(10, TimeUnit.SECONDS), "not admitted");
         check(settled(verified).equals(NAMES), "the verified session reads its names");
         check(ask("other", verified).isEmpty(), "another, not opted-in datasource reads the names");

         // A second session of the datasource, differing in one identity part, while the verified page is cached.
         for (var change : new String[][] {{"2", "otherdb"}, {"3", "bob"}, {"4", "auditor"}, {"5", "sales, public"}}) {
            String[] other = identity();
            other[Integer.parseInt(change[0])] = change[1];
            var editor = editor(connection(other, new int[] {50}));
            check(ask(DS, editor).isEmpty(), "unverified session read names: " + change[1]);
            check(settled(editor).isEmpty(), "session with another identity read names: " + change[1]);
         }
         // Same identity, but the editor's active catalog or schema is another one.
         verified.schema = "sales";
         check(settled(verified).isEmpty(), "names of another schema");
         verified.schema = "public";
         verified.catalog = "archive";
         check(settled(verified).isEmpty(), "names of another catalog");
         verified.catalog = "shop";
         check(settled(verified).equals(NAMES), "names lost for the verified session");

         // A reconnect on the same object (new server session) under another role.
         pid[0] = 42;
         mine[4] = "auditor";
         check(ask(DS, verified).isEmpty(), "a reconnected session got the old page at once");
         check(settled(verified).isEmpty(), "a reconnected session with another role read names");
         // An epoch change (SET ROLE and the like): nothing until verified again, and then only for the saved identity.
         index.invalidate(DS);
         check(ask(DS, verified).isEmpty(), "the old page survived an epoch change");
         check(settled(verified).isEmpty(), "another role read names after an epoch change");
         index.invalidate(DS);
         mine[4] = "alice";
         check(settled(verified).equals(NAMES), "the matching identity reads its names again");

         // #165: deleted names are not served from the page cache.
         index.resetAll().get(10, TimeUnit.SECONDS); // what the preference page's "Delete saved names" does
         var after = settled(verified);
         check(after.isEmpty(), "deleted names still returned after resetAll: " + after);

         // Opted out with a cached page: nothing.
         index.optIn(DS, false).get(10, TimeUnit.SECONDS);
         check(ask(DS, verified).isEmpty(), "names after opt-out");
      } finally {
         HistoryCapture.METADATA_INDEX = null;
         suggestions.close();
         index.close();
         try (var files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
         }
      }
      if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
      System.out.println("Metadata saved-name isolation passed");
   }
}
