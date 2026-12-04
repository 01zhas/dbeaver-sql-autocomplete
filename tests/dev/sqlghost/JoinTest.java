package dev.sqlghost;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;

public class JoinTest {
   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static String inline(List<String> conditions, String leftExpression) {
      return JoinSuggestions.inlinePredicate(conditions.stream().map(c -> "F:" + c + "\tfk").toList(), leftExpression);
   }

   private static void test(Connection db, String schema) throws Exception {
      var statement = db.createStatement();
      statement.execute("DROP TABLE IF EXISTS sg_child");
      statement.execute("DROP TABLE IF EXISTS sg_parent");
      statement.execute("CREATE TABLE sg_parent (a INTEGER, b INTEGER, PRIMARY KEY(a,b), UNIQUE(a))");
      statement.execute("CREATE TABLE sg_child (a INTEGER, b INTEGER, CONSTRAINT sg_fk_pair FOREIGN KEY(a,b) REFERENCES sg_parent(a,b), CONSTRAINT sg_fk_single FOREIGN KEY(a) REFERENCES sg_parent(a))");
      String query = "select * from sg_parent p join sg_child c on ";
      var site = JoinSuggestions.detect(query, query.length());
      check(site != null, "JOIN not detected");
      String qualifiedQuery = "select * from public.sg_parent p join public.sg_child c on ";
      var qualified = JoinSuggestions.detect(qualifiedQuery, qualifiedQuery.length());
      check(qualified != null && "public".equals(qualified.leftSchema()) && "public".equals(qualified.rightSchema()), "Qualified JOIN");
      List<String> values = JoinSuggestions.read(db.getMetaData(), db.getCatalog(), schema, site);
      check(values.contains("c.\"a\" = p.\"a\" AND c.\"b\" = p.\"b\""), "Composite foreign key: " + values);
      check(values.contains("c.\"a\" = p.\"a\""), "Single foreign key: " + values);
      check(values.size() == 2, "Distinct foreign keys: " + values);
      if (!db.getMetaData().getDatabaseProductName().equalsIgnoreCase("SQLite")) {
         check(JoinSuggestions.readNamed(db.getMetaData(), db.getCatalog(), schema, site).stream().anyMatch(key -> key.name().equals("sg_fk_pair")), "Named constraint");
      }
      statement.execute("CREATE TABLE sg_employee (id INTEGER PRIMARY KEY, manager_id INTEGER, FOREIGN KEY(manager_id) REFERENCES sg_employee(id))");
      var self = new JoinSuggestions.Site("sg_employee", "worker", "sg_employee", "manager");
      var selfKeys = JoinSuggestions.read(db.getMetaData(), db.getCatalog(), schema, self);
      check(selfKeys.stream().anyMatch(key -> key.contains("worker.") && key.contains("manager.")), "Self JOIN must use both aliases: " + selfKeys);
      statement.execute("DROP TABLE sg_employee");
      statement.execute("CREATE TABLE sg_unrelated (id INTEGER)");
      var noLink = new JoinSuggestions.Site("sg_parent", "p", "sg_unrelated", "u");
      check(JoinSuggestions.read(db.getMetaData(), db.getCatalog(), schema, noLink).isEmpty(), "Unrelated tables");
      statement.execute("CREATE TABLE sg_quoted (\"Mixed Name\" INTEGER)");
      var quoted = SqlCompletionContext.detect("select x.\"Mixed from sg_quoted x", "select x.\"Mixed".length());
      check(quoted != null, "Incomplete quoted target");
      var quotedNames = JdbcNames.read(db.getMetaData(), db.getCatalog(), schema, quoted, "Mixed");
      check(quotedNames.contains("Mixed Name"), "Quoted metadata name: " + quotedNames);
      statement.execute("CREATE TABLE sg_orders (id INTEGER, customer_id INTEGER, code VARCHAR(20))");
      statement.execute("CREATE TABLE customers (id BIGINT, code VARCHAR(20), other DATE)");
      var matching = new JoinSuggestions.Site("sg_orders", "o", "customers", "c");
      List<String> similar = JoinSuggestions.similar(db.getMetaData(), db.getCatalog(), schema, matching);
      check(similar.contains("o.\"customer_id\" = c.\"id\""), "Related ID match: " + similar);
      check(similar.contains("o.\"code\" = c.\"code\""), "Same-name match: " + similar);
      check(!similar.contains("o.\"id\" = c.\"id\""), "Unrelated generic IDs: " + similar);
      // Two foreign keys to the same table (two roles) must both be offered, each with its own column.
      statement.execute("CREATE TABLE sg_airport (id INTEGER PRIMARY KEY)");
      statement.execute("CREATE TABLE sg_flight (id INTEGER PRIMARY KEY, origin INTEGER, destination INTEGER, "
         + "CONSTRAINT sg_fk_origin FOREIGN KEY(origin) REFERENCES sg_airport(id), "
         + "CONSTRAINT sg_fk_destination FOREIGN KEY(destination) REFERENCES sg_airport(id))");
      var roles = JoinSuggestions.read(db.getMetaData(), db.getCatalog(), schema, new JoinSuggestions.Site("sg_flight", "f", "sg_airport", "ap"));
      check(roles.size() == 2 && roles.contains("f.\"origin\" = ap.\"id\"") && roles.contains("f.\"destination\" = ap.\"id\""),
         "Both roles: " + roles);
      // Issue #18: automatic Ghost Text only for exactly one foreign key; roles, pairs and self-joins abstain.
      check(inline(roles, null) == null, "two roles abstain");
      check(inline(values, null) == null, "composite and single key on the same pair abstain");
      check(selfKeys.size() < 2 || inline(selfKeys, null) == null, "ambiguous self-join abstains: " + selfKeys);
      check(JoinSuggestions.inlinePredicate(similar.stream().map(c -> "M:" + c).toList(), null) == null, "name similarity alone abstains");
      statement.execute("CREATE TABLE sg_one (id INTEGER PRIMARY KEY)");
      statement.execute("CREATE TABLE sg_many (id INTEGER PRIMARY KEY, one_id INTEGER REFERENCES sg_one(id))");
      var single = JoinSuggestions.read(db.getMetaData(), db.getCatalog(), schema, new JoinSuggestions.Site("sg_one", "o", "sg_many", "m"));
      String predicate = inline(single, null);
      check("m.\"one_id\" = o.\"id\"".equals(predicate), "single foreign key inline: " + single + " -> " + predicate);
      check("o.\"id\"".equals(inline(single, "m.one_id")), "right side after a typed left column: " + inline(single, "m.one_id"));
      check(inline(single, "m.id") == null, "unrelated left column abstains");
      String sql = "SELECT * FROM sg_one o JOIN sg_many m ON ";
      var sites = JoinSuggestions.query(sql).sites();
      check(sites.size() == 1 && sites.getFirst().rightAlias().equals("m"), "automatic JOIN site: " + sites);
      check(!PredictionPipeline.rule(sql, sql.length(), List.of(new CompletionChoices.Choice(predicate, predicate, null, false))).isEmpty(),
         "inline predicate passes the insertion validator");
      var cteSites = JoinSuggestions.query("WITH recent AS (SELECT 1) SELECT * FROM sg_one o JOIN sg_many m ON ").sites();
      check(cteSites.size() == 1 && JoinSuggestions.read(db.getMetaData(), db.getCatalog(), schema, cteSites.getFirst()).equals(single),
         "foreign key in a CTE statement: " + cteSites);
      // Issue #37: a non-unique child key repeats parent rows; a unique or primary child key does not.
      statement.execute("CREATE TABLE sg_order (id INTEGER PRIMARY KEY, total REAL)");
      statement.execute("CREATE TABLE sg_item (id INTEGER PRIMARY KEY, order_id INTEGER, CONSTRAINT sg_fk_item FOREIGN KEY(order_id) REFERENCES sg_order(id))");
      statement.execute("CREATE TABLE sg_detail (order_id INTEGER PRIMARY KEY, CONSTRAINT sg_fk_detail FOREIGN KEY(order_id) REFERENCES sg_order(id))");
      statement.execute("CREATE TABLE sg_invoice (id INTEGER PRIMARY KEY, order_id INTEGER, CONSTRAINT sg_fk_invoice FOREIGN KEY(order_id) REFERENCES sg_order(id))");
      statement.execute("CREATE UNIQUE INDEX sg_invoice_order ON sg_invoice(order_id)");
      statement.execute("CREATE TABLE sg_note (id INTEGER PRIMARY KEY, order_id INTEGER, active INTEGER, CONSTRAINT sg_fk_note FOREIGN KEY(order_id) REFERENCES sg_order(id))");
      statement.execute("CREATE UNIQUE INDEX sg_note_active ON sg_note(order_id) WHERE active = 1");
      java.util.function.BiFunction<String, String, JoinSuggestions.ForeignKey> key = (child, alias) -> {
         try {
            var keys = JoinSuggestions.readNamed(db.getMetaData(), db.getCatalog(), schema, new JoinSuggestions.Site("sg_order", "o", child, alias));
            check(keys.size() == 1, "one key to " + child + ": " + keys);
            return keys.getFirst();
         } catch (java.sql.SQLException e) { throw new RuntimeException(e); }
      };
      var item = key.apply("sg_item", "i");
      check(item.cardinality() == JoinSuggestions.Cardinality.MANY && "o".equals(item.parent()) && "i".equals(item.child()), "order items: " + item);
      check(key.apply("sg_detail", "d").cardinality() == JoinSuggestions.Cardinality.ONE, "primary key child");
      check(key.apply("sg_invoice", "v").cardinality() == JoinSuggestions.Cardinality.ONE, "unique index child");
      check(key.apply("sg_note", "n").cardinality() == JoinSuggestions.Cardinality.MANY, "partial unique index is not proof: " + key.apply("sg_note", "n"));
      // Issue #32: index evidence per side, from the PK or a full leading index; never inferred from the FK itself.
      check(!item.childIndexed() && item.parentIndexed(), "FK without referencing index: " + item);
      var detail = key.apply("sg_detail", "d");
      check(detail.childIndexed() && detail.parentIndexed()
         && JoinSuggestions.indexNote(true, true, "d", "o").equals("indexed on both sides"), "primary key on both sides: " + detail);
      check(key.apply("sg_invoice", "v").childIndexed(), "unique index child");
      check(!key.apply("sg_note", "n").childIndexed(), "partial index is not evidence");
      statement.execute("CREATE TABLE sg_line (id INTEGER PRIMARY KEY, order_id INTEGER, pos INTEGER, CONSTRAINT sg_fk_line FOREIGN KEY(order_id) REFERENCES sg_order(id))");
      statement.execute("CREATE INDEX sg_line_order_pos ON sg_line(order_id, pos)");
      statement.execute("CREATE TABLE sg_ship (id INTEGER PRIMARY KEY, order_id INTEGER, at TEXT, CONSTRAINT sg_fk_ship FOREIGN KEY(order_id) REFERENCES sg_order(id))");
      statement.execute("CREATE INDEX sg_ship_at_order ON sg_ship(at, order_id)");
      check(key.apply("sg_line", "l").childIndexed(), "composite index led by the key column");
      check(!key.apply("sg_ship", "s").childIndexed(), "key column in second position is not leading");
      check(JoinSuggestions.indexNote(false, true, "i", "o").equals("indexed on o side") && JoinSuggestions.indexNote(false, false, "i", "o").isEmpty(),
         "notes: unknown or unindexed stays silent");
      check(!JoinSuggestions.leads(null, java.util.Set.of("order_id")), "unreadable metadata is not evidence");
      // Two role FKs to the same parent stay separate alternatives.
      statement.execute("CREATE TABLE sg_transfer (id INTEGER PRIMARY KEY, from_order INTEGER, to_order INTEGER, "
         + "CONSTRAINT sg_fk_from FOREIGN KEY(from_order) REFERENCES sg_order(id), CONSTRAINT sg_fk_to FOREIGN KEY(to_order) REFERENCES sg_order(id))");
      statement.execute("CREATE INDEX sg_transfer_to ON sg_transfer(to_order)");
      var transferKeys = JoinSuggestions.readNamed(db.getMetaData(), db.getCatalog(), schema, new JoinSuggestions.Site("sg_order", "o", "sg_transfer", "t"));
      check(transferKeys.size() == 2 && transferKeys.stream().filter(JoinSuggestions.ForeignKey::childIndexed).count() == 1, "role FKs: " + transferKeys);
      String sum = "SELECT SUM(o.total) FROM sg_order o JOIN sg_item i ON ";
      check(JoinSuggestions.multiplicationNote(item.cardinality(), "o", "i", sum)
         .equals("one o row can match several i rows; SUM over o columns counts each o row once per match"), "SUM note");
      check(JoinSuggestions.multiplicationNote(item.cardinality(), "o", "i", "SELECT COUNT(DISTINCT o.id) FROM sg_order o JOIN sg_item i ON ")
         .equals("one o row can match several i rows"), "DISTINCT aggregate is not flagged");
      check(JoinSuggestions.multiplicationNote(JoinSuggestions.Cardinality.ONE, "o", "d", sum).equals("at most one d row per o row"), "one note");
      check(JoinSuggestions.multiplicationNote(JoinSuggestions.Cardinality.UNKNOWN, "o", "i", sum).isEmpty(), "unknown stays silent");
      // The repetition is real: one order of 100 with two items sums to 200 after the JOIN.
      statement.execute("INSERT INTO sg_order VALUES (1, 100)");
      statement.execute("INSERT INTO sg_item VALUES (1, 1), (2, 1)");
      try (var rows = statement.executeQuery(sum + item.condition())) { rows.next(); check(rows.getDouble(1) == 200, "multiplied sum " + rows.getDouble(1)); }
      for (String table : List.of("sg_note", "sg_invoice", "sg_detail", "sg_item", "sg_order")) statement.execute("DROP TABLE " + table);
      statement.execute("DROP TABLE sg_many");
      statement.execute("DROP TABLE sg_one");
      statement.execute("DROP TABLE sg_flight");
      statement.execute("DROP TABLE sg_airport");
      statement.execute("DROP TABLE customers");
      statement.execute("DROP TABLE sg_orders");
      statement.execute("DROP TABLE sg_quoted");
      statement.execute("DROP TABLE sg_unrelated");
      statement.execute("DROP TABLE sg_child");
      statement.execute("DROP TABLE sg_parent");
   }

