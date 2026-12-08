package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Locale;

/**
 * #28: explicit multi-field SQL snippets for a new user with no history: a ranking window and a conditional expression.
 * They are offered only in an explicitly opened list at a verified expression site, never automatically and never as
 * inline Ghost Text. Accepting one inserts the skeleton and starts linked editing (Tab and Shift+Tab move between the
 * fields, Esc leaves it, one Undo restores the original SQL); each field offers the verified columns in scope. The text
 * contains no business logic, literal value or default choice: a field is a plain word the user replaces.
 */
final class SqlSnippets {
   static final String MARK = "  ·  Snippet";
   static final String GROUP = "group_expression", SORT = "sort_expression", CONDITION = "condition", RESULT = "result", FALLBACK = "fallback";
   private static final List<String> FIELD_NAMES = List.of(GROUP, SORT, CONDITION, RESULT, FALLBACK);

   /** One field of an expanded snippet: its placeholder word and where it sits in the expansion text. */
   record Field(String name, int start, int length) {}

   record Expansion(String text, List<Field> fields) {}

   private record Template(String keyword, String body) {}

   private static final List<Template> TEMPLATES = List.of(
      new Template("ROW_NUMBER", "ROW_NUMBER() OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT + ")"),
      new Template("RANK", "RANK() OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT + " DESC)"),
      new Template("CASE", "CASE WHEN " + CONDITION + " THEN " + RESULT + " ELSE " + FALLBACK + " END"));

   /** Window functions need these engines (an unknown dialect gets no snippet rather than a guess). */
   static boolean supported(String dialect, boolean window) {
      String id = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      if (!window) return !id.isEmpty();
      return id.contains("postgres") || id.contains("mysql") || id.contains("starrocks") || id.contains("sqlite")
         || id.contains("oracle") || id.contains("sqlserver") || id.contains("mssql") || id.contains("snowflake")
         || id.contains("duckdb") || id.contains("clickhouse");
   }

   /**
    * Snippet rows for {@code site}: an empty prefix or the start of the snippet's keyword, in a select list or another
    * expression site, with nothing but whitespace before and after on the caret's token (no existing OVER or CASE to the
    * right). {@code right} is the text after the caret on its line.
    */
   static List<CompletionChoices.Choice> choices(SqlSyntax.Site site, String dialect, String right, boolean lower) {
      return choices(site, dialect, right, lower, null);
   }

   private static final Pattern WORDS = Pattern.compile("(?s)--[^\\n]*|/\\*.*?\\*/|'(?:[^']|'')*'|\"[^\"]*\"|`[^`]*`|[A-Za-z_]+|[()]");
   private static final java.util.Set<String> CLAUSES = java.util.Set.of("SELECT", "FROM", "WHERE", "GROUP", "HAVING", "ORDER", "LIMIT",
      "OFFSET", "ON", "JOIN", "UNION", "INTERSECT", "EXCEPT", "QUALIFY", "WINDOW", "USING", "SET", "VALUES");

   /** Whether the caret, at the end of {@code before}, is inside the select list of its innermost query (not WHERE, ON, GROUP BY, HAVING...). */
   static boolean inSelectList(String before) {
      return "SELECT".equals(clause(before));
   }

   /** The clause keyword of the innermost query at the end of {@code before}, or null. */
   static String clause(String before) {
      java.util.ArrayDeque<String> levels = new java.util.ArrayDeque<>();
      String clause = null;
      Matcher words = WORDS.matcher(before);
      while (words.find()) {
         String word = words.group();
         if (word.equals("(")) {
            levels.push(clause == null ? "" : clause);
            clause = null;
         } else if (word.equals(")")) clause = levels.isEmpty() ? null : levels.pop();
         else if (Character.isLetter(word.charAt(0)) || word.charAt(0) == '_') {
            String upper = word.toUpperCase(Locale.ROOT);
            if (CLAUSES.contains(upper)) clause = upper;
         }
      }
      return clause;
   }

   /** As above; {@code before} (the statement text up to the caret) decides where window snippets are valid, else only a select-list slot does. */
   static List<CompletionChoices.Choice> choices(SqlSyntax.Site site, String dialect, String right, boolean lower, String before) {
      if (site == null || site.slot() != SqlSyntax.Slot.SELECT_LIST && site.slot() != SqlSyntax.Slot.EXPRESSION) return List.of();
      String rest = right == null ? "" : right.stripLeading();
      if (!rest.isEmpty() && !rest.startsWith(",") && !rest.regionMatches(true, 0, "FROM", 0, 4) && !rest.startsWith(")")) return List.of();
      String prefix = site.prefix();
      List<CompletionChoices.Choice> rows = new ArrayList<>();
      for (Template template : TEMPLATES) {
         boolean window = !template.keyword().equals("CASE");
         if (!supported(dialect, window)) continue;
         // Window functions are only valid in the select list (and ORDER BY): not in WHERE, ON, GROUP BY or HAVING (Codex on #122).
         if (window && !(before == null ? site.slot() == SqlSyntax.Slot.SELECT_LIST : inSelectList(before))) continue;
         if (!prefix.isEmpty() && !template.keyword().regionMatches(true, 0, prefix, 0, prefix.length())) continue;
         String body = lower ? lowerKeywords(template.body()) : template.body();
         rows.add(new CompletionChoices.Choice(body, body + MARK, null, false, null, 0, null, null, prefix.length()));
      }
      return rows;
   }

   static boolean is(CompletionChoices.Choice choice) {
      return choice != null && choice.label().endsWith(MARK) && choice.learned() == null && !choice.identifier();
   }

   /** The text to insert and its fields in order, found by their placeholder words. */
   static Expansion expand(String body) {
      List<Field> fields = new ArrayList<>();
      for (String name : FIELD_NAMES) {
         int at = body.indexOf(name);
         if (at >= 0) fields.add(new Field(name, at, name.length()));
      }
      fields.sort(java.util.Comparator.comparingInt(Field::start));
      return new Expansion(body, List.copyOf(fields));
   }

   /** The column choices a field offers: the verified columns in scope, in the order given, without duplicates. */
   static List<String> fieldColumns(String field, List<String> inScope) {
      if (field.equals(RESULT) || field.equals(FALLBACK) || field.equals(CONDITION) || field.equals(GROUP) || field.equals(SORT))
         return inScope.stream().distinct().limit(40).toList();
      return List.of();
   }

   private static String lowerKeywords(String body) {
      String result = body;
      for (String word : List.of("ROW_NUMBER", "RANK", "OVER", "PARTITION BY", "ORDER BY", "DESC", "CASE WHEN", "THEN", "ELSE", "END"))
         result = result.replace(word, word.toLowerCase(Locale.ROOT));
      return result;
   }
}
