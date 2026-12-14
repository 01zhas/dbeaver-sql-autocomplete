package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * #152 F/G: the words and skeletons a half-written PostgreSQL or StarRocks construct asks for next: CTE, set operation,
 * CAST type, CASE, window frame, FULL JOIN and upsert. Every identifier comes from the statement itself. Type names are
 * ordered by how often the permitted training side of tests/eval/partition.py writes them.
 */
final class SqlStructures {
   private SqlStructures() {}

   /**
    * @param text what stands at the caret, including the typed letters
    * @param certain the written statement leaves no other word, so it may be Ghost Text before a letter is typed
    * @param skeleton several words with identifiers of the statement; list only
    * @param open another word of the dialect is as valid for the typed letters (several type names start with them, or they
    *    already spell a complete one), so the letters alone are no evidence for this word
    */
   record Offer(String text, boolean certain, boolean skeleton, boolean open) {
      Offer(String text, boolean certain, boolean skeleton) {
         this(text, certain, skeleton, false);
      }
   }

   private static final List<String> POSTGRES_TYPES = List.of("text", "int", "integer", "numeric", "date", "jsonb", "json",
      "bigint", "timestamp", "boolean", "varchar", "timestamptz", "double precision", "real", "uuid", "interval", "decimal",
      "smallint", "char", "time", "regclass", "regtype");
   private static final List<String> STARROCKS_TYPES = List.of("STRING", "INT", "VARCHAR", "BIGINT", "DATE", "DECIMAL",
      "DATETIME", "DOUBLE", "JSON", "BOOLEAN", "LARGEINT", "FLOAT", "CHAR", "TINYINT", "SMALLINT");
   /** Ordinary scalar types the lists above leave out: with them a typed prefix says whether one name is left. */
   private static final List<String> POSTGRES_MORE_TYPES = List.of("bit", "bool", "bytea", "character", "float4", "float8",
      "inet", "int2", "int4", "int8", "money", "name", "oid", "timetz", "varbit", "xml");
   private static final List<String> STARROCKS_MORE_TYPES = List.of("BINARY", "VARBINARY", "VARIANT", "TIMESTAMP", "TIME", "ARRAY",
      "MAP", "STRUCT", "BITMAP", "HLL", "BOOL");
   private static final String FRAME = "ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW";

   /** The offers at the end of {@code left} that start with {@code prefix}, in the user's keyword case. */
   static List<Offer> offers(String left, String prefix, String dialect) {
      String id = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      boolean postgres = id.contains("postgres"), starrocks = id.contains("starrocks");
      if (!postgres && !starrocks || !left.endsWith(prefix)) return List.of();
      String head = left.substring(0, left.length() - prefix.length());
      if (head.isEmpty()) return List.of();
      char before = head.charAt(head.length() - 1);
      boolean cast = head.endsWith("::");
      if (!Character.isWhitespace(before) && before != '(' && !cast) return List.of();
      var lexemes = HistoryIndex.tokenize(head);
      var words = lexemes.stream().map(HistoryIndex.Lexeme::token).toList();
      if (words.isEmpty() || words.contains(";")) return List.of();
      boolean lower = prefix.isEmpty() ? "lower".equals(SqlHistory.keywordStyle(left)) : prefix.equals(prefix.toLowerCase(Locale.ROOT));
      var result = new ArrayList<Offer>();
      for (var offer : find(head, lexemes, words, postgres, cast, prefix)) {
         if (offer.text().length() <= prefix.length() || !offer.text().regionMatches(true, 0, prefix, 0, prefix.length())) continue;
         String text = offer.skeleton() ? offer.text() : lower ? offer.text().toLowerCase(Locale.ROOT) : offer.text().toUpperCase(Locale.ROOT);
         if (offer.skeleton() && lower) text = text.replace("DO UPDATE SET ", "do update set ").replace("UPDATE SET ", "update set ")
            .replace("EXCLUDED.", "excluded.");
         result.add(new Offer(text, offer.certain(), offer.skeleton(), offer.open()));
      }
      return result;
   }

