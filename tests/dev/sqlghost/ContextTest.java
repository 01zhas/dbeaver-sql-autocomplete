package dev.sqlghost;

public class ContextTest {
   private static SqlCompletionContext.Analysis analysis(String sql) {
      int cursor = sql.indexOf('|');
      String text = sql.replace("|", "");
      return SqlCompletionContext.analyze(text, cursor, true);
   }

   private static SqlCompletionContext.Target target(String sql) {
      var analysis = analysis(sql);
      return analysis == null ? null : analysis.target();
   }

   private static void parts(String sql, String expected) {
      var actual = target(sql);
      String text = actual == null || actual.parts() == null ? "none" : actual.parts().stream()
         .map(part -> part.relation().table().text() + ":" + (part.localColumns() == null ? "null" : part.localColumns())).collect(java.util.stream.Collectors.joining(" "));
      if (!expected.replace(":[", ":[").equals(text.replace(", ", ","))) throw new AssertionError(sql + " expected " + expected + " got " + text);
   }

   private static void relation(String sql, String expected) {
      var actual = target(sql);
      if (actual == null || actual.relation() == null || !expected.equals(actual.relation().table().text()))
         throw new AssertionError(sql + " expected " + expected + " got " + actual);
   }

   private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

   public static void main(String[] args) {
      // #143: an explicit list before any FROM asks for column sources and must get "none", not an exception.
      for (String sql : new String[] {"select cas", "select a, cas", "select ", "select 1 where "})
         if (SqlCompletionContext.listSources(sql, sql.length(), null) != null) throw new AssertionError("no relation yet: " + sql);
      // A quoted name just opened, or not closed yet, is a name: it used to throw, which silenced every suggestion.
      for (String sql : new String[] {"select \"", "select \"a\".\"", "select x.\"c\" from \"", "select * from t join `", "select * from ["}) {
         PredictionEngine.context("c", "postgresql", "s", sql, sql.length(), "");
         SqlCompletionContext.qualifiers(sql, sql.length());
         SqlCompletionContext.normalizeAliases(sql, HistoryIndex.tokenize(sql));
      }
      boundaryCases();
      // Relations already written are read in the background; the one being typed and CTE names are not.
      check(SqlCompletionContext.writtenRelations("select * from tbl_1 x where ", 4).stream().map(r -> r.table().text()).toList().equals(java.util.List.of("tbl_1")), "written relation");
      check(SqlCompletionContext.writtenRelations("select * from tbl_1", 4).isEmpty(), "the relation being typed is not read yet");
      check(SqlCompletionContext.writtenRelations("select * from sales.t a join dwh.x.u b on ", 4).size() == 2, "joined relations");
      check(SqlCompletionContext.writtenRelations("with c as (select 1) select * from c where ", 4).isEmpty(), "common table expression");
      check(SqlCompletionContext.writtenRelations("select * from (select 1) q join t2 on ", 4).size() == 1, "a subquery is not a relation");
      for (String text : new String[] {"select extract(year from created_at) ", "-- from old_t\nselect 1 ", "select 'x from y z' ",
            "select substring(a from 2) ", "select 1 where a is distinct from b.c ", "with c(x) as (select 1) select * from c "})
         check(SqlCompletionContext.writtenRelations(text, 4).isEmpty(), "not a relation: " + text);
      columnAlias("select L.id| from users L join orders R on L.id = R.id", "L");
      columnAlias("select R.id| from users L join orders R on L.id = R.id", "R");
      columnAlias("select id| from users \"User Alias\"", "\"User Alias\"");
      columnAlias("select users.id| from users", null);
      relation("select u.| from public.users u", "users");
      relation("select * from sales.orders as t where t.|", "orders");
      relation("select (select i.| from items i) from users u", "items");
      relation("select (select u.| from items i) from users u", "users");
      relation("select x.| from (select id from users) x", "x");
      String afterFrom = "SELECT * FROM ";
      var tableSearch = SqlCompletionContext.analyze(afterFrom, afterFrom.length(), false);
      if (tableSearch == null || tableSearch.target() == null || !tableSearch.target().tableSearch())
         throw new AssertionError("Table names should be available immediately after FROM: " + tableSearch);
      String afterWhere = "SELECT * FROM ghost_catalog_0033 gco WHERE";
      var where = SqlCompletionContext.analyze(afterWhere, afterWhere.length(), false);
      if (where == null || !where.visibleAliases().contains("gco")) throw new AssertionError("Visible alias after WHERE: " + where);
      var aliasChoice = CompletionChoices.aliases(where.visibleAliases(), "", " ");
      if (aliasChoice.isEmpty() || !aliasChoice.getFirst().suffix().equals(" gco.")) throw new AssertionError("Alias completion: " + aliasChoice);
      String afterWhereSpace = afterWhere + " ";
      where = SqlCompletionContext.analyze(afterWhereSpace, afterWhereSpace.length(), false);
      if (where == null || !where.visibleAliases().contains("gco")) throw new AssertionError("Alias should remain visible after WHERE space: " + where);
      if (!CompletionChoices.aliases(where.visibleAliases(), "", "").getFirst().suffix().equals("gco."))
         throw new AssertionError("Alias completion after whitespace");
      var cte = target("with a as (select id from users), b as (select id from a) select b.| from b");
      if (cte == null || !cte.localColumns().contains("id")) throw new AssertionError("CTE: " + cte);
      // Derived tables and CTEs that only select `*` expose what their table exposes; a column list on the alias names them.
      relation("select s.| from (select * from users) s", "users");
      relation("select s.| from (select u.* from users u join orders o on o.id = u.id) s", "users");
      relation("with c as (select * from users) select c.| from c", "users");
      relation("with c as (select * from users), d as (select * from c) select d.| from d", "users");
      relation("with c as (select * from (select * from users) i) select c.| from c", "users");
      var named = target("select s.| from (select a, b from users) s(x, y)");
      if (named == null || !named.localColumns().equals(java.util.List.of("x", "y"))) throw new AssertionError("alias column list: " + named);
      var chained = target("with c as (select id from users), d as (select * from c) select d.| from d");
      if (chained == null || !chained.localColumns().equals(java.util.List.of("id"))) throw new AssertionError("CTE over CTE: " + chained);
      // `*` over a JOIN, and `*` next to explicit columns: every part's columns together.
      parts("select s.| from (select * from users u join orders o on o.id = u.id) s", "users:null orders:null");
      parts("select s.| from (select *, 1 as x from users) s", "users:null s:[x]");
      parts("select s.| from (select u.*, o.total from users u join orders o on o.id = u.id) s", "users:null s:[total]");
      parts("select s.| from (select *, 1 z from (select id from users) c) s", "c:[id] s:[z]");
      parts("with c as (select * from users u join orders o on 1 = 1), d as (select *, 2 y from c) select d.| from d", "users:null orders:null d:[y]");
      parts("with c as (select id from users) select s.| from (select c.*, 1 z from c) s", "c:[id] s:[z]");
      if (target("select missing.| from users u") != null) throw new AssertionError("unknown alias");
      var schema = target("select u.| from sales.users u");
      if (!"sales".equals(schema.relation().schema().text())) throw new AssertionError("schema");
      var quoted = target("select \"U\".| from \"Sales\".\"Users\" \"U\"");
      if (quoted == null || !quoted.relation().table().quoted() || !"Users".equals(quoted.relation().table().text()))
         throw new AssertionError("quoted relation: " + quoted);
      var partialQuoted = target("select u.\"Cust| from users u");
      if (partialQuoted == null || !"\"Cust".equals(partialQuoted.prefix()))
         throw new AssertionError("Incomplete quoted column: " + partialQuoted);
      if (!JdbcNames.suffixes(java.util.List.of("\"Customer Name\"", "\"customer\""), "\"Cust", null).equals(java.util.List.of("omer Name\"")))
         throw new AssertionError("Quoted identifiers must match case sensitively");
      String longSql = "SELECT " + "col,".repeat(1200) + " cus";
      if (longSql.length() > 8192 || SqlCompletionContext.analyze(longSql, longSql.length(), true) == null)
         throw new AssertionError("Long query should retain completion context");
      System.out.println("SQL context scenarios passed");
   }

