package dev.sqlghost;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * #38: the temporary-relation registry against real server visibility. Each statement runs on a real JDBC session; as
 * DBeaver's query manager does, only statements that ended without an error reach the registry, followed by the
 * session's commit and rollback events. After every step the registry must equal what the server itself shows to the
 * creating session, and a second physical session must see nothing. Synthetic names only.
 */
public class TempRelationsTest {
   private static final List<String> failures = new ArrayList<>();

   private static void check(boolean condition, String message) {
      if (!condition) failures.add(message);
   }

   private interface Server {
      Connection open() throws SQLException;
      /** Temporary relations visible to the session, lower-case, sorted. */
      List<String> temporary(Connection db) throws SQLException;
      /** Columns a query of the unqualified name sees (the temporary relation shadows a permanent one). */
      List<String> columns(Connection db, String relation) throws SQLException;
   }

   private static final class Session {
      final Connection db;
      final TempRelations registry;

      Session(Connection db, TempRelations registry) {
         this.db = db;
         this.registry = registry;
      }

      boolean run(String sql) {
         try (var statement = db.createStatement()) {
            statement.execute(sql);
         } catch (SQLException e) {
            return false;
         }
         try {
            registry.executed(this, sql, db.getAutoCommit());
         } catch (SQLException e) {
            throw new IllegalStateException(e);
         }
         return true;
      }

      void commit() throws SQLException {
         db.commit();
         registry.committed(this);
      }

      void rollback() throws SQLException {
         db.rollback();
         registry.rolledBack(this);
      }
   }

   private static List<String> sorted(List<String> names) {
      return names.stream().map(name -> name.toLowerCase(Locale.ROOT)).sorted().toList();
   }

   private static void same(String step, Server server, Session creator, Session other) throws SQLException {
      var expected = server.temporary(creator.db);
      var actual = sorted(creator.registry.names(creator, "sgt_"));
      check(actual.equals(expected), step + ": creator registry " + actual + " vs server " + expected);
      for (String name : expected) {
         var known = creator.registry.columns(creator, name);
         if (known != null) check(sorted(known).equals(sorted(server.columns(creator.db, name))),
            step + ": columns of " + name + " " + known + " vs " + server.columns(creator.db, name));
      }
      check(server.temporary(other.db).isEmpty(), step + ": the other session sees no temporary relation");
      check(creator.registry.names(other, "").isEmpty(), step + ": the registry offers nothing to the other session");
   }