   private static List<Offer> find(String head, List<HistoryIndex.Lexeme> lexemes, List<String> words, boolean postgres, boolean cast, String prefix) {
      boolean typed = !prefix.isEmpty();
      int end = words.size() - 1;
      String last = words.get(end);
      int open = enclosing(words, end);
      if (cast || last.equals("AS") && open > 0 && words.get(open - 1).equals("CAST"))
      {
         var types = postgres ? POSTGRES_TYPES : cast ? List.<String>of() : STARROCKS_TYPES;
         var known = new ArrayList<>(types);
         known.addAll(postgres ? POSTGRES_MORE_TYPES : STARROCKS_MORE_TYPES);
         return types.stream().map(type -> new Offer(type, false, false, typed && !onlyType(type, prefix, known))).toList();
      }
      if (head.charAt(head.length() - 1) == '(') return List.of();
      if (last.equals("UNION") || last.equals("INTERSECT") || last.equals("EXCEPT"))
         return !postgres && !last.equals("UNION") ? plain(false, "SELECT") : plain(false, "ALL", "SELECT");
      if (end > 0 && (last.equals("ALL") || last.equals("DISTINCT")) && Set.of("UNION", "INTERSECT", "EXCEPT").contains(words.get(end - 1)))
         return plain(!bracketed(words, end - 1), "SELECT");
      if (words.getFirst().equals("WITH")) {
         var cte = cte(words, postgres);
         if (!cte.isEmpty()) return cte;
      }
      if (words.getFirst().equals("INSERT")) {
         var upsert = postgres ? upsert(head, lexemes, words) : List.<Offer>of();
         if (!upsert.isEmpty()) return upsert;
      }
      if (open > 0 && words.get(open - 1).equals("OVER")) return frame(words.subList(open + 1, words.size()));
      var branch = branch(words);
      if (!branch.isEmpty()) return branch;
      // StarRocks: FROM [db.]table PARTITION (p1, ...). Below four letters the word may as well be an alias.
      if (!postgres && typed && "PARTITION".regionMatches(true, 0, prefix, 0, prefix.length())
            && words.getFirst().matches("SELECT|WITH") && tableName(words, open))
         return List.of(new Offer("PARTITION (", false, false, prefix.length() < 4));
      // Only once F is typed: unasked, a full join is the rare one and would only push the usual clauses down.
      if (typed && SqlSyntax.endsOperand(words, end) && !last.equals("AS") && Set.of("FROM", "ON").contains(SqlSyntax.activeClause(words)))
         return plain(false, "FULL JOIN", "FULL OUTER JOIN");
      return List.of();
   }

   /** The statement ends with the table name of a FROM or JOIN, with no alias yet. */
   private static boolean tableName(List<String> words, int open) {
      int i = words.size() - 1;
      if (i < 1 || !words.get(i).matches("[A-Z_][A-Z0-9_$]*|`.*") || open >= 0 && !words.get(open + 1).equals("SELECT")) return false;
      while (i >= 2 && words.get(i - 1).equals(".")) i -= 2;
      return i >= 1 && Set.of("FROM", "JOIN").contains(words.get(i - 1)) && (i < 2 || !words.get(i - 2).equals("DISTINCT"));
   }

   /** The typed letters start only {@code type} (or longer spellings of its first word) among the known names, and spell none. */
   private static boolean onlyType(String type, String prefix, List<String> known) {
      String first = type.split(" ")[0];
      for (String name : known) {
         if (name.equalsIgnoreCase(prefix)) return false;
         if (name.regionMatches(true, 0, prefix, 0, prefix.length()) && !name.split(" ")[0].equalsIgnoreCase(first)) return false;
      }
      return true;
   }

