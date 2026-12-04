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
 * <p>Only PostgreSQL is supported so far; other dialects stay on the existing volatile flow until their identity
 * query is verified.
 */
record MetadataScope(String datasource, String dialect, String server, String database, String principal,
                     String role, String searchPath) {
   static final String POSTGRESQL = "postgresql";
   /** Bound to one statement; no catalog scan, no privileges beyond a normal login. */
   private static final String POSTGRESQL_IDENTITY = "SELECT current_setting('server_version_num'),"
      + " coalesce(host(inet_server_addr()), 'local') || ':' || coalesce(inet_server_port()::text, ''),"
      + " current_database(), session_user, current_user, current_setting('search_path')";

   MetadataScope {
      for (String part : new String[] {datasource, dialect, server, database, principal, role, searchPath}) {
         if (part == null || part.isBlank()) throw new IllegalArgumentException("unknown identity");
      }
   }

   /** The verified scope of {@code connection} for {@code datasource}, or null when it cannot be verified. */
   static MetadataScope verify(String datasource, String dialect, Connection connection) {
      if (datasource == null || datasource.isBlank() || connection == null || !POSTGRESQL.equals(dialect)) return null;
      try (Statement statement = connection.createStatement()) {
         statement.setQueryTimeout(2);
         statement.setMaxRows(1);
         try (ResultSet row = statement.executeQuery(POSTGRESQL_IDENTITY)) {
            if (!row.next()) return null;
            return new MetadataScope(datasource, dialect, row.getString(1) + "@" + row.getString(2), row.getString(3),
               row.getString(4), row.getString(5), row.getString(6));
         }
      } catch (SQLException | RuntimeException unknown) {
         return null;
      }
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
