package dev.sqlghost;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.eclipse.core.runtime.IProgressMonitor;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DefaultProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureContainer;
import org.jkiss.dbeaver.runtime.DBWorkbench;

/**
 * Last resort of the popup: when the saved names do not know a word, ask the active connection itself through the
 * standard {@code information_schema} (table, column and view names, routine names and bodies, view definitions) on
 * DBeaver's metadata connection. Bounded (rows, seconds), read-only, runs only for a typed query in a background job, and each
 * query is independent: a dialect without {@code routines} or {@code views} simply contributes nothing.
 */
final class SearchLive {
   static final int MAX_ROWS = 60, TIMEOUT_SECONDS = 8;
   private static final String SYSTEM_SCHEMAS = "('information_schema','pg_catalog','pg_toast','mysql','performance_schema','sys','_statistics_','sysmaster','INFORMATION_SCHEMA')";
   static final String PREFIX = "live" + '\t';

   private SearchLive() {}

   /** Key of a found object; {@code kind} is table, column, routine or view. */
   static String key(String datasource, String schema, String name, String kind) {
      return PREFIX + datasource + '\t' + schema + '\t' + name + '\t' + kind;
   }

   static boolean isLive(SearchItem item) {
      return item.key().startsWith(PREFIX);
   }

   static String like(String q) {
      return "%" + q.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
   }

   /** Runs the metadata queries; never throws, returns what the database could answer. */
   static List<SearchItem> search(DBPDataSourceContainer container, String query, boolean ddl, String[] note, IProgressMonitor monitor) {
      List<SearchItem> out = new ArrayList<>();
      DBPDataSource ds = container == null ? null : container.getDataSource();
      if (ds == null || !container.isConnected() || query.strip().length() < 3) return out;
      String id = container.getId(), pattern = like(query.strip());
      var context = DBUtils.getDefaultContext(ds, true);
      if (context == null) return out;
      try (var session = context.openSession(new DefaultProgressMonitor(monitor), DBCExecutionPurpose.META, "Search Everywhere")) {
         if (!(session instanceof JDBCSession jdbc)) return out;
         String tables = "SELECT table_schema, table_name, table_type FROM information_schema.tables WHERE LOWER(table_name) LIKE ? AND table_schema NOT IN " + SYSTEM_SCHEMAS;
         String columns = "SELECT table_schema, table_name, column_name FROM information_schema.columns WHERE LOWER(column_name) LIKE ? AND table_schema NOT IN " + SYSTEM_SCHEMAS;
         String routines = "SELECT routine_schema, routine_name, routine_type, CASE WHEN LOWER(routine_name) LIKE ? THEN 0 ELSE 1 END FROM information_schema.routines WHERE (LOWER(routine_name) LIKE ? OR LOWER(routine_definition) LIKE ?) AND routine_schema NOT IN " + SYSTEM_SCHEMAS;
         String views = "SELECT table_schema, table_name FROM information_schema.views WHERE LOWER(view_definition) LIKE ? AND table_schema NOT IN " + SYSTEM_SCHEMAS;
         run(jdbc, tables, new String[] {pattern}, monitor, rs -> {
            String type = rs.getString(3);
            boolean view = type != null && type.toUpperCase(Locale.ROOT).contains("VIEW");
            out.add(new SearchItem(SearchItem.Kind.OBJECT, rs.getString(2), (view ? "View" : "Table") + " · " + rs.getString(1) + " · in database",
                  key(id, rs.getString(1), rs.getString(2), "table")));
         });
         run(jdbc, columns, new String[] {pattern}, monitor, rs -> out.add(new SearchItem(SearchItem.Kind.OBJECT, rs.getString(3),
               "Column · " + rs.getString(1) + "." + rs.getString(2) + " · in database", key(id, rs.getString(1), rs.getString(2), "table"))));
         run(jdbc, routines, new String[] {pattern, pattern, pattern}, monitor, rs -> {
            boolean byName = rs.getInt(4) == 0;
            String type = rs.getString(3) == null ? "Routine" : rs.getString(3).substring(0, 1) + rs.getString(3).substring(1).toLowerCase(Locale.ROOT);
            out.add(new SearchItem(SearchItem.Kind.OBJECT, rs.getString(2), type + " · " + rs.getString(1) + (byName ? " · in database" : " · code contains \"" + query.strip() + "\""),
                  key(id, rs.getString(1), rs.getString(2), "routine")));
         });
         run(jdbc, views, new String[] {pattern}, monitor, rs -> out.add(new SearchItem(SearchItem.Kind.OBJECT, rs.getString(2),
               "View · " + rs.getString(1) + " · code contains \"" + query.strip() + "\"", key(id, rs.getString(1), rs.getString(2), "table"))));
      } catch (Exception | LinkageError e) {
         // a database that refuses the metadata session gives no live results
      }
      if (ddl && !monitor.isCanceled()) searchDdl(context, id, query.strip(), out, note, monitor);
      return out;
   }

   static final int MAX_DDL_TABLES = 200, DDL_SECONDS = 20;

