package dev.sqlghost;

import java.util.List;

final class SqlScenarios {
   enum Shape { FORWARD_BINDING, NESTED_SHADOW, OTHER_STATEMENT, NESTED_SIBLING }

   private SqlScenarios() {}

   static SqlScenario scoped(Shape shape, int number, boolean unicode, boolean uppercase,
                             boolean crlf, boolean quoted, int commentSize) {
      String newline = crlf ? "\r\n" : "\n";
      String suffix = Integer.toString(number, 36);
      String table = unicode ? "заказ_" + suffix : "orders_" + suffix;
      String alias = unicode ? "связь_" + suffix : "a_" + suffix;
      if (quoted) alias = unicode ? "\"Отчёт " + suffix + "\"" : "\"Alias " + suffix + "\"";
      String select = uppercase ? "SELECT" : "select";
      String from = uppercase ? "FROM" : "from";
      String where = uppercase ? "WHERE" : "where";
      String exists = uppercase ? "EXISTS" : "exists";
      String before = select + " ';😀' AS comment_sample; -- hidden alias in another SQL" + newline;
      if (commentSize > 0) before += "/* " + "x".repeat(commentSize) + " */" + newline;
      String after = ";" + newline + select + " 1 " + from + " public." + table + " later";
      String column = quoted ? "\"Метка😀 " + suffix + "\"" : "verified_" + suffix;
      String typed = quoted ? "\"Метка😀 " : "ver";
      if (quoted) {
         // A closing clause follows the incomplete quoted identifier. No following quote can
         // accidentally terminate it before the cursor.
         after = "";
      }
      var binding = new SqlScenario.Binding(alias, "audit", table, List.of(column, "unrelated"));
      String current = select + " * " + from + " audit." + table + " " + alias + newline + where + " ";

      return switch (shape) {
         case FORWARD_BINDING -> new SqlScenario(before, after, select + " ",
            " " + from + " audit." + table + " " + alias, alias, typed, List.of(binding));
         case NESTED_SHADOW -> new SqlScenario(before, after,
            select + " * " + from + " public." + table + " " + alias + " " + where + " " + exists + " (" + newline + current,
            " IS NULL)", alias, typed, List.of(binding));
         case OTHER_STATEMENT -> new SqlScenario(before + select + " * " + from + " public." + table + " " + alias + ";" + newline,
            after, select + " * " + from + " audit." + table + " actual " + where + " ", "",
            alias, typed, List.of(new SqlScenario.Binding("actual", "audit", table, binding.columns())));
         case NESTED_SIBLING -> new SqlScenario(before, after,
            current + exists + " (" + select + " 1 " + from + " public." + table + " inner_alias) AND "
               + exists + " (" + select + " 1 " + from + " audit." + table + " actual " + where + " ",
            " IS NULL)", "inner_alias", typed,
            List.of(binding, new SqlScenario.Binding("actual", "audit", table, binding.columns())));
      };
   }

   static String padded(String suffix, int size, String newline) {
      int padding = size - suffix.length();
      if (padding < 0) return suffix.substring(suffix.length() - size);
      if (padding < newline.length() + 3) return " ".repeat(padding) + suffix;
      return "--" + "x".repeat(padding - newline.length() - 2) + newline + suffix;
   }
}
