package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jface.preference.PreferenceStore;

/**
 * #83 (ADR-001): verified identity, opt-in, epochs and reset of the persistent metadata index. With POSTGRES_URL set
 * (a disposable server; the test creates and drops synthetic roles and a database), the identity is read from real
 * sessions: SET ROLE, another user, another database and another search_path must each change the shard.
 */
public class MetadataIndexControlTest {
   private static final List<String> failures = new ArrayList<>();

   private static void check(boolean condition, String message) {
      if (!condition) failures.add(message);
   }

   public static void main(String[] args) throws Exception {
      Path temp = Files.createTempDirectory("sqlghost-index-test");
      try {
         identities();
         controls(temp);
         String url = System.getenv().getOrDefault("POSTGRES_URL", "");
         if (url.isBlank()) System.out.println("Metadata index identity on PostgreSQL: BLOCKED (set POSTGRES_URL)");
         else postgres(url);
      } finally {
         try (var files = Files.walk(temp)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
         }
      }
      if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
      System.out.println("Metadata index identity and controls passed");
   }

   private static MetadataScope scope(String datasource, String database, String principal, String role, String path) {
      return new MetadataScope(datasource, MetadataScope.POSTGRESQL, "170004@10.0.0.5:5432", database, principal, role, path);
   }

   private static void identities() {
      byte[] salt = new byte[32];
      salt[0] = 1;
      var base = scope("ds-a", "sales", "alice", "alice", "\"$user\", public");
      String shard = base.shard(salt);
      check(shard.equals(scope("ds-a", "sales", "alice", "alice", "\"$user\", public").shard(salt)), "same identity, same shard");
      // Two datasources with the same label and connection settings are still different workspace datasources.
      check(!shard.equals(scope("ds-b", "sales", "alice", "alice", "\"$user\", public").shard(salt)), "same-named datasources share a shard");
      check(!shard.equals(scope("ds-a", "sales", "bob", "bob", "\"$user\", public").shard(salt)), "different users share a shard");
      check(!shard.equals(scope("ds-a", "sales", "alice", "auditor", "\"$user\", public").shard(salt)), "SET ROLE shares a shard");
      check(!shard.equals(scope("ds-a", "hr", "alice", "alice", "\"$user\", public").shard(salt)), "catalog change shares a shard");
      check(!shard.equals(scope("ds-a", "sales", "alice", "alice", "archive").shard(salt)), "search_path change shares a shard");
      byte[] other = salt.clone();
      other[0] = 2;
      check(!shard.equals(base.shard(other)), "another workspace salt gives the same name");
      check(shard.startsWith(MetadataScope.datasourceDigest(salt, "ds-a") + "-"), "shard does not start with its datasource digest");
      for (String part : List.of("sales", "alice", "ds-a", "10.0.0.5", "public"))
         check(!shard.contains(part), "shard name reveals " + part);
      for (String[] unknown : new String[][] {{null, "sales"}, {"ds-a", " "}}) {
         try {
            scope(unknown[0], unknown[1], "alice", "alice", "public");
            failures.add("an unknown identity part was accepted");
         } catch (IllegalArgumentException expected) {
            // fail closed
         }
      }
      check(MetadataScope.verify("ds-a", "mysql", null) == null, "an unsupported dialect must have no scope");
      check(MetadataScope.verify(null, MetadataScope.POSTGRESQL, null) == null, "no datasource must have no scope");
   }

   private static void controls(Path temp) throws Exception {
      var settings = new PreferenceStore();
      Path root = temp.resolve("state").resolve("metadata-index");
      var control = new MetadataIndexControl(settings, root);
      var scope = scope("ds-a", "sales", "alice", "alice", "public");
      check(control.optedIn("ds-a") && !control.optedIn(null), "the index is on by default for a datasource");
      control.optIn("ds-c", false);
      check(control.optedIn("ds-a") && control.optedIn("ds-b") && !control.optedIn("ds-c"), "opt-out is per datasource");
      check(control.shard(control.ticket("ds-c"), scope("ds-c", "sales", "alice", "alice", "public")) == null, "no shard after opt-out");
      check(settings.getString(MetadataIndexControl.OPT_OUT).equals("ds-c"), "opt-out not persisted");
      control.optIn("ds-c", true);
      check(control.optedIn("ds-c") && settings.getString(MetadataIndexControl.OPT_OUT).isEmpty(), "opting back in");
      byte[] salt = control.salt();
      check(salt.length == 32 && java.util.Arrays.equals(salt, control.salt()), "salt must be stable");
      check(!java.util.Arrays.equals(salt, new MetadataIndexControl(new PreferenceStore(), root).salt()), "salt must be random per workspace");

      var ticket = control.ticket("ds-a");
      Path shard = control.shard(ticket, scope);
      check(shard != null && shard.getParent().equals(root), "opted-in scope has no shard in the index directory");
      check(PosixFilePermissions.toString(Files.getPosixFilePermissions(root)).equals("rwx------"), "index directory is not private");
      check(control.shard(ticket, scope("ds-b", "sales", "alice", "alice", "public")) == null, "a ticket of one datasource opened another's shard");

      // Late results: an identity change, a reset, opt-out or a global reset make every older ticket stale.
      control.invalidate("ds-a");
      check(!control.current(ticket) && control.shard(ticket, scope) == null, "a reconnect/role change left the old ticket current");
      var other = control.ticket("ds-b");
      ticket = control.ticket("ds-a");
      for (String suffix : List.of(".db", ".db-wal", ".db-shm", ".db-journal")) Files.writeString(root.resolve(scope.shard(salt) + suffix), "x");
      Path kept = root.resolve(scope("ds-b", "sales", "alice", "alice", "public").shard(salt) + ".db");
      Files.writeString(kept, "x");
      control.reset("ds-a");
      check(!control.current(ticket), "per-connection reset left an old ticket current");
      check(control.current(other), "per-connection reset touched another datasource's work");
      try (var left = Files.list(root)) {
         check(left.map(Path::getFileName).map(Path::toString).toList().equals(List.of(kept.getFileName().toString())),
            "per-connection reset must delete exactly that datasource's shard and sidecars");
      }
      control.optIn("ds-b", false);
      check(!control.current(other) && !Files.exists(kept), "opt-out must cancel work and delete the shard");
      check(!control.optedIn("ds-b") && control.optedIn("ds-a"), "opt-out changed another datasource");
      ticket = control.ticket("ds-a");
      Files.writeString(root.resolve("anything.db"), "x");
      control.resetAll();
      check(!control.current(ticket), "global reset left a ticket current");
      try (var left = Files.list(root)) {
         check(left.findAny().isEmpty(), "global reset left files");
      }

      // A symbolic link instead of the directory disables the index instead of following it.
      Path target = Files.createDirectory(temp.resolve("elsewhere"));
      Path linked = temp.resolve("linked-index");
      Files.createSymbolicLink(linked, target);
      check(new MetadataIndexControl(settings, linked).directory() == null, "a symbolic link was accepted as the index directory");
   }

