package com.starrocks.cj.jdbc;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Properties;

/** Test stand: MySQL driver that reports the StarRocks shape: catalog = default_catalog, schema = database. */
public class Driver extends com.mysql.cj.jdbc.Driver {
   public Driver() throws SQLException { super(); }

   @Override public Connection connect(String url, Properties info) throws SQLException {
      Connection real = super.connect(url, info);
      if (real == null) return null;
      DatabaseMetaData[] metaHolder = new DatabaseMetaData[1];
      Connection[] self = new Connection[1];
      self[0] = (Connection) Proxy.newProxyInstance(Driver.class.getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "getCatalog": return "default_catalog";
            case "getSchema": return real.getCatalog();
            case "setCatalog": return null;
            case "setSchema": real.setCatalog((String) args[0]); return null;
            case "getMetaData":
               if (metaHolder[0] == null) metaHolder[0] = meta(real.getMetaData(), self[0]);
               return metaHolder[0];
            default:
               try { return method.invoke(real, args); }
               catch (InvocationTargetException e) { throw e.getCause(); }
         }
      });
      return self[0];
   }

   private static DatabaseMetaData meta(DatabaseMetaData real, Connection owner) {
      return (DatabaseMetaData) Proxy.newProxyInstance(Driver.class.getClassLoader(), new Class<?>[]{DatabaseMetaData.class}, (proxy, method, args) -> {
         try {
            switch (method.getName()) {
               case "getConnection": return owner;
               case "supportsSchemasInTableDefinitions": case "supportsSchemasInDataManipulation": return true;
               case "getCatalogs": {
                  var st = real.getConnection().createStatement();
                  return st.executeQuery("select 'default_catalog' as TABLE_CAT");
               }
               case "getSchemas": {
                  String pattern = args != null && args.length == 2 ? (String) args[1] : null;
                  var st = real.getConnection().createStatement();
                  return st.executeQuery("select schema_name as TABLE_SCHEM, 'default_catalog' as TABLE_CATALOG from information_schema.schemata"
                     + (pattern == null ? "" : " where schema_name like '" + pattern.replace("'", "''") + "'"));
               }
               case "getTables": case "getColumns": case "getProcedures": case "getPrimaryKeys": case "getFunctions": {
                  Object[] a = args.clone();
                  String schema = a[1] != null ? (String) a[1] : (a[0] instanceof String c0 && !c0.equals("default_catalog") ? c0 : null);
                  a[0] = schema != null && !schema.contains("%") ? schema : null;
                  a[1] = null;
                  String db = schema != null && !schema.contains("%") ? schema : null;
                  java.sql.ResultSet rs = (java.sql.ResultSet) method.invoke(real, a);
                  return (java.sql.ResultSet) Proxy.newProxyInstance(Driver.class.getClassLoader(), new Class<?>[]{java.sql.ResultSet.class}, (p2, m2, a2) -> {
                     try {
                        if (m2.getName().equals("getString") && a2[0] instanceof String label) {
                           if (label.equals("TABLE_CAT")) return "default_catalog";
                           if (label.equals("TABLE_SCHEM")) return db != null ? db : rs.getString("TABLE_CAT");
                        }
                        return m2.invoke(rs, a2);
                     } catch (InvocationTargetException e) { throw e.getCause(); }
                  });
               }
               default: return method.invoke(real, args);
            }
         } catch (InvocationTargetException e) { throw e.getCause(); }
      });
   }
}
