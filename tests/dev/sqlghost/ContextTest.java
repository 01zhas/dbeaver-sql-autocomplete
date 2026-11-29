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

   private static void relation(String sql, String expected) {
      var actual = target(sql);
      if (actual == null || actual.relation() == null || !expected.equals(actual.relation().table().text()))
         throw new AssertionError(sql + " expected " + expected + " got " + actual);
   }

   public static void main(String[] args) {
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

   private static void columnAlias(String sql, String expected) {
      var context = analysis(sql);
      if (context == null || context.target() == null || !java.util.Objects.equals(expected, context.columnAlias()))
         throw new AssertionError(sql + " expected column alias " + expected + " got " + context);
   }
}