   public static void main(String[] args) throws Exception {
      try (var db = DriverManager.getConnection("jdbc:sqlite::memory:")) { test(db, null); }
      if (args.length > 0) try (var db = DriverManager.getConnection(args[0], "agent", "")) { test(db, "public"); }
      check(JoinSuggestions.detect("select * from x join y on x.id = ", 33) == null, "Already started expression");
      String chain = "select * from customers c join orders o on c.id = o.customer_id join items i on ";
      var sites = JoinSuggestions.detectSites(chain, chain.length());
      check(sites.size() == 2 && sites.get(0).leftAlias().equals("c") && sites.get(1).leftAlias().equals("o") && sites.get(0).rightAlias().equals("i"), "JOIN chain: " + sites);
      String finished = chain + "o.id = i.order_id";
      check(JoinSuggestions.detectSites(finished, finished.length()).isEmpty(), "Completed condition must not suggest another equality");
      var partial = JoinSuggestions.query("select * from customers c join orders o on o.customer_id = ");
      check(partial.sites().size() == 1 && "o.customer_id".equals(partial.leftExpression()), "Partial ON: " + partial);
      check("c.\"id\"".equals(JoinSuggestions.rightSide("o.\"customer_id\" = c.\"id\"", partial.leftExpression())), "Only insert right expression");
      check(JoinSuggestions.rightSide("o.\"customer_id\" = c.\"id\" AND o.\"other\" = c.\"other\"", partial.leftExpression()) == null, "Do not truncate composite key");
      String nested = "select * from (select * from customers) c join orders o on ";
      check(JoinSuggestions.detectSites(nested, nested.length()).isEmpty(), "Nested relation must not be guessed");
      // Issue #4: only FROM/JOIN decide the pair; the projection must not hide it.
      for (String projection : List.of("*", "a.id", "COUNT(*)", "/* report */ a.id", "'label'", "\"a\".id",
            "(SELECT max(x) FROM other) AS m", "a.id -- note\n", "'it''s; FROM x'")) {
         var found = JoinSuggestions.query("SELECT " + projection + " FROM album a JOIN artist r ON ").sites();
         check(found.equals(List.of(new JoinSuggestions.Site("album", "a", "artist", "r"))), "Projection " + projection + ": " + found);
      }
      // Comments before the statement are part of the editor's statement text and must not hide the pair.
      for (String leading : List.of("-- report\n", "-- one\n-- two\n\n", "/* report */ ", "/* a\n b */\n-- c\n"))
         check(JoinSuggestions.query(leading + "SELECT *\nFROM album a\nJOIN artist r ON ").sites()
            .equals(List.of(new JoinSuggestions.Site("album", "a", "artist", "r"))), "Leading comment " + leading);
      for (String unsafe : List.of("SELECT COUNT(*) FROM album a /* x */ JOIN artist r ON ", "-- x\nSELECT * FROM album a -- y\nJOIN artist r ON ", "SELECT 'x' FROM album a JOIN (SELECT 1) r ON ",
            "SELECT 'x' FROM (SELECT * FROM album) a JOIN artist r ON ", "SELECT COUNT(* FROM album a JOIN artist r ON ",
            "SELECT 'open FROM album a JOIN artist r ON "))
         check(JoinSuggestions.query(unsafe).sites().isEmpty(), "Unsafe JOIN text must abstain: " + unsafe);
      // Issue #29: CTE statements, subqueries and comma lists pair real tables from the scope at the caret.
      var albumArtist = List.of(new JoinSuggestions.Site("album", "a", "artist", "r"));
      for (String scoped : List.of("WITH x AS (SELECT 1) SELECT * FROM album a JOIN artist r ON ",
            "SELECT * FROM (SELECT * FROM album a JOIN artist r ON ", "SELECT * FROM genre g, album a JOIN artist r ON ",
            "WITH x AS (SELECT 1) SELECT * FROM x JOIN album a ON 1 = 1 JOIN artist r ON ",
            "SELECT * FROM t WHERE id IN (SELECT a.id FROM album a\nLEFT JOIN artist r ON "))
         check(JoinSuggestions.query(scoped).sites().equals(albumArtist), "Scoped JOIN " + scoped + ": " + JoinSuggestions.query(scoped).sites());
      check(JoinSuggestions.query("WITH x AS (SELECT 1) SELECT * FROM album a JOIN genre g ON a.GenreId = g.GenreId JOIN artist r ON ").sites()
         .equals(List.of(new JoinSuggestions.Site("album", "a", "artist", "r"), new JoinSuggestions.Site("genre", "g", "artist", "r"))), "Chain in a CTE statement");
      check(JoinSuggestions.query("WITH x AS (SELECT 1) SELECT * FROM main.album a JOIN artist r ON ").sites()
         .equals(List.of(new JoinSuggestions.Site("main", "album", "a", null, "artist", "r"))), "Schema-qualified relation");
      check(JoinSuggestions.query("WITH x AS (SELECT 1) SELECT * FROM album a JOIN x ON ").sites().isEmpty(), "joined CTE abstains");
      var partialCte = JoinSuggestions.query("WITH x AS (SELECT 1) SELECT * FROM album a JOIN artist r ON a.id = ");
      check(partialCte.sites().equals(albumArtist) && "a.id".equals(partialCte.leftExpression()), "partial ON in a CTE statement: " + partialCte);
      // A CTE may shadow a physical table: its keys must not be used; derived tables are never paired.
      for (String scoped : List.of("WITH artist AS (SELECT 1 AS id) SELECT * FROM album a JOIN artist r ON ",
            "WITH album AS (SELECT 1 AS id) SELECT * FROM album a JOIN artist r ON ",
            "WITH x AS (SELECT 1) SELECT * FROM album a JOIN (SELECT 1) r ON ",
            "WITH x AS (SELECT 1) SELECT * FROM \"Album\" a JOIN artist r ON ",
            "WITH x AS (SELECT 1) SELECT * FROM album a JOIN artist r ON a.id = r.id AND ",
            "WITH x AS (SELECT 1) SELECT * FROM album a JOIN artist r ONLY "))
         check(JoinSuggestions.query(scoped).sites().isEmpty(), "Scoped JOIN must abstain: " + scoped + " " + JoinSuggestions.query(scoped).sites());
      // Line breaks anywhere in FROM/JOIN keep the pair.
      check(JoinSuggestions.query("SELECT\n  *\nFROM\n  album a\n  JOIN\n  artist r\n  ON\n  ").sites()
         .equals(List.of(new JoinSuggestions.Site("album", "a", "artist", "r"))), "Multiline JOIN");
      System.out.println("JOIN foreign key scenarios passed");
   }
}
