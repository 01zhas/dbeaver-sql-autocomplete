package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Finds literal values compared with a resolved column, for learning (executed SQL) and for completion (text before the caret). */
final class LiteralValues {
   private LiteralValues() {}

   static final int MAX_VALUE_CHARS = 200;
   /** Position of the value in its predicate: one operand, BETWEEN bounds, an IN item, or the whole IN list / BETWEEN pair. */
   static final int SINGLE = 0, UPPER = 1, ITEM = 2, SEQUENCE = 3;

   /** Value slot: source in {@link SqlCompletionContext#sourceSignature} form, column key, operator and position. */
   record Site(String source, String column, String operator, int position) {}
   record Observed(Site site, String value) {}
   /** Completion request: candidate sites, the value text typed so far, and IN items already present. */
   record Request(List<Site> sites, String typed, List<String> present, int columnEnd, String columnToken) {}

   private static final Set<String> TYPED = Set.of("DATE", "TIME", "TIMESTAMP", "INTERVAL");
   private static final Set<String> CONSTANTS = Set.of("NULL", "TRUE", "FALSE");
   private static final Pattern SECRET = Pattern.compile("(?i)\\b(?:PASSWORD|PASSWD|IDENTIFIED|SECRET|TOKEN|API_?KEY|CREDENTIALS?|PRIVATE_KEY)\\b");
   private static final Pattern ACCOUNT = Pattern.compile("(?i)^\\s*(?:CREATE|ALTER)\\s+(?:USER|ROLE|LOGIN)\\b|^\\s*(?:SET\\s+PASSWORD|GRANT|CONNECT)\\b");

   /** Statements that may carry credentials are never learned with their values. */
   static boolean sensitive(String sql) {
      return SECRET.matcher(sql).find() || ACCOUNT.matcher(sql).find();
   }

   static List<Observed> extract(String sql) {
      if (sensitive(sql)) return List.of();
      var tokens = HistoryIndex.tokenize(sql);
      var result = new ArrayList<Observed>();
      for (int i = 0; i < tokens.size(); i++) {
         if (!literal(tokens.get(i)) || unterminated(sql, tokens.get(i))) continue;
         int start = valueStart(tokens, i);
         var operand = operand(sql, tokens, start);
         if (operand == null) continue;
         add(result, operand.site(), sql.substring(tokens.get(start).start(), tokens.get(i).end()));
         if (operand.site().position() == UPPER) {
            add(result, new Site(operand.site().source(), operand.site().column(), operand.site().operator(), SEQUENCE),
               sql.substring(tokens.get(operand.from()).start(), tokens.get(i).end()));
         }
         if (operand.site().position() == ITEM && i + 1 < tokens.size() && tokens.get(i+1).token().equals(")")) {
            add(result, new Site(operand.site().source(), operand.site().column(), operand.site().operator(), SEQUENCE),
               sql.substring(tokens.get(operand.from()).start(), tokens.get(i+1).end()));
         }
      }
      return List.copyOf(result);
   }

   /** A string literal still missing its closing quote (odd number of quotes). */
   private static boolean unterminated(String sql, HistoryIndex.Lexeme token) {
      if (!token.token().equals("STRING")) return false;
      return sql.substring(token.start(), token.end()).chars().filter(c -> c == '\'').count() % 2 == 1;
   }

   /** Closes a string literal left open at the very end of {@code sql}. */
   static String closeOpenString(String sql) {
      var tokens = HistoryIndex.tokenize(sql);
      if (tokens.isEmpty()) return sql;
      var last = tokens.getLast();
      return last.end() == sql.length() && unterminated(sql, last) ? sql + "'" : sql;
   }

   private static void add(List<Observed> result, Site site, String value) {
      if (value.length() <= MAX_VALUE_CHARS) result.add(new Observed(site, value));
   }

