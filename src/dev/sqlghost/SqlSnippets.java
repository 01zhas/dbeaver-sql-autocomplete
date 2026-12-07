package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Locale;
import org.osgi.framework.Version;

/**
 * Explicit SQL structures for an editor with no learning history.
 * They are offered only in an explicitly opened list at a compatible SQL site and never as
 * inline Ghost Text. Accepting one inserts the skeleton and starts linked editing (Tab and Shift+Tab move between the
 * fields, Esc leaves it, one Undo restores the original SQL); each field offers the verified columns in scope. The text
 * contains no business logic, literal value or default choice: a field is a plain word the user replaces.
 */
final class SqlSnippets {
   static final String MARK = "  ·  Snippet";
   static final String GROUP = "group_expression", SORT = "sort_expression", CONDITION = "condition", RESULT = "result", FALLBACK = "fallback";
   private static final String TYPE = "target_type", NAME = "cte_name", QUERY = "query_expression", RELATION = "source_relation";
   private static final String ANCHOR = "anchor_query", STEP = "recursive_query", JOINED = "joined_relation";
   private static final String UNIT = "date_part", MODIFIER = "date_modifier", PATH = "json_path";
   private static final List<String> FIELD_NAMES = List.of(GROUP, SORT, CONDITION, RESULT, FALLBACK,
      TYPE, NAME, QUERY, RELATION, ANCHOR, STEP, JOINED, UNIT, MODIFIER, PATH);
   private static final String QUERY_MARK = "  ·  Query template";

   /** One field of an expanded snippet: its placeholder word and where it sits in the expansion text. */
   record Field(String name, int start, int length) {}

   record Expansion(String text, List<Field> fields) {}

   private enum Feature { NONE, CTE, RECURSIVE_CTE, WINDOW_FRAME, EXTRACT, SQLITE_DATE, PG_JSON, MYSQL_JSON, STARROCKS_JSON }
   private record Template(String keyword, String body, boolean query, Feature feature) {
      Template(String keyword, String body) { this(keyword, body, false, Feature.NONE); }
   }