   /**
    * Explicit deep search: DBeaver's own DDL text ({@code getObjectDefinitionText}) of the tables and views of the active
    * schema only, at most {@link #MAX_DDL_TABLES} objects and {@link #DDL_SECONDS} seconds, cancellable. The DDL text is
    * compared and dropped, never stored. {@code note[0]} says when the limit cut the search short.
    */
   private static void searchDdl(org.jkiss.dbeaver.model.exec.DBCExecutionContext context, String id, String query, List<SearchItem> out, String[] note, IProgressMonitor monitor) {
      try {
         var defaults = context.getContextDefaults();
         Object scope = defaults == null ? null : defaults.getDefaultSchema();
         if (scope == null && defaults != null) scope = defaults.getDefaultCatalog();
         if (!(scope instanceof DBSObjectContainer schema)) {
            note[0] = "DDL search needs an active schema";
            return;
         }
         var dbm = new DefaultProgressMonitor(monitor);
         var children = schema.getChildren(dbm);
         if (children == null) return;
         String q = query.toLowerCase(Locale.ROOT);
         java.util.Set<String> have = new java.util.HashSet<>();
         for (var o : out) have.add(o.name());
         long end = System.nanoTime() + DDL_SECONDS * 1_000_000_000L;
         int seen = 0, total = 0;
         boolean cut = false;
         for (DBSObject c : children) {
            if (!(c instanceof org.jkiss.dbeaver.model.struct.DBSEntity) || !(c instanceof org.jkiss.dbeaver.model.DBPScriptObject so)) continue;
            total++;
            if (cut) continue;
            if (monitor.isCanceled()) return;
            if (seen >= MAX_DDL_TABLES || System.nanoTime() > end) { cut = true; continue; }
            seen++;
            if (have.contains(c.getName())) continue;
            try {
               String text = so.getObjectDefinitionText(dbm, java.util.Map.of());
               if (text != null && text.toLowerCase(Locale.ROOT).contains(q)) {
                  out.add(new SearchItem(SearchItem.Kind.OBJECT, c.getName(), "Table · " + schema.getName() + " · DDL contains \"" + query + "\"",
                        key(id, schema.getName(), c.getName(), "table")));
               }
            } catch (Exception | LinkageError ignored) {
               // one object without a readable DDL does not stop the others
            }
         }
         if (cut) note[0] = "DDL search stopped at " + seen + " of " + total + " objects of " + schema.getName() + " (limit)";
         else if (seen > 0) note[0] = "DDL of " + seen + " objects of " + schema.getName() + " searched";
      } catch (Exception | LinkageError e) {
         note[0] = "DDL search failed";
      }
   }

   private interface Row { void read(ResultSet rs) throws Exception; }

   private static void run(JDBCSession jdbc, String sql, String[] params, IProgressMonitor monitor, Row row) {
      if (monitor.isCanceled()) return;
      try (PreparedStatement st = jdbc.prepareStatement(sql)) {
         for (int i = 0; i < params.length; i++) st.setString(i + 1, params[i]);
         st.setMaxRows(MAX_ROWS);
         st.setQueryTimeout(TIMEOUT_SECONDS);
         try (ResultSet rs = st.executeQuery()) {
            while (rs.next() && !monitor.isCanceled()) row.read(rs);
         }
      } catch (Exception | LinkageError ignored) {
         // this dialect lacks the view, or it is slow: the other queries still answer
      }
      try {
         if (!jdbc.getAutoCommit()) jdbc.rollback(); // a failed statement must not leave a transaction open on the metadata connection
      } catch (Exception ignored) {
         // nothing to roll back
      }
   }

   /** The navigator object of a live hit, resolved through the connection's own object tree; null if it is gone. */
   static DBNDatabaseNode resolve(DBPDataSourceContainer container, String key, DBRProgressMonitor monitor) throws Exception {
      String[] p = key.split("\t", -1);
      if (p.length < 5 || container == null || container.getDataSource() == null) return null;
      DBSObjectContainer root = DBUtils.getAdapter(DBSObjectContainer.class, container.getDataSource());
      DBSObjectContainer schema = root == null ? null : findContainer(root, p[2], 0, monitor);
      if (schema == null) return null;
      DBSObject target = null;
      if ("routine".equals(p[4]) && schema instanceof DBSProcedureContainer pc) {
         for (var proc : pc.getProcedures(monitor)) {
            String n = proc.getName();
            if (n.equals(p[3]) || n.startsWith(p[3] + "(")) { target = proc; break; }
         }
      } else {
         target = schema.getChild(monitor, p[3]);
      }
      return target == null ? null : DBWorkbench.getPlatform().getNavigatorModel().getNodeByObject(monitor, target, true);
   }

   private static DBSObjectContainer findContainer(DBSObjectContainer parent, String name, int depth, DBRProgressMonitor monitor) throws Exception {
      var children = parent.getChildren(monitor);
      if (children == null) return null;
      for (DBSObject c : children) {
         if (c instanceof DBSObjectContainer oc && c.getName().equalsIgnoreCase(name)) return oc;
      }
      if (depth < 2) {
         for (DBSObject c : children) {
            if (c instanceof DBSObjectContainer oc) {
               DBSObjectContainer found = findContainer(oc, name, depth + 1, monitor);
               if (found != null) return found;
            }
         }
      }
      return null;
   }
}