   /** Request for the value being typed at the end of {@code left} (statement text before the caret), or null. */
   static Request at(String left) {
      if (sensitive(left)) return null;
      var tokens = HistoryIndex.tokenize(left);
      int n = tokens.size();
      boolean gap = n > 0 && tokens.get(n-1).end() < left.length();
      // The value may be empty (caret after an operator) or already started (last one or two tokens).
      for (int start = n; start >= Math.max(0, n - 2); start--) {
         if (start < n && (gap || !valueToken(tokens.get(start)))) continue;
         if (start == n - 2 && !TYPED.contains(tokens.get(start).token()) && !tokens.get(start).token().equals("-")) continue;
         var operand = operand(left, tokens, start);
         if (operand == null) continue;
         String typed = start < n ? left.substring(tokens.get(start).start()) : "";
         var site = operand.site();
         var sites = new ArrayList<Site>();
         if (site.position() == ITEM && operand.present().isEmpty() && typed.isEmpty()) sites.add(sequence(site));
         if (site.position() == SINGLE && site.operator().endsWith("BETWEEN")) sites.add(sequence(site));
         sites.add(site);
         return new Request(List.copyOf(sites), typed, operand.present(), operand.columnEnd(), operand.columnToken());
      }
      return null;
   }

   private static Site sequence(Site site) {
      return new Site(site.source(), site.column(), site.operator(), SEQUENCE);
   }

   private record Operand(Site site, int from, List<String> present, int columnEnd, String columnToken) {}

   private static boolean literal(HistoryIndex.Lexeme token) {
      return token.token().equals("STRING") || token.token().equals("NUMBER") || CONSTANTS.contains(token.token());
   }

   private static boolean valueToken(HistoryIndex.Lexeme token) {
      return literal(token) || token.token().equals("-") || TYPED.contains(token.token())
         || Character.isLetter(token.token().charAt(0)) && "NULL TRUE FALSE".contains(token.token());
   }

   private static int valueStart(List<HistoryIndex.Lexeme> tokens, int literal) {
      if (literal > 0 && tokens.get(literal).token().equals("STRING") && TYPED.contains(tokens.get(literal-1).token())) return literal - 1;
      if (literal > 0 && tokens.get(literal).token().equals("NUMBER") && tokens.get(literal-1).token().equals("-")
            && tokens.get(literal-1).end() == tokens.get(literal).start()) return literal - 1;
      return literal;
   }

   /** Operator, position and column for a value that starts at token {@code start}. */
   private static Operand operand(String sql, List<HistoryIndex.Lexeme> tokens, int start) {
      int j = start - 1;
      if (j < 0) return null;
      String token = tokens.get(j).token();
      if (token.equals("(") || token.equals(",")) return listItem(sql, tokens, j);
      // #156: a row count or interval amount compares no column; only numbers are values there.
      if (token.equals("LIMIT") || token.equals("INTERVAL"))
         return start == tokens.size() || tokens.get(start).token().equals("NUMBER")
            ? new Operand(new Site("", "", token, SINGLE), start, List.of(), tokens.get(j).end(), "") : null;
      if (token.equals("BETWEEN")) return column(sql, tokens, j - 1, "BETWEEN", SINGLE, start, List.of());
      if (token.equals("AND")) {
         int lower = j - 1;
         while (lower >= 0 && lower >= j - 3 && !tokens.get(lower).token().equals("BETWEEN")) lower--;
         if (lower < 0 || !tokens.get(lower).token().equals("BETWEEN") || !literal(tokens.get(j-1))) return null;
         return column(sql, tokens, lower - 1, "BETWEEN", UPPER, lower + 1, List.of());
      }
      if (token.equals("LIKE") || token.equals("ILIKE")) return column(sql, tokens, j - 1, token, SINGLE, start, List.of());
      if (token.equals("IS")) return column(sql, tokens, j - 1, "IS", SINGLE, start, List.of());
      if (token.equals("NOT") && j > 0 && tokens.get(j-1).token().equals("IS")) return column(sql, tokens, j - 2, "IS NOT", SINGLE, start, List.of());
      StringBuilder operator = new StringBuilder();
      while (j >= 0 && tokens.get(j).token().length() == 1 && "=<>!".contains(tokens.get(j).token())
            && (operator.isEmpty() || tokens.get(j).end() == tokens.get(j+1).start())) {
         operator.insert(0, tokens.get(j).token());
         j--;
      }
      if (operator.isEmpty() || operator.length() > 2) return null;
      return column(sql, tokens, j, operator.toString(), SINGLE, start, List.of());
   }