   /** The operand left of the set operator at {@code operator} is a query in brackets, so the right one usually is too. */
   private static boolean bracketed(List<String> words, int operator) {
      if (operator < 1 || !words.get(operator - 1).equals(")")) return false;
      int open = enclosing(words, operator - 2);
      return open >= 0 && open + 1 < operator && Set.of("SELECT", "WITH").contains(words.get(open + 1))
         && (open == 0 || Set.of("UNION", "INTERSECT", "EXCEPT", "ALL", "DISTINCT", "(", ")").contains(words.get(open - 1)));
   }

   private static List<Offer> plain(boolean certain, String... texts) {
      var result = new ArrayList<Offer>();
      for (String text : texts) result.add(new Offer(text, certain, false));
      return result;
   }

   /** The index of the bracket that is open around position {@code end}, or -1. */
   private static int enclosing(List<String> words, int end) {
      for (int i = end, depth = 0; i >= 0; i--) {
         if (words.get(i).equals(")")) depth++;
         else if (words.get(i).equals("(") && depth-- == 0) return i;
      }
      return -1;
   }

   /** {@code WITH name} asks for {@code AS (}; a closed common table expression asks for the main {@code SELECT}. */
   private static List<Offer> cte(List<String> words, boolean postgres) {
      int end = words.size() - 1, depth = 0, item = 1;
      boolean body = false;
      if (end > 0 && words.get(1).equals("RECURSIVE")) item = 2;
      for (int i = item; i <= end; i++) {
         String word = words.get(i);
         if (word.equals("(")) depth++;
         else if (word.equals(")")) {
            if (--depth == 0 && !body && i == end && i > item) {
               // A column list after the name, not yet its body.
               return words.get(item + 1).equals("(") && !words.subList(item, i).contains("AS") ? plain(true, "AS (") : List.of();
            }
            // PostgreSQL also continues a closed expression with INSERT, UPDATE, DELETE, MERGE or a comma.
            if (depth == 0 && body && i == end) return plain(!postgres, "SELECT");
            if (depth == 0 && body && i < end) {
               if (!words.get(i + 1).equals(",")) return List.of();
               item = i + 2;
               body = false;
               i++;
            }
         } else if (depth == 0 && word.equals("AS")) body = true;
      }
      return depth == 0 && !body && end == item && words.get(end).matches("[A-Z_][A-Z0-9_]*") && !words.get(end).equals("RECURSIVE")
         ? plain(!postgres, "AS (") : List.of(); // an optional column list may come first
   }

   /** The word that continues the innermost unfinished CASE. */
   private static List<Offer> branch(List<String> words) {
      int end = words.size() - 1, at = -1;
      String keyword = null;
      for (int i = end, depth = 0, closed = 0; i >= 0; i--) {
         String word = words.get(i);
         if (word.equals(")")) depth++;
         else if (word.equals("(")) {
            if (depth-- == 0) return List.of();
         } else if (depth > 0) continue;
         else if (word.equals("END")) closed++;
         else if (word.equals("CASE")) {
            if (closed > 0) {
               closed--;
               continue;
            }
            if (keyword == null || at == end || !SqlSyntax.endsOperand(words, end)) return List.of();
            // An operator may still follow a call or cast: the value is not yet known to be complete.
            if (keyword.equals("ELSE")) return plain(!words.get(end).equals(")"), "END");
            if (keyword.equals("THEN")) return plain(false, "WHEN", "ELSE", "END");
            // WHEN: a simple CASE needs only a value, a searched one a whole comparison.
            boolean simple = !words.get(i + 1).equals("WHEN");
            return simple || compared(words.subList(at + 1, end + 1)) ? plain(true, "THEN") : List.of();
         } else if (closed == 0 && keyword == null && (word.equals("WHEN") || word.equals("THEN") || word.equals("ELSE"))) {
            keyword = word;
            at = i;
         }
      }
      return List.of();
   }

