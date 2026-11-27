package dev.sqlghost;

import java.util.List;

public class HistoryCompletionTest {
   private static String suffix(SqlHistory history, String prefix) {
      var suggestion = history.suggest("db", prefix);
      if (suggestion == null) throw new AssertionError("Missing suggestion for " + prefix);
      if (suggestion.suffix().length() > 80) throw new AssertionError("Fragment too long");
      return suggestion.suffix();
   }

   private static void expect(SqlHistory history, String prefix, String expected) {
      String actual = suffix(history, prefix);
      if (!actual.equals(expected)) throw new AssertionError(prefix + " expected " + expected + " got " + actual);
   }

   public static void main(String[] args) {
      var upper = new SqlHistory();
      upper.remember("db", "SELECT customer_name FROM customers WHERE active = true");
      expect(upper, "sele", "ct customer_name from customers where active = true");
      expect(upper, "SELE", "CT customer_name FROM customers WHERE active = TRUE");
      expect(upper, "SELECT customer_name FR", "OM customers WHERE active = TRUE");
      expect(upper, "select customer_name fr", "om customers where active = true");
      if (upper.suggest("db", "select Customer") != null)
         throw new AssertionError("Identifier casing must not be changed by history");

      expect(upper, "sel", "ect customer_name from customers where active = true");
      if (!SqlHistory.firstToken(suffix(upper, "SEL")).equals("ECT")) throw new AssertionError("Tab must complete only SELECT");
      var lowerClause = SqlSyntax.choices(new SqlSyntax.Site("", SqlSyntax.Slot.BY), java.util.List.of(), false, "select * from t order ");
      if (lowerClause.isEmpty() || !lowerClause.get(0).suffix().equals("by")) throw new AssertionError("Lowercase clause: " + lowerClause);

      var lowercase = new SqlHistory();
      lowercase.remember("db", "select user_name from users");
      expect(lowercase, "SEL", "ECT user_name FROM users");
      expect(lowercase, "select user_n", "ame from users");

      var identifiers = new SqlHistory();
      identifiers.remember("db", "SELECT t.order FROM table t");
      expect(identifiers, "SEL", "ECT t.order FROM table t");
      expect(identifiers, "select t.or", "der from table t");
      if (identifiers.suggest("db", "select t.OR") != null)
         throw new AssertionError("Qualified identifier case changed");

      var safety = new SqlHistory();
      safety.remember("db", "SELECT secret FROM table WHERE value = 'private_value'");
      expect(safety, "SELECT secret FROM table WHERE", " value =");
      if (!safety.suggestions("db", "SELECT secret FROM table WHERE value = ").isEmpty())
         throw new AssertionError("A fragment must stop before a quoted literal");
      var comments = new SqlHistory();
      comments.remember("db", "SELECT name FROM table -- a comment");
      expect(comments, "SELECT name", " FROM table");

      StringBuilder query = new StringBuilder("SELECT ");
      for (int i = 0; i < 900; i++) query.append(String.format("field_%04d, ", i));
      query.append("final_field FROM customers");
      var longHistory = new SqlHistory();
      longHistory.remember("db", query.toString());
      String typed = "select";
      for (int i = 0; i < 14; i++) {
         String window = typed.substring(Math.max(0, typed.length() - 512));
         typed += suffix(longHistory, window);
      }
      if (typed.length() <= 512 || !typed.startsWith("select field_0000, field_0001"))
         throw new AssertionError("Long query did not progress: " + typed.length());
      String expectedPrefix = query.toString().toLowerCase();
      if (!expectedPrefix.startsWith(typed)) throw new AssertionError("Fragment boundaries changed the query");

      var afterLiteral = new SqlHistory();
      String longWithLiterals = "SELECT " + "column_name, ".repeat(50)
         + "status FROM customer WHERE id = 42 AND customer_status = 'private value' ORDER BY order_timestamp";
      afterLiteral.remember("db", longWithLiterals);
      expect(afterLiteral, "AND customer_sta", "tus =");
      expect(afterLiteral, "ORDER BY order_time", "stamp");
      if (afterLiteral.snapshot().stream().anyMatch(entry -> entry.line().contains("private value")))
         throw new AssertionError("Quoted values must not be recorded in long-line fragments");
      var dollarQuoted = new SqlHistory();
      dollarQuoted.remember("db", "SELECT " + "column_name, ".repeat(50)
         + "$tag$private value$tag$ AND customer_status FROM customers");
      expect(dollarQuoted, "AND customer_sta", "tus FROM customers");
      if (dollarQuoted.snapshot().stream().anyMatch(entry -> entry.line().contains("private value")))
         throw new AssertionError("Dollar quoted value recorded");

      var joins = new SqlHistory();
      joins.remember("db", "select * from alpha a join beta b on a.id = b.id");
      for (var suggestion : joins.suggestions("db", "on a.id = b.id"))
         if (suggestion.suffix().stripLeading().startsWith("=")) throw new AssertionError("Repeated comparison: " + suggestion);

      var contextHistory = new SqlHistory();
      contextHistory.remember("db", "SELECT * FROM Album a WHERE a.Title");
      if (!contextHistory.suggestions("db", "SELECT * FROM ghost_catalog_0033 gco WHERE", false).isEmpty())
         throw new AssertionError("Parsed query context must not borrow continuation from unrelated table/alias");
      if (contextHistory.suggestions("db", "SELECT * FROM Album a WHERE a.", false).isEmpty())
         throw new AssertionError("Exact-context history should remain available");

      var restored = new SqlHistory();
      restored.restore(longHistory.snapshot());
      if (!suffix(restored, "sele").startsWith("ct field_0000")) throw new AssertionError("History restore");
      if (restored.suggest("other", "sele") != null) throw new AssertionError("History must remain connection scoped");

      var hugeToken = new SqlHistory();
      hugeToken.remember("db", "SELECT " + "a".repeat(250));
      if (hugeToken.suggest("db", "SELECT a") != null) throw new AssertionError("Oversized token");
      System.out.println("History case and progressive long-query fragments passed");
   }
}