   private static Operand listItem(String sql, List<HistoryIndex.Lexeme> tokens, int separator) {
      var present = new ArrayList<String>();
      int k = separator;
      while (k >= 0 && tokens.get(k).token().equals(",")) {
         int end = k - 1;
         if (end < 0 || !literal(tokens.get(end))) return null;
         int begin = valueStart(tokens, end);
         present.add(0, sql.substring(tokens.get(begin).start(), tokens.get(end).end()));
         k = begin - 1;
      }
      if (k < 1 || !tokens.get(k).token().equals("(") || !tokens.get(k-1).token().equals("IN")) return null;
      boolean not = k > 1 && tokens.get(k-2).token().equals("NOT");
      var operand = column(sql, tokens, k - (not ? 3 : 2), not ? "NOT IN" : "IN", ITEM, k + 1, List.copyOf(present));
      return operand;
   }

   private static Operand column(String sql, List<HistoryIndex.Lexeme> tokens, int end, String operator, int position, int from,
         List<String> present) {
      if (end >= 0 && operator.matches("BETWEEN|LIKE|ILIKE|IN") && tokens.get(end).token().equals("NOT")) {
         operator = "NOT " + operator;
         end--;
      }
      if (end < 0) return null;
      var name = tokens.get(end);
      if (!identifier(name)) return null;
      String source;
      if (end >= 2 && tokens.get(end-1).token().equals(".") && identifier(tokens.get(end-2))) {
         var analysis = SqlCompletionContext.analyzeStatement(sql, name.start(), false);
         var target = analysis == null ? null : analysis.target();
         if (target == null || target.tableSearch() || target.relation() == null) return null;
         var relation = target.relation();
         source = java.util.stream.Stream.of(relation.catalog(), relation.schema(), relation.table())
            .filter(java.util.Objects::nonNull).map(SqlCompletionContext.Name::key).collect(java.util.stream.Collectors.joining("."));
      } else {
         var sources = SqlCompletionContext.sourceSignature(sql, name.start());
         if (sources.size() != 1) return null;
         source = sources.getFirst();
      }
      String column = name.token().startsWith("\"") || name.token().startsWith("`") || name.token().startsWith("[")
         ? name.token() : name.token().toLowerCase(Locale.ROOT);
      return new Operand(new Site(source, column, operator, position), from, present, name.end(), sql.substring(name.start(), name.end()));
   }

   private static boolean identifier(HistoryIndex.Lexeme token) {
      char first = token.token().charAt(0);
      return (Character.isLetter(first) || first == '_' || first == '"' || first == '`' || first == '[')
         && !literal(token) && !SqlSyntaxWords.reserved(token.token());
   }

   static final int MAX_SUGGESTIONS = 24;
   /** {@code latest}: when the value was last learned (#50). */
   record Suggestion(String insertion, String value, long latest) {
      Suggestion(String insertion, String value) { this(insertion, value, 0); }
   }

   /** Learned values for the caret in {@code statement}, best first; empty when the caret is not at a resolved value position. */
   static List<Suggestion> suggestions(HistoryIndex history, String connection, String dialect, String catalog, String schema,
         String statement, int cursor, long now) {
      String left = statement.substring(0, cursor), right = statement.substring(cursor);
      var request = at(left);
      if (request == null) return List.of();
      var context = PredictionEngine.context(connection, dialect, schema, statement, cursor, "values");
      var result = new ArrayList<Suggestion>();
      var seen = new java.util.HashSet<String>();
      for (var site : request.sites()) {
         for (var value : history.values(connection, dialect, catalog, schema, site, now)) {
            if (request.present().stream().anyMatch(value.spelling()::equalsIgnoreCase)) continue;
            String insertion = insertion(value.spelling(), request.typed(), right);
            if (insertion.isEmpty() || !seen.add(insertion) || context != null && !PredictionEngine.fitsRight(context, insertion)) continue;
            result.add(new Suggestion(insertion, value.spelling(), value.latest()));
            if (result.size() == MAX_SUGGESTIONS) return List.copyOf(result);
         }
      }
      return List.copyOf(result);
   }

