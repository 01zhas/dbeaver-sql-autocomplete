package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Locale;

/**
 * #28, #123, #124: explicit multi-field SQL snippets and query templates for a new user with no history. They are offered
 * only in an explicitly opened list at a compatible SQL site, never automatically and never as
 * inline Ghost Text. Accepting one inserts the skeleton and starts linked editing (Tab and Shift+Tab move between the
 * fields, Esc leaves it, one Undo restores the original SQL); each field offers the verified columns in scope. The text
 * contains no business logic, literal value or default choice: a field is a plain word the user replaces.
 */
final class SqlSnippets {
   static final String MARK = "  ·  Snippet";
   static final String GROUP = "group_expression", SORT = "sort_expression", CONDITION = "condition", RESULT = "result", FALLBACK = "fallback";
   private static final List<String> FIELD_NAMES = List.of(GROUP, SORT, CONDITION, RESULT, FALLBACK, "expression",
      "search_value", "value_column", "root_condition", "child_key", "parent_key", "row_count", "target_table",
      "source_table", "join_condition", "update_assignments", "insert_columns", "insert_values", "target_type", "cte_name",
      "query_expression", "source_relation", "anchor_query", "recursive_query", "joined_relation", "date_part", "date_modifier",
      "json_path", "bucket_count");
   private static final String QUERY_MARK = "  ·  Query template";

   // Oracle forms (docs.oracle.com SQL Language Reference). LISTAGG needs 11.2, FETCH FIRST 12.1.
   private static final String DECODE = "DECODE(expression, search_value, result, fallback)";
   private static final String LISTAGG = "LISTAGG(value_column, ',') WITHIN GROUP (ORDER BY sort_expression)";
   private static final String HIERARCHY = "START WITH root_condition CONNECT BY PRIOR child_key = parent_key";
   private static final String FETCH = "FETCH FIRST row_count ROWS ONLY";
   private static final String MERGE = "MERGE INTO target_table t USING source_table s ON (join_condition)"
      + " WHEN MATCHED THEN UPDATE SET update_assignments WHEN NOT MATCHED THEN INSERT (insert_columns) VALUES (insert_values)";

   /** One field of an expanded snippet: its placeholder word and where it sits in the expansion text. */
   record Field(String name, int start, int length) {}

   record Expansion(String text, List<Field> fields) {}

   /** What a template needs from the server beyond a known dialect (#124). */
   private enum Feature { NONE, CTE, RECURSIVE_CTE, WINDOW_FRAME, WINDOW, EXTRACT, SQLITE_DATE, PG_JSON, MYSQL_JSON, STARROCKS_JSON }

   private record Template(String keyword, String body, boolean query, Feature feature) {
      Template(String keyword, String body) { this(keyword, body, false, Feature.NONE); }
   }

   private static final java.util.Set<String> WINDOW_FUNCTIONS = java.util.Set.of("ROW_NUMBER", "RANK", "DENSE_RANK", "LAG", "LEAD",
      "NTILE", "FIRST_VALUE");

