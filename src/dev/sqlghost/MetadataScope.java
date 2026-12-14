package dev.sqlghost;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HexFormat;

/**
 * #83 (ADR-001): the verified identity a persistent metadata shard belongs to. Every part comes from the server
 * session itself, read on a worker thread, except the workspace datasource id; a display name or a configured user
 * name never authorizes reuse. An identity that cannot be verified is unknown and gets no shard (fail closed).
 *
 * <p>PostgreSQL and StarRocks are supported; other dialects stay on the existing volatile flow until their identity
 * query is verified. StarRocks has no server address function, so {@code server} adds the driver's connected endpoint
 * (an extra part can only split scopes, never merge them); {@code database} is the current catalog and
 * {@code searchPath} the current database, which resolves unqualified names like PostgreSQL's search_path.
 */
record MetadataScope(String datasource, String dialect, String server, String database, String principal,
                     String role, String searchPath) {
   static final String POSTGRESQL = "postgresql", STARROCKS = "starrocks";
   /**
    * StarRocks 3.3 answers a SELECT of several session functions (current_user(), current_role(), catalog(),
    * database()) with blanks or with one function's value in every column, so each is read by its own statement and
    * the user is checked for its 'user'@'host' shape. current_version() exists only on StarRocks (MySQL and others fail).
    */
   private static final String[] STARROCKS_IDENTITY = {"SELECT current_version()", "SELECT current_user()",
      "SELECT current_role()", "SELECT catalog()", "SELECT database()"};
   private static final java.util.regex.Pattern STARROCKS_USER = java.util.regex.Pattern.compile("'[^']+'@'[^']+'");
   /** Bound to one statement; no catalog scan, no privileges beyond a normal login. */
   private static final String POSTGRESQL_IDENTITY = "SELECT current_setting('server_version_num'),"
      + " coalesce(host(inet_server_addr()), 'local') || ':' || coalesce(inet_server_port()::text, ''),"
      + " current_database(), session_user, current_user, current_setting('search_path')";

   MetadataScope {
      for (String part : new String[] {datasource, dialect, server, database, principal, role, searchPath}) {
         if (part == null || part.isBlank()) throw new IllegalArgumentException("unknown identity");
      }
   }

   /** The dialect whose identity {@link #verify} can check for a JDBC product name, or null. StarRocks speaks MySQL. */
   static String dialect(String product) {
      String name = product == null ? "" : product.toLowerCase(java.util.Locale.ROOT);
      if (name.contains("postgresql")) return POSTGRESQL;
      return name.contains("starrocks") || name.contains("mysql") ? STARROCKS : null;
   }

   /** The verified scope of {@code connection} for {@code datasource}, or null when it cannot be verified. */
   static MetadataScope verify(String datasource, String dialect, Connection connection) {
      if (datasource == null || datasource.isBlank() || connection == null) return null;
      if (STARROCKS.equals(dialect)) return verifyStarRocks(datasource, connection);
      if (!POSTGRESQL.equals(dialect)) return null;
      try (Statement statement = connection.createStatement()) {
         statement.setQueryTimeout(2);
         statement.setMaxRows(1);
         JdbcNames.count("identity");
         try (ResultSet row = statement.executeQuery(POSTGRESQL_IDENTITY)) {
            if (!row.next()) return null;
            return new MetadataScope(datasource, dialect, row.getString(1) + "@" + row.getString(2), row.getString(3),
               row.getString(4), row.getString(5), row.getString(6));
         }
      } catch (SQLException | RuntimeException unknown) {
         return null;
      }
   }

   private static MetadataScope verifyStarRocks(String datasource, Connection connection) {
      String[] value = new String[STARROCKS_IDENTITY.length];
      try (Statement statement = connection.createStatement()) {
         statement.setQueryTimeout(2);
         statement.setMaxRows(1);
         for (int i = 0; i < value.length; i++) {
            JdbcNames.count("identity");
            try (ResultSet row = statement.executeQuery(STARROCKS_IDENTITY[i])) {
               if (!row.next()) return null;
               value[i] = row.getString(1);
            }
         }
         String endpoint = endpoint(connection.getMetaData().getURL());
         if (value[1] == null || !STARROCKS_USER.matcher(value[1]).matches() || value[2] == null || endpoint == null) return null;
         // Active roles in a stable order ("r2, r1" after SET ROLE ALL); NONE when no role is active.
         String roles = String.join(",", java.util.Arrays.stream(value[2].split(",")).map(String::strip).sorted().toList());
         return new MetadataScope(datasource, STARROCKS, value[0] + "@" + endpoint, value[3], value[1], roles,
            "database:" + (value[4] == null ? "" : value[4]));
      } catch (SQLException | RuntimeException unknown) {
         return null;
      }
   }

   /**
    * The server session a JDBC connection is attached to, read locally (no statement): pgjdbc's backend PID or
    * Connector/J's connection id, which changes when the driver reconnects the same object (autoReconnect). -1 when
    * the driver exposes none (then nothing can be verified for it).
    */
   static long serverSession(Object connection) {
      if (!(connection instanceof Connection jdbc)) return -1;
      for (String method : new String[] {"getBackendPID", "getId"}) {
         try {
            Object id = jdbc.getClass().getMethod(method).invoke(jdbc);
            if (id instanceof Number number && number.longValue() > 0) return number.longValue();
         } catch (ReflectiveOperationException | RuntimeException | LinkageError absent) {
            // not this driver
         }
      }
      return -1;
   }

   /** host:port of a JDBC URL without user information or parameters; null when there is none. */
   static String endpoint(String url) {
      var match = url == null ? null : java.util.regex.Pattern.compile("//(?:[^/?#@]*@)?([^/?#;,]+)").matcher(url);
      return match != null && match.find() ? match.group(1).toLowerCase(java.util.Locale.ROOT) : null;
   }

   /** The shard name: datasource digest, then identity digest; neither reveals the parts without the salt. */
   String shard(byte[] salt) {
      return datasourceDigest(salt, datasource) + "-" + digest(salt, "scope", dialect, server, database, principal, role, searchPath)
         .substring(0, 32);
   }

   /** The prefix every shard of one datasource shares (per-connection reset deletes by it). */
   static String datasourceDigest(byte[] salt, String datasource) {
      return digest(salt, "datasource", datasource).substring(0, 16);
   }

   private static String digest(byte[] salt, String... parts) {
      try {
         MessageDigest sha = MessageDigest.getInstance("SHA-256");
         sha.update(salt);
         for (String part : parts) {
            byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
            sha.update(new byte[] {(byte) (bytes.length >>> 24), (byte) (bytes.length >>> 16), (byte) (bytes.length >>> 8), (byte) bytes.length});
            sha.update(bytes);
         }
         return HexFormat.of().formatHex(sha.digest());
      } catch (NoSuchAlgorithmException impossible) {
         throw new IllegalStateException(impossible);
      }
   }
}
