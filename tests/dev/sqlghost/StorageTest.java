package dev.sqlghost;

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
      System.out.println("History and SQLite metadata scenarios passed");
   }
}