   private static final List<Template> TEMPLATES = List.of(
      new Template("ROW_NUMBER", "ROW_NUMBER() OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT + ")"),
      new Template("RANK", "RANK() OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT + " DESC)"),
      new Template("DENSE_RANK", "DENSE_RANK() OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT + " DESC)", false, Feature.WINDOW),
      new Template("LAG", "LAG(" + RESULT + ") OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT + ")", false, Feature.WINDOW),
      new Template("LEAD", "LEAD(" + RESULT + ") OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT + ")", false, Feature.WINDOW),
      new Template("NTILE", "NTILE(bucket_count) OVER (ORDER BY " + SORT + ")", false, Feature.WINDOW),
      new Template("FIRST_VALUE", "FIRST_VALUE(" + RESULT + ") OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT + ")", false, Feature.WINDOW),
      new Template("CASE", "CASE WHEN " + CONDITION + " THEN " + RESULT + " ELSE " + FALLBACK + " END"),
      new Template("SUM", "SUM(CASE WHEN " + CONDITION + " THEN " + RESULT + " ELSE " + FALLBACK + " END)"),
      new Template("CAST", "CAST(" + RESULT + " AS target_type)"),
      new Template("WITH", "WITH cte_name AS (query_expression) SELECT " + RESULT + " FROM cte_name", true, Feature.CTE),
      new Template("WITH", "WITH RECURSIVE cte_name AS (anchor_query UNION ALL recursive_query) SELECT " + RESULT + " FROM cte_name",
         true, Feature.RECURSIVE_CTE),
      new Template("SELECT", "SELECT " + GROUP + ", SUM(" + RESULT + ") FROM source_relation GROUP BY " + GROUP, true, Feature.NONE),
      new Template("SELECT", "SELECT * FROM (SELECT t.*, ROW_NUMBER() OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT
         + " DESC) AS rn FROM source_relation t) ranked WHERE rn <= row_count", true, Feature.WINDOW),
      new Template("SELECT", "SELECT " + RESULT + " FROM source_relation JOIN joined_relation ON " + CONDITION, true, Feature.NONE),
      new Template("SUM", "SUM(" + RESULT + ") OVER (PARTITION BY " + GROUP + " ORDER BY " + SORT
         + " ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW)", false, Feature.WINDOW_FRAME),
      new Template("EXTRACT", "EXTRACT(date_part FROM " + RESULT + ")", false, Feature.EXTRACT),
      new Template("DATE", "DATE(" + RESULT + ", date_modifier)", false, Feature.SQLITE_DATE),
      new Template("JSON_EXTRACT_PATH_TEXT", "JSON_EXTRACT_PATH_TEXT(" + RESULT + ", json_path)", false, Feature.PG_JSON),
      new Template("JSON_EXTRACT", "JSON_EXTRACT(" + RESULT + ", json_path)", false, Feature.MYSQL_JSON),
      new Template("GET_JSON_STRING", "GET_JSON_STRING(" + RESULT + ", json_path)", false, Feature.STARROCKS_JSON));

   /** Window functions need these engines (an unknown dialect gets no snippet rather than a guess). */
   static boolean supported(String dialect, boolean window) {
      String id = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      if (!window) return !id.isEmpty();
      return id.contains("postgres") || id.contains("mysql") || id.contains("starrocks") || id.contains("sqlite")
         || id.contains("oracle") || id.contains("sqlserver") || id.contains("mssql") || id.contains("snowflake")
         || id.contains("duckdb") || id.contains("clickhouse");
   }

   /**
    * Snippet rows for {@code site}: an empty prefix or the start of the snippet's keyword, at a statement start (query
    * templates), in a select list or another expression site, with nothing after the caret that the snippet would collide
    * with (no existing OVER or CASE to the right). {@code right} is the remaining text of the active statement.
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
      return choices(site, dialect, right, lower, before, "");
   }

   /** Statement-start snippets: Oracle MERGE. */
   static List<CompletionChoices.Choice> statements(SqlSyntax.Site site, String dialect, String linePrefix) {
      String prefix = site.prefix();
      if (!SqlSyntax.oracle(dialect) || !"MERGE".regionMatches(true, 0, prefix, 0, prefix.length())) return List.of();
      return List.of(row(MERGE, prefix, !prefix.isEmpty() && prefix.equals(prefix.toLowerCase(Locale.ROOT))));
   }

   private static CompletionChoices.Choice row(String template, String prefix, boolean lower) {
      return row(template, prefix, lower, MARK);
   }

   private static CompletionChoices.Choice row(String template, String prefix, boolean lower, String mark) {
      String body = lower ? lowerKeywords(template) : template;
      return new CompletionChoices.Choice(body, body + mark, null, false, null, 0, null, null, prefix.length());
   }