   /**
    * The column compared at the caret, for its declared type (#30): a single comparison value (not LIKE, IN or IS)
    * whose column resolves to exactly one relation; null otherwise.
    */
   static ColumnInspector.Ref comparedColumn(String statement, int cursor) {
      String left = statement.substring(0, cursor);
      var request = at(left);
      if (request == null) return null;
      var site = request.sites().getLast();
      // #252: the items of IN (...) are single values of the column too.
      if (!site.operator().matches("=|<>|!=|<|>|<=|>=|BETWEEN|NOT BETWEEN|IN|NOT IN")
            || site.position() == ITEM != site.operator().endsWith("IN")) return null;
      var analysis = SqlCompletionContext.analyzeStatement(statement, request.columnEnd(), true);
      var target = analysis == null ? null : analysis.target();
      if (target == null || target.tableSearch() || target.relation() == null) return null;
      String token = request.columnToken();
      boolean quoted = token.length() > 1 && "\"`[".indexOf(token.charAt(0)) >= 0;
      return new ColumnInspector.Ref(target.relation(), quoted ? token.substring(1, token.length() - 1) : token, !quoted);
   }

   private static final java.util.regex.Pattern WRAPPED_DATE = java.util.regex.Pattern.compile(
      "(?is)(?:\\bDATE\\s*\\(\\s*(?:[\\w$]+\\.)*[\\w$\"`]+\\s*\\)|\\bCAST\\s*\\(\\s*(?:[\\w$]+\\.)*[\\w$\"`]+\\s+AS\\s+DATE\\s*\\))"
         + "\\s*(?:=|<>|!=|<=|>=|<|>)\\s*('[^']*|[\\w-]*)$");

   /**
    * #252: the value typed after {@code DATE(column) =} or {@code CAST(column AS DATE) =}: such an expression is a date
    * whatever type the column has, so no column lookup is needed. Null when the caret is elsewhere.
    */
   static String wrappedDateValue(String statement, int cursor) {
      String left = statement.substring(0, cursor);
      if (sensitive(left)) return null;
      var found = WRAPPED_DATE.matcher(left);
      return found.find() ? found.group(1) : null;
   }

   record Comparison(String operator, String operand) {}

   /** #30: the operator and the column operand as written ({@code o.created_at}) of the comparison at the caret, or null. */
   static Comparison comparison(String statement, int cursor) {
      var request = at(statement.substring(0, cursor));
      if (request == null) return null;
      var site = request.sites().getLast();
      if (site.position() == ITEM) return null;
      int end = request.columnEnd(), start = end - request.columnToken().length();
      if (start < 0 || request.columnToken().isEmpty()) return null;
      // Qualifiers before the column: plain or quoted identifiers joined by dots.
      while (start > 1 && statement.charAt(start - 1) == '.') {
         int part = start - 1;
         char close = statement.charAt(part - 1);
         if (close == '"' || close == '`' || close == ']') {
            char open = close == ']' ? '[' : close;
            int from = statement.lastIndexOf(open, part - 2);
            if (from < 0) return null;
            part = from;
         } else {
            while (part > 0 && (Character.isLetterOrDigit(statement.charAt(part - 1)) || "_$".indexOf(statement.charAt(part - 1)) >= 0)) part--;
            if (part == start - 1) return null;
         }
         start = part;
      }
      return new Comparison(site.operator(), statement.substring(start, end));
   }

   /** The value text typed at the caret, or null when the caret is not at a value. */
   static String typedValue(String statement, int cursor) {
      var request = at(statement.substring(0, cursor));
      return request == null ? null : request.typed();
   }

   /** Remaining text to insert for {@code value} after {@code typed}, without the closing character the editor already inserted. */
   static String insertion(String value, String typed, String right) {
      if (value.length() <= typed.length() || !value.regionMatches(true, 0, typed, 0, typed.length())) return "";
      String rest = value.substring(typed.length());
      char last = rest.charAt(rest.length() - 1);
      if (!right.isEmpty() && right.charAt(0) == last && (last == '\'' || last == ')')) rest = rest.substring(0, rest.length() - 1);
      return rest;
   }

   private static final class SqlSyntaxWords {
      private static final Set<String> RESERVED = Set.of("SELECT", "FROM", "WHERE", "AND", "OR", "NOT", "ON", "JOIN", "IN", "IS",
         "LIKE", "ILIKE", "BETWEEN", "AS", "CASE", "WHEN", "THEN", "ELSE", "END", "GROUP", "ORDER", "BY", "HAVING", "LIMIT", "SET",
         "VALUES", "NULL", "TRUE", "FALSE", "DATE", "TIME", "TIMESTAMP", "INTERVAL");
      static boolean reserved(String token) { return RESERVED.contains(token); }
   }
}