   private static final List<Template> TEMPLATES = List.of(
      new Template("ROW_NUMBER", "ROW_NUMBER() OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT + ")"),
      new Template("RANK", "RANK() OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT + " DESC)"),
      new Template("CASE", "CASE WHEN " + CONDITION + " THEN " + RESULT + " ELSE " + FALLBACK + " END"),
      new Template("SUM", "SUM(CASE WHEN " + CONDITION + " THEN " + RESULT + " ELSE " + FALLBACK + " END)"),
      new Template("CAST", "CAST(" + RESULT + " AS " + TYPE + ")"),
      new Template("WITH", "WITH " + NAME + " AS (" + QUERY + ") SELECT " + RESULT + " FROM " + NAME, true, Feature.CTE),
      new Template("WITH", "WITH RECURSIVE " + NAME + " AS (" + ANCHOR + " UNION ALL " + STEP
         + ") SELECT " + RESULT + " FROM " + NAME, true, Feature.RECURSIVE_CTE),
      new Template("SELECT", "SELECT " + GROUP + ", SUM(" + RESULT + ") FROM " + RELATION + " GROUP BY " + GROUP, true, Feature.NONE),
      new Template("SELECT", "SELECT " + RESULT + " FROM " + RELATION + " JOIN " + JOINED + " ON " + CONDITION, true, Feature.NONE),
      new Template("SUM", "SUM(" + RESULT + ") OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT
         + " ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW)", false, Feature.WINDOW_FRAME),
      new Template("EXTRACT", "EXTRACT(" + UNIT + " FROM " + RESULT + ")", false, Feature.EXTRACT),
      new Template("DATE", "DATE(" + RESULT + ", " + MODIFIER + ")", false, Feature.SQLITE_DATE),
      new Template("JSON_EXTRACT_PATH_TEXT", "JSON_EXTRACT_PATH_TEXT(" + RESULT + ", " + PATH + ")", false, Feature.PG_JSON),
      new Template("JSON_EXTRACT", "JSON_EXTRACT(" + RESULT + ", " + PATH + ")", false, Feature.MYSQL_JSON),
      new Template("GET_JSON_STRING", "GET_JSON_STRING(" + RESULT + ", " + PATH + ")", false, Feature.STARROCKS_JSON));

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
    * right). {@code right} is the remaining text of the active statement.
    */
   static List<CompletionChoices.Choice> choices(SqlSyntax.Site site, String dialect, String right, boolean lower) {
      return choices(site, dialect, Version.emptyVersion, right, lower, null);
   }

   static List<CompletionChoices.Choice> choices(SqlSyntax.Site site, String dialect, Version version, String right, boolean lower) {
      return choices(site, dialect, version, right, lower, null);
   }

   private static final Pattern WORDS = Pattern.compile("(?s)--[^\\n]*|/\\*.*?\\*/|'(?:[^']|'')*'|\"[^\"]*\"|`[^`]*`|[A-Za-z_]+|[()]");
   private static final java.util.Set<String> CLAUSES = java.util.Set.of("SELECT", "FROM", "WHERE", "GROUP", "HAVING", "ORDER", "LIMIT",
      "OFFSET", "ON", "JOIN", "UNION", "INTERSECT", "EXCEPT", "QUALIFY", "WINDOW", "USING", "SET", "VALUES");

   /** Whether the caret, at the end of {@code before}, is inside the select list of its innermost query (not WHERE, ON, GROUP BY, HAVING...). */
   static boolean inSelectList(String before) {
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
      return "SELECT".equals(clause);
   }

   /** As above; {@code before} (the statement text up to the caret) decides where window snippets are valid, else only a select-list slot does. */
   static List<CompletionChoices.Choice> choices(SqlSyntax.Site site, String dialect, Version version, String right, boolean lower, String before) {
      if (site == null) return List.of();
      boolean start = site.slot() == SqlSyntax.Slot.START;
      if (!start && site.slot() != SqlSyntax.Slot.SELECT_LIST && site.slot() != SqlSyntax.Slot.EXPRESSION) return List.of();
      String rest = right == null ? "" : right.stripLeading();
      if (start ? !rest.isEmpty() && !rest.equals(";")
            : !rest.isEmpty() && !rest.startsWith(",") && !rest.matches("(?is)FROM\\b.*") && !rest.startsWith(")"))
         return List.of();
      String prefix = site.prefix();
      List<CompletionChoices.Choice> rows = new ArrayList<>();
      for (Template template : TEMPLATES) {
         if (start != template.query()) continue;
         boolean window = template.keyword().equals("ROW_NUMBER") || template.keyword().equals("RANK");
         boolean original = window || template.keyword().equals("CASE");
         if (original ? !supported(dialect, window) : !analyticalDialect(dialect)) continue;
         if (!supportsFeature(dialect, version, template.feature())) continue;
         // Window functions are only valid in the select list: not in WHERE, ON, GROUP BY or HAVING (Codex on #122).
         // Aggregates and window functions (ROW_NUMBER, RANK, SUM(CASE ...), SUM(...) OVER) are invalid in WHERE, ON and GROUP BY.
         boolean selectListOnly = window || template.keyword().equals("SUM");
         if (selectListOnly && !(before == null ? site.slot() == SqlSyntax.Slot.SELECT_LIST : inSelectList(before))) continue;
         if (!prefix.isEmpty() && !template.keyword().regionMatches(true, 0, prefix, 0, prefix.length())) continue;
         String body = lower ? lowerKeywords(template.body()) : template.body();
         rows.add(new CompletionChoices.Choice(body, body + (start ? QUERY_MARK : MARK), null, false, null, 0, null, null, prefix.length()));
      }
      return rows;
   }

   private static boolean analyticalDialect(String dialect) {
      String id = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      return id.contains("postgres") || id.contains("mysql") || id.contains("starrocks") || id.contains("sqlite");
   }

   private static boolean supportsFeature(String dialect, Version version, Feature feature) {
      if (feature == Feature.NONE) return true;
      String id = dialect.toLowerCase(Locale.ROOT);
      if (feature == Feature.EXTRACT) return id.contains("postgres") || id.contains("mysql");
      if (feature == Feature.SQLITE_DATE) return id.contains("sqlite");
      if (version == null) return false;
      if (feature == Feature.PG_JSON) return id.contains("postgres") && version.compareTo(new Version(9, 3, 0)) >= 0;
      if (feature == Feature.MYSQL_JSON) return id.contains("mysql") && version.compareTo(new Version(5, 7, 8)) >= 0;
      if (feature == Feature.STARROCKS_JSON) return id.contains("starrocks") && version.compareTo(new Version(3, 3, 0)) >= 0;
      if (id.contains("starrocks") && feature == Feature.RECURSIVE_CTE) return false;
      Version minimum = id.contains("mysql") ? new Version(8, 0, 11)
         : id.contains("sqlite") ? (feature == Feature.WINDOW_FRAME ? new Version(3, 25, 0) : new Version(3, 8, 3))
         : id.contains("postgres") ? new Version(8, 4, 0) : new Version(3, 3, 0);
      return version.compareTo(minimum) >= 0;
   }

   static boolean is(CompletionChoices.Choice choice) {
      return choice != null && (choice.label().endsWith(MARK) || choice.label().endsWith(QUERY_MARK)) && choice.learned() == null && !choice.identifier();
   }

   /** The text to insert and its fields in order, found by their placeholder words. */
   static Expansion expand(String body) {
      List<Field> fields = new ArrayList<>();
      for (String name : FIELD_NAMES) {
         var matcher = java.util.regex.Pattern.compile("\\b" + name + "\\b").matcher(body);
         while (matcher.find()) fields.add(new Field(name, matcher.start(), name.length()));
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
      for (String word : List.of("JSON_EXTRACT_PATH_TEXT", "JSON_EXTRACT", "GET_JSON_STRING", "EXTRACT", "DATE", "ROW_NUMBER", "RANK", "OVER", "PARTITION BY", "ORDER BY", "DESC", "CASE WHEN", "THEN", "ELSE", "END", "SUM", "CAST", " AS ", "WITH", "RECURSIVE", "UNION ALL", "SELECT", "FROM", "GROUP BY", " JOIN ", " ON ", "ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW"))
         result = result.replace(word, word.toLowerCase(Locale.ROOT));
      return result;
   }
}