   /** The last condition of {@code words} (after the last AND or OR outside brackets and BETWEEN) holds a comparison outside brackets. */
   private static boolean compared(List<String> words) {
      boolean compared = false, between = false;
      for (int i = 0, depth = 0; i < words.size(); i++) {
         String word = words.get(i);
         if (word.equals("(")) depth++;
         else if (word.equals(")")) depth--;
         else if (depth > 0) continue;
         else if (word.equals("AND") && !between || word.equals("OR")) compared = false;
         else if (word.equals("AND")) between = false;
         else if (word.equals("BETWEEN")) {
            between = true;
            compared = true;
         } else if (Set.of("=", "<", ">", "IS", "LIKE", "ILIKE", "IN").contains(word)) compared = true;
      }
      return compared && !between;
   }

   /** The frame of a window that already sorts. {@code inside}: the words between {@code OVER (} and the caret. */
   private static List<Offer> frame(List<String> inside) {
      if (inside.isEmpty()) return List.of();
      String last = inside.getLast();
      int unit = Math.max(inside.lastIndexOf("ROWS"), inside.lastIndexOf("RANGE"));
      if (unit < 0)
         return inside.contains("ORDER") && !last.equals("BY") && !last.equals(",") && !last.equals("ORDER")
            && (SqlSyntax.endsOperand(inside, inside.size() - 1)) ? plain(false, FRAME, "RANGE BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW")
            : List.of();
      var frame = inside.subList(unit, inside.size());
      boolean between = frame.contains("BETWEEN"), and = frame.contains("AND");
      return switch (last) {
         case "ROWS", "RANGE" -> plain(false, FRAME.substring(5), "BETWEEN");
         case "BETWEEN" -> plain(false, "UNBOUNDED PRECEDING AND CURRENT ROW", "CURRENT ROW");
         case "UNBOUNDED" -> plain(true, and ? "FOLLOWING" : "PRECEDING");
         case "CURRENT" -> plain(true, "ROW");
         case "NUMBER" -> and ? plain(false, "FOLLOWING", "PRECEDING") : plain(false, "PRECEDING", "FOLLOWING");
         case "PRECEDING", "FOLLOWING", "ROW" -> between && !and ? plain(true, "AND") : List.of();
         case "AND" -> plain(false, "CURRENT ROW", "UNBOUNDED FOLLOWING");
         default -> List.of();
      };
   }

   /** PostgreSQL 9.5+: assign every inserted column outside the conflict target its proposed value. */
   private static List<Offer> upsert(String head, List<HistoryIndex.Lexeme> lexemes, List<String> words) {
      int conflict = words.lastIndexOf("CONFLICT");
      if (conflict < 1 || !words.get(conflict - 1).equals("ON")) return List.of();
      var tail = words.subList(conflict + 1, words.size());
      String lead;
      if (tail.size() > 1 && tail.getFirst().equals("(") && tail.indexOf(")") == tail.size() - 1) lead = "DO UPDATE SET ";
      else if (tail.size() > 1 && tail.getLast().equals("DO")) lead = "UPDATE SET ";
      else if (tail.size() > 2 && tail.getLast().equals("SET") && tail.get(tail.size() - 3).equals("DO")) lead = "";
      else return List.of();
      var target = Set.copyOf(tail);
      var assignments = new ArrayList<String>();
      int open = words.indexOf("("), values = words.indexOf("VALUES"), select = words.indexOf("SELECT");
      int source = values < 0 ? select : values;
      if (open > 0 && open < source) {
         for (int i = open + 1; i < source && !words.get(i).equals(")"); i += 2) {
            if (!target.contains(words.get(i))) {
               String name = head.substring(lexemes.get(i).start(), lexemes.get(i).end());
               assignments.add(name + " = EXCLUDED." + name);
            }
         }
      }
      var result = new ArrayList<Offer>();
      if (!assignments.isEmpty() && assignments.size() <= 24) result.add(new Offer(lead + String.join(", ", assignments), false, true));
      if (lead.equals("DO UPDATE SET ")) result.addAll(plain(false, "DO NOTHING"));
      return result;
   }
}