   private static void scenario(String label, Server server, boolean postgres) throws SQLException {
      var registry = new TempRelations();
      try (var a = server.open(); var b = server.open()) {
         var creator = new Session(a, registry);
         var other = new Session(b, registry);
         try (var setup = a.createStatement()) {
            setup.execute("DROP TABLE IF EXISTS sgt_shadow");
            setup.execute("CREATE TABLE sgt_shadow (permanent_col INTEGER)");
         }
         same(label + " start", server, creator, other);
         check(creator.run("CREATE TEMP TABLE sgt_recent (order_id INTEGER, total NUMERIC(10, 2) DEFAULT 0, PRIMARY KEY (order_id))"), "create");
         same(label + " create", server, creator, other);
         check(!creator.run("CREATE TEMP TABLE sgt_recent (x INTEGER)"), "duplicate create fails");
         check(!creator.run("CREATE TEMP TABLE sgt_bad (x INTEGER REFERENCES sgt_missing_parent(id) CHECK (x >)"), "invalid DDL fails");
         same(label + " failed DDL", server, creator, other);
         check(creator.run("CREATE TEMPORARY TABLE sgt_shadow (temp_col INTEGER, other_col TEXT)"), "shadowing create");
         same(label + " shadow", server, creator, other);
         check(creator.run("CREATE TEMP TABLE sgt_copy AS SELECT 1 AS one"), "create as select");
         check(creator.registry.columns(creator, "sgt_copy") == null, "columns of CREATE AS are not guessed");
         same(label + " create as", server, creator, other);
         check(creator.run("DROP TABLE sgt_copy"), "drop");
         same(label + " drop", server, creator, other);

         a.setAutoCommit(false);
         check(creator.run("CREATE TEMP TABLE sgt_rolled (id INTEGER)"), "create in a transaction");
         same(label + " open transaction", server, creator, other);
         creator.rollback();
         same(label + " rollback", server, creator, other);
         check(creator.run("CREATE TEMP TABLE sgt_kept (id INTEGER)"), "create to commit");
         if (postgres) check(creator.run("CREATE TEMP TABLE sgt_once (id INTEGER) ON COMMIT DROP"), "ON COMMIT DROP");
         same(label + " before commit", server, creator, other);
         creator.commit();
         same(label + " commit", server, creator, other);
         a.setAutoCommit(true);
         if (postgres) {
            check(creator.run("CREATE TEMP TABLE sgt_gone (id INTEGER) ON COMMIT DROP"), "ON COMMIT DROP under autocommit");
            same(label + " autocommit ON COMMIT DROP", server, creator, other);
         }
         check(creator.run("ALTER TABLE sgt_kept ADD COLUMN extra INTEGER"), "alter");
         same(label + " alter", server, creator, other);
         check(creator.run("ALTER TABLE sgt_kept RENAME TO sgt_renamed"), "rename");
         same(label + " rename", server, creator, other);
      }
      // Reconnect: a new physical session has no temporary relations, and DBeaver reopens the context.
      try (var a = server.open(); var b = server.open()) {
         var creator = new Session(a, registry);
         same(label + " reconnect", server, creator, new Session(b, registry));
         try (var cleanup = a.createStatement()) {
            cleanup.execute("DROP TABLE IF EXISTS sgt_shadow");
         }
      }
   }

   private static Server postgres(String url) {
      return new Server() {
         public Connection open() throws SQLException {
            return DriverManager.getConnection(url);
         }

         public List<String> temporary(Connection db) throws SQLException {
            return names(db, "SELECT relname FROM pg_class WHERE relnamespace = pg_my_temp_schema() AND relkind IN ('r', 'v', 'p') "
               + "AND relname LIKE 'sgt\\_%' ORDER BY 1");
         }

         public List<String> columns(Connection db, String relation) throws SQLException {
            try (var rows = db.createStatement().executeQuery("SELECT * FROM " + relation + " WHERE false")) {
               var meta = rows.getMetaData();
               List<String> columns = new ArrayList<>();
               for (int i = 1; i <= meta.getColumnCount(); i++) columns.add(meta.getColumnName(i));
               return columns;
            }
         }
      };
   }

   private static Server sqlite(String file) {
      return new Server() {
         public Connection open() throws SQLException {
            return DriverManager.getConnection("jdbc:sqlite:" + file);
         }

         public List<String> temporary(Connection db) throws SQLException {
            return names(db, "SELECT lower(name) FROM sqlite_temp_master WHERE type IN ('table', 'view') AND name LIKE 'sgt\\_%' ESCAPE '\\' ORDER BY 1");
         }

         public List<String> columns(Connection db, String relation) throws SQLException {
            return names(db, "SELECT name FROM pragma_table_info('" + relation + "')");
         }
      };
   }

   private static List<String> names(Connection db, String sql) throws SQLException {
      List<String> names = new ArrayList<>();
      try (var rows = db.createStatement().executeQuery(sql)) {
         while (rows.next()) names.add(rows.getString(1));
      }
      return names;
   }

