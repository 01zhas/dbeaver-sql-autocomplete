package dev.sqlghost;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SqlCompletionContext {
   static final int WINDOW = 4096;
   private static final int MAX_TOKENS = 4096;
   static final Pattern TOKEN = Pattern.compile(
      "(?U)(?<ignored>--[^\\r\\n\\u0085\\u2028\\u2029]*|/\\*(?s:.*?)(?:\\*/|\\z)|'(?:''|\\\\.|[^'\\\\]++|\\\\)*+(?:'|\\z)|(?<dollar>\\$[a-zA-Z_0-9]*\\$)(?s:.*?)(?:\\k<dollar>|\\z))|(?<quoted>\"(?:\"\"|[^\"]++)*+(?:\"|\\z)|`(?:``|[^`]++)*+(?:`|\\z)|\\[(?:\\]\\]|[^\\]]++)*+(?:\\]|\\z))|(?<word>[\\p{L}_][\\p{L}\\p{M}\\p{N}_$]*)|\\S(?<![\\u200B\\uFEFF\\u2060])"
   );
   private static final Set<String> RELATION = Set.of("FROM", "JOIN", "UPDATE", "INTO");
   private static final Set<String> CLAUSE = Set.of(
      "SELECT", "WHERE", "ON", "GROUP", "ORDER", "HAVING", "SET", "RETURNING", "QUALIFY", "LIMIT", "OFFSET", "FETCH", "VALUES", "UNION", "INTERSECT", "EXCEPT"
   );
   private static final Set<String> NON_ALIAS = Set.of("AS", "LEFT", "RIGHT", "INNER", "OUTER", "FULL", "CROSS", "NATURAL", "USING", "LATERAL", "ONLY");
   private static final Set<String> SET_OPERATIONS = Set.of("UNION", "INTERSECT", "EXCEPT", "MINUS");
   private static final Set<String> NON_EXPRESSION = Set.of("LIMIT", "OFFSET", "FETCH", "VALUES", "UNION", "INTERSECT", "EXCEPT");
   private static final Set<String> EXPRESSION_OPERATORS = Set.of(
      "AND", "OR", "IS", "LIKE", "ILIKE", "IN", "BETWEEN", "NOT", "COLLATE", "ESCAPE", "AT", "TIME", "ZONE"
   );
   private static final Set<String> UNNAMED_VALUES = Set.of("END", "NULL", "TRUE", "FALSE");

   record FunctionCall(String name, int argumentIndex) {}

   static FunctionCall functionCall(String sql, int cursor) {
      var found = findCall(sql, cursor);
      return found == null ? null : found.call();
   }

   /** Offset of the enclosing call's function name before {@code cursor}, or -1. */
   static int functionCallStart(String sql, int cursor) {
      var found = findCall(sql, cursor);
      return found == null ? -1 : found.start();
   }

   private record FoundCall(FunctionCall call, int start) {}

   private static FoundCall findCall(String sql, int cursor) {
      if (cursor < 0 || cursor > sql.length() || cursor > 2 * WINDOW) return null;
      var tokens = HistoryIndex.tokenize(sql.substring(0, cursor));
      int depth = 0, argument = 0;
      for (int i = tokens.size() - 1; i >= 0; i--) {
         switch (tokens.get(i).token()) {
            case ")" -> depth++;
            case "(" -> {
               if (depth > 0) { depth--; continue; }
               if (i == 0 || i > 1 && tokens.get(i - 2).token().equals(".")) return null;
               String name = tokens.get(i - 1).token();
               if (CLAUSE.contains(name) || EXPRESSION_OPERATORS.contains(name)
                     || Set.of("EXISTS", "OVER", "CAST", "AS").contains(name)
                     || !name.matches("[A-Z_][A-Z0-9_]{1,127}")) return null;
               return new FoundCall(new FunctionCall(name.toLowerCase(Locale.ROOT), argument), tokens.get(i - 1).start());
            }
            case "," -> { if (depth == 0) argument++; }
            case "SELECT", "FROM", "WHERE", "JOIN", ";" -> { if (depth == 0) return null; }
            default -> {}
         }
      }
      return null;
   }

   record Statement(int start, int end) {}

   static Statement activeStatement(String sql, int cursor) {
      int start = 0;
      int depth = 0;
      Matcher tokens = TOKEN.matcher(sql);
      int gapStart = 0;
      while (tokens.find()) {
         int boundary = blankLineBoundary(sql, gapStart, tokens.start());
         while (boundary >= 0) {
            if (boundary > cursor) return new Statement(start, boundary);
            start = boundary;
            depth = 0;
            boundary = blankLineBoundary(sql, boundary, tokens.start());
         }
         gapStart = tokens.end();
         if (tokens.start("ignored") >= 0) continue;
         int offset = tokens.start(), end = tokens.end();
         int length = end - offset;
         char symbol = length == 1 ? sql.charAt(offset) : 0;
         if (depth == 0) {
            if (symbol == ';') {
               if (offset >= cursor) return new Statement(start, offset);
               start = end;
               continue;
            }
         }
         if (symbol == '(') depth++;
         if (symbol == ')' && depth > 0) depth--;
      }
      int boundary = blankLineBoundary(sql, gapStart, sql.length());
      while (boundary >= 0) {
         if (boundary > cursor) return new Statement(start, boundary);
         start = boundary;
         boundary = blankLineBoundary(sql, boundary, sql.length());
      }
      return new Statement(start, sql.length());
   }

   private static int blankLineBoundary(String sql, int from, int to) {
      boolean newline = false;
      for (int i = from; i < to; i++) {
         char ch = sql.charAt(i);
         if (isLineBreak(ch)) {
            if (ch == '\r' && i + 1 < to && sql.charAt(i + 1) == '\n') i++;
            if (newline) return i + 1;
            newline = true;
         } else if (!isBoundaryWhitespace(ch)) {
            newline = false;
         }
      }
      return -1;
   }

   static boolean isLineBreak(char ch) {
      return ch == '\r' || ch == '\n' || ch == '\u0085' || ch == '\u2028' || ch == '\u2029';
   }

   static boolean isBoundaryWhitespace(char ch) {
      return Character.isWhitespace(ch) || Character.isSpaceChar(ch)
         || ch == '\u200B' || ch == '\uFEFF' || ch == '\u2060';
   }

   static SqlCompletionContext.Target detect(String var0, int var1) {
      SqlCompletionContext.Analysis var2 = analyze(var0, var1);
      return var2 == null ? null : var2.target();
   }

   static SqlCompletionContext.Analysis analyze(String var0, int var1) {
      return analyze(var0, var1, false);
   }

   static String statementPrefix(String beforeCaret, boolean startsAtDocumentStart) {
      int start = activeStatement(beforeCaret, beforeCaret.length()).start();
      return historyPrefix(beforeCaret.substring(start), startsAtDocumentStart || start > 0);
   }

   static String historyPrefix(String text, boolean completeStart) {
      if (!completeStart) return null;
      String prefix = text.stripLeading();
      return prefix.length() <= SqlHistory.MAX_LINE_LENGTH ? prefix : null;
   }

   static SqlCompletionContext.Analysis analyze(String sql, int cursor, boolean explicit) {
      if (cursor < 0 || cursor > sql.length() || sql.length() > 2 * WINDOW) return null;
      Statement statement = activeStatement(sql, cursor);
      return analyzeStatement(sql.substring(statement.start(), statement.end()), cursor - statement.start(), explicit);
   }

   static Analysis analyzeStatement(String sql, int cursor, boolean explicit) {
      return analyzeStatement(sql, cursor, explicit, null);
   }

   /** {@code dialect} decides whether an open {@code [} starts a name (#174) or is left alone. */
   static Analysis analyzeStatement(String sql, int cursor, boolean explicit, String dialect) {
      if (cursor < 0 || cursor > sql.length() || sql.length() > 2 * WINDOW) return null;
      Scan before = scan(cursor == sql.length() ? sql : sql.substring(0, cursor));
      int last = before.size - 1;
      if (last < 0 || before.ends[last] != cursor || before.token(last) == null || !before.token(last).quoted())
         return analyzeInternal(sql, cursor, explicit);
      String token = before.token(last).text();
      char quote = openQuote(token);
      if (quote == 0 || quote == '[' && !bracketsNames(dialect) || closed(token)) return analyzeInternal(sql, cursor, explicit);
      // The closing quote the editor added by itself is not part of the statement yet.
      int after = cursor < sql.length() && sql.charAt(cursor) == closing(quote) ? cursor + 1 : cursor;
      String masked = sql.substring(0, before.starts[last]) + "_".repeat(token.length()) + sql.substring(after);
      Analysis analysis = analyzeInternal(masked, cursor, explicit);
      if (analysis == null || analysis.target() == null) return analysis;
      Target target = analysis.target();
      return new Analysis(new Target(target.relation(), target.schema(), token, target.localColumns(), target.parts()), analysis.syntax());
   }

   private static final Pattern CLOSED_STRING = Pattern.compile("'(?:''|\\\\.|[^'\\\\]++|\\\\)*+'");

   /** A string literal token from {@link #TOKEN} that ends with its closing quote, not at the end of the text. */
   private static boolean closedSingleQuote(String token) {
      return token.length() >= 2 && token.charAt(0) == '\'' && CLOSED_STRING.matcher(token).matches();
   }

   /** The identifier quote a typed name starts with ({@code "}, a backtick or {@code [}), or 0. */
   static char openQuote(String prefix) {
      return !prefix.isEmpty() && (prefix.charAt(0) == '"' || prefix.charAt(0) == '`' || prefix.charAt(0) == '[') ? prefix.charAt(0) : 0;
   }

   static char closing(char quote) {
      return quote == '[' ? ']' : quote;
   }

   /** A name in the identifier quote being typed, its closing character doubled. */
   static String quote(String name, char quote) {
      char end = closing(quote);
      return quote + name.replace("" + end, "" + end + end) + end;
   }

   /** SQL Server alone quotes names in brackets; elsewhere {@code [} is a subscript or nothing. */
   static boolean bracketsNames(String dialect) {
      String id = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      return id.contains("sqlserver") || id.contains("mssql");
   }

   /** A name without its identifier quotes, for matching. */
   static String unquoted(String text) {
      if (text.startsWith("[") || text.contains(".["))
         text = text.replaceAll("(^|[.])\\[", "$1").replaceAll("\\](?=[.]|$)", "").replace("]]", "]");
      return text.replace("\"", "").replace("`", "");
   }

   private static final List<String> BACKTICK_DIALECTS = List.of("mysql", "maria", "starrocks", "doris", "hive", "spark",
      "databricks", "bigquery");

   /** Whether the quote a typed name starts with quotes names in this dialect: elsewhere it opens a string or nothing. */
   static boolean quotesNames(String prefix, String dialect) {
      char quote = openQuote(prefix);
      if (quote == 0) return true;
      if (quote == '[') return bracketsNames(dialect);
      String id = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      boolean backticks = BACKTICK_DIALECTS.stream().anyMatch(id::contains);
      return quote == '`' ? backticks || id.contains("sqlite") : !backticks;
   }

   private static boolean closed(String token) {
      char quote = closing(token.charAt(0));
      int quotes = 0;
      for (int i = token.length() - 1; i >= 0 && token.charAt(i) == quote; i--) quotes++;
      return token.length() > 1 && quotes % 2 == 1;
   }

   /** A relation visible at an unqualified column position, with the qualifier as written (alias or table). */
   record Source(String qualifier, Relation relation, List<String> localColumns) {}
   record Sources(String prefix, List<Source> sources) {}

   /**
    * #33: the relations of an unqualified column position with two or more sources in the innermost scope that has
    * any (where {@link #analyzeStatement} abstains as ambiguous), or null. Quoted prefixes are not handled.
    */
   /**
    * #33: {@link #columnSources} for a partial quoted identifier at the caret ({@code SELECT "Art|} or, with an
    * auto-closed quote, {@code SELECT "Art|"}). The prefix keeps its opening quote; null when the quote is not at the
    * start of a column position or the statement is not otherwise analyzable.
    */
   static Sources quotedColumnSources(String sql, int cursor, String dialect) {
      if (cursor < 0 || cursor > sql.length()) return null;
      int quote = cursor;
      while (quote > 0 && (Character.isLetterOrDigit(sql.charAt(quote - 1)) || sql.charAt(quote - 1) == '_' || sql.charAt(quote - 1) == '$')) quote--;
      if (quote == 0 || sql.charAt(quote - 1) != '"' && sql.charAt(quote - 1) != '`'
            && !(sql.charAt(quote - 1) == '[' && bracketsNames(dialect))) return null;
      quote--;
      if (quote > 0 && (Character.isLetterOrDigit(sql.charAt(quote - 1)) || "_$.\"`]".indexOf(sql.charAt(quote - 1)) >= 0)) return null;
      String right = sql.substring(cursor);
      if (!right.isEmpty() && right.charAt(0) == closing(sql.charAt(quote))) right = right.substring(1);
      var stripped = columnSources(sql.substring(0, quote) + right, quote);
      return stripped == null || !stripped.prefix().isEmpty() ? null : new Sources(sql.substring(quote, cursor), stripped.sources());
   }

   /**
    * #28: the relations whose columns a column-slot snippet field may offer: several visible sources, a quoted prefix, or
    * (Codex P2 on #122) the single source of a one-table query, which {@link #columnSources} leaves to the analysis target.
    * Null when the caret is not at a column position.
    */
   static Sources scopeSources(String sql, int cursor, String dialect) {
      Sources found = columnSources(sql, cursor);
      if (found == null) found = quotedColumnSources(sql, cursor, dialect);
      if (found != null) return found;
      Analysis analysis = analyzeStatement(sql, cursor, true, dialect);
      Target target = analysis == null ? null : analysis.target();
      if (target == null || target.relation() == null || target.tableSearch()) return null;
      return new Sources(target.prefix(), List.of(new Source(target.relation().table().text(), target.relation(), target.localColumns())));
   }

   /** The relations an explicit list takes columns from; null when none is written yet (#143). */
   static Sources listSources(String sql, int cursor, String dialect) {
      Sources plain = columnSources(sql, cursor);
      return plain != null ? plain : quotedColumnSources(sql, cursor, dialect);
   }

   private static final java.util.regex.Pattern WRITTEN_RELATION = java.util.regex.Pattern.compile(
      "(?i)\\b(?:from|join)\\s+([\\w$]+(?:\\.[\\w$]+){0,2})(?=[\\s,)])");

   /**
    * Plain relations written before the caret (FROM/JOIN name, up to three parts), at most {@code limit}: their columns
    * are read in the background while the user goes on typing, so "alias." finds them ready. A guess costs one cheap
    * request at worst; common table expressions and keywords are skipped.
    */
   static List<Relation> writtenRelations(String sqlBeforeCaret, int limit) {
      var found = new java.util.LinkedHashSet<Relation>();
      // Comments and string literals are blanked first; "extract(x from y)", "IS DISTINCT FROM" and bare numbers are not relations.
      String text = sqlBeforeCaret.replaceAll("(?s)/\\*.*?\\*/|--[^\\n]*|'(?:[^']|'')*'", " ");
      var matcher = WRITTEN_RELATION.matcher(text);
      while (matcher.find() && found.size() < limit) {
         String[] parts = matcher.group(1).split("\\.");
         String table = parts[parts.length - 1];
         if (Set.of("select", "lateral", "unnest", "only", "values", "table").contains(table.toLowerCase(Locale.ROOT))) continue;
         if (Character.isDigit(table.charAt(0))) continue;
         String before = text.substring(0, matcher.start()).stripTrailing();
         if (before.toLowerCase(Locale.ROOT).endsWith("distinct")
            || java.util.regex.Pattern.compile("(?i)\\b(?:extract|substring|trim|overlay|position)\\s*\\([^()]*$").matcher(before).find()) continue;
         if (java.util.regex.Pattern.compile("(?i)\\b" + java.util.regex.Pattern.quote(table) + "\\s*(?:\\([^)]*\\))?\\s+as\\s*\\(").matcher(text).find()) continue;
         found.add(new Relation(parts.length == 3 ? new Name(parts[0], false) : null,
            parts.length >= 2 ? new Name(parts[parts.length - 2], false) : null, new Name(table, false)));
      }
      return List.copyOf(found);
   }

   /**
    * Whether a learned statement names a table or qualified column that {@code known}, the metadata already in memory, proves to be
    * gone. What was not loaded yet proves nothing. {@code exactTables}: the server tells {@code Orders} from {@code orders}.
    */
   static boolean namesGone(String sql, String dialect, boolean exactTables, java.util.function.Function<Target, MetadataSuggestions.Result> known) {
      String database = java.util.Objects.toString(dialect, "").toLowerCase(Locale.ROOT);
      boolean exactQuotes = database.contains("postgres"); // tells "ID" from id
      // On other databases a bare table may come from another schema of the search path or from a synonym.
      boolean oneSchema = java.util.stream.Stream.of("mysql", "mariadb", "starrocks", "doris").anyMatch(database::contains);
      var scoped = scopedTokens(sql, sql.length());
      var tokens = scoped.tokens();
      // `IS DISTINCT FROM x` compares; x is no relation.
      for (int i = 1; i < tokens.size(); i++) if (tokens.get(i).is("FROM") && tokens.get(i - 1).is("DISTINCT")) return false;
      var ctes = cteNames(tokens);
      // Only queries have relations: `extract(year FROM created_at)` and `trim(both FROM name)` take a value.
      // By identity: two subqueries of one query are equal records.
      Set<Scope> queries = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
      for (var token : tokens) if (token.is("SELECT")) queries.add(token.scope());
      Set<Integer> read = new java.util.HashSet<>();
      for (var query : queries) read.addAll(readRelations(tokens, query));
      Set<Integer> declared = new java.util.HashSet<>(), renamed = new java.util.HashSet<>();
      // `couriers AS p(x, y)` gives the columns names of its own.
      for (int i = 1; i < tokens.size(); i++) if (tokens.get(i).is("(")) renamed.add(tokens.get(i - 1).end());
      for (var query : queries)
         for (var binding : scoped.scan().relations(query).values()) {
            var relation = binding.relation();
            declared.add(binding.relationEnd());
            // A table search knows the current catalog only.
            if (relation.catalog() == null && (oneSchema || relation.schema() != null) && read.contains(binding.relationEnd()) && judged(binding, ctes)
                  && missing(known.apply(new Target(null, relation.schema(), spelled(relation.table()), null)), relation.table(), exactQuotes, exactTables)) return true;
         }
      // A bare word may be an expression of the dialect (`session_user`), so only `alias.column` is judged.
      for (int i = 2; i < tokens.size(); i++) {
         var token = tokens.get(i);
         if (!token.identifier() || !tokens.get(i - 1).is(".") || !tokens.get(i - 2).identifier() || i > 2 && tokens.get(i - 3).is(".")
               || i + 1 < tokens.size() && (tokens.get(i + 1).is("(") || tokens.get(i + 1).is("."))) continue;
         // Calls, windows and other parentheses belong to the query around them.
         var query = token.scope();
         while (query != null && !queries.contains(query)) query = query.parent();
         if (query == null) continue;
         Binding owner = scoped.scan().relations(query).get(tokens.get(i - 2).name().key());
         if (owner == null || !read.contains(owner.relationEnd()) || !judged(owner, ctes) || renamed.contains(owner.aliasEnd()) || !token.quoted() && SYSTEM_COLUMNS.contains(token.keyword())) continue;
         // A schema can be spelled like an alias: `schema.table`, `::schema.type` and `COLLATE schema.name` are not columns.
         if (i < 3 || !COLUMN_AFTER.contains(tokens.get(i - 3).text().toUpperCase(Locale.ROOT)) || declared.contains(token.end())
               || i > 3 && tokens.get(i - 3).is("(") && RELATION.contains(tokens.get(i - 4).keyword())) continue;
         var columns = known.apply(new Target(owner.relation(), null, "", null));
         // No columns at all: the table itself was not found.
         if (!columns.names().isEmpty() && missing(columns, token.name(), exactQuotes, false)) return true;
      }
      return false;
   }

   /** What stands before a column in an expression. */
   private static final Set<String> COLUMN_AFTER = Set.of("SELECT", "DISTINCT", "ALL", "BY", "WHERE", "ON", "AND", "OR", "NOT", "HAVING", "QUALIFY",
      "WHEN", "THEN", "ELSE", "CASE", "BETWEEN", "LIKE", "ILIKE", "FROM", "(", ",", "=", "<", ">", "+", "-", "*", "/", "%", "|");

   private static final Set<String> AFTER_FROM_LIST = Set.of("FOR", "UPDATE", "WINDOW", "LOCK", "INTO");

   /** Ends of the names a query certainly reads as tables: after FROM or JOIN and after a comma of the plain FROM list. */
   private static Set<Integer> readRelations(List<Token> tokens, Scope query) {
      var ends = new java.util.HashSet<Integer>();
      boolean list = false;
      for (int i = 0; i < tokens.size(); i++) {
         var token = tokens.get(i);
         if (token.scope() != query) continue;
         if (token.is("FROM")) list = true;
         else if (!token.quoted() && (CLAUSE.contains(token.keyword()) || AFTER_FROM_LIST.contains(token.keyword()))) list = false;
         if (!token.is("FROM") && !token.is("JOIN") && !(list && token.is(","))) continue;
         int name = i + 1;
         while (name + 2 < tokens.size() && tokens.get(name).identifier() && tokens.get(name + 1).is(".")) name += 2;
         if (name < tokens.size()) ends.add(tokens.get(name).end());
      }
      return ends;
   }

   /** Every {@code name AS (} and {@code name (columns) AS (} of the statement, whatever query it belongs to. */
   private static List<String> cteNames(List<Token> tokens) {
      var names = new ArrayList<String>();
      for (int i = 1; i + 1 < tokens.size(); i++) {
         if (!tokens.get(i).is("AS") || !tokens.get(i + 1).is("(") && !tokens.get(i + 1).is("MATERIALIZED") && !tokens.get(i + 1).is("NOT")) continue;
         int name = i - 1;
         if (tokens.get(name).is(")")) {
            while (name > 0 && !tokens.get(name).is("(")) name--;
            name--;
         }
         if (name >= 0 && tokens.get(name).identifier()) names.add(tokens.get(name).name().key());
      }
      return names;
   }

   /** Words the relation parser reads as a table, and columns every table has although no metadata lists them. */
   private static final Set<String> NOT_TABLES = Set.of("ONLY", "LATERAL", "UNNEST", "VALUES", "TABLE", "DUAL", "ROWS"),
      SYSTEM_COLUMNS = Set.of("CTID", "XMIN", "XMAX", "CMIN", "CMAX", "TABLEOID", "OID", "ROWID", "_ROWID_", "ORA_ROWSCN");

   /** Whether loaded metadata can say that this relation or a column of it does not exist. */
   private static boolean judged(Binding binding, List<String> ctes) {
      var relation = binding.relation();
      if (binding.columns() != null || binding.derived()) return false;
      if (relation.schema() != null) return true;
      String name = relation.table().text().toUpperCase(Locale.ROOT);
      // System tables are found without being in the current schema.
      return !ctes.contains(relation.table().key()) && !name.startsWith("PG_") && !name.startsWith("SQLITE_")
         && (relation.table().quoted() || !NOT_TABLES.contains(name));
   }

   private static boolean missing(MetadataSuggestions.Result known, Name name, boolean exactQuotes, boolean exactCase) {
      if (!known.complete()) return false;
      String text = exactQuotes && !name.quoted() ? name.text().toLowerCase(Locale.ROOT) : name.text();
      return known.names().stream().map(found -> new Token(found, 0, null, true, openQuote(found) != 0).name()).noneMatch(found ->
         // A name listed without quotes may be spelled as the user wrote it (a temporary table).
         exactQuotes && found.quoted() ? found.text().equals(text)
            : exactQuotes ? found.text().equals(text) || found.text().toLowerCase(Locale.ROOT).equals(text)
               : exactCase ? found.text().equals(text) : found.text().equalsIgnoreCase(text));
   }

   private static String spelled(Name name) {
      return name.quoted() ? quote(name.text(), '"') : name.text();
   }

   private static final int UNDECLARED_STATEMENTS = 16, UNDECLARED_RELATIONS = 4;
   private static final Set<String> NAME_AFTER = Set.of("SELECT", "DISTINCT", "ALL", "BY", ",", "(", "+", "-", "/", "*", "=", "<", ">");

   private static int wordStart(String sql, int end) {
      while (end > 0 && Character.isUnicodeIdentifierPart(sql.charAt(end - 1))) end--;
      return end;
   }

   /** {@code p} at {@code SELECT p.|} or {@code SELECT p.ca|} while the statement has no FROM yet; otherwise null. */
   static String undeclaredQualifier(String sql, int cursor) {
      if (cursor < 0 || cursor > sql.length() || sql.length() > 2 * WINDOW) return null;
      int dot = wordStart(sql, cursor) - 1;
      if (dot < 1 || sql.charAt(dot) != '.') return null;
      int start = wordStart(sql, dot);
      return start < dot && Character.isLetter(sql.charAt(start)) && undeclaredName(sql, cursor, start) ? sql.substring(start, dot) : null;
   }

   /** Whether a name written from {@code start} stands in a select list whose query has no relation yet. */
   private static boolean undeclaredName(String sql, int cursor, int start) {
      var scoped = scopedTokens(sql, cursor);
      var tokens = scoped.tokens();
      int previous = -1;
      for (int i = 0; i < tokens.size() && tokens.get(i).end() <= start; i++) previous = i;
      if (previous < 0 || !NAME_AFTER.contains(tokens.get(previous).text().toUpperCase(Locale.ROOT))) return false;
      // `SELECT * |` is complete; elsewhere `*` multiplies.
      if (tokens.get(previous).is("*") && previous > 0
            && NAME_AFTER.contains(tokens.get(previous - 1).text().toUpperCase(Locale.ROOT))) return false;
      // The query around the caret: call and window parentheses lead out to it, a common table expression is its own.
      for (var scope = scoped.atCursor(); scope != null; scope = scope.parent()) {
         var level = scope;
         var query = tokens.stream().filter(t -> t.scope() == level).toList();
         if (query.stream().anyMatch(t -> t.is("SELECT")))
            return query.stream().noneMatch(t -> t.is("FROM") || t.is("JOIN") || t.is("UNION") || t.is("UPDATE") || t.is("INSERT"));
      }
      return false;
   }

   /**
    * #152: a select list typed before any FROM. The relations of recently executed queries, newest first, so their
    * verified columns can be listed; after {@code p.} only of the relations those queries called {@code p}. Null source
    * qualifier: no alias exists yet, so names are inserted bare.
    */
   static Sources undeclaredSources(String sql, int cursor, List<HistoryIndex.HistoryRecord> executed) {
      if (executed.isEmpty() || cursor < 0 || cursor > sql.length() || sql.length() > 2 * WINDOW) return null;
      var analysis = analyzeStatement(sql, cursor, true);
      if (analysis == null || analysis.target() != null) return null;
      int start = wordStart(sql, cursor);
      // Only for a typed word or a qualifier: at an empty slot every column would bury what history knows.
      String qualifier = undeclaredQualifier(sql, cursor);
      if (qualifier == null && (start == cursor || !Character.isLetter(sql.charAt(start)) || !undeclaredName(sql, cursor, start))) return null;
      var found = new LinkedHashMap<String, Source>();
      int parsed = 0;
      for (var record : executed) {
         if (record.spelling() == null || qualifier != null && record.spelling().stream().noneMatch(qualifier::equalsIgnoreCase)) continue;
         if (parsed++ == UNDECLARED_STATEMENTS) break;
         String text = String.join(" ", record.spelling());
         var scoped = scopedTokens(text, text.length());
         for (var scope : scoped.tokens().stream().map(Token::scope).distinct().toList())
            for (var alias : scoped.scan().relations(scope).entrySet()) {
               var binding = alias.getValue();
               var relation = binding.relation();
               if (qualifier != null && !alias.getKey().equalsIgnoreCase(qualifier)) continue;
               if (binding.columns() != null || found.size() >= UNDECLARED_RELATIONS) continue;
               found.putIfAbsent(java.util.stream.Stream.of(relation.catalog(), relation.schema(), relation.table())
                  .filter(java.util.Objects::nonNull).map(Name::key).collect(java.util.stream.Collectors.joining(".")),
                  new Source(null, relation, null));
            }
      }
      return found.isEmpty() ? null : new Sources(sql.substring(start, cursor), List.copyOf(found.values()));
   }

   static Sources columnSources(String sql, int cursor) {
      Sources[] found = new Sources[1];
      Analysis analysis = analyzeInternal(sql, cursor, true, sources -> found[0] = sources);
      return analysis != null && analysis.target() == null ? found[0] : null;
   }

   private static SqlCompletionContext.Analysis analyzeInternal(String var0, int var1, boolean var2) {
      return analyzeInternal(var0, var1, var2, null);
   }

   private static SqlCompletionContext.Analysis analyzeInternal(String var0, int var1, boolean var2,
         java.util.function.Consumer<Sources> ambiguous) {
      if (var1 >= 0 && var1 <= var0.length() && var0.length() <= 2 * WINDOW) {
         SqlCompletionContext.Scope var3 = new SqlCompletionContext.Scope(null);
         SqlCompletionContext.Scope var4 = var3;
         SqlCompletionContext.Scope var5 = var3;
         int var6 = -1;
         String var7 = "";
         List<Token> var8 = new ArrayList<>();
         Scan lexed = scan(var0);
         if (lexed.plain) {
            // Nothing to leave out: the tokens and scopes of the scan are the ones this analysis would build.
            int at = java.util.Arrays.binarySearch(lexed.ends, 0, lexed.size, var1);
            int next = at < 0 ? -at - 1 : at;
            Token ending = next == lexed.size ? null : lexed.token(next);
            if (lexed.tokens.size() > MAX_TOKENS) return null;
            if (next < lexed.size && lexed.starts[next] < var1
                  && (ending != null ? at < 0 : at < 0 || !closedSingleQuote(var0.substring(lexed.starts[at], var1)))) return null;
            var8 = lexed.tokens;
            var5 = lexed.scopes[at < 0 ? next : at + 1];
            if (at >= 0 && ending != null && ending.word()) {
               var7 = ending.text();
               var6 = lexed.at[at];
            }
         } else for (int at = 0; at < lexed.size; at++) {
            int from = lexed.starts[at], to = lexed.ends[at];
            Token raw = lexed.token(at);
            if (raw == null) {
               // A caret right after a closed string literal is outside it; inside comments and open strings it is not.
               if (from < var1 && var1 <= to && !(var1 == to && closedSingleQuote(var0.substring(from, to)))) {
                  return null;
               }
            } else {
               if (var8.size() == MAX_TOKENS) {
                  return null;
               }

               String var10 = raw.text();
               boolean var11 = raw.word();
               boolean var12 = raw.quoted();
               if (var12 && open(var10)) {
                  if (from < var1) {
                     return null;
                  }
               } else {
                  if (from < var1 && var1 < to) {
                     return null;
                  }

                  if (var10.equals(")") && var4.parent() != null) {
                     var4 = var4.parent();
                  }

                  if (!var10.equals(";") || var4.parent() != null) {
                     SqlCompletionContext.Token var23 = raw.in(var4);
                     var8.add(var23);
                     if (to <= var1) {
                        var5 = var4;
                        if (to == var1 && var11) {
                           var7 = var10;
                           var6 = var8.size() - 1;
                        }
                     }

                     if (var10.equals("(")) {
                        var4 = new SqlCompletionContext.Scope(var4);
                        if (to <= var1) {
                           var5 = var4;
                        }
                     } else if (var11 && SET_OPERATIONS.contains(var23.keyword())) {
                        // Each set-operation branch binds its own relations and aliases.
                        var4 = new SqlCompletionContext.Scope(var4.parent());
                        if (to <= var1) {
                           var5 = var4;
                        }
                     }
                  } else {
                     if (from < var1) {
                        var8.clear();
                        var6 = -1;
                        var7 = "";
                        var5 = var3;
                        var4 = var3;
                        continue;
                     }
                     break;
                  }
               }
            }
         }

         int var19 = var6 >= 0 ? var6 - 1 : preceding(var8, var1);
         SqlCompletionContext.Name var20 = null, schemaQualifier = null;
         if (var19 >= 1 && ((SqlCompletionContext.Token)var8.get(var19)).is(".") && ((SqlCompletionContext.Token)var8.get(var19 - 1)).identifier()) {
            var20 = ((SqlCompletionContext.Token)var8.get(var19 - 1)).name();
            var19 -= 2;
            if (var19 >= 0 && ((SqlCompletionContext.Token)var8.get(var19)).is(".")) {
               // #55: `schema.table.` names a visible relation by its written schema; anything longer is not resolved.
               if (var19 < 1 || !var8.get(var19 - 1).identifier() || var19 >= 2 && var8.get(var19 - 2).is(".")) {
                  return new SqlCompletionContext.Analysis(null, null);
               }
               schemaQualifier = var8.get(var19 - 1).name();
               var19 -= 2;
            }
         } else if (var19 >= 0 && ((SqlCompletionContext.Token)var8.get(var19)).is(".")) {
            // A member of something that is not a plain identifier (`al..x`, `).x`): never an unqualified column.
            return new SqlCompletionContext.Analysis(null, null);
         }

         SqlSyntax.Site var21 = var20 == null ? syntax(var8, var19, var5, var7) : null;
         if (schemaQualifier != null && var19 >= 0 && RELATION.contains(var8.get(var19).keyword())) {
            return new SqlCompletionContext.Analysis(null, null);
         }
         if (var19 >= 0 && RELATION.contains(((SqlCompletionContext.Token)var8.get(var19)).keyword())) {
            SqlCompletionContext.Target var22 = new SqlCompletionContext.Target(null, var20, var7, null);
            return new SqlCompletionContext.Analysis(var22, var21);
         } else if (var21 != null && var21.slot() != SqlSyntax.Slot.EXPRESSION) {
            return new SqlCompletionContext.Analysis(null, var21,
               var21.slot() == SqlSyntax.Slot.CLAUSE && PREDICATES.contains(var7.toUpperCase(Locale.ROOT))
                  ? visibleAliases(var8, var5, lexed) : List.of());
         } else if (var6 < 0 && var20 == null && !var2) {
            return new SqlCompletionContext.Analysis(null, var21,
               var19 >= 0 && PREDICATES.contains(var8.get(var19).keyword()) ? visibleAliases(var8, var5, lexed) : List.of());
         } else {
            for (SqlCompletionContext.Scope var13 = var5; var13 != null; var13 = var13.parent()) {
               Map var14 = lexed.plain ? lexed.relations(var13) : relations(var8, var13);
               SqlCompletionContext.Binding var15 = schemaQualifier != null ? schemaBinding(var14.values(), schemaQualifier, var20)
                  : var20 == null
                  ? (var14.size() != 1 || !var2 && var7.length() < 2 ? null : (SqlCompletionContext.Binding)var14.values().iterator().next())
                  : (SqlCompletionContext.Binding)var14.get(var20.key());
               if (var15 != null) {
                  SqlCompletionContext.Relation var16 = var15.relation();
                  List var17 = var15.columns();
                  List<Source> parts = var15.parts() == null ? null : expandParts(var8, var13, var15.parts(), 0);
                  if (var17 == null && parts == null) {
                     var resolved = resolveCte(var8, var13, var16, null);
                     var16 = resolved.relation();
                     var17 = resolved.columns();
                     if (resolved.parts() != null) parts = expandParts(var8, var13, resolved.parts(), 0);
                  }

                  return new SqlCompletionContext.Analysis(new SqlCompletionContext.Target(var16, null, var7, var17, parts), var21,
                     var20 == null && var19 >= 0 && PREDICATES.contains(var8.get(var19).keyword())
                        ? visibleAliases(var8, var5, lexed) : List.of(),
                     var15.aliasEnd() >= 0 ? var15.qualifier() : null);
               }

               if (var20 == null && !var14.isEmpty()) {
                  if (ambiguous != null && var14.size() > 1) {
                     var sources = new ArrayList<Source>();
                     for (Object value : var14.values()) {
                        SqlCompletionContext.Binding binding = (SqlCompletionContext.Binding) value;
                        List<String> columns = binding.columns();
                        SqlCompletionContext.Relation relation = binding.relation();
                        if (binding.parts() != null) {
                           sources.addAll(expandParts(var8, var13, binding.parts(), 0));
                           continue;
                        }
                        if (columns == null) {
                           var resolved = resolveCte(var8, var13, relation, null);
                           relation = resolved.relation();
                           columns = resolved.columns();
                           if (resolved.parts() != null) {
                              sources.addAll(expandParts(var8, var13, resolved.parts(), 0));
                              continue;
                           }
                        }
                        sources.add(new Source(binding.qualifier(), relation, columns));
                     }
                     ambiguous.accept(new Sources(var7, List.copyOf(sources)));
                  }
                  break;
               }
            }

            return new SqlCompletionContext.Analysis(null, var21,
               var20 == null && var19 >= 0 && PREDICATES.contains(var8.get(var19).keyword()) ? visibleAliases(var8, var5, lexed) : List.of());
         }
      } else {
         return null;
      }
   }

   /** A quoted name whose last character is not its closing quote. */
   private static boolean open(String quoted) {
      return quoted.length() < 2 || quoted.charAt(quoted.length() - 1) != (quoted.charAt(0) == '[' ? ']' : quoted.charAt(0));
   }

   private static SqlSyntax.Site syntax(List<SqlCompletionContext.Token> var0, int var1, SqlCompletionContext.Scope var2, String var3) {
      if (var1 < 0) {
         return new SqlSyntax.Site(var3, SqlSyntax.Slot.START);
      } else if (((SqlCompletionContext.Token)var0.get(var1)).is("(")) {
         String var8 = var1 == 0 ? "" : ((SqlCompletionContext.Token)var0.get(var1 - 1)).keyword();
         SqlSyntax.Slot var9 = previousStartsSubquery(var8) ? SqlSyntax.Slot.START : SqlSyntax.Slot.EXPRESSION;
         return new SqlSyntax.Site(var3, var9);
      } else {
         String var4 = ((SqlCompletionContext.Token)var0.get(var1)).keyword();

         if (var4.equals("SELECT") && var3.isEmpty() && var1 == var0.size() - 1)
            return new SqlSyntax.Site(var3, SqlSyntax.Slot.SELECT_LIST, var1 > 0 && var0.get(var1 - 1).is(")"));
         if (var1 > 0 && var0.get(var1).is("*") && var0.get(var1 - 1).is("SELECT")
               && "FROM".regionMatches(true, 0, var3, 0, var3.length())
               && var1 + (var3.isEmpty() ? 1 : 2) == var0.size())
            return new SqlSyntax.Site(var3, SqlSyntax.Slot.SELECT_FROM);

         SqlSyntax.Slot var5 = switch (var4) {
            case "EXPLAIN" -> SqlSyntax.Slot.START;
            case "GROUP", "ORDER", "PARTITION" -> SqlSyntax.Slot.BY;
            case "INSERT" -> SqlSyntax.Slot.INTO;
            case "LEFT", "RIGHT", "INNER", "OUTER", "FULL", "CROSS", "NATURAL" -> SqlSyntax.Slot.JOIN;
            case "FROM", "JOIN", "UPDATE", "INTO" -> SqlSyntax.Slot.RELATION;
            default -> inExpression(var0, var1, var2) ? SqlSyntax.Slot.EXPRESSION : SqlSyntax.Slot.CLAUSE;
         };
         return new SqlSyntax.Site(var3, var5);
      }
   }

   private static final Set<String> PREDICATES = Set.of("WHERE", "ON", "HAVING");

   private static List<String> visibleAliases(List<SqlCompletionContext.Token> tokens, SqlCompletionContext.Scope scope, Scan scan) {
      Map<String, String> aliases = new LinkedHashMap<>();
      for (SqlCompletionContext.Scope current = scope; current != null; current = current.parent())
         (tokens == scan.tokens ? scan.relations(current) : relations(tokens, current)).forEach((key, binding) -> aliases.putIfAbsent(key, binding.qualifier()));
      return List.copyOf(aliases.values());
   }

   private record ScopedTokens(List<Token> tokens, Scope atCursor, Scan scan) {}

   private static ScopedTokens scopedTokens(String sql, int cursor) {
      Scan scan = scan(sql);
      int before = scan.size;
      while (before > 0 && scan.ends[before - 1] > cursor) before--;
      return new ScopedTokens(scan.tokens, scan.scopes[before], scan);
   }

   /**
    * One pass of {@link #TOKEN} over a text with the scope of every token. The analyses of one caret ask for the same text
    * several times, and learning a statement asks for each of its prefixes, so the last few results are kept per thread.
    */
   private static final class Scan {
      final String sql;
      final int size;
      final int[] starts, ends;
      /** Index into {@link #all} of the token of a match, or -1 for a comment or string. */
      final int[] at;
      final List<Token> all, tokens;
      /** Scope after the first n matches. */
      final Scope[] scopes;
      /** No statement separator and no name in open quotes. */
      final boolean plain;
      private final Map<Scope, Map<String, Binding>> relations = new java.util.IdentityHashMap<>();

      /** As {@link SqlCompletionContext#relations}, computed once per scope of this text. Read only. */
      Map<String, Binding> relations(Scope scope) {
         var known = relations.get(scope);
         if (known == null) relations.put(scope, known = SqlCompletionContext.relations(tokens, scope));
         return known;
      }

      private Scan(String sql, int size, int[] starts, int[] ends, int[] at, List<Token> all, int tokens, Scope[] scopes, boolean plain) {
         this.sql = sql;
         this.size = size;
         this.starts = starts;
         this.ends = ends;
         this.at = at;
         this.all = all;
         this.tokens = all.subList(0, tokens);
         this.scopes = scopes;
         this.plain = plain;
      }

      /** The token that ends exactly at {@code end}, or null. */
      Token endingAt(int end) {
         int match = java.util.Arrays.binarySearch(ends, 0, size, end);
         return match < 0 ? null : token(match);
      }

      Token token(int match) { return at[match] < 0 ? null : all.get(at[match]); }

      static Scan of(String sql) {
         int[] starts = new int[32], ends = new int[32], at = new int[32];
         Scope[] scopes = new Scope[33];
         Scope current = scopes[0] = new Scope(null);
         List<Token> tokens = new ArrayList<>();
         int size = 0;
         boolean plain = true;
         Matcher lexer = TOKEN.matcher(sql);
         while (lexer.find()) {
            if (size == starts.length) {
               starts = java.util.Arrays.copyOf(starts, size * 2);
               ends = java.util.Arrays.copyOf(ends, size * 2);
               at = java.util.Arrays.copyOf(at, size * 2);
               scopes = java.util.Arrays.copyOf(scopes, size * 2 + 1);
            }
            starts[size] = lexer.start();
            ends[size] = lexer.end();
            at[size] = -1;
            if (lexer.start("ignored") < 0) {
               boolean word = lexer.start("word") >= 0;
               String text = lexer.group();
               if (text.equals(")") && current.parent() != null) current = current.parent();
               var token = new Token(text, lexer.end(), current, word, lexer.start("quoted") >= 0);
               plain &= !text.equals(";") && !(token.quoted() && open(text));
               at[size] = tokens.size();
               tokens.add(token);
               if (text.equals("(")) current = new Scope(current);
               else if (word && SET_OPERATIONS.contains(token.keyword())) current = new Scope(current.parent());
            }
            scopes[++size] = current;
         }
         return new Scan(sql, size, starts, ends, at, tokens, tokens.size(), scopes, plain);
      }

      /** The scan of {@code sql.substring(0, end)}, or null when {@code end} is inside a token. */
      Scan prefix(int end) {
         int low = 0, high = size;
         while (low < high) {
            int middle = (low + high) >>> 1;
            if (ends[middle] <= end) low = middle + 1;
            else high = middle;
         }
         if (low < size && starts[low] < end) return null;
         int count = 0;
         for (int i = low - 1; i >= 0 && count == 0; i--) count = at[i] + 1;
         return new Scan(sql.substring(0, end), low, starts, ends, at, all, count, scopes, plain);
      }
   }

   private static final int SCANS = 4;
   private static final ThreadLocal<java.util.ArrayDeque<Scan>> RECENT = ThreadLocal.withInitial(java.util.ArrayDeque::new);

   private static Scan scan(String sql) {
      var recent = RECENT.get();
      for (Scan known : recent) if (known.sql.equals(sql)) return known;
      return remember(recent, Scan.of(sql));
   }

   private static Scan remember(java.util.ArrayDeque<Scan> recent, Scan scan) {
      if (scan.sql.length() > 2 * WINDOW) return scan;
      if (recent.size() == SCANS) recent.removeLast();
      recent.addFirst(scan);
      return scan;
   }

   /** Prefixes of one text for a caller that analyzes many of them: each is cut from one scan instead of read again. */
   static java.util.function.IntFunction<String> prefixes(String sql) {
      Scan whole = scan(sql);
      return end -> {
         Scan prefix = whole.prefix(end);
         if (prefix == null) return sql.substring(0, end);
         return remember(RECENT.get(), prefix).sql;
      };
   }

   static List<Integer> scopePath(String sql, int cursor) {
      var path = new ArrayList<Integer>();
      var lexer = TOKEN.matcher(sql);
      while (lexer.find() && lexer.end() <= cursor) {
         if (lexer.group().equals("(")) path.add(lexer.start());
         else if (lexer.group().equals(")") && !path.isEmpty()) path.removeLast();
      }
      return List.copyOf(path);
   }

   static String visibleQualifier(String sql, int cursor, String token) {
      var scoped = scopedTokens(sql, cursor);
      return visibleAliases(scoped.tokens(), scoped.atCursor(), scoped.scan()).stream()
         .filter(alias -> HistoryIndex.key(alias).equals(token)).findFirst().orElse(null);
   }

   static boolean twoSourceEqualityJoin(String sql) {
      var scoped = scopedTokens(sql, sql.length());
      var tokens = scoped.tokens();
      for (int i = 0; i + 7 < tokens.size(); i++) {
         if (!tokens.get(i).is("ON") || !tokens.get(i+2).is(".") || !tokens.get(i+4).is("=") || !tokens.get(i+6).is(".")) continue;
         var relations = relations(tokens, tokens.get(i).scope());
         var left = relations.get(tokens.get(i+1).name().key());
         var right = relations.get(tokens.get(i+5).name().key());
         if (left != null && right != null && !left.relation().equals(right.relation())) return true;
      }
      return false;
   }

   /** The aliases, or table names when unaliased, of the relations written in the caret's scopes. */
   static List<String> qualifiers(String sql, int cursor) {
      var scoped = scopedTokens(sql, cursor);
      return visibleAliases(scoped.tokens(), scoped.atCursor(), scoped.scan());
   }

   static List<String> visibleCtes(String sql, int cursor) {
      var scoped = scopedTokens(sql, cursor);
      var names = new java.util.LinkedHashSet<String>();
      for (Scope scope = scoped.atCursor(); scope != null; scope = scope.parent()) names.addAll(ctes(scoped.tokens(), scope).keySet());
      return List.copyOf(names);
   }

   /** A relation in a JOIN pair: its schema (may be null), table and the qualifier used in the statement. */
   record JoinRelation(String schema, String table, String qualifier) {}

   /**
    * Relations for a foreign key predicate at {@code JOIN … ON |} (#29), from the scope at the caret: the joined
    * relation last, preceded by the relations it may reference (after the last comma of the FROM list). Works inside
    * CTE statements and subqueries; empty when the joined relation is a CTE or derived table, when a name is quoted
    * or catalog-qualified, or when the caret is not right after ON. CTEs and derived tables are never paired.
    */
   static List<JoinRelation> joinRelations(String sql, int cursor) {
      var scoped = scopedTokens(sql, cursor);
      Scope scope = scoped.atCursor();
      Token on = null;
      int from = -1, comma = -1;
      boolean select = false;
      for (Token token : scoped.tokens()) {
         if (token.end() > cursor) break;
         if (token.scope() != scope) continue;
         on = token;
         if (token.is("SELECT")) select = true;
         else if (token.is("FROM") && select) { from = token.end(); comma = -1; }
         else if (token.is(",") && from >= 0) comma = token.end();
      }
      if (on == null || !on.is("ON") || from < 0 || !sql.substring(on.end(), cursor).isBlank()) return List.of();
      var ctes = new java.util.HashSet<String>(visibleCtes(sql, cursor));
      var candidates = new ArrayList<Binding>();
      for (Binding binding : scoped.scan().relations(scope).values())
         if (binding.relationEnd() > Math.max(from, comma) && binding.relationEnd() < on.end()) candidates.add(binding);
      if (candidates.size() < 2) return List.of();
      var result = new ArrayList<JoinRelation>();
      for (int i = 0; i < candidates.size(); i++) {
         var binding = candidates.get(i);
         var relation = binding.relation();
         boolean last = i == candidates.size() - 1;
         boolean physical = !binding.derived() && binding.columns() == null && relation.catalog() == null && !relation.table().quoted()
            && (relation.schema() == null ? !ctes.contains(relation.table().key()) : !relation.schema().quoted())
            && binding.qualifier().matches("[A-Za-z_][A-Za-z0-9_$]*");
         if (!physical) {
            if (last) return List.of();
            continue;
         }
         result.add(new JoinRelation(relation.schema() == null ? null : relation.schema().text(), relation.table().text(), binding.qualifier()));
      }
      return result.size() < 2 ? List.of() : List.copyOf(result);
   }

   static List<String> sourceSignature(String sql, int cursor) {
      var scoped = scopedTokens(sql, cursor);
      var sources = new java.util.TreeSet<String>();
      for (Scope scope = scoped.atCursor(); scope != null; scope = scope.parent()) {
         for (Binding binding : scoped.scan().relations(scope).values()) {
            var relation = binding.relation();
            sources.add(java.util.stream.Stream.of(relation.catalog(), relation.schema(), relation.table())
               .filter(java.util.Objects::nonNull).map(Name::key).collect(java.util.stream.Collectors.joining(".")));
         }
      }
      return List.copyOf(sources);
   }

   record AliasUse(int declaration, int declarationEnd, Relation relation, String spelling) {}

   static List<String> normalizeAliases(String sql, List<HistoryIndex.Lexeme> lexemes) {
      return normalizeAliases(sql, lexemes, null);
   }

   static List<String> normalizeAliases(String sql, List<HistoryIndex.Lexeme> lexemes, Map<Integer, AliasUse> uses) {
      var scoped = scopedTokens(sql, sql.length());
      Map<Scope, Map<String, String>> aliases = new java.util.IdentityHashMap<>();
      Map<Scope, Map<String, Binding>> bindings = new java.util.IdentityHashMap<>();
      Set<Integer> declarations = new java.util.HashSet<>();
      Map<Integer, Integer> positions = uses == null ? Map.of() : new HashMap<>();
      if (uses != null)
         for (int i = 0; i < lexemes.size(); i++) positions.put(lexemes.get(i).end(), i);
      List<String> result = new ArrayList<>();
      for (int i = 0; i < lexemes.size(); i++) {
         var lexeme = lexemes.get(i);
         Token token = scoped.scan().endingAt(lexeme.end());
         String placeholder = null;
         if (token != null && token.identifier()) {
            boolean qualifier = i + 1 < lexemes.size() && lexemes.get(i + 1).token().equals(".");
            boolean shadowed = false;
            for (Scope scope = token.scope(); scope != null; scope = qualifier ? scope.parent() : null) {
               Map<String, String> scopeAliases = aliases.computeIfAbsent(scope, key -> {
                  Map<String, String> slots = new LinkedHashMap<>();
                  for (var entry : bindings.computeIfAbsent(key, scoped.scan()::relations).entrySet()) {
                     Binding binding = entry.getValue();
                     if (binding.aliasEnd() >= 0) {
                        slots.put(entry.getKey(), "ALIAS_" + (slots.size()+1));
                        declarations.add(binding.aliasEnd());
                     }
                  }
                  return slots;
               });
               String name = token.name().key();
               placeholder = scopeAliases.get(name);
               if (!qualifier && !declarations.contains(token.end()))
                  placeholder = null;
               if (placeholder != null) {
                  if (uses != null && !shadowed) {
                     Binding binding = bindings.get(scope).get(name);
                     Integer declaration = positions.get(binding.aliasEnd());
                     if (declaration != null && binding.columns() == null && !binding.derived()
                           && (binding.relation().schema() != null || !visibleCte(scoped.tokens(), scope, binding.relation().table().key())))
                        uses.put(i, new AliasUse(declaration, binding.aliasEnd(), binding.relation(), binding.qualifier()));
                  }
                  break;
               }
               if (qualifier && uses != null && bindings.get(scope).containsKey(name)) shadowed = true;
            }
         }
         result.add(placeholder == null ? lexeme.token() : placeholder);
      }
      return List.copyOf(result);
   }

   static List<String> bindTemplate(String sql, int cursor, List<String> prefix, Map<Integer, AliasUse> current,
         HistoryIndex.HistoryRecord template) {
      var words = template.statementTokens();
      if (words.size() < prefix.size()) return null;
      var spelling = new ArrayList<>(words);
      var historical = template.aliases();
      for (int i = 0; i < prefix.size(); i++) {
         var old = historical.get(i);
         var binding = current.get(i);
         if (old == null && binding == null && !aliasPlaceholder(words.get(i))) continue;
         if (old == null || binding == null || old.declaration() != binding.declaration()
               || !sameRelation(old.relation(), binding.relation())) return null;
         spelling.set(i, binding.spelling());
      }

      var scoped = scopedTokens(sql, cursor);
      // Rebind by declaration position because ALIAS_1 repeats in nested scopes.
      for (int i = prefix.size(); i < words.size(); i++) {
         String word = words.get(i);
         if (!aliasPlaceholder(word)) {
            if (i + 1 < words.size() && words.get(i + 1).equals("."))
               return List.copyOf(spelling.subList(0, i));
            continue;
         }
         var old = historical.get(i);
         var binding = old == null ? null : current.get(old.declaration());
         if (binding == null || old.declaration() == i || !sameRelation(old.relation(), binding.relation())
               || !visibleTemplateBinding(scoped, binding))
            return List.copyOf(spelling.subList(0, i));
         spelling.set(i, binding.spelling());
      }
      return spelling;
   }

   private static boolean aliasPlaceholder(String word) {
      return word.startsWith("ALIAS_") && word.substring(6).matches("[0-9]+");
   }

   private static boolean visibleTemplateBinding(ScopedTokens scoped, AliasUse expected) {
      for (Scope scope = scoped.atCursor(); scope != null; scope = scope.parent()) {
         var binding = scoped.scan().relations(scope).values().stream()
            .filter(candidate -> HistoryIndex.key(candidate.qualifier()).equals(HistoryIndex.key(expected.spelling())))
            .findFirst().orElse(null);
         if (binding != null)
            return binding.aliasEnd() == expected.declarationEnd() && sameRelation(binding.relation(), expected.relation());
      }
      return false;
   }

   private static boolean sameRelation(Relation left, Relation right) {
      return java.util.Objects.equals(left.catalog() == null ? null : left.catalog().key(),
               right.catalog() == null ? null : right.catalog().key())
         && java.util.Objects.equals(left.schema() == null ? null : left.schema().key(),
               right.schema() == null ? null : right.schema().key())
         && left.table().key().equals(right.table().key());
   }

   private static boolean visibleCte(List<Token> tokens, Scope scope, String name) {
      for (; scope != null; scope = scope.parent())
         if (ctes(tokens, scope).containsKey(name)) return true;
      return false;
   }

   private static boolean previousStartsSubquery(String var0) {
      return var0.isEmpty() || RELATION.contains(var0) || var0.equals("AS") || var0.equals("EXISTS");
   }

   private static boolean inExpression(List<SqlCompletionContext.Token> var0, int var1, SqlCompletionContext.Scope var2) {
      for (SqlCompletionContext.Scope var3 = var2; var3 != null; var3 = var3.parent()) {
         for (int var4 = var1; var4 >= 0; var4--) {
            SqlCompletionContext.Token var5 = (SqlCompletionContext.Token)var0.get(var4);
            if (var5.scope() == var3) {
               if (RELATION.contains(var5.keyword())) {
                  return false;
               }

               if (CLAUSE.contains(var5.keyword())) {
                  return !NON_EXPRESSION.contains(var5.keyword());
               }
            }
         }
      }

      return false;
   }

   private static int preceding(List<SqlCompletionContext.Token> var0, int var1) {
      for (int var2 = var0.size() - 1; var2 >= 0; var2--) {
         if (((SqlCompletionContext.Token)var0.get(var2)).end() <= var1) {
            return var2;
         }
      }

      return -1;
   }

   private static Map<String, SqlCompletionContext.Binding> relations(List<SqlCompletionContext.Token> var0, SqlCompletionContext.Scope var1) {
      LinkedHashMap var2 = new LinkedHashMap();
      boolean var3 = false;

      for (int var4 = 0; var4 + 1 < var0.size(); var4++) {
         SqlCompletionContext.Token var5 = (SqlCompletionContext.Token)var0.get(var4);
         if (var5.scope() == var1) {
            String var6 = var5.keyword();
            if (CLAUSE.contains(var6)) {
               var3 = false;
            }

            if (var5.is("FROM")) {
               var3 = true;
            }

            if (RELATION.contains(var6) || var3 && var5.is(",")) {
               int var7 = var4 + 1;
               if (((SqlCompletionContext.Token)var0.get(var7)).is("LATERAL")) {
                  var7++;
               }

               if (var7 < var0.size() && ((SqlCompletionContext.Token)var0.get(var7)).is("(")) {
                  int var12 = closingParenthesis(var0, var7);
                  SqlCompletionContext.Token var13 = var12 < 0 ? null : aliasAt(var0, var12 + 1, var1);
                  if (var13 != null) {
                     SqlCompletionContext.Name var14 = var13.name();
                     List<String> projected = projectedColumns(var0, var7, var12);
                     int aliasAt = var12 + 1 + (var0.get(var12 + 1).is("AS") ? 1 : 0);
                     int aliasClose = aliasAt + 1 < var0.size() && var0.get(aliasAt + 1).is("(") ? closingParenthesis(var0, aliasAt + 1) : -1;
                     Binding star = selectSources(var0, var7, var12, var14);
                     if (aliasClose > 0) {
                        // `(select ...) sub(a, b)`: the alias names the columns.
                        var named = new ArrayList<String>();
                        for (int at = aliasAt + 2; at < aliasClose; at++) if (var0.get(at).identifier()) named.add(var0.get(at).text());
                        var2.put(var14.key(), new Binding(new Relation(null, null, var14), List.copyOf(named), var13.text(), var0.get(aliasClose).end(), var0.get(aliasClose).end()));
                     } else if (star != null) {
                        // `select * from t` or `select x.* from t x` exposes what t exposes: a table is looked up like any other.
                        var2.put(var14.key(), new Binding(star.relation(), star.columns(), var13.text(), var13.end(), var13.end(), true, star.parts()));
                     } else {
                        var2.put(var14.key(), new Binding(new Relation(null, null, var14), projected, var13.text(), var13.end(), var13.end()));
                     }
                  }
               } else {
                  ArrayList var8;
                  for (var8 = new ArrayList(3);
                     var7 < var0.size()
                        && ((SqlCompletionContext.Token)var0.get(var7)).identifier()
                        && ((SqlCompletionContext.Token)var0.get(var7)).scope() == var1;
                     var7++
                  ) {
                     var8.add(((SqlCompletionContext.Token)var0.get(var7++)).name());
                     if (var7 >= var0.size() || !((SqlCompletionContext.Token)var0.get(var7)).is(".") || var8.size() == 3) {
                        break;
                     }
                  }

                  if (!var8.isEmpty()
                     && (var7 >= var0.size() || !((SqlCompletionContext.Token)var0.get(var7)).is("(") && !((SqlCompletionContext.Token)var0.get(var7)).is("."))
                     )
                   {
                     SqlCompletionContext.Name var9 = (SqlCompletionContext.Name)var8.getLast();
                     SqlCompletionContext.Relation var10 = new SqlCompletionContext.Relation(
                        var8.size() == 3 ? (SqlCompletionContext.Name)var8.getFirst() : null,
                        var8.size() >= 2 ? (SqlCompletionContext.Name)var8.get(var8.size() - 2) : null,
                        var9
                     );
                     SqlCompletionContext.Token var11 = aliasAt(var0, var7, var1);
                     String qualifier = var11 == null ? var0.get(var7 - 1).text() : var11.text();
                     String key = (var11 == null ? var9 : var11.name()).key();
                     // #55: a same-named table of another schema stays reachable as `schema.table.` only.
                     if (var11 == null && var10.schema() != null && var2.containsKey(key)) key = var10.schema().key() + "\0" + key;
                     var2.put(key, new SqlCompletionContext.Binding(var10, null, qualifier, var11 == null ? -1 : var11.end(), var0.get(var7 - 1).end()));
                  }
               }
            }
         }
      }

      return var2;
   }

   private static SqlCompletionContext.Token aliasAt(List<SqlCompletionContext.Token> var0, int var1, SqlCompletionContext.Scope var2) {
      if (var1 < var0.size() && ((SqlCompletionContext.Token)var0.get(var1)).is("AS")) {
         var1++;
      }

      if (var1 >= var0.size()) {
         return null;
      } else {
         SqlCompletionContext.Token var3 = (SqlCompletionContext.Token)var0.get(var1);
         String var4 = var3.keyword();
         return var3.scope() == var2 && var3.identifier() && !RELATION.contains(var4) && !CLAUSE.contains(var4) && !NON_ALIAS.contains(var4) ? var3 : null;
      }
   }

   private static Map<String, List<String>> ctes(List<SqlCompletionContext.Token> tokens, SqlCompletionContext.Scope scope) {
      var columns = new HashMap<String, List<String>>();
      cteDefs(tokens, scope).forEach((name, def) -> columns.put(name, def.columns()));
      return columns;
   }

   /** A CTE's columns; when it is a bare `select *`/`select x.*` over one relation, {@code star} is that relation. */
   private record Cte(List<String> columns, Binding star) {}

   private record Resolved(Relation relation, List<String> columns, List<Source> parts) {}

   /** Follows CTE names (also a CTE that is `select *` over another one) to the columns, or to the table they come from. */
   private static Resolved resolveCte(List<Token> tokens, Scope from, Relation relation, List<String> columns) {
      List<Source> parts = null;
      for (int hops = 0; hops < 8 && columns == null && parts == null && relation.catalog() == null && relation.schema() == null; hops++) {
         Cte def = null;
         for (Scope scope = from; scope != null && def == null; scope = scope.parent()) def = cteDefs(tokens, scope).get(relation.table().key());
         if (def == null) break;
         if (def.star() != null) {
            relation = def.star().relation();
            columns = def.star().columns();
            parts = def.star().parts();
         } else columns = def.columns();
      }
      return new Resolved(relation, columns, parts);
   }

   /** Parts that name a CTE are replaced by what that CTE is made of. */
   private static List<Source> expandParts(List<Token> tokens, Scope from, List<Source> parts, int depth) {
      var result = new ArrayList<Source>();
      for (Source part : parts) {
         if (part.relation() == null || part.localColumns() != null || depth > 6) {
            result.add(part);
            continue;
         }
         var resolved = resolveCte(tokens, from, part.relation(), null);
         if (resolved.parts() != null) result.addAll(expandParts(tokens, from, resolved.parts(), depth + 1));
         else result.add(new Source(part.qualifier(), resolved.relation(), resolved.columns()));
      }
      return result;
   }

   /**
    * A select list with `*` or `x.*`: the relations behind the stars plus the explicit columns, as one binding. One bare star
    * over one relation is that relation itself; anything else lists {@code parts}. Null without a star, or when none resolves.
    */
   private static Binding selectSources(List<Token> tokens, int open, int close, Name alias) {
      if (open + 1 >= close) return null;
      Scope inner = tokens.get(open + 1).scope();
      int at = open + 1;
      while (at < close && (tokens.get(at).scope() != inner || !tokens.get(at).is("SELECT"))) at++;
      var items = new ArrayList<List<Token>>();
      var item = new ArrayList<Token>();
      for (int i = at + 1; i < close; i++) {
         Token token = tokens.get(i);
         if (token.scope() != inner) continue;
         if (token.is("FROM") || CLAUSE.contains(token.keyword())) break;
         if (i == at + 1 && (token.is("DISTINCT") || token.is("ALL"))) continue;
         if (token.is(",")) {
            items.add(item);
            item = new ArrayList<>();
         } else item.add(token);
      }
      items.add(item);
      var stars = new ArrayList<Name>();
      boolean star = false;
      var explicit = new ArrayList<String>();
      for (var column : items) {
         if (column.size() == 1 && column.getFirst().is("*")) {
            star = true;
            stars.add(null);
         } else if (column.size() == 3 && column.get(0).identifier() && column.get(1).is(".") && column.get(2).is("*")) {
            star = true;
            stars.add(column.get(0).name());
         } else addProjectedColumn(explicit, column);
      }
      if (!star) return null;
      var sources = relations(tokens, inner);
      var parts = new ArrayList<Source>();
      for (Name qualifier : stars) {
         var chosen = qualifier == null ? sources.values() : java.util.Optional.ofNullable(sources.get(qualifier.key())).stream().toList();
         for (Binding binding : chosen) {
            if (binding.parts() != null) parts.addAll(binding.parts());
            else parts.add(new Source(binding.qualifier(), binding.relation(), binding.columns()));
         }
      }
      if (parts.isEmpty()) return null;
      if (parts.size() == 1 && explicit.isEmpty()) {
         var only = parts.getFirst();
         return new Binding(only.relation(), only.localColumns(), only.qualifier(), -1, -1, true, null);
      }
      if (!explicit.isEmpty()) parts.add(new Source(alias.text(), new Relation(null, null, alias), List.copyOf(explicit)));
      return new Binding(parts.getFirst().relation(), null, alias.text(), -1, -1, true, List.copyOf(parts));
   }

   private static Map<String, Cte> cteDefs(List<SqlCompletionContext.Token> var0, SqlCompletionContext.Scope var1) {
      HashMap var2 = new HashMap();
      int var3 = 0;

      while (var3 < var0.size() && ((SqlCompletionContext.Token)var0.get(var3)).scope() != var1) {
         var3++;
      }

      if (var3 != var0.size() && ((SqlCompletionContext.Token)var0.get(var3)).is("WITH")) {
         int var11 = var3 + 1;
         if (var11 < var0.size() && ((SqlCompletionContext.Token)var0.get(var11)).is("RECURSIVE")) {
            var11++;
         }

         while (
            var11 + 2 < var0.size()
               && ((SqlCompletionContext.Token)var0.get(var11)).scope() == var1
               && ((SqlCompletionContext.Token)var0.get(var11)).identifier()
         ) {
            SqlCompletionContext.Token var5 = (SqlCompletionContext.Token)var0.get(var11);
            int var6 = var11 + 1;
            ArrayList var7 = new ArrayList();
            if (((SqlCompletionContext.Token)var0.get(var6)).is("(")) {
               int var8 = closingParenthesis(var0, var6);
               if (var8 < 0) {
                  break;
               }

               for (int var9 = var6 + 1; var9 < var8; var9++) {
                  SqlCompletionContext.Token var10 = (SqlCompletionContext.Token)var0.get(var9);
                  if (var10.identifier()) {
                     var7.add(var10.text());
                  }
               }

               var6 = var8 + 1;
            }

            if (var6 >= var0.size() || !((SqlCompletionContext.Token)var0.get(var6++)).is("AS")) {
               break;
            }

            if (var6 < var0.size() && ((SqlCompletionContext.Token)var0.get(var6)).is("NOT")) {
               var6++;
            }

            if (var6 < var0.size() && ((SqlCompletionContext.Token)var0.get(var6)).is("MATERIALIZED")) {
               var6++;
            }

            if (var6 >= var0.size() || !((SqlCompletionContext.Token)var0.get(var6)).is("(")) {
               break;
            }

            int var13 = closingParenthesis(var0, var6);
            if (var13 < 0) {
               break;
            }

            List<String> projected = var7.isEmpty() ? projectedColumns(var0, var6, var13) : List.copyOf(var7);
            var2.put(var5.name().key(), new Cte(projected, var7.isEmpty() ? selectSources(var0, var6, var13, var5.name()) : null));
            var11 = var13 + 1;
            if (var11 >= var0.size() || !((SqlCompletionContext.Token)var0.get(var11++)).is(",")) {
               break;
            }
         }

         return var2;
      } else {
         return var2;
      }
   }

   private record Span(String text, int depth, boolean name, int start, int end) {
      boolean is(String keyword) { return name && text.equalsIgnoreCase(keyword); }
   }

   private static final Set<String> VOLATILE = Set.of("RANDOM", "RAND", "NOW", "UUID", "NEWID", "GEN_RANDOM_UUID", "CLOCK_TIMESTAMP",
      "SYSDATE", "SYSTIMESTAMP", "CURRENT_TIMESTAMP", "LOCALTIMESTAMP", "CURRENT_TIME", "UNIX_TIMESTAMP");
   private static final Set<String> NOT_COLUMN = Set.of("NULL", "TRUE", "FALSE", "AS", "DISTINCT", "CASE", "WHEN", "THEN", "ELSE",
      "END", "AND", "OR", "NOT", "IS", "IN", "LIKE", "BETWEEN", "INTERVAL", "DATE", "TIMESTAMP", "TIME");
   private static final Set<String> AFTER_GROUP = Set.of("HAVING", "ORDER", "LIMIT", "OFFSET", "FETCH", "WINDOW", "QUALIFY", "UNION",
      "INTERSECT", "EXCEPT", "MINUS");

   /**
    * SELECT expressions of the query block whose GROUP BY holds the caret that are not grouped yet, in projection
    * order and original spelling (#36). Only at a name position (right after {@code BY} or a comma); constants,
    * aggregates (also wrapped), window, volatile and subquery expressions are left out; items already grouped on
    * either side of the caret, by expression, output alias or ordinal, are removed. Empty for ROLLUP, CUBE,
    * GROUPING SETS, set operations and anything not understood.
    */
   static List<String> ungroupedExpressions(String sql, int cursor) {
      if (cursor < 0 || cursor > sql.length() || sql.length() > 2 * WINDOW) return List.of();
      var spans = new ArrayList<Span>();
      Matcher matcher = TOKEN.matcher(sql);
      int depth = 0;
      while (matcher.find()) {
         if (matcher.group("ignored") != null) {
            if (matcher.start() < cursor && matcher.end() > cursor) return List.of();
            continue;
         }
         String text = matcher.group();
         if (text.equals(")")) depth--;
         spans.add(new Span(text, depth, matcher.group("word") != null || matcher.group("quoted") != null, matcher.start(), matcher.end()));
         if (text.equals("(")) depth++;
      }
      int at = -1;
      for (int i = 0; i < spans.size() && spans.get(i).end() <= cursor; i++) at = i;
      if (at < 1 || !sql.substring(spans.get(at).end(), cursor).isBlank()) return List.of();
      if (at + 1 < spans.size() && spans.get(at + 1).start() < cursor) return List.of();
      int level = spans.get(at).depth();
      if (!spans.get(at).is("BY") && !spans.get(at).text().equals(",")) return List.of();
      int group = -1, select = -1;
      for (int i = at; i >= 0 && spans.get(i).depth() >= level; i--) {
         var span = spans.get(i);
         if (span.depth() != level) continue;
         if (span.is("UNION") || span.is("INTERSECT") || span.is("EXCEPT") || span.is("MINUS")) return List.of();
         if (group < 0 && span.name() && CLAUSE.contains(span.text().toUpperCase(Locale.ROOT))) {
            if (!span.is("GROUP") || !spans.get(i + 1).is("BY")) return List.of();
            group = i;
         } else if (group >= 0 && span.is("SELECT")) { select = i; break; }
      }
      if (group < 0 || select < 0) return List.of();
      // GROUP BY items on both sides of the caret, up to the next clause of this block.
      int groupEnd = group + 2;
      while (groupEnd < spans.size() && spans.get(groupEnd).depth() >= level && !spans.get(groupEnd).text().equals(";")
            && !(spans.get(groupEnd).depth() == level && spans.get(groupEnd).name()
               && AFTER_GROUP.contains(spans.get(groupEnd).text().toUpperCase(Locale.ROOT)))) groupEnd++;
      var grouped = new java.util.HashSet<String>();
      for (var item : items(spans, group + 2, groupEnd, level)) {
         for (int k = item[0]; k < item[1]; k++) {
            var span = spans.get(k);
            if (span.is("ROLLUP") || span.is("CUBE") || span.is("GROUPING")) return List.of();
         }
         grouped.add(normalized(sql, spans, item[0], item[1]));
      }
      // Projection items of this block.
      int from = select + 1;
      while (from < spans.size() && (spans.get(from).is("DISTINCT") || spans.get(from).is("ALL"))) from++;
      int end = from;
      while (end < group && !(spans.get(end).depth() == level && spans.get(end).is("FROM"))) end++;
      var result = new ArrayList<String>();
      int ordinal = 0;
      for (var item : items(spans, from, end, level)) {
         ordinal++;
         int a = item[0], b = item[1];
         String alias = null;
         if (b - a >= 3 && spans.get(b - 2).is("AS") && spans.get(b - 1).name()) { alias = spans.get(b - 1).text(); b -= 2; }
         else if (b - a >= 2 && spans.get(b - 1).name() && !spans.get(b - 1).is("END") && !NOT_COLUMN.contains(spans.get(b - 1).text().toUpperCase(Locale.ROOT))
               && (spans.get(b - 2).name() && !spans.get(b - 2).text().equals(".") || spans.get(b - 2).text().equals(")"))
               && !(spans.get(b - 2).name() && NOT_COLUMN.contains(spans.get(b - 2).text().toUpperCase(Locale.ROOT)))) {
            alias = spans.get(b - 1).text(); b--;
         }
         boolean column = false, excluded = false;
         for (int k = a; k < b; k++) {
            var span = spans.get(k);
            String upper = span.text().toUpperCase(Locale.ROOT);
            boolean call = k + 1 < b && spans.get(k + 1).text().equals("(");
            if (span.text().equals("*") || span.is("SELECT") || span.is("OVER") || span.name() && VOLATILE.contains(upper)
                  || call && span.name() && AGGREGATES.contains(upper)) excluded = true;
            if (span.name() && !call && !NOT_COLUMN.contains(upper) && !(k > a && spans.get(k - 1).text().equals(":"))) column = true;
         }
         String text = sql.substring(spans.get(a).start(), spans.get(b - 1).end()).strip();
         if (excluded || !column || text.contains("--") || text.contains("/*")) continue;
         if (grouped.contains(normalized(sql, spans, a, b)) || grouped.contains(Integer.toString(ordinal))
               || alias != null && grouped.contains(alias.toLowerCase(Locale.ROOT))) continue;
         if (!result.contains(text)) result.add(text);
      }
      return List.copyOf(result);
   }

   /** Comma-separated items in {@code [from, to)} at {@code level}, as {start, end} span indexes; empty items are skipped. */
   private static List<int[]> items(List<Span> spans, int from, int to, int level) {
      var result = new ArrayList<int[]>();
      int start = from;
      for (int i = from; i <= to; i++) {
         if (i == to || spans.get(i).depth() == level && spans.get(i).text().equals(",")) {
            if (i > start) result.add(new int[]{start, i});
            start = i + 1;
         }
      }
      return result;
   }

   private static String normalized(String sql, List<Span> spans, int from, int to) {
      return sql.substring(spans.get(from).start(), spans.get(to - 1).end()).replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
   }

   private record Lexeme(String text, int depth, boolean name) {
      boolean is(String keyword) { return name && text.equalsIgnoreCase(keyword); }
   }

   /**
    * Explicit {@code AS} aliases of the SELECT whose ORDER BY holds the caret, when the caret is at a name position
    * (after {@code BY} or a comma). Empty elsewhere, after a qualifier and for set operations (#34).
    */
   static List<String> outputAliases(String sql, int cursor) {
      return outputAliases(sql, cursor, null);
   }

   /** Dialects whose GROUP BY resolves SELECT output aliases (PostgreSQL, MySQL/MariaDB, SQLite, StarRocks/Doris). */
   private static boolean groupByAliases(String dialect) {
      String name = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      return java.util.stream.Stream.of("postgres", "mysql", "mariadb", "sqlite", "starrocks", "doris").anyMatch(name::contains);
   }

   /** Dialects whose HAVING resolves SELECT output aliases (#34): MySQL/MariaDB and SQLite; PostgreSQL does not. */
   private static boolean havingAliases(String dialect) {
      String name = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      return java.util.stream.Stream.of("mysql", "mariadb", "sqlite").anyMatch(name::contains);
   }

   /** Words after a closing bracket or END that continue the expression instead of naming it. */
   private static final Set<String> NOT_IMPLICIT_ALIAS = Set.of("OVER", "FILTER", "WITHIN", "IS", "NOT", "AND", "OR", "IN", "LIKE",
      "BETWEEN", "COLLATE", "AS", "FROM", "ASC", "DESC", "NULLS", "ESCAPE", "ILIKE", "SIMILAR", "REGEXP", "RLIKE", "GLOB", "MATCH", "DIV", "MOD");

   private static final Set<String> AGGREGATES = Set.of("COUNT", "SUM", "AVG", "MIN", "MAX", "ARRAY_AGG", "STRING_AGG",
      "GROUP_CONCAT", "LISTAGG", "BIT_AND", "BIT_OR", "BOOL_AND", "BOOL_OR", "EVERY", "STDDEV", "VARIANCE", "JSON_AGG",
      "JSONB_AGG", "JSON_ARRAYAGG", "JSON_OBJECTAGG", "PERCENTILE_CONT", "PERCENTILE_DISC", "APPROX_COUNT_DISTINCT");

   /**
    * As {@link #outputAliases(String, int)}, also at GROUP BY for {@code dialect}s that allow it (#34); there, aliases of
    * aggregates and window functions are left out because grouping by them is an error.
    */
   private static final Set<String> PROJECTION_END = Set.of("FROM", "JOIN", "BY", "PARTITION", "OVER", "WINDOW", "INTO", "USING");

   /**
    * #33: the caret starts a projection item: right after SELECT (or SELECT DISTINCT/ALL) or after a comma of the
    * same SELECT list, not inside a call, GROUP BY, ORDER BY or a FROM list. Text after the caret is ignored.
    */
   static boolean projectionStart(String sql, int cursor) {
      if (cursor < 0 || cursor > sql.length() || sql.length() > 2 * WINDOW) return false;
      var lexemes = new ArrayList<Lexeme>();
      Matcher matcher = TOKEN.matcher(sql).region(0, cursor);
      int depth = 0;
      while (matcher.find()) {
         if (matcher.group("ignored") != null) {
            if (matcher.end() == cursor && !closedSingleQuote(matcher.group())) return false;
            continue;
         }
         String text = matcher.group();
         if (text.equals(")")) depth--;
         lexemes.add(new Lexeme(text, depth, matcher.group("word") != null || matcher.group("quoted") != null));
         if (text.equals("(")) depth++;
      }
      if (lexemes.isEmpty() || cursor > 0 && Character.isLetterOrDigit(sql.charAt(cursor - 1))) return false;
      var last = lexemes.getLast();
      if (last.depth() != depth) return false;
      if (last.is("SELECT")) return true;
      if ((last.is("DISTINCT") || last.is("ALL")) && lexemes.size() > 1) return lexemes.get(lexemes.size() - 2).is("SELECT");
      if (!last.text().equals(",")) return false;
      for (int i = lexemes.size() - 2; i >= 0; i--) {
         var lexeme = lexemes.get(i);
         if (lexeme.depth() < depth) return false;
         if (lexeme.depth() > depth || !lexeme.name()) continue;
         String word = lexeme.text().toUpperCase(Locale.ROOT);
         if (word.equals("SELECT")) return true;
         if (CLAUSE.contains(word) || PROJECTION_END.contains(word)) return false;
      }
      return false;
   }

   static List<String> outputAliases(String sql, int cursor, String dialect) {
      if (cursor < 0 || cursor > sql.length() || sql.length() > 2 * WINDOW) return List.of();
      var lexemes = new ArrayList<Lexeme>();
      Matcher matcher = TOKEN.matcher(sql).region(0, cursor);
      int depth = 0;
      while (matcher.find()) {
         if (matcher.group("ignored") != null) continue;
         String text = matcher.group();
         if (text.equals(")")) depth--;
         boolean partial = matcher.end() == cursor && matcher.group("word") != null;
         if (!partial) lexemes.add(new Lexeme(text, depth, matcher.group("word") != null || matcher.group("quoted") != null));
         if (text.equals("(")) depth++;
      }
      int at = lexemes.size() - 1;
      if (at < 1 || lexemes.get(at).depth() != depth) return List.of();
      boolean predicate = lexemes.get(at).is("HAVING") || lexemes.get(at).is("AND") || lexemes.get(at).is("OR");
      if (!predicate && !lexemes.get(at).is("BY") && !lexemes.get(at).text().equals(",")) return List.of();
      int order = -1, select = -1;
      for (int i = at; i >= 0 && lexemes.get(i).depth() >= depth; i--) {
         var lexeme = lexemes.get(i);
         if (lexeme.depth() != depth) continue;
         if (lexeme.is("UNION") || lexeme.is("INTERSECT") || lexeme.is("EXCEPT")) {
            // ORDER BY after a set operation sorts the whole result, named by the first arm (#34); GROUP BY stays in its arm.
            if (order >= 0 && select >= 0 && lexemes.get(order).is("GROUP")) break;
            if (order < 0 || !lexemes.get(order).is("ORDER")) return List.of();
            continue;
         }
         if (order < 0 && CLAUSE.contains(lexeme.text().toUpperCase(Locale.ROOT)) && lexeme.name()) {
            // #34: a HAVING condition may name output aliases (aggregates included) where the dialect resolves them.
            if (lexeme.is("HAVING")) {
               if (!predicate || !havingAliases(dialect)) return List.of();
            } else if (predicate || !(lexeme.is("ORDER") || lexeme.is("GROUP") && groupByAliases(dialect)) || i + 1 > at
                  || !lexemes.get(i + 1).is("BY"))
               return List.of();
            order = i;
         } else if (order >= 0 && lexeme.is("SELECT")) {
            select = i;
         }
      }
      if (order < 0 || select < 0) return List.of();
      var aliases = new ArrayList<String>();
      int itemStart = select + 1;
      for (int i = select + 1; i <= order; i++) {
         var lexeme = lexemes.get(i);
         boolean setOperation = lexeme.depth() == depth && (lexeme.is("UNION") || lexeme.is("INTERSECT") || lexeme.is("EXCEPT"));
         boolean end = i == order || setOperation || lexeme.depth() == depth && (lexeme.text().equals(",") || lexeme.is("FROM"));
         if (!end) continue;
         boolean aggregate = false;
         if (lexemes.get(order).is("GROUP")) for (int k = itemStart; k < i; k++) {
            var part = lexemes.get(k);
            aggregate |= part.is("OVER") || part.name() && AGGREGATES.contains(part.text().toUpperCase(Locale.ROOT))
               && k + 1 < i && lexemes.get(k + 1).text().equals("(");
         }
         // An alias follows AS, or directly a call or CASE expression ("COUNT(*) n", "CASE … END bucket").
         boolean named = i - itemStart >= 3 && lexemes.get(i - 2).is("AS") && lexemes.get(i - 2).depth() == depth
            || i - itemStart >= 2 && lexemes.get(i - 2).depth() == depth && (lexemes.get(i - 2).text().equals(")") || lexemes.get(i - 2).is("END"))
               && !NOT_IMPLICIT_ALIAS.contains(lexemes.get(i - 1).text().toUpperCase(Locale.ROOT));
         if (!aggregate && named && lexemes.get(i - 1).name() && !aliases.contains(lexemes.get(i - 1).text())) aliases.add(lexemes.get(i - 1).text());
         if (lexeme.is("FROM") || setOperation) break;
         itemStart = i + 1;
      }
      return List.copyOf(aliases);
   }

   private static int closingParenthesis(List<SqlCompletionContext.Token> var0, int var1) {
      SqlCompletionContext.Scope var2 = ((SqlCompletionContext.Token)var0.get(var1)).scope();

      for (int var3 = var1 + 1; var3 < var0.size(); var3++) {
         if (((SqlCompletionContext.Token)var0.get(var3)).scope() == var2 && ((SqlCompletionContext.Token)var0.get(var3)).is(")")) {
            return var3;
         }
      }

      return -1;
   }

   private static List<String> projectedColumns(List<SqlCompletionContext.Token> var0, int var1, int var2) {
      if (var1 + 1 >= var2) {
         return List.of();
      } else {
         SqlCompletionContext.Scope var3 = ((SqlCompletionContext.Token)var0.get(var1 + 1)).scope();
         int var4 = var1 + 1;

         while (var4 < var2 && (((SqlCompletionContext.Token)var0.get(var4)).scope() != var3 || !((SqlCompletionContext.Token)var0.get(var4)).is("SELECT"))) {
            var4++;
         }

         ArrayList var5 = new ArrayList();
         ArrayList var6 = new ArrayList();

         for (int var7 = var4 + 1; var7 < var2; var7++) {
            SqlCompletionContext.Token var8 = (SqlCompletionContext.Token)var0.get(var7);
            if (var8.scope() == var3) {
               if (var8.is("FROM") || CLAUSE.contains(var8.keyword())) {
                  break;
               }

               if (var7 != var4 + 1 || !var8.is("DISTINCT") && !var8.is("ALL")) {
                  if (var8.is(",")) {
                     addProjectedColumn(var5, var6);
                     var6.clear();
                  } else {
                     var6.add(var8);
                  }
               }
            }
         }

         addProjectedColumn(var5, var6);
         return List.copyOf(var5);
      }
   }

   private static void addProjectedColumn(List<String> var0, List<SqlCompletionContext.Token> var1) {
      if (!var1.isEmpty() && ((SqlCompletionContext.Token)var1.getLast()).identifier()) {
         SqlCompletionContext.Token var2 = (SqlCompletionContext.Token)var1.getLast();
         if (!UNNAMED_VALUES.contains(var2.keyword())) {
            int var3 = var1.size();
            SqlCompletionContext.Token var4 = var3 < 2 ? null : (SqlCompletionContext.Token)var1.get(var3 - 2);
            boolean var5 = var3 % 2 == 1;

            for (int var6 = 0; var5 && var6 < var3; var6++) {
               var5 = var6 % 2 == 0 ? ((SqlCompletionContext.Token)var1.get(var6)).identifier() : ((SqlCompletionContext.Token)var1.get(var6)).is(".");
            }

            if (var5
               || var4 != null
                  && (
                     var4.is("AS")
                        || var4.is(")")
                        || (var4.identifier() || Character.isDigit(var4.text().charAt(0))) && !EXPRESSION_OPERATORS.contains(var4.keyword()) && var2.end() - var2.text().length() > var4.end()
                  )) {
               var0.add(var2.text());
            }
         }
      }
   }

   record Analysis(SqlCompletionContext.Target target, SqlSyntax.Site syntax, List<String> visibleAliases, String columnAlias) {
      Analysis(SqlCompletionContext.Target target, SqlSyntax.Site syntax) { this(target, syntax, List.of()); }
      Analysis(SqlCompletionContext.Target target, SqlSyntax.Site syntax, List<String> visibleAliases) {
         this(target, syntax, visibleAliases, null);
      }
      boolean atQualifiedColumnStart() {
         return this.syntax == null && this.target != null && !this.target.tableSearch() && this.target.prefix().isEmpty();
      }
   }

   /** #55: the unaliased relation written as {@code schema.table} (an alias hides the original name), or null. */
   private static SqlCompletionContext.Binding schemaBinding(java.util.Collection<?> bindings, SqlCompletionContext.Name schema, SqlCompletionContext.Name table) {
      SqlCompletionContext.Binding found = null;
      for (Object value : bindings) {
         var binding = (SqlCompletionContext.Binding) value;
         var relation = binding.relation();
         if (binding.aliasEnd() < 0 && relation.catalog() == null && relation.schema() != null
            && relation.schema().key().equals(schema.key()) && relation.table().key().equals(table.key())) {
            if (found != null) return null;
            found = binding;
         }
      }
      return found;
   }

   private record Binding(SqlCompletionContext.Relation relation, List<String> columns, String qualifier, int aliasEnd, int relationEnd, boolean derived, List<Source> parts) {
      Binding(SqlCompletionContext.Relation relation, List<String> columns, String qualifier, int aliasEnd, int relationEnd) {
         this(relation, columns, qualifier, aliasEnd, relationEnd, false, null);
      }
   }

   record Name(String text, boolean quoted) {
      String key() {
         return this.quoted ? this.text : this.text.toLowerCase(Locale.ROOT);
      }
   }

   record Relation(SqlCompletionContext.Name catalog, SqlCompletionContext.Name schema, SqlCompletionContext.Name table) {
   }

   private record Scope(SqlCompletionContext.Scope parent) {
   }

   /** {@code parts}: a derived table or CTE built from `*` plus explicit columns; its columns are those of every part. */
   record Target(SqlCompletionContext.Relation relation, SqlCompletionContext.Name schema, String prefix, List<String> localColumns, List<Source> parts) {
      Target(SqlCompletionContext.Relation relation, SqlCompletionContext.Name schema, String prefix, List<String> localColumns) {
         this(relation, schema, prefix, localColumns, null);
      }
      boolean tableSearch() {
         return this.relation == null;
      }
   }

   private record Token(String text, int end, SqlCompletionContext.Scope scope, boolean word, boolean quoted, String keyword) {
      Token(String text, int end, SqlCompletionContext.Scope scope, boolean word, boolean quoted) {
         this(text, end, scope, word, quoted, word ? text.toUpperCase(Locale.ROOT) : "");
      }

      Token in(SqlCompletionContext.Scope other) { return new Token(text, end, other, word, quoted, keyword); }

      boolean is(String var1) {
         return !this.quoted && this.text.equalsIgnoreCase(var1);
      }

      boolean identifier() {
         return this.word || this.quoted;
      }

      SqlCompletionContext.Name name() {
         String var1 = this.text;
         if (this.quoted) {
            char var2 = this.text.charAt(0) == '[' ? 93 : this.text.charAt(0);
            // A name still being typed has no closing quote yet.
            var1 = this.text.substring(1, this.text.length() - (open(this.text) ? 0 : 1)).replace("" + var2 + var2, var2 + "");
         }

         return new SqlCompletionContext.Name(var1, this.quoted);
      }
   }
}