   private static void postgres(String url) throws Exception {
      String suffix = Long.toHexString(System.nanoTime());
      String owner = "sqlghost_idx_owner_" + suffix, reader = "sqlghost_idx_reader_" + suffix, database = "sqlghost_idx_" + suffix;
      try (Connection admin = DriverManager.getConnection(url); Statement sql = admin.createStatement()) {
         sql.execute("CREATE ROLE " + owner + " LOGIN PASSWORD 'synthetic'");
         sql.execute("CREATE ROLE " + reader + " NOLOGIN");
         sql.execute("GRANT " + reader + " TO " + owner);
         sql.execute("CREATE DATABASE " + database + " OWNER " + owner);
         try {
            String base = url.replaceFirst("\\?.*$", "");
            String other = base.substring(0, base.lastIndexOf('/') + 1) + database;
            var admins = MetadataScope.verify("ds", MetadataScope.POSTGRESQL, admin);
            check(admins != null, "PostgreSQL identity was not verified");
            try (Connection user = DriverManager.getConnection(other, owner, "synthetic"); Statement as = user.createStatement()) {
               var own = MetadataScope.verify("ds", MetadataScope.POSTGRESQL, user);
               check(own != null && own.principal().equals(owner) && own.database().equals(database), "user/database not read from the session: " + own);
               check(admins != null && own != null && !admins.server().isBlank() && admins.server().equals(own.server()), "server identity differs on one server");
               byte[] salt = new byte[32];
               as.execute("SET ROLE " + reader);
               var role = MetadataScope.verify("ds", MetadataScope.POSTGRESQL, user);
               check(role != null && role.role().equals(reader) && role.principal().equals(owner), "SET ROLE not reflected: " + role);
               check(role != null && own != null && !role.shard(salt).equals(own.shard(salt)), "SET ROLE kept the shard");
               as.execute("RESET ROLE; SET search_path TO pg_catalog");
               var path = MetadataScope.verify("ds", MetadataScope.POSTGRESQL, user);
               check(path != null && own != null && !path.shard(salt).equals(own.shard(salt)), "search_path change kept the shard");
               check(admins != null && own != null && !admins.shard(salt).equals(own.shard(salt)), "another user and database kept the shard");

               // #86: the live check before a saved name is inserted: exact schema and name, and any current privilege.
               var exists = MetadataSuggestions.Confirmation.EXISTS;
               as.execute("RESET ROLE; SET search_path TO public");
               as.execute("CREATE TABLE public.saved_probe (id int)");
               check(MetadataSuggestions.confirmPostgres(user, "public", "saved_probe") == exists, "owner: saved name exists");
               check(MetadataSuggestions.confirmPostgres(user, "sales", "saved_probe") != exists, "another schema");
               check(MetadataSuggestions.confirmPostgres(user, "public", "SAVED_PROBE") != exists, "case-exact name");
               as.execute("SET ROLE " + reader);
               check(MetadataSuggestions.confirmPostgres(user, "public", "saved_probe") != exists, "a role without privilege");
               as.execute("RESET ROLE; GRANT SELECT ON public.saved_probe TO " + reader + "; SET ROLE " + reader);
               check(MetadataSuggestions.confirmPostgres(user, "public", "saved_probe") == exists, "after GRANT");
               as.execute("RESET ROLE; REVOKE ALL ON public.saved_probe FROM " + reader + "; SET ROLE " + reader);
               check(MetadataSuggestions.confirmPostgres(user, "public", "saved_probe") != exists, "after REVOKE");
               as.execute("RESET ROLE; DROP TABLE public.saved_probe");
               check(MetadataSuggestions.confirmPostgres(user, "public", "saved_probe") != exists, "after DROP");
               user.close();
               check(MetadataScope.verify("ds", MetadataScope.POSTGRESQL, user) == null, "a closed session must have no identity");
            }
         } finally {
            sql.execute("DROP DATABASE IF EXISTS " + database);
            sql.execute("DROP ROLE IF EXISTS " + owner);
            sql.execute("DROP ROLE IF EXISTS " + reader);
         }
      }
      System.out.println("Metadata index identity on PostgreSQL passed");
   }
}