   private static void boundaryCases() {
      boundary("SELECT * FROM customers c\nWHERE c.", 0);
      boundary("SELECT * FROM customers c\r\nWHERE c.", 0);
      boundary("SELECT * FROM customers c\n  \nWHERE c.", "SELECT * FROM customers c\n  \n".length());
      boundary("SELECT * FROM customers c\r\n  \r\nWHERE c.", "SELECT * FROM customers c\r\n  \r\n".length());
      boundary("SELECT 'a\n\nb' FROM customers c WHERE c.", 0);
      boundary("SELECT /* a\n\nb */ c.id FROM customers c WHERE c.", 0);
      String isolated = "SELECT * FROM customers c\n\nSELECT c.";
      var invalidAlias = SqlCompletionContext.analyze(isolated, isolated.length(), true);
      if (invalidAlias != null && invalidAlias.target() != null) throw new AssertionError("Alias leaked across blank boundary");
      String both = "SELECT x\n\nSELECT y";
      var before = SqlCompletionContext.activeStatement(both, "SELECT x".length());
      if (before.end() != "SELECT x\n\n".length()) throw new AssertionError("Cursor before boundary: " + before);
      boundary("SELECT * FROM old_table x; SELECT * FROM new_table y WHERE y.", "SELECT * FROM old_table x;".length());
   }

   private static void boundary(String sql, int expected) {
      var actual = SqlCompletionContext.activeStatement(sql, sql.length());
      if (actual == null || actual.start() != expected) throw new AssertionError("Statement boundary: " + actual + " expected " + expected + " for " + sql);
   }

   private static void columnAlias(String sql, String expected) {
      var context = analysis(sql);
      if (context == null || context.target() == null || !java.util.Objects.equals(expected, context.columnAlias()))
         throw new AssertionError(sql + " expected column alias " + expected + " got " + context);
   }
}
