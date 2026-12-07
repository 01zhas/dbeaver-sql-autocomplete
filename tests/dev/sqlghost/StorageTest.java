package dev.sqlghost;

import java.util.List;

import java.nio.file.Files;
import java.sql.DriverManager;

public class StorageTest {
   public static void main(String[] args) throws Exception {
      var history = new SqlHistory();
      history.remember("one", "select customer_name from customers");
      history.remember("two", "select order_name from orders");
      var path = Files.createTempDirectory("sql-ghost-test").resolve("history.tsv");
      var file = new HistoryFile(path);
      file.write(history.snapshot());
      var restored = new SqlHistory();
      restored.restore(file.read());
      if (restored.suggest("one", "select cus") == null || restored.suggest("two", "select ord") == null)
         throw new AssertionError("History did not survive restart");
      restored.clear("one");
      file.write(restored.snapshot());
      var afterClear = new SqlHistory();
      afterClear.restore(file.read());
      if (afterClear.suggest("one", "select cus") != null || afterClear.suggest("two", "select ord") == null)
         throw new AssertionError("Clearing history affected the wrong connection");

      try (var connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
         connection.createStatement().execute("create table customers (customer_id integer, customer_name text)");
         var target = SqlCompletionContext.detect("select c.cus from customers c", 12);
         if (target == null) throw new AssertionError("No column target");
         var names = JdbcNames.read(connection.getMetaData(), null, null, target, "cus");
         if (!names.contains("customer_id") || !names.contains("customer_name"))
            throw new AssertionError("SQLite columns: " + names);
      }
      // #73: names that need quoting are listed in quoted spelling and found by the unquoted fragment.
      try (var connection = DriverManager.getConnection("jdbc:sqlite::memory:"); var sql = connection.createStatement()) {
         sql.execute("create table \"Raw Events\" (\"Order Total\" integer, plain_col integer, \"7days\" integer)");
         sql.execute("create table raw_plain (id integer)");
         var tables = JdbcNames.read(connection.getMetaData(), null, null, SqlCompletionContext.detect("select * from raw", 17), "raw");
         if (!tables.contains("raw_plain") || !tables.contains("\"Raw Events\"")) throw new AssertionError("Quoted table not listed: " + tables);
         var columns = JdbcNames.read(connection.getMetaData(), null, null, SqlCompletionContext.detect("select ord from \"Raw Events\"", 10), "ord");
         if (!columns.contains("\"Order Total\"")) throw new AssertionError("Quoted column not listed: " + columns);
         var typed = JdbcNames.read(connection.getMetaData(), null, null, SqlCompletionContext.detect("select * from \"Raw", 18), "Raw");
         if (!typed.contains("Raw Events")) throw new AssertionError("A typed quote must keep the plain spelling: " + typed);
         var rows = CompletionChoices.quotedNames(tables, "raw", "Table", name -> null, null, 8);
         if (rows.size() != 1 || !rows.get(0).suffix().equals("\"Raw Events\"") || rows.get(0).replace() != 3)
            throw new AssertionError("Quoted rows must replace the typed fragment: " + rows);
         // Codex P1 on #122: a driver that quotes with backticks (MySQL) must not get double-quoted spellings (a string literal).
         java.sql.DatabaseMetaData backtick = (java.sql.DatabaseMetaData) java.lang.reflect.Proxy.newProxyInstance(
            StorageTest.class.getClassLoader(), new Class<?>[] {java.sql.DatabaseMetaData.class}, (proxy, method, margs) -> {
               try {
                  return method.getName().equals("getIdentifierQuoteString") ? "`" : method.invoke(connection.getMetaData(), margs);
               } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
            });
         if (JdbcNames.spelling(backtick, "Order Total", false) != null || !"plain_col".equals(JdbcNames.spelling(backtick, "plain_col", false))
            || JdbcNames.read(backtick, null, null, SqlCompletionContext.detect("select ord from \"Raw Events\"", 10), "ord").stream().anyMatch(n -> n.startsWith("\"")))
            throw new AssertionError("Backtick dialect must not be offered double-quoted names");
         if (!"\"Order Total\"".equals(JdbcNames.spelling(connection.getMetaData(), "Order Total", false)))
            throw new AssertionError("Double-quote dialect keeps the quoted spelling");
         if (!CompletionChoices.quotedNames(tables, "", "Table", name -> null, null, 8).isEmpty()
            || !CompletionChoices.quotedNames(tables, "\"Ra", "Table", name -> null, null, 8).isEmpty())
            throw new AssertionError("No extra rows for an empty or quoted prefix");
      }
      // #54: a table found by a fragment of its name, beyond a full prefix page, with a literal underscore.
      try (var connection = DriverManager.getConnection("jdbc:sqlite::memory:"); var sql = connection.createStatement()) {
         for (int i = 0; i < 120; i++) sql.execute("create table aaa_filler_" + i + " (id integer)");
         for (String table : List.of("fact_supplier_invoice_daily_snapshot", "fact_supplierXinvoice_daily_snapshot",
               "billing_monthly_settlement_archive", "invoice", "invoice_events"))
            sql.execute("create table " + table + " (id integer)");
         sql.execute("create view supplier_invoice_view as select 1 as id");
         var target = SqlCompletionContext.detect("select * from supplier_invoice", 30);
         if (target == null || !target.tableSearch()) throw new AssertionError("No table target");
         var found = JdbcNames.read(connection.getMetaData(), null, null, target, JdbcNames.CONTAINS + "supplier_invoice");
         if (!found.containsAll(List.of("fact_supplier_invoice_daily_snapshot", "supplier_invoice_view"))
               || found.contains("fact_supplierXinvoice_daily_snapshot")) throw new AssertionError("Fragment lookup: " + found);
         var ending = JdbcNames.read(connection.getMetaData(), null, null, SqlCompletionContext.detect("select * from settlement_archive", 32),
            JdbcNames.CONTAINS + "settlement_archive");
         if (!ending.equals(List.of("billing_monthly_settlement_archive"))) throw new AssertionError("Fragment at the end: " + ending);
         var prefix = JdbcNames.read(connection.getMetaData(), null, null, SqlCompletionContext.detect("select * from invoice", 21), "invoice");
         if (prefix.contains("fact_supplier_invoice_daily_snapshot")) throw new AssertionError("Prefix lookup changed: " + prefix);
         // A written schema scopes the search: reporting's table, not main's, and the target keeps the qualifier.
         sql.execute("attach database ':memory:' as reporting");
         sql.execute("create table reporting.ledger_supplier_invoice (id integer)");
         var qualified = SqlCompletionContext.detect("select * from reporting.supplier_invoice", 40);
         if (qualified == null || qualified.schema() == null || !qualified.prefix().equals("supplier_invoice"))
            throw new AssertionError("Qualified table target: " + qualified);
         var scoped = JdbcNames.read(connection.getMetaData(), null, null, qualified, JdbcNames.CONTAINS + "supplier_invoice");
         if (!scoped.equals(List.of("ledger_supplier_invoice"))) throw new AssertionError("Schema-scoped fragment lookup: " + scoped);
      }
      System.out.println("History and SQLite metadata scenarios passed");
   }
}
