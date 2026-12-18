package dev.sqlghost;

import java.util.List;

/** Column-name hints in INSERT ... VALUES: labels, positions and the cases that must stay silent. */
public final class InsertValueHintsTest {
   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static List<String> hints(String sql) {
      return InsertValueHints.compute(sql).stream().map(h -> h.label() + "@" + sql.substring(h.offset(), Math.min(sql.length(), h.offset() + 3)).replaceAll("[,);\\s-]+$", "")).toList();
   }

   private static void expect(String sql, String... expected) {
      var found = hints(sql);
      check(found.equals(List.of(expected)), sql + " -> " + found);
   }

   public static void main(String[] args) {
      expect("SELECT ARRAY[[1]]; INSERT INTO t(a,b) VALUES (1, 2)", "a:@1", "b:@2");
      expect("INSERT INTO t([first],[se]]cond]) VALUES (1, 2)", "first:@1", "se]cond:@2");
      expect("INSERT INTO t (a, b) VALUES (1, 'x')", "a:@1", "b:@'x'");
      expect("insert into public.t(id,name) values(7, upper('q'))", "id:@7", "name:@upp");
      expect("INSERT INTO t (\"A b\", `c`) VALUES (NULL, now())", "A b:@NUL", "c:@now");
      expect("INSERT INTO t (a, b) VALUES (1, 2), (3, 4)", "a:@1", "b:@2", "a:@3", "b:@4");
      expect("INSERT INTO t (a, b) VALUES (f(1, 2), (SELECT 1 FROM x))", "a:@f(1", "b:@(SE");
      expect("INSERT INTO t (a) VALUES ('it''s, ok')", "a:@'it");
      expect("INSERT INTO t (a, b) VALUES /* c */ (1, -- note, 2\n 2)", "a:@1", "b:@2");
      expect("INSERT INTO t (a, b) VALUES (1, 2);\nINSERT INTO u (z) VALUES (9)", "a:@1", "b:@2", "z:@9");
      // silent cases
      expect("INSERT INTO t (a, b) VALUES (1)");
      expect("INSERT INTO t (a, b) VALUES (1,)");
      expect("INSERT INTO t VALUES (1, 2)");
      expect("INSERT INTO t (a, b) SELECT 1, 2");
      expect("SELECT 'INSERT INTO t (a) VALUES (1)'");
      expect("INSERT INTO t (a, b) VALUES (1, 2");
      expect("INSERT INTO t (a, b");
      expect("");
      check(InsertValueHints.compute(null).isEmpty(), "null");
      var many = new StringBuilder("INSERT INTO t (a) VALUES (0)");
      for (int i = 0; i < 1000; i++) many.append(",(1)");
      check(InsertValueHints.compute(many.toString()).size() == InsertValueHints.MAX_HINTS, "cap");
      System.out.println("InsertValueHintsTest ok");
   }
}