   /** The rows of a requested list at {@code cursor} of {@code sql}, in the user's keyword case. */
   static List<CompletionChoices.Choice> at(SqlSyntax.Site site, String dialect, String version, String sql, int cursor) {
      String before = sql.substring(0, cursor);
      String style = SqlHistory.keywordStyle(before);
      // At a statement start only the typed letters tell the case.
      boolean lower = style != null ? style.equals("lower")
         : site != null && !site.prefix().isEmpty() && site.prefix().equals(site.prefix().toLowerCase(Locale.ROOT));
      return choices(site, dialect, sql.substring(cursor), lower, before, version);
   }

   private static List<CompletionChoices.Choice> oracleChoices(SqlSyntax.Site site, String rest, boolean lower, String before,
         String version) {
      String prefix = site.prefix();
      var words = HistoryIndex.tokenize(before.substring(0, before.length() - prefix.length())).stream()
         .map(HistoryIndex.Lexeme::token).toList();
      if (words.isEmpty()) return List.of();
      var templates = new ArrayList<String>();
      if (site.slot() == SqlSyntax.Slot.EXPRESSION || site.slot() == SqlSyntax.Slot.SELECT_LIST) {
         String last = words.getLast();
         if (List.of("SELECT", ",", "(", "=", "THEN", "ELSE").contains(last)) {
            templates.add(DECODE);
            if (inSelectList(before) && SqlSyntax.oracleAtLeast(version, "11.2")) templates.add(LISTAGG);
         }
      }
      var next = words.getFirst().equals("SELECT") ? SqlSyntax.oracleNext(words, version) : List.<String>of();
      if (next.contains("START WITH") && next.contains("CONNECT BY")) templates.add(HIERARCHY);
      if (next.contains("FETCH FIRST") && rest.isEmpty()) templates.add(FETCH);
      return templates.stream().filter(body -> body.regionMatches(true, 0, prefix, 0, prefix.length()))
         .map(body -> row(body, prefix, lower)).toList();
   }

   static List<CompletionChoices.Choice> choices(SqlSyntax.Site site, String dialect, String right, boolean lower, String before,
         String version) {
      if (SqlSyntax.oracle(dialect) && site != null && before != null) {
         // The Oracle forms look at the caret's line only.
         String tail = right == null ? "" : right.lines().findFirst().orElse("").stripLeading();
         if (tail.isEmpty() || tail.startsWith(",") || tail.startsWith(")")) {
            var rows = new ArrayList<>(common(site, dialect, right, lower, before, version));
            rows.addAll(oracleChoices(site, tail, lower, before, version));
            return rows;
         }
      }
      return common(site, dialect, right, lower, before, version);
   }

   /** A clause on a later line stays in place behind an inserted expression. */
   private static final Pattern NEXT_LINE_CLAUSE =
      Pattern.compile("(?is)(WHERE|GROUP|HAVING|ORDER|LIMIT|UNION|INTERSECT|EXCEPT|AND|OR|JOIN|LEFT|RIGHT|INNER|FULL|CROSS)\\b.*");

   private static List<CompletionChoices.Choice> common(SqlSyntax.Site site, String dialect, String right, boolean lower, String before,
         String version) {
      if (site == null) return List.of();
      boolean start = site.slot() == SqlSyntax.Slot.START;
      if (!start && site.slot() != SqlSyntax.Slot.SELECT_LIST && site.slot() != SqlSyntax.Slot.EXPRESSION) return List.of();
      String rest = right == null ? "" : right.stripLeading();
      boolean nextLine = right != null && right.substring(0, right.length() - rest.length()).indexOf('\n') >= 0;
      // Only the end of the statement may follow a query template.
      if (start ? !rest.isEmpty() && !rest.equals(";")
            : !rest.isEmpty() && !rest.startsWith(",") && !rest.startsWith(")") && !rest.matches("(?is)FROM\\b.*")
               && !(nextLine && NEXT_LINE_CLAUSE.matcher(rest).matches())) return List.of();
      String prefix = site.prefix();
      List<CompletionChoices.Choice> rows = new ArrayList<>();
      for (Template template : TEMPLATES) {
         if (start != template.query() || site.withMain() && template.keyword().equals("WITH")) continue;
         boolean ranking = !start && WINDOW_FUNCTIONS.contains(template.keyword());
         if (ranking || template.keyword().equals("CASE") ? !supported(dialect, ranking) : !analytical(dialect)) continue;
         if (!supports(dialect, version, template.feature())) continue;
         // Aggregates and window functions are only valid in the select list: not in WHERE, ON, GROUP BY or HAVING (Codex on #122).
         if (!start && (ranking || template.keyword().equals("SUM"))
               && !(before == null ? site.slot() == SqlSyntax.Slot.SELECT_LIST : inSelectList(before))) continue;
         if (!prefix.isEmpty() && !template.keyword().regionMatches(true, 0, prefix, 0, prefix.length())) continue;
         rows.add(row(template.body(), prefix, lower, start ? QUERY_MARK : MARK));
      }
      return rows;
   }

