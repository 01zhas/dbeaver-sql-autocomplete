package dev.sqlghost;

import java.util.List;

public class AliasSuggestionsTest {
   private static AliasSuggestions.Site site(String text) {
      int cursor = text.indexOf('|');
      return AliasSuggestions.detect(text.replace("|", ""), cursor);
   }

   private static void check(boolean condition, Object message) {
      if (!condition) throw new AssertionError(message);
   }

   public static void main(String[] args) {
      var users = site("select * from users |");
      check(users != null && users.table().equals("users"), users);
      check(AliasSuggestions.suggest(users, List.of()).get(0).equals("u"), "users → u");
      var reserved = site("select * from inventory_notes |");
      check(!AliasSuggestions.suggest(reserved, List.of()).contains("in"), "reserved SQL keyword");
      var orders = site("select * from sales.customer_orders as |");
      check(orders != null && orders.relation().equals("sales.customer_orders"), orders);
      check(AliasSuggestions.suggest(orders, List.of()).get(0).equals("co"), "customer_orders → co");
      var camel = site("select * from CustomerOrder |");
      check(AliasSuggestions.suggest(camel, List.of()).get(0).equals("co"), "CamelCase");
      var collision = site("select * from clients c join customer_orders | on true");
      check(collision != null, "JOIN target");
      check(!AliasSuggestions.suggest(collision, List.of("c")).contains("c"), "collision");
      var selectComma = site("select field_one, u from users |");
      check(AliasSuggestions.suggest(selectComma, List.of()).get(0).equals("u"), "SELECT column is not an alias collision");
      var commaTarget = site("select * from customers c, orders |");
      check(commaTarget != null && commaTarget.table().equals("orders") && commaTarget.used().contains("c"), "comma target");
      check(site("select a, orders | from customers") == null, "SELECT comma is not a table");
      var same = site("select * from users u join users | on true");
      check(!AliasSuggestions.suggest(same, List.of()).contains("u"), "self join collision");
      check(AliasSuggestions.suggest(same, List.of()).contains("u2"), "numeric alternative");
      var quotedCollision = site("select * from users \"u\" join users | on true");
      check(!AliasSuggestions.suggest(quotedCollision, List.of()).contains("u"), "quoted alias collision");
      var uppercase = site("select * from users U|");
      check(AliasSuggestions.suggest(uppercase, List.of()).contains("U2"), "uppercase typed prefix");
      var typed = site("select * from customer_orders c|");
      check(typed != null && AliasSuggestions.suggest(typed, List.of("cust")).contains("cust"), "typed prefix");
      check(site("select * from users|") == null, "table name is not alias");
      check(site("select * from users AS |") != null, "explicit AS");
      check(site("select * from users\n |") != null, "line break before alias");
      check(site("select * from users AS (|") == null, "parenthesized expression is not an alias");
      check(AliasSuggestions.bindings("select * from 'secret' AS bad").isEmpty(), "do not learn literal as table");
      check(site("select * from users WHERE|") == null, "keyword is not alias");
      check(site("select 'from users |'") == null, "string literal");
      check(site("select * from users -- alias |") == null, "comment");
      check(site("select * from (select * from users) |") == null, "subquery");
      var quoted = site("select * from \"Sales\".\"CustomerOrders\" |");
      check(quoted != null && quoted.table().equals("CustomerOrders"), quoted);
      var outer = site("select * from users u where exists (select * from orders |)");
      check(outer != null && !outer.used().contains("u"), "nested scope");
      var future = site("select * from users | join users u on true");
      check(future != null && future.used().contains("u"), "later aliases");

      check(AliasSuggestions.bindings("select * from customers c, orders o").contains(new AliasSuggestions.Binding("orders", "o")),
         "learn comma join alias");
      check(AliasSuggestions.bindings("select * from users u where u.name = 'Joe'").contains(new AliasSuggestions.Binding("users", "u")),
         "learn alias when query ends with literal");
      check(AliasSuggestions.bindings("select * from users u -- note").contains(new AliasSuggestions.Binding("users", "u")),
         "learn alias when query ends with comment");
      var sameNameDifferentSchemas = AliasSuggestions.bindings(
         "select * from public.users pu join archive.users au on pu.id = au.id");
      check(sameNameDifferentSchemas.contains(new AliasSuggestions.Binding("public.users", "pu")),
         "schema is part of learned relation identity");
      check(sameNameDifferentSchemas.contains(new AliasSuggestions.Binding("archive.users", "au")),
         "same table name in another schema has separate learned binding");
      var nestedBindings = AliasSuggestions.resolvedBindings(
         "select * from users outer_u where exists (select 1 from users inner_u where inner_u.id = outer_u.id)");
      check(nestedBindings.size() == 2, "nested scopes retain independent table bindings");
      check(nestedBindings.stream().anyMatch(binding -> binding.alias().equals("outer_u")), "outer binding survives nested scope");
      check(nestedBindings.stream().anyMatch(binding -> binding.alias().equals("inner_u")), "inner binding is scoped locally");
      var selfJoinBindings = AliasSuggestions.resolvedBindings("select * from users left_u join users right_u on left_u.id = right_u.id");
      check(selfJoinBindings.size() == 2 && selfJoinBindings.stream().map(AliasSuggestions.ResolvedBinding::alias).distinct().count() == 2,
         "self join keeps independent aliases");
      var history = new SqlHistory();
      history.remember("db", "select * from sales.customer_orders as orders");
      history.remember("db", "select * from sales.customer_orders as orders");
      history.remember("other", "select * from sales.customer_orders other_alias");
      var learned = history.learnedAliases("db", "sales.customer_orders");
      check(learned.equals(List.of("orders")), learned);
      check(AliasSuggestions.suggest(orders, learned).get(0).equals("orders"), "history first");
      history.clear("db");
      check(history.learnedAliases("db", "sales.customer_orders").isEmpty(), "clearing invalidates alias cache");
      history.remember("db", "select * from sales.customer_orders as orders");
      history.remember("db", "select * from sales.customer_orders as orders");
      var multiline = new SqlHistory();
      multiline.remember("db", "select 'private' as value\nfrom sales.customer_orders\nas cust");
      multiline.remember("db", "select 'private' as value\nfrom sales.customer_orders\nas cust");
      var restoredMultiline = new SqlHistory();
      restoredMultiline.restore(multiline.snapshot());
      check(restoredMultiline.learnedAliases("db", "sales.customer_orders").equals(List.of("cust")),
         "multiline and literal history must survive restart");
      check(restoredMultiline.snapshot().stream().noneMatch(entry -> entry.line().contains("private")),
         "alias learning must not persist SQL literals");
      var restored = new SqlHistory();
      restored.restore(history.snapshot());
      check(restored.learnedAliases("db", "sales.customer_orders").equals(List.of("orders")), "restore");

      SqlHistory executions = new SqlHistory();
      String album = "SELECT * FROM Album al WHERE al.Title = 'Big Ones'";
      executions.remember("db", album);
      check(executions.learnedAliases("db", "album").isEmpty(), "one execution is not learned twice from query and alias entry");
      executions.remember("db", album);
      var automatic = site("SELECT * FROM Album |");
      check(AliasSuggestions.learned(automatic, executions.learnedAliases("db", "album"), List.of(), List.of("Album"), true)
         .equals(List.of("al")), "two executions provide automatic alias");
      check(AliasSuggestions.learned(automatic, executions.learnedAliases("other", "album"), List.of(), List.of("Album"), true).isEmpty(),
         "connections remain isolated");
      var occupied = site("SELECT * FROM Other al JOIN Album |");
      check(AliasSuggestions.learned(occupied, executions.learnedAliases("db", "album"), List.of(), List.of("Album"), true).isEmpty(),
         "occupied alias is rejected");
      check(AliasSuggestions.learned(automatic, executions.learnedAliases("db", "album"), List.of(), List.of("Album"), false).isEmpty(),
         "unverified metadata is rejected");
      check(AliasSuggestions.learned(automatic, executions.learnedAliases("db", "album"), List.of(), List.of("album"), true).equals(List.of("al")),
         "unquoted metadata matching is case insensitive");
      var upperPrefix = site("SELECT * FROM Album A|");
      check(AliasSuggestions.learned(upperPrefix, executions.learnedAliases("db", "album"), List.of(), List.of("Album"), true)
         .equals(List.of("AL")), "a typed uppercase prefix should complete a learned lowercase alias in uppercase");
      var lowerPrefix = site("SELECT * FROM Album a|");
      check(AliasSuggestions.learned(lowerPrefix, List.of("AL"), List.of(), List.of("Album"), true)
         .equals(List.of("al")), "a typed lowercase prefix should complete a learned uppercase alias in lowercase");
      check(AliasSuggestions.learned(upperPrefix, List.of("al"), List.of("AL"), List.of("Album"), true).isEmpty(),
         "case conversion must still reject aliases occupied in this scope");
      var mixedPrefix = site("SELECT * FROM customer_orders Cu|");
      check(AliasSuggestions.learned(mixedPrefix, List.of("customer"), List.of(), List.of("customer_orders"), true)
         .equals(List.of("Customer")), "mixed typed prefix must remain unchanged");
      var oneExecution = new SqlHistory();
      oneExecution.remember("db", "SELECT * FROM Album al\nWHERE al.Title = 'Big Ones'");
      check(oneExecution.learnedAliases("db", "album").isEmpty(), "multiple stored fragments still count as one execution");
      var accepted = new SqlHistory();
      var acceptedSite = site("SELECT * FROM sales.customer_orders |");
      accepted.acceptAlias("db", acceptedSite, "cust", "sqlite", "", "");
      accepted.acceptAlias("db", acceptedSite, "WHERE", "sqlite", "", "");
      accepted.acceptAlias("db", site("SELECT * FROM other cust JOIN sales.customer_orders |"), "cust", "sqlite", "", "");
      check(accepted.learnedAliases("db", acceptedSite, "sqlite", "", "").equals(List.of("cust")),
         "an explicitly accepted alias is usable without two executions");
      check(accepted.learnedAliases("other", acceptedSite, "sqlite", "", "").isEmpty(), "accepted alias stays in its connection");
      check(accepted.learnedAliases("db", site("SELECT * FROM archive.customer_orders |"), "sqlite", "", "").isEmpty(), "accepted alias stays with its relation");
      var acceptedRestored = new SqlHistory();
      acceptedRestored.restore(accepted.snapshot());
      check(acceptedRestored.learnedAliases("db", acceptedSite, "sqlite", "", "").equals(List.of("cust")),
         "accepted alias survives restart");
      acceptedRestored.clear("db");
      check(acceptedRestored.learnedAliases("db", acceptedSite, "sqlite", "", "").isEmpty(), "scoped reset clears accepted alias");
      var habits = new SqlHistory();
      var habitSite = site("SELECT * FROM sales.customer_orders |");
      for (int count = 0; count <= 100; count++) {
         if (count > 0) habits.acceptAlias("db", habitSite, "co", "sqlite", "", "");
         if (List.of(0, 1, 2, 5, 10, 50, 100).contains(count)) {
            var choices = habits.learnedAliases("db", habitSite, "sqlite", "", "");
            check(count == 0 ? choices.isEmpty() : choices.getFirst().equals("co"), "learning event " + count);
         }
      }
      for (int count = 0; count < 8; count++) habits.acceptAlias("db", habitSite, "cust", "sqlite", "", "");
      check(habits.learnedAliases("db", habitSite, "sqlite", "", "").getFirst().equals("cust"),
         "recent habit replaces saturated older habit");
      var scoped = new SqlHistory();
      var unqualified = site("SELECT * FROM customer_orders |");
      scoped.acceptAlias("db", unqualified, "co", "postgresql", "warehouse", "sales");
      check(scoped.learnedAliases("db", unqualified, "postgresql", "warehouse", "sales").equals(List.of("co")),
         "accepted alias belongs to its datasource scope");
      check(scoped.learnedAliases("db", unqualified, "postgresql", "warehouse", "archive").isEmpty(),
         "same unqualified table in another default schema does not inherit accepted alias");
      check(scoped.learnedAliases("db", unqualified, "postgresql", "other", "sales").isEmpty(), "catalog isolation");
      check(scoped.learnedAliases("db", unqualified, "mysql", "warehouse", "sales").isEmpty(), "dialect isolation");
      scoped.remember("db", "SELECT * FROM customer_orders old_alias");
      scoped.remember("db", "SELECT * FROM customer_orders old_alias");
      check(scoped.learnedAliases("db", unqualified, "postgresql", "warehouse", "archive").isEmpty(),
         "ambiguous legacy alias does not cross default schemas");
      var executedScoped = new SqlHistory();
      String query = "SELECT * FROM customer_orders co WHERE co.id = 1";
      executedScoped.remember("db", query, "postgresql", "warehouse", "sales");
      check(executedScoped.learnedAliases("db", unqualified, "postgresql", "warehouse", "sales").isEmpty(),
         "one execution is insufficient for a scoped alias");
      executedScoped.remember("db", query, "postgresql", "warehouse", "sales");
      check(executedScoped.learnedAliases("db", unqualified, "postgresql", "warehouse", "sales").equals(List.of("co")),
         "two executions teach an alias in the active scope");
      check(executedScoped.learnedAliases("db", unqualified, "postgresql", "warehouse", "archive").isEmpty(),
         "executed aliases do not cross default schemas");
      System.out.println("Alias suggestions passed");
   }
}