   private static void units() {
      var temp = new TempRelations();
      Object a = new Object(), b = new Object();
      temp.executed(a, "-- staging\nCREATE TEMP TABLE IF NOT EXISTS pg_temp.Sgt_Stage (\"id\" bigint, note text DEFAULT 'a,b', CONSTRAINT c CHECK (id > 0))", true);
      check(temp.names(a, "sgt").equals(List.of("Sgt_Stage")) && temp.names(a, "x").isEmpty() && temp.names(b, "").isEmpty(), "names by prefix and session");
      check(List.of("id", "note").equals(temp.columns(a, "SGT_STAGE")), "columns, quoted and constraint-free: " + temp.columns(a, "SGT_STAGE"));
      temp.executed(a, "CREATE TEMP TABLE \"MixedCase\" (id int)", true);
      check(temp.names(a, "").size() == 1, "a quoted mixed-case name is left out");
      temp.executed(a, "CREATE TEMP TABLE sgt_like (LIKE base INCLUDING ALL)", true);
      check(temp.names(a, "sgt_like").size() == 1 && temp.columns(a, "sgt_like") == null, "LIKE: name only");
      temp.executed(a, "CREATE TABLE sgt_permanent (id int)", true);
      check(temp.names(a, "sgt_perm").isEmpty(), "permanent tables come from the catalog");
      temp.executed(a, "DROP TABLE IF EXISTS sgt_like, pg_temp.sgt_stage CASCADE", true);
      check(temp.names(a, "").isEmpty(), "DROP of several names");

      temp.executed(a, "CREATE TEMP TABLE sgt_orders (order_id int, total int)", true);
      var none = new MetadataSuggestions.Result(List.of(), List.of("sgt_order_archive", "sgt_orders"), null, true);
      var unqualified = new SqlCompletionContext.Target(null, null, "sgt_o", null);
      var merged = MetadataSuggestions.withTemporary(temp, a, unqualified, null, none);
      check(merged.names().equals(List.of("sgt_orders", "sgt_order_archive")), "temporary first, no duplicate: " + merged.names());
      check(MetadataSuggestions.withTemporary(temp, b, unqualified, null, none) == none, "another session: catalog only");
      var qualified = new SqlCompletionContext.Target(null, new SqlCompletionContext.Name("sales", false), "sgt_o", null);
      check(MetadataSuggestions.withTemporary(temp, a, qualified, null, none) == none, "another schema: catalog only");
      var tempSchema = new SqlCompletionContext.Target(null, new SqlCompletionContext.Name("pg_temp", false), "sgt_o", null);
      check(MetadataSuggestions.withTemporary(temp, a, tempSchema, null, none).names().contains("sgt_orders"), "pg_temp schema");
      var catalogColumns = new MetadataSuggestions.Result(List.of(), List.of("permanent_col"), null, true);
      var column = new SqlCompletionContext.Target(new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("sgt_orders", false)), null, "to", null);
      var shadowed = MetadataSuggestions.withTemporary(temp, a, column, null, catalogColumns);
      check(shadowed.names().equals(List.of("order_id", "total")) && shadowed.suffixes().equals(List.of("tal")), "temporary columns shadow: " + shadowed);
      var schemaColumn = new SqlCompletionContext.Target(new SqlCompletionContext.Relation(null, new SqlCompletionContext.Name("public", false),
         new SqlCompletionContext.Name("sgt_orders", false)), null, "", null);
      check(MetadataSuggestions.withTemporary(temp, a, schemaColumn, null, catalogColumns) == catalogColumns, "qualified permanent relation");
      temp.reset(a);
      check(temp.names(a, "").isEmpty(), "reset");
   }

   /** #112: a table or view the session created is offered at once, in its schema, for a limited time. */
   /** Codex on #122: ALTER keeps a permanent relation's schema and expiry; a no-op IF NOT EXISTS proves no columns. */
   private static void codexFindings() {
      long now = 1_000_000;
      var temp = new TempRelations(() -> now);
      Object a = new Object();
      java.util.function.BooleanSupplier auto = () -> true;
      temp.executed(a, "CREATE TABLE sales.orders (id int)", auto, "public");
      temp.executed(a, "ALTER TABLE sales.orders ADD COLUMN total int", auto, "public");
      check(temp.names(a, "ord").isEmpty(), "an altered permanent relation must not become a temporary name: " + temp.names(a, "ord"));
      check(temp.createdNames(a, "ord", "sales", "public", now).contains("orders"), "schema survives ALTER");
      check(temp.createdNames(a, "ord", "sales", "public", now + TempRelations.PERMANENT_TTL_MS + 1).isEmpty(), "expiry survives ALTER");
      check(temp.createdColumns(a, "orders", "sales", "public", now) == null, "columns are unknown after ALTER");
      temp.executed(a, "CREATE TABLE IF NOT EXISTS audit_log (imaginary int)", auto, "public");
      check(temp.createdNames(a, "audit", null, "public", now).contains("audit_log"), "the relation itself is still offered");
      check(temp.createdColumns(a, "audit_log", null, "public", now) == null, "IF NOT EXISTS: columns unknown");
      temp.executed(a, "CREATE TABLE plain_tbl (real_col int)", auto, "public");
      check(List.of("real_col").equals(temp.createdColumns(a, "plain_tbl", null, "public", now)), "a plain CREATE keeps its columns");
      // Round 2: schema-qualified identity.
      temp.executed(a, "CREATE TABLE sales.orders2 (s_col int)", auto, "public");
      temp.executed(a, "CREATE TABLE archive.orders2 (a_col int)", auto, "public");
      check(List.of("s_col").equals(temp.createdColumns(a, "orders2", "sales", "public", now)), "sales.orders2 keeps its own columns");
      check(List.of("a_col").equals(temp.createdColumns(a, "orders2", "archive", "public", now)), "archive.orders2 keeps its own columns");
      temp.executed(a, "ALTER TABLE sales.orders2 RENAME TO old_orders", auto, "public");
      check(temp.createdNames(a, "old", "sales", "public", now).contains("old_orders"), "sales.orders2 renamed");
      check(List.of("a_col").equals(temp.createdColumns(a, "orders2", "archive", "public", now)), "archive.orders2 untouched by the rename");
      temp.executed(a, "DROP TABLE sales.old_orders", auto, "public");
      check(temp.createdNames(a, "old", "sales", "public", now).isEmpty(), "dropped by qualified name");
      check(temp.createdNames(a, "orders2", "archive", "public", now).contains("orders2"), "archive.orders2 survives DROP of sales.old_orders");
      // SET SCHEMA moves the hint.
      temp.executed(a, "CREATE TABLE sales.moved (m int)", auto, "public");
      temp.executed(a, "ALTER TABLE sales.moved SET SCHEMA archive", auto, "public");
      check(temp.createdNames(a, "moved", "sales", "public", now).isEmpty(), "gone from the old schema");
      check(temp.createdNames(a, "moved", "archive", "public", now).contains("moved"), "now in the new schema");
      // Repeated IF NOT EXISTS keeps what the session knows (temporary and permanent).
      temp.executed(a, "CREATE TEMP TABLE keep_me (real_col int)", auto, "public");
      temp.executed(a, "CREATE TEMP TABLE IF NOT EXISTS keep_me (imaginary int)", auto, "public");
      check(List.of("real_col").equals(temp.columns(a, "keep_me")), "temp IF NOT EXISTS must not overwrite columns: " + temp.columns(a, "keep_me"));
      temp.executed(a, "CREATE TABLE keep_perm (real_col int)", auto, "public");
      temp.executed(a, "CREATE TABLE IF NOT EXISTS keep_perm (imaginary int)", auto, "public");
      check(List.of("real_col").equals(temp.createdColumns(a, "keep_perm", null, "public", now)), "permanent IF NOT EXISTS must not overwrite columns");
      // Round 3: a rename inside a transaction is undone by a rollback; a temporary table shadows the permanent one.
      var tx = new TempRelations(() -> now);
      Object c = new Object();
      boolean[] txAuto = {true};
      java.util.function.BooleanSupplier state = () -> txAuto[0];
      tx.executed(c, "CREATE TABLE public.orders (id int)", state, "public");
      txAuto[0] = false;
      tx.executed(c, "ALTER TABLE public.orders RENAME TO renamed", state, "public");
      check(tx.createdNames(c, "renamed", "public", "public", now).contains("renamed"), "rename visible inside the transaction");
      check(tx.createdNames(c, "orders", "public", "public", now).isEmpty(), "old name hidden inside the transaction");
      tx.rolledBack(c);
      check(tx.createdNames(c, "renamed", "public", "public", now).isEmpty(), "rollback forgets the new name");
      check(tx.createdNames(c, "orders", "public", "public", now).isEmpty(),
         "a rollback (possibly to a savepoint) leaves no hint it cannot vouch for: the old name is forgotten too");
      txAuto[0] = true;
      tx.executed(c, "CREATE TABLE public.orders (id int)", state, "public");
      txAuto[0] = false;
      tx.executed(c, "ALTER TABLE public.orders RENAME TO kept", state, "public");
      tx.committed(c);
      check(tx.createdNames(c, "kept", "public", "public", now).contains("kept") && tx.createdNames(c, "orders", "public", "public", now).isEmpty(),
         "commit applies the rename");
      txAuto[0] = true;
      tx.executed(c, "CREATE TABLE public.shadow (id int)", state, "public");
      txAuto[0] = false;
      tx.executed(c, "CREATE TEMP TABLE shadow (t int)", state, "public");
      tx.executed(c, "ALTER TABLE shadow RENAME TO gone", state, "public");
      check(tx.createdNames(c, "shadow", "public", "public", now).contains("shadow"), "the permanent table keeps its name");
      check(tx.createdNames(c, "gone", "public", "public", now).isEmpty(), "no phantom permanent rename");
      check(tx.names(c, "gone").contains("gone"), "the temporary table was renamed");
   }

   private static void renameTable() {
      long now = 1_000_000;
      var temp = new TempRelations(() -> now);
      Object a = new Object();
      java.util.function.BooleanSupplier auto = () -> true;
      temp.executed(a, "CREATE TABLE sales.orders (id int)", auto, "sales");
      temp.executed(a, "RENAME TABLE sales.orders TO sales.archived", auto, "sales");
      check(temp.createdNames(a, "orders", "sales", "sales", now).isEmpty(), "the old name is forgotten after RENAME TABLE");
      check(temp.createdNames(a, "archived", "sales", "sales", now).contains("archived"), "the new name is offered");
      temp.executed(a, "CREATE TABLE sales.t1 (id int)", auto, "sales");
      temp.executed(a, "RENAME TABLE `sales`.`t1` TO `sales`.`t2`, archived TO archived2", auto, "sales");
      check(temp.createdNames(a, "t", "sales", "sales", now).equals(List.of("t2")), "backticks and several pairs: " + temp.createdNames(a, "t", "sales", "sales", now));
      check(temp.createdNames(a, "archived", "sales", "sales", now).equals(List.of("archived2")), "second pair applied");
   }

   /**
    * Invariant matrix (3.3.0 freeze): operation x transaction outcome x relation kind. Start state: public.t (permanent) or a
    * temporary t, committed. Exact result after autocommit or commit; after a rollback (possibly to a savepoint) the registry
    * may only forget, never name something the rollback undid.
    */
   private static void matrix() {
      long now = 1_000_000;
      String[][] operations = {
         {"ALTER TABLE t ADD COLUMN c int", "t", "", "t"},
         {"ALTER TABLE t RENAME TO u", "u", "", "u"},
         {"DROP TABLE t", "", "", ""},
         {"CREATE TABLE IF NOT EXISTS t (other int)", "t", "", "t"},
         {"ALTER TABLE public.t SET SCHEMA archive", "", "t", "t"},
      };
      for (boolean temporary : new boolean[] {false, true})
         for (String[] op : operations) {
            if (temporary && (op[0].contains("SET SCHEMA") || op[0].contains("public."))) continue;
            for (String outcome : new String[] {"autocommit", "commit", "rollback"}) {
               var registry = new TempRelations(() -> now);
               Object session = new Object();
               boolean[] auto = {true};
               registry.executed(session, temporary ? "CREATE TEMP TABLE t (id int)" : "CREATE TABLE public.t (id int)", () -> auto[0], "public");
               if (!outcome.equals("autocommit")) auto[0] = false;
               registry.executed(session, op[0], () -> auto[0], "public");
               if (outcome.equals("commit")) registry.committed(session);
               if (outcome.equals("rollback")) registry.rolledBack(session);
               List<String> publicNames = temporary ? registry.names(session, "") : registry.createdNames(session, "", "public", "public", now);
               List<String> archiveNames = temporary ? List.of() : registry.createdNames(session, "", "archive", "public", now);
               String label = (temporary ? "temp " : "permanent ") + op[0] + " / " + outcome + ": " + publicNames + " " + archiveNames;
               if (outcome.equals("rollback")) {
                  check(publicNames.stream().allMatch(n -> n.equals("t")) && archiveNames.isEmpty(), "rollback may only forget: " + label);
                  continue;
               }
               String expectedPublic = op[1], expectedArchive = op[2];
               check(publicNames.equals(expectedPublic.isEmpty() ? List.<String>of() : List.of(expectedPublic)), "public names: " + label);
               check(archiveNames.equals(expectedArchive.isEmpty() ? List.<String>of() : List.of(expectedArchive)), "archive names: " + label);
               if (op[0].startsWith("CREATE TABLE IF NOT EXISTS") && !temporary)
                  check(List.of("id").equals(registry.createdColumns(session, "t", "public", "public", now)), "IF NOT EXISTS keeps the known columns: " + label);
            }
         }
      // Schema and connection isolation: another session and another schema never see the hint.
      var isolated = new TempRelations(() -> now);
      Object one = new Object(), two = new Object();
      isolated.executed(one, "CREATE TABLE sales.t (id int)", () -> true, "public");
      check(isolated.createdNames(two, "", "sales", "public", now).isEmpty(), "another session sees nothing");
      check(isolated.createdNames(one, "", "other", "public", now).isEmpty(), "another schema sees nothing");
      isolated.reset(one);
      check(isolated.createdNames(one, "", "sales", "public", now).isEmpty(), "a reset session forgets its hints");
   }

   private static void quotedTargets() {
      long now = 1_000_000;
      var temp = new TempRelations(() -> now);
      Object a = new Object();
      java.util.function.BooleanSupplier auto = () -> true;
      temp.executed(a, "CREATE TABLE sales.orders (id int)", auto, "sales");
      temp.executed(a, "RENAME TABLE sales.orders TO sales.`Order Total`", auto, "sales");
      check(temp.createdNames(a, "", "sales", "sales", now).isEmpty(), "a rename target that needs quoting is not published: " + temp.createdNames(a, "", "sales", "sales", now));
      temp.executed(a, "CREATE TABLE \"Raw Events\" (id int)", auto, "sales");
      check(temp.createdNames(a, "", "sales", "sales", now).isEmpty(), "a created name that needs quoting is not published");
   }

   private static void created() {
      long t0 = 1_000_000;
      var temp = new TempRelations(() -> t0);
      Object a = new Object(), b = new Object();
      var none = new MetadataSuggestions.Result(List.of(), List.of("orders_archive"), null, true);
      var unqualified = new SqlCompletionContext.Target(null, null, "ord", null);
      var inSales = new SqlCompletionContext.Target(null, new SqlCompletionContext.Name("sales", false), "ord", null);
      temp.executed(a, "CREATE TABLE sales.orders_new (id int, total numeric)", true);
      temp.executed(a, "CREATE TABLE orders_local (id int)", () -> true, "sales");
      var inActive = MetadataSuggestions.withTemporary(temp, a, unqualified, null, none, "sales", t0);
      check(inActive.names().containsAll(List.of("orders_new", "orders_local", "orders_archive")), "created names in the active schema: " + inActive.names());
      check(MetadataSuggestions.withTemporary(temp, a, unqualified, null, none, "other", t0).names().contains("orders_local") == false,
         "an unqualified create belongs to the schema that was active, not to another one");
      check(!MetadataSuggestions.withTemporary(temp, a, unqualified, null, none, "other", t0).names().contains("orders_new"), "another active schema: not offered");
      check(MetadataSuggestions.withTemporary(temp, a, inSales, null, none, null, t0).names().contains("orders_new"), "qualified lookup");
      var inOther = new SqlCompletionContext.Target(null, new SqlCompletionContext.Name("archive", false), "ord", null);
      check(MetadataSuggestions.withTemporary(temp, a, inOther, null, none, "sales", t0) == none, "another schema: catalog only");
      check(MetadataSuggestions.withTemporary(temp, b, unqualified, null, none, "sales", t0) == none, "another session: catalog only");
      check(MetadataSuggestions.withTemporary(temp, a, unqualified, null, none, "sales", t0 + TempRelations.PERMANENT_TTL_MS + 60_000) == none, "hint expires");
      var column = new SqlCompletionContext.Target(new SqlCompletionContext.Relation(null, new SqlCompletionContext.Name("sales", false),
         new SqlCompletionContext.Name("orders_new", false)), null, "", null);
      var columns = MetadataSuggestions.withTemporary(temp, a, column, null, none, "sales", t0);
      check(columns.names().equals(List.of("id", "total")), "explicit columns of a created table: " + columns.names());
      temp.executed(a, "ALTER TABLE sales.orders_new ADD COLUMN note text", true);
      check(MetadataSuggestions.withTemporary(temp, a, column, null, none, "sales", t0) == none, "columns unknown after ALTER");
      temp.executed(a, "DROP TABLE sales.orders_new", true);
      check(!MetadataSuggestions.withTemporary(temp, a, inSales, null, none, null, t0).names().contains("orders_new"), "dropped table forgotten");
      temp.executed(a, "CREATE TABLE sales.orders_tx (id int)", false);
      check(MetadataSuggestions.withTemporary(temp, a, inSales, null, none, null, t0).names().contains("orders_tx"), "visible to its own transaction");
      temp.rolledBack(a);
      check(!MetadataSuggestions.withTemporary(temp, a, inSales, null, none, null, t0).names().contains("orders_tx"), "rollback forgets it");
      temp.executed(a, "CREATE VIEW sales.orders_v AS SELECT 1", true);
      check(MetadataSuggestions.withTemporary(temp, a, inSales, null, none, null, t0).names().contains("orders_v")
         && temp.createdColumns(a, "orders_v", "sales", null, t0) == null, "a view: name only");
      check(temp.names(a, "").isEmpty(), "created relations are not temporary relations");
      temp.reset(a);
      check(MetadataSuggestions.withTemporary(temp, a, unqualified, null, none, "sales", t0) == none, "reset");
   }

   public static void main(String[] args) throws Exception {
      units();
      codexFindings();
      renameTable();
      quotedTargets();
      matrix();
      created();
      var file = java.nio.file.Files.createTempFile("sgt", ".db");
      try {
         scenario("SQLite", sqlite(file.toString()), false);
      } finally {
         java.nio.file.Files.deleteIfExists(file);
      }
      if (args.length > 0) scenario("PostgreSQL", postgres(args[0]), true);
      if (!failures.isEmpty()) throw new AssertionError(failures.size() + " temporary relation failures:\n" + String.join("\n", failures));
      System.out.println("Temporary relations passed" + (args.length > 0 ? " (with PostgreSQL)" : ""));
   }
}