   private static boolean analytical(String dialect) {
      String id = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      return id.contains("postgres") || id.contains("mysql") || id.contains("starrocks") || id.contains("sqlite");
   }

   /** Whether the dialect and the server's product version have {@code feature}; an unknown version has no versioned one. */
   private static boolean supports(String dialect, String version, Feature feature) {
      if (feature == Feature.NONE) return true;
      String id = dialect.toLowerCase(Locale.ROOT);
      boolean postgres = id.contains("postgres"), mysql = id.contains("mysql"), sqlite = id.contains("sqlite"),
         starrocks = id.contains("starrocks");
      String since = switch (feature) {
         // Window functions: PostgreSQL 8.4, MySQL 8.0.2, SQLite 3.25, StarRocks 2.5; an unknown version offers none.
         case WINDOW -> postgres ? "8.4" : mysql ? "8.0.2" : sqlite ? "3.25" : starrocks ? "2.5" : null;
         case EXTRACT -> postgres || mysql ? "" : null;
         case SQLITE_DATE -> sqlite ? "" : null;
         case PG_JSON -> postgres ? "9.3" : null;
         case MYSQL_JSON -> mysql ? "5.7.8" : null;
         case STARROCKS_JSON -> starrocks ? "3.3" : null;
         // No recursive StarRocks template without a verified version.
         default -> starrocks && feature == Feature.RECURSIVE_CTE ? null
            : mysql ? "8.0.11" : sqlite ? feature == Feature.WINDOW_FRAME ? "3.25" : "3.8.3" : postgres ? "8.4" : "3.3";
      };
      return since != null && SqlSyntax.oracleAtLeast(version, since); // a plain dotted-version comparison
   }

   static boolean is(CompletionChoices.Choice choice) {
      return choice != null && (choice.label().endsWith(MARK) || choice.label().endsWith(QUERY_MARK))
         && choice.learned() == null && !choice.identifier();
   }

   /** The text to insert and its fields in order, found by their placeholder words; a repeated word is a mirrored field. */
   static Expansion expand(String body) {
      List<Field> fields = new ArrayList<>();
      for (String name : FIELD_NAMES) {
         // A whole word: "condition" must not match inside "join_condition".
         var at = Pattern.compile("(?<![A-Za-z_])" + name + "(?![A-Za-z_])").matcher(body);
         while (at.find()) fields.add(new Field(name, at.start(), name.length()));
      }
      fields.sort(java.util.Comparator.comparingInt(Field::start));
      return new Expansion(body, List.copyOf(fields));
   }

   /** The column choices a field offers: the verified columns in scope, in the order given, without duplicates. */
   static List<String> fieldColumns(String field, List<String> inScope) {
      if (List.of(RESULT, FALLBACK, CONDITION, GROUP, SORT, "expression", "value_column", "child_key", "parent_key").contains(field))
         return inScope.stream().distinct().limit(40).toList();
      return List.of();
   }

   private static String lowerKeywords(String body) {
      String result = body;
      // Every upper-case word is a keyword; placeholders are already lower case.
      result = result.toLowerCase(Locale.ROOT);
      return result;
   }
}
