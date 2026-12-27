package dev.sqlghost;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class SqlSyntax {
   private static final List<String> START = List.of(
      "SELECT",
      "WITH",
      "INSERT INTO",
      "UPDATE",
      "DELETE FROM",
      "CREATE TABLE",
      "CREATE VIEW",
      "ALTER TABLE",
      "DROP TABLE",
      "EXPLAIN",
      "TRUNCATE TABLE",
      "BEGIN",
      "COMMIT",
      "ROLLBACK"
   );
   private static final List<String> CLAUSES = List.of(
      "FROM",
      "WHERE",
      "JOIN",
      "LEFT JOIN",
      "RIGHT JOIN",
      "CROSS JOIN",
      "INNER JOIN",
      "ON",
      "GROUP BY",
      "ORDER BY",
      "HAVING",
      "LIMIT",
      "OFFSET",
      "UNION",
      "UNION ALL",
      "RETURNING",
      "SET",
      "VALUES"
   );
   private static final List<String> EXPRESSIONS = List.of(
      "AS",
      "ALL",
      "DISTINCT",
      "CASE",
      "WHEN",
      "THEN",
      "ELSE",
      "END",
      "NULL",
      "TRUE",
      "FALSE",
      "AND",
      "OR",
      "NOT",
      "IN",
      "BETWEEN",
      "LIKE",
      "IS NULL",
      "IS NOT NULL",
      "DESC",
      "ASC",
      "COUNT(",
      "SUM(",
      "AVG(",
      "MIN(",
      "MAX(",
      "COALESCE(",
      "NULLIF(",
      "CAST(",
      "LOWER(",
      "UPPER(",
      "ROUND(",
      "ABS(",
      "TRIM(",
      "SUBSTRING(",
      "EXISTS (",
      "CURRENT_DATE",
      "CURRENT_TIMESTAMP"
   );
   // Oracle (docs.oracle.com SQL Language Reference; no server verification). TRUE/FALSE and LIMIT are not offered.
   private static final List<String> ORACLE_START = List.of("SELECT", "WITH", "INSERT INTO", "UPDATE", "DELETE FROM",
      "MERGE INTO", "CREATE TABLE", "CREATE VIEW", "ALTER TABLE", "DROP TABLE", "EXPLAIN PLAN FOR", "TRUNCATE TABLE",
      "BEGIN", "COMMIT", "ROLLBACK");
   private static final List<String> ORACLE_CLAUSES = List.of("FROM", "WHERE", "JOIN", "LEFT JOIN", "RIGHT JOIN",
      "CROSS JOIN", "INNER JOIN", "ON", "GROUP BY", "ORDER BY", "HAVING", "CONNECT BY", "START WITH", "UNION", "UNION ALL",
      "INTERSECT", "MINUS", "RETURNING", "SET", "VALUES");
   private static final List<String> ORACLE_EXPRESSIONS = java.util.stream.Stream.concat(
      EXPRESSIONS.stream().filter(word -> !List.of("TRUE", "FALSE", "SUBSTRING(").contains(word)),
      java.util.stream.Stream.of("NVL(", "NVL2(", "DECODE(", "SUBSTR(", "TO_CHAR(", "TO_DATE(", "SYSDATE", "SYSTIMESTAMP",
         "ROWNUM", "LEVEL", "PRIOR")).toList();

   private static final java.util.Set<String> COMPLETION_KEYWORDS = java.util.stream.Stream
      .of(START, CLAUSES, EXPRESSIONS, ORACLE_START, ORACLE_CLAUSES, ORACLE_EXPRESSIONS)
      .flatMap(List::stream).flatMap(text -> java.util.Arrays.stream(text.split("[ (]+")))
      .collect(java.util.stream.Collectors.toUnmodifiableSet());

   static boolean completionKeyword(String word) {
      return COMPLETION_KEYWORDS.contains(word);
   }

   static boolean oracle(String dialect) {
      return dialect != null && dialect.toLowerCase(Locale.ROOT).contains("oracle");
   }

   /** Whether the server's product version is at least {@code wanted} ("12.1.0.2"); an unknown version is not. */
   static boolean oracleAtLeast(String version, String wanted) {
      if (wanted.isEmpty()) return true;
      // "Oracle Database 19c ... Release 19.0.0.0.0 - Production" or a bare number.
      var number = java.util.regex.Pattern.compile("(?:Release |^)(\\d+(?:\\.\\d+)*)").matcher(version == null ? "" : version);
      if (!number.find()) return false;
      String[] actual = number.group(1).split("\\."), needed = wanted.split("\\.");
      for (int i = 0; i < needed.length; i++) {
         int compared = Integer.compare(i < actual.length ? Integer.parseInt(actual[i]) : 0, Integer.parseInt(needed[i]));
         if (compared != 0) return compared > 0;
      }
      return true;
   }

   /** The Oracle words that the written statement allows next; {@code words}: the tokens before the typed word. */
   static List<String> oracleNext(List<String> words, String version) {
      if (words.isEmpty()) return List.of();
      int end = words.size() - 1;
      String last = words.get(end), previous = end > 0 ? words.get(end - 1) : "";
      boolean rowLimit = oracleAtLeast(version, "12.1");
      if (words.getFirst().equals("MERGE")) {
         if (last.equals("MERGE")) return List.of("INTO");
         if (last.equals("WHEN")) return List.of("MATCHED", "NOT MATCHED");
         if (last.equals("NOT") && previous.equals("WHEN")) return List.of("MATCHED");
         if (last.equals("MATCHED")) return List.of("THEN");
         if (last.equals("THEN") && previous.equals("MATCHED"))
            return end > 1 && words.get(end - 2).equals("NOT") ? List.of("INSERT") : List.of("UPDATE SET");
         if (last.equals("UPDATE") && previous.equals("THEN")) return List.of("SET");
         if (last.equals("INTO") || last.equals("USING") || !endsOperand(words, end)) return List.of();
         if (!words.contains("USING")) return List.of("USING");
         if (!words.contains("ON")) return List.of("ON");
         return words.contains("INSERT") && last.equals(")") && !words.contains("VALUES") ? List.of("VALUES") : List.of("WHEN");
      }
      if (last.equals("START")) return List.of("WITH");
      if (last.equals("CONNECT") || last.equals("SIBLINGS")) return List.of("BY");
      if (last.equals("BY") && previous.equals("CONNECT")) return List.of("PRIOR", "NOCYCLE", "LEVEL");
      if (last.equals("NOCYCLE")) return List.of("PRIOR");
      if (last.equals("ORDER") && words.contains("CONNECT")) return List.of("SIBLINGS BY", "BY");
      if (words.contains("FETCH")) {
         if (last.equals("FETCH")) return rowLimit ? List.of("FIRST", "NEXT") : List.of();
         if (last.equals("NUMBER") || last.equals("PERCENT")) return List.of("ROWS ONLY", "ROWS WITH TIES");
         if (last.equals("ROWS") || last.equals("ROW")) return List.of("ONLY", "WITH TIES");
         if (last.equals("WITH") && (previous.equals("ROWS") || previous.equals("ROW"))) return List.of("TIES");
      }
      if (last.equals("WITHIN")) return List.of("GROUP");
      if (last.equals(")")) {
         int open = end, depth = 0;
         for (; open > 0; open--) {
            if (words.get(open).equals(")")) depth++;
            else if (words.get(open).equals("(") && --depth == 0) break;
         }
         String call = open > 0 ? words.get(open - 1) : "";
         if (call.equals("LISTAGG")) return oracleAtLeast(version, "11.2") ? List.of("WITHIN GROUP") : List.of();
         if (call.equals("MAX") || call.equals("MIN")) {
            if (activeClause(words).equals("SELECT")) return List.of("KEEP", "OVER");
         }
         if (call.equals("RATIO_TO_REPORT") || POSTGRES_WINDOW_ONLY.contains(call)) return List.of("OVER");
      }
      if (last.equals("=") || last.equals("<") || last.equals(">")) return List.of("SYSDATE", "SYSTIMESTAMP");
      if (last.equals("AS") || !endsOperand(words, end)) return List.of();
      String clause = activeClause(words);
      if (!java.util.Set.of("FROM", "WHERE", "GROUP", "HAVING", "ORDER").contains(clause)) return List.of();
      var next = new ArrayList<String>();
      if ((clause.equals("FROM") || clause.equals("WHERE")) && !words.contains("FETCH")) {
         if (!words.contains("CONNECT")) next.add("CONNECT BY");
         if (!words.contains("START")) next.add("START WITH");
      }
      if (!words.contains("FETCH")) {
         next.add("MINUS");
         next.add("INTERSECT");
         if (rowLimit) next.add("FETCH FIRST");
         if (rowLimit && !words.contains("OFFSET")) next.add("OFFSET");
         if (clause.equals("FROM") && oracleAtLeast(version, "11.1")) next.add("PIVOT");
      }
      return next;
   }

   private static final Pattern FUNCTION_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{1,63}");

   // A non-null result owns this stage, even when there is nothing to show.
   static List<CompletionChoices.Choice> openingChoices(Site site, String linePrefix, boolean explicit,
         Collection<String> statementKeywords, Map<String, Integer> observations) {
      return openingChoices(site, linePrefix, explicit, statementKeywords, observations, "", "");
   }

   static List<CompletionChoices.Choice> openingChoices(Site site, String linePrefix, boolean explicit,
         Collection<String> statementKeywords, Map<String, Integer> observations, String dialect, String version) {
      // Indented expressions and relations still need alias/metadata providers.
      if (!explicit && linePrefix.isBlank() && (site == null
            || site.slot() != Slot.EXPRESSION && site.slot() != Slot.RELATION)) return List.of();
      if (site == null) return null;
      if (site.withMain()) return null;
      return switch (site.slot()) {
         case START, SELECT_LIST, SELECT_FROM -> {
            var rows = choices(site, List.of(), explicit, linePrefix, dialect, statementKeywords, List.of(), observations, version);
            // #28: snippets only in a requested list; the Oracle statement ones start here.
            if (explicit && site.slot() == Slot.START && oracle(dialect)) {
               var all = new ArrayList<>(rows);
               all.addAll(SqlSnippets.statements(site, dialect, linePrefix));
               yield all;
            }
            yield rows;
         }
         default -> null;
      };
   }

   static List<CompletionChoices.Choice> choices(SqlSyntax.Site var0, Collection<String> var1, boolean var2) {
      return choices(var0, var1, var2, "", "");
   }

   static List<CompletionChoices.Choice> choices(SqlSyntax.Site var0, Collection<String> var1, boolean var2, String context) {
      return choices(var0, var1, var2, context, "");
   }

   static List<CompletionChoices.Choice> choices(SqlSyntax.Site var0, Collection<String> var1, boolean var2, String context, String dialect) {
      return choices(var0, var1, var2, context, dialect, List.of());
   }

   static List<CompletionChoices.Choice> choices(SqlSyntax.Site var0, Collection<String> var1, boolean var2, String context, String dialect, Collection<String> statementKeywords) {
      return choices(var0, var1, var2, context, dialect, statementKeywords, List.of());
   }

   static List<CompletionChoices.Choice> choices(SqlSyntax.Site var0, Collection<String> var1, boolean var2, String context, String dialect, Collection<String> statementKeywords, Collection<String> dialectMatches) {
      return choices(var0, var1, var2, context, dialect, statementKeywords, dialectMatches, Map.of(), "");
   }

   static List<CompletionChoices.Choice> choices(Site site, Collection<String> functions, boolean explicit, String context,
         String dialect, Collection<String> statementKeywords, Collection<String> dialectMatches, String version) {
      return choices(site, functions, explicit, context, dialect, statementKeywords, dialectMatches, Map.of(), version);
   }

   private static List<CompletionChoices.Choice> choices(Site var0, Collection<String> var1, boolean var2, String context,
         String dialect, Collection<String> statementKeywords, Collection<String> dialectMatches, Map<String, Integer> observations, String version) {
      boolean oracle = oracle(dialect);
      if (var0 != null && var0.slot() != SqlSyntax.Slot.RELATION) {
         boolean var3 = var0.slot() == SqlSyntax.Slot.BY || var0.slot() == SqlSyntax.Slot.INTO || var0.slot() == SqlSyntax.Slot.JOIN;
         String var4 = var0.prefix();
         // #161: after AS a query names an alias, so no keyword or clause word is offered (CAST(x AS type) is a type position).
         if (context.endsWith(var4) && aliasAfterAs(context.substring(0, context.length() - var4.length()))) return List.of();
         if (var0.slot() == Slot.SELECT_FROM) {
            if (var4.length() == 4) return List.of();
            boolean lower = var4.isEmpty() ? "lower".equals(SqlHistory.keywordStyle(context))
               : var4.equals(var4.toLowerCase(Locale.ROOT));
            String keyword = lower ? "from" : "FROM";
            String suffix = var4.isEmpty()
               ? (!context.isEmpty() && Character.isWhitespace(context.charAt(context.length() - 1)) ? "" : " ") + keyword + " "
               : keyword.substring(var4.length()) + " ";
            return List.of(new CompletionChoices.Choice(suffix, keyword + "  ·  SQL", null, false));
         }
         if (var0.slot() == SqlSyntax.Slot.SELECT_LIST || var0.slot() == SqlSyntax.Slot.START && var4.equalsIgnoreCase("SELECT")) {
            boolean lower = var4.isEmpty() ? "lower".equals(SqlHistory.keywordStyle(context)) : var4.equals(var4.toLowerCase(Locale.ROOT));
            String clause = lower ? "* from " : "* FROM ";
            String suffix = var0.slot() == SqlSyntax.Slot.START ? " " + clause : clause;
            return List.of(new CompletionChoices.Choice(suffix, suffix.strip() + "  ·  SQL template", null, false));
         }
         if (!var2 && !var3 && var4.length() < 2 && !(var0.slot() == SqlSyntax.Slot.START && !var4.isEmpty())) {
            return List.of();
         } else {
            boolean grammarOrder = false;
            ArrayList<String> var5 = new ArrayList<>(switch (var0.slot()) {
               case START -> oracle ? ORACLE_START : START;
               case SELECT_LIST -> List.of();
               case SELECT_FROM -> List.of();
               case RELATION -> List.of();
               case EXPRESSION -> oracle ? ORACLE_EXPRESSIONS : EXPRESSIONS;
               case CLAUSE -> oracle ? ORACLE_CLAUSES : CLAUSES;
               case BY -> List.of("BY");
               case INTO -> List.of("INTO");
               case JOIN -> List.of("JOIN");
            });
            if (var0.slot() == SqlSyntax.Slot.START && !var4.isEmpty() && statementKeywords != null) {
               for (String keyword : statementKeywords) {
                  if (keyword != null && keyword.length() <= 64 && keyword.matches("[A-Za-z][A-Za-z_]*(?: [A-Za-z_]+)*")) {
                     var5.add(keyword.toUpperCase(Locale.ROOT));
                  }
               }
            }
            // Where the grammar leaves only a few words (after UNION, after a CTE name or body), they replace the generic clause list.
            if (var0.slot() == SqlSyntax.Slot.CLAUSE && var4.isEmpty() && java.util.Set.of(List.of("SELECT"), List.of("AS"),
                  List.of("ALL", "DISTINCT", "SELECT")).contains(following(context, dialect))) {
               var5.clear();
               var5.addAll(oracle ? following(context, dialect).stream().filter(word -> !word.equals("LIMIT")).toList() : following(context, dialect));
            }
            // DDL and administrative statements: the statement table owns the list.
            if (var4.isEmpty() && DdlGrammar.known(dialect) && !following(context, dialect).isEmpty() && DdlGrammar.owns(context, dialect)) {
               var5.clear();
               var5.addAll(following(context, dialect));
               grammarOrder = true;
            }
            // #227: where an operand is wanted (after BY, a comma, an operator, a keyword) the words that only continue an operand are noise.
            if (var0.slot() == SqlSyntax.Slot.EXPRESSION && context.endsWith(var4)) {
               var before = HistoryIndex.tokenize(context.substring(0, context.length() - var4.length())).stream()
                  .map(HistoryIndex.Lexeme::token).toList();
               // A condition or ordering has no aliases (outside brackets, where CAST(x AS type) is legal).
               int qualify = before.lastIndexOf("QUALIFY");
               boolean condition = java.util.Set.of("WHERE", "ON", "HAVING", "GROUP", "ORDER").contains(activeClause(before))
                  || qualify >= 0 && before.subList(qualify, before.size()).stream().filter("("::equals).count()
                     == before.subList(qualify, before.size()).stream().filter(")"::equals).count();
               if (condition) var5.removeIf("AS"::equals);
               if (!before.isEmpty() && !endsOperand(before, before.size() - 1) && !java.util.Set.of("NOT", "IS").contains(before.getLast())) {
                  String last = before.getLast();
                  boolean openers = last.equals("SELECT") || last.equals("(");
                  var5.removeIf(word -> OPERAND_CONTINUATIONS.contains(word) || word.equals("WHEN") && !last.equals("CASE")
                     || (word.equals("DISTINCT") || word.equals("ALL")) && !openers);
               }
            }
            if (var0.slot() == SqlSyntax.Slot.EXPRESSION && var4.isEmpty())
               var5.addAll(oracle ? following(context, dialect).stream().filter(word -> !word.equals("LIMIT")).toList() : following(context, dialect));
            if (oracle && var0.slot() != Slot.START && context.endsWith(var4))
               var5.addAll(oracleNext(HistoryIndex.tokenize(context.substring(0, context.length() - var4.length())).stream()
                  .map(HistoryIndex.Lexeme::token).toList(), version));
            // #182: two letters may still start a CTE name, so below three RECURSIVE is a list row, never a grammarFact ghost.
            if (var0.slot() == SqlSyntax.Slot.CLAUSE && dialect != null && dialect.toLowerCase(Locale.ROOT).contains("postgres")
                  && HistoryIndex.tokenize(context.substring(0, context.length() - var4.length())).stream()
                     .map(HistoryIndex.Lexeme::token).toList().equals(List.of("WITH"))) var5.add("RECURSIVE");
            if (var0.slot() == SqlSyntax.Slot.EXPRESSION && !var4.isEmpty()) {
               var5.addAll(oracle ? ORACLE_CLAUSES : CLAUSES);
               if (dialectMatches != null) {
                  for (String match : dialectMatches) {
                     if (match != null && match.length() <= 64 && match.matches("[A-Za-z][A-Za-z_]*(?: [A-Za-z_]+)*")) var5.add(match.toUpperCase(Locale.ROOT));
                  }
               }
               if (dialect != null && dialect.toLowerCase(Locale.ROOT).contains("postgres")) var5.add("ILIKE");
               int var6 = 0;

               for (String var8 : var1 == null ? List.<String>of() : var1) {
                  if (++var6 > 768) {
                     break;
                  }

                  if (var8 != null && var8.regionMatches(true, 0, var4, 0, var4.length()) && FUNCTION_NAME.matcher(var8).matches()) {
                     var5.add(var8.toUpperCase(Locale.ROOT) + "(");
                  }
               }
            }

            if (!var4.isEmpty() && "DISTINCT".regionMatches(true, 0, var4, 0, var4.length())
                  && context.endsWith(var4) && dialect != null && dialect.toLowerCase(Locale.ROOT).contains("mysql")) {
               var tokens = HistoryIndex.tokenize(context.substring(0, context.length() - var4.length())).stream()
                  .map(HistoryIndex.Lexeme::token).toList();
               if (!allowsKeyword(dialect, tokens, "DISTINCT")) var5.removeIf(word -> word.equalsIgnoreCase("DISTINCT")
                  || word.toUpperCase(Locale.ROOT).startsWith("DISTINCT "));
            }

            boolean var9 = var4.isEmpty() ? "lower".equals(SqlHistory.keywordStyle(context)) : var4.equals(var4.toLowerCase(Locale.ROOT));
            int limit = var2 ? 96 : 8;
            List<String> var10 = var0.slot() == Slot.START
               ? var5.stream().distinct().filter(word -> word.length() > var4.length() && word.regionMatches(true, 0, var4, 0, var4.length()))
                  .sorted(java.util.Comparator.comparingInt((String word) -> statementScore(word, observations)).reversed()
                     .thenComparing(java.util.Comparator.comparingInt(SqlSyntax::statementPrior).reversed())
                     .thenComparing(java.util.Comparator.naturalOrder()))
                  .limit(limit).map(word -> word.substring(var4.length())).toList()
               : grammarOrder ? var5.stream().distinct().limit(limit).toList() // most common clause first, as the grammar table lists them
               : JdbcNames.suffixes(var5, var4, null, limit);
            return var10.stream()
               .map(
                  var2x -> new CompletionChoices.Choice(
                     var9 ? var2x.toLowerCase(Locale.ROOT) : var2x, var4 + (var9 ? var2x.toLowerCase(Locale.ROOT) : var2x) + "  ·  SQL", null, false
                  )
               )
               .toList();
         }
      } else {
         return List.of();
      }
   }

   private static final List<String> AFTER_SOURCE = List.of("WHERE", "JOIN", "LEFT JOIN", "GROUP BY", "ORDER BY", "LIMIT");

   /**
    * #156: the words grammar allows next at an empty position that the expression list lacks: later clauses after a complete
    * operand, {@code OVER (} after a window call, the window's own clauses, and {@code *} in {@code count(}.
    */
   private static final java.util.Set<String> SUBQUERY_OPENERS = java.util.Set.of("IN", "ALL", "ANY", "SOME");
   private static final java.util.Set<String> SET_OPERATORS = java.util.Set.of("INTERSECT", "EXCEPT", "MINUS");
   private static final java.util.Set<String> FRAME_UNITS = java.util.Set.of("ROWS", "RANGE", "GROUPS");

   static List<String> following(String before) {
      return following(before, null);
   }

   /** #DDL: statements such as CREATE TABLE or SHOW come from {@link DdlGrammar}; everything else from the query grammar below. */
   static List<String> following(String before, String dialect) {
      if (before.isEmpty() || !Character.isWhitespace(before.charAt(before.length() - 1)) && !before.endsWith("(")) return List.of();
      var words = HistoryIndex.tokenize(before).stream().map(HistoryIndex.Lexeme::token).toList();
      int end = words.size() - 1;
      if (end < 0) return List.of();
      if (DdlGrammar.known(dialect)) {
         var ddl = DdlGrammar.next(words, dialect);
         if (ddl != null) return ddl;
      }
      if (end < 1) return List.of();
      String dl = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      boolean grouping = dl.contains("starrocks") || dl.contains("postgres") || oracle(dl);
      if (grouping && words.get(end).equals("GROUPING") && words.get(end - 1).equals("BY")) return List.of("SETS");
      if (grouping && words.get(end).equals("BY") && words.get(end - 1).equals("GROUP")) return List.of("ROLLUP (", "CUBE (", "GROUPING SETS (");
      // A finished assignment in UPDATE ... SET leaves WHERE (and FROM where the dialect joins).
      if (words.getFirst().equals("UPDATE") && !words.contains("WHERE") && words.indexOf("SET") > 0 && words.subList(words.indexOf("SET"), end).contains("=")
            && !java.util.Set.of("=", ",", "SET", "(", "AND", "OR", "+", "-", "*", "/", "||").contains(words.get(end)))
         return dl.contains("mysql") ? List.of("WHERE") : List.of("WHERE", "FROM");
      if (words.get(end).equals("(")) return words.get(end - 1).equals("COUNT") ? List.of("*")
         : words.get(end - 1).equals("OVER") ? List.of("PARTITION BY", "ORDER BY")
         : SUBQUERY_OPENERS.contains(words.get(end - 1)) ? List.of("SELECT") : List.of();
      // Set operators and window frames: the grammar leaves one or two words.
      String last = words.get(end), prior = words.get(end - 1);
      if (last.equals("UNION")) return List.of("ALL", "DISTINCT", "SELECT");
      if (SET_OPERATORS.contains(last)) return List.of("SELECT");
      if ((last.equals("ALL") || last.equals("DISTINCT")) && (SET_OPERATORS.contains(prior) || prior.equals("UNION"))) return List.of("SELECT");
      if (last.equals("BETWEEN") && FRAME_UNITS.contains(prior)) return List.of("UNBOUNDED", "CURRENT ROW");
      if (last.equals("UNBOUNDED")) return List.of("PRECEDING", "FOLLOWING");
      if (prior.equals("WINDOW")) return List.of("AS");
      if (prior.equals("WITH") && end == 1) return List.of("AS");
      if (!endsOperand(words, end)) return List.of();
      int open = end, depth = 0;
      for (; open >= 0; open--) {
         if (words.get(open).equals(")")) depth++;
         else if (words.get(open).equals("(") && depth-- == 0) break;
      }
      // After a CTE's closing bracket the statement goes on with its main query.
      if (words.get(end).equals(")") && words.getFirst().equals("WITH") && open < 0 && activeClause(words).isEmpty()) return List.of("SELECT");
      boolean window = open > 0 && words.get(open - 1).equals("OVER");
      if (window) {
         var inside = words.subList(open, words.size());
         return inside.contains("PARTITION") && !inside.contains("ORDER") ? List.of("ORDER BY") : List.of();
      }
      return switch (activeClause(words)) {
         case "SELECT" -> words.get(end).equals(")") && windowCall(words) ? List.of("OVER (", "FROM") : List.of("FROM");
         case "FROM", "ON" -> AFTER_SOURCE;
         case "WHERE" -> List.of("GROUP BY", "ORDER BY", "LIMIT");
         case "GROUP" -> List.of("HAVING", "ORDER BY", "LIMIT");
         case "HAVING" -> List.of("ORDER BY", "LIMIT");
         case "ORDER" -> List.of("LIMIT");
         default -> List.of();
      };
   }

   /**
    * #183: DBeaver lists every dialect keyword that matches the typed letters. False for the few words (upper case) that
    * installed checks showed where their dialect rejects them; everything else stays. {@code tokens}: before the word.
    */
   static boolean offersHere(String dialect, List<String> tokens, String word, boolean function) {
      String id = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      boolean starrocks = id.contains("starrocks"), mysql = id.contains("mysql"), postgres = id.contains("postgres");
      String last = tokens.isEmpty() ? "" : tokens.getLast();
      if (word.equals("ROW_NUMBER"))
         return tokens.contains("QUALIFY") || !java.util.Set.of("WHERE", "GROUP", "HAVING").contains(activeClause(tokens));
      if (function) return true;
      if (oracle(id)) switch (word) {
         case "LIMIT", "ILIKE", "FILTER", "RECURSIVE", "CONFLICT", "NOTHING", "QUALIFY" -> { return false; }
         case "CONNECT" -> { return !tokens.isEmpty() && !last.equals("SELECT") && endsOperand(tokens, tokens.size() - 1); }
         case "MATCHED" -> { return last.equals("WHEN") || last.equals("NOT"); }
         default -> { }
      }
      return switch (word) {
         case "FILTER" -> !starrocks && !mysql && AGGREGATES.contains(closedCall(tokens));
         case "BY" -> !(last.equals("PARTITION") && activeClause(tokens).equals("FROM"));
         case "RECURSIVE" -> !starrocks && last.equals("WITH");
         case "LATERAL" -> last.equals("FROM") || last.equals("JOIN") || last.equals(",") && activeClause(tokens).equals("FROM");
         case "CONFLICT" -> last.equals("ON") && tokens.contains("INSERT");
         case "NOTHING" -> last.equals("DO");
         case "QUALIFY" -> !tokens.isEmpty() && endsOperand(tokens, tokens.size() - 1);
         case "RETURNING" -> !starrocks && !mysql;
         case "NULLS" -> !mysql;
         case "ON" -> postgres || !last.equals("DISTINCT");
         default -> true;
      };
   }

   static boolean allowsKeyword(String dialect, List<String> tokens, String keyword) {
      if (!keyword.equalsIgnoreCase("DISTINCT") || dialect == null || !dialect.toLowerCase(Locale.ROOT).contains("mysql")
            || tokens.isEmpty()) return true;
      String last = tokens.getLast();
      return !last.equals("IS") && !(last.equals("NOT") && tokens.size() > 1 && tokens.get(tokens.size() - 2).equals("IS"));
   }

   private static int statementScore(String candidate, Map<String, Integer> observations) {
      String keyword = SqlHistory.firstToken(candidate);
      return statementPrior(candidate) + observations.getOrDefault(keyword, 0);
   }

   private static int statementPrior(String candidate) {
      return (int) (candidate.equals("SELECT") ? RankingConfig.SELECT_PRIOR : RankingConfig.DEFAULT_PRIOR);
   }

   static CompletionChoices.Choice likeTemplate(Site site, String context) {
      if (site == null || site.slot() != Slot.EXPRESSION || site.prefix().isEmpty()) return null;
      String prefix = site.prefix();
      if (!"LIKE".regionMatches(true, 0, prefix, 0, prefix.length()) || prefix.length() >= 4) return null;
      String before = context.substring(0, context.length() - prefix.length());
      if (!before.matches("(?is).*\\b(?:where|having|on)\\b.*[\\p{L}_][\\p{L}\\p{N}_$]*(?:\\.[\\p{L}_][\\p{L}\\p{N}_$]*)?\\s+")) return null;
      boolean lower = prefix.equals(prefix.toLowerCase(Locale.ROOT));
      String keyword = lower ? "like" : "LIKE";
      String suffix = keyword.substring(prefix.length()) + " '%%'";
      return new CompletionChoices.Choice(suffix, keyword + " '%%'  ·  Template", null, false, null, 2);
   }

   static final java.util.Set<String> WINDOW_CALLS = java.util.Set.of(
      "COUNT", "SUM", "AVG", "MIN", "MAX", "ROW_NUMBER", "RANK", "DENSE_RANK", "LAG", "LEAD");

   private static final List<String> TEMPLATE_TOKENS = List.of(
      "BY", "ORDER", "ROLLUP", "CUBE", "NULL", "NOT", "GROUPING", "SETS", "WHEN", "OVER", "CASE", "CAST", "EXISTS", "BETWEEN", "DISTINCT", "FROM", "IN");

   static boolean dialectTemplatePrefix(String prefix) {
      return prefix.isEmpty() || TEMPLATE_TOKENS.stream()
         .anyMatch(word -> word.regionMatches(true, 0, prefix, 0, prefix.length()));
   }

   static CompletionChoices.Choice dialectTemplate(PredictionEngine.SQLContext context) {
      if (context == null || context.parser().syntax() == null || context.tokens().isEmpty()) return null;
      String dialect = context.dialect().toLowerCase(Locale.ROOT);
      boolean postgres = dialect.contains("postgres");
      boolean starrocks = dialect.contains("starrocks");
      boolean oracle = oracle(dialect);
      if (!postgres && !starrocks && !oracle && !dialect.contains("mysql") && !dialect.contains("sqlite")) return null;
      String prefix = context.partialToken();
      if (context.leftText().length() >= prefix.length() && aliasAfterAs(context.leftText().substring(0, context.leftText().length() - prefix.length()))) return null;
      if (prefix.isEmpty()) return certainTemplate(context);
      if (!prefix.matches("[A-Za-z]+")) return null;
      if (!context.rightText().isEmpty() && Character.isUnicodeIdentifierPart(context.rightText().codePointAt(0))) return null;
      var words = context.tokens();
      String last = words.getLast();
      String previous = words.size() >= 2 ? words.get(words.size() - 2) : "";
      String keyword = null;
      var slot = context.parser().syntax().slot();
      if (slot == Slot.BY && (last.equals("GROUP") || last.equals("ORDER")
            || last.equals("PARTITION") && words.size() >= 3 && previous.equals("(")
               && words.get(words.size() - 3).equals("OVER"))) keyword = "BY";
      else if (slot == Slot.EXPRESSION || slot == Slot.CLAUSE) {
         if (postgres && prefix.length() >= 2 && "DISTINCT".regionMatches(true, 0, prefix, 0, prefix.length())
               && (last.equals("IS") || last.equals("NOT") && previous.equals("IS"))) keyword = "DISTINCT FROM ";
         else if (postgres && last.equals("DISTINCT") && (previous.equals("IS")
               || previous.equals("NOT") && words.size() >= 3 && words.get(words.size() - 3).equals("IS"))) keyword = "FROM ";
         else if (last.equals("IS")) {
            if (prefix.length() < 2) return null;
            keyword = "NOT".regionMatches(true, 0, prefix, 0, prefix.length()) ? "NOT" : "NULL";
         } else if (previous.equals("IS") && last.equals("NOT")) keyword = "NULL";
         else if (last.equals("BY") && previous.equals("GROUP") && (postgres || starrocks || oracle))
            // ROLLUP and CUBE need two letters: one letter is as likely a column.
            keyword = java.util.stream.Stream.of("GROUPING SETS (", "ROLLUP (", "CUBE (")
               .filter(value -> (prefix.length() >= 2 || value.startsWith("G")) && value.regionMatches(true, 0, prefix, 0, prefix.length()))
               .findFirst().orElse(null);
         else if (last.equals("GROUPING") && previous.equals("BY") && (postgres || starrocks || oracle)
               && words.size() >= 3 && words.get(words.size() - 3).equals("GROUP")) keyword = "SETS (";
         // After the PARTITION BY list the window's only next clause is ORDER BY.
         else if (slot == Slot.EXPRESSION && context.leftText().endsWith(prefix)
               && following(context.leftText().substring(0, context.leftText().length() - prefix.length())).equals(List.of("ORDER BY"))) keyword = "ORDER BY ";
         else if (last.equals("CASE")) keyword = "WHEN";
         else if (last.equals(")") && windowCall(words) && java.util.Set.of("SELECT", "ORDER").contains(activeClause(words))) keyword = "OVER (";
         // #124: NOT IN after an operand; PostgreSQL's NOT ILIKE keeps a lone I open.
         else if (last.equals("NOT") && previous.matches("[A-Z_][A-Z0-9_]*") && (!postgres || prefix.length() >= 2)
               && java.util.Set.of("WHERE", "ON", "HAVING").contains(activeClause(words))
               && !java.util.Set.of("WHERE", "ON", "HAVING", "AND", "OR", "WHEN", "THEN", "ELSE").contains(previous)
               && "IN".regionMatches(true, 0, prefix, 0, prefix.length())) keyword = "IN (";
         else if (slot == Slot.EXPRESSION && java.util.Set.of("SELECT", "DISTINCT", "ALL", "WHERE", "HAVING",
                  "ON", "AND", "OR", "NOT", "THEN", "ELSE", ",", "(", "=").contains(last)) {
            var matches = List.of("CASE WHEN ", "CAST(", "EXISTS (").stream()
               .filter(value -> value.regionMatches(true, 0, prefix, 0, prefix.length()))
               .filter(value -> !context.rightText().stripLeading().startsWith("(") || value.endsWith("(")).toList();
            if (matches.size() == 1) keyword = matches.getFirst();
         } else if (prefix.length() >= 2
               && java.util.Set.of("WHERE", "ON", "HAVING").contains(activeClause(words))
               && (last.matches("[A-Z_][A-Z0-9_]*") || last.equals(")"))) keyword = "BETWEEN ";
      }
      if (keyword == null || keyword.length() <= prefix.length()
            || !keyword.regionMatches(true, 0, prefix, 0, prefix.length())) return null;
      if (prefix.equals(prefix.toLowerCase(Locale.ROOT))) keyword = keyword.toLowerCase(Locale.ROOT);
      String suffix = PredictionEngine.validatedInsertion(context, keyword.substring(prefix.length()));
      return suffix.isEmpty() ? null : new CompletionChoices.Choice(suffix, keyword.strip() + "  ·  SQL template", null, false);
   }

   /** True when the query text ends with {@code AS} naming an alias: a SELECT statement, not inside CAST(...). */
   static boolean aliasAfterAs(String before) {
      if (before.isEmpty() || !Character.isWhitespace(before.charAt(before.length() - 1))) return false;
      var words = HistoryIndex.tokenize(before).stream().map(HistoryIndex.Lexeme::token).toList();
      if (words.size() < 3 || !words.getLast().equals("AS") || !words.getFirst().equals("SELECT")) return false;
      int depth = 0;
      for (int i = words.size() - 1; i >= 0; i--) {
         String word = words.get(i);
         if (word.equals(")")) depth++;
         else if (word.equals("(") && depth-- == 0) return !(i > 0 && java.util.Set.of("CAST", "CONVERT", "TRY_CAST").contains(words.get(i - 1)));
      }
      return true;
   }

   /** Words after which exactly one grammar word can follow, so it is shown at once, before a letter is typed. */
   private static final java.util.Set<String> CERTAIN = java.util.Set.of("BY", "KEY", "SETS", "SELECT", "AS", "ORDER BY", "NOT EXISTS", "EXISTS", "REPLACE");

   /** The one word the grammar leaves after the caret (empty prefix), or null when there are several or it is optional. */
   static String certainNext(String before, List<String> words, String dialect) {
      if (before.isEmpty() || !Character.isWhitespace(before.charAt(before.length() - 1)) || words.isEmpty()) return null;
      String last = words.getLast();
      if (last.equals("GROUP") || last.equals("ORDER") || last.equals("DISTRIBUTED")) return "BY";
      var next = following(before, dialect);
      if (next.equals(List.of("HASH(", "RANDOM"))) return "HASH(";
      return next.size() == 1 && CERTAIN.contains(next.getFirst()) ? next.getFirst() : null;
   }

   private static CompletionChoices.Choice certainTemplate(PredictionEngine.SQLContext context) {
      String left = context.leftText();
      if (!context.rightText().isEmpty() && Character.isUnicodeIdentifierPart(context.rightText().codePointAt(0))) return null;
      String keyword = certainNext(left, context.tokens(), context.dialect());
      if (keyword == null) return null;
      int at = left.length() - 1;
      while (at >= 0 && !Character.isLetter(left.charAt(at))) at--;
      if (at >= 0 && Character.isLowerCase(left.charAt(at))) keyword = keyword.toLowerCase(Locale.ROOT);
      String suffix = PredictionEngine.validatedInsertion(context, keyword);
      return suffix.isEmpty() ? null : new CompletionChoices.Choice(suffix, keyword.strip() + "  ·  SQL template", null, false);
   }

   private static final List<String> INTERVAL_UNITS = List.of(
      "MICROSECOND", "SECOND", "MINUTE", "HOUR", "DAY", "WEEK", "MONTH", "QUARTER", "YEAR");
   private static final java.util.Set<String> OPERAND_WANTED = java.util.Set.of("SELECT", "DISTINCT", "ALL", "FROM", "WHERE",
      "ON", "HAVING", "AND", "OR", "NOT", "CASE", "WHEN", "THEN", "ELSE", "AS", "IS", "IN", "LIKE", "BETWEEN", "BY", "INTERVAL", "QUALIFY");
   /** Words that continue an operand already written; never the first word of one. */
   private static final java.util.Set<String> OPERAND_CONTINUATIONS = java.util.Set.of(
      "AS", "AND", "OR", "IN", "BETWEEN", "LIKE", "IS NULL", "IS NOT NULL", "DESC", "ASC", "END", "THEN", "ELSE");
   private static final java.util.Set<String> CONDITION_START = java.util.Set.of("WHERE", "ON", "HAVING", "AND", "OR", "NOT", "(");

   /**
    * The word that grammar or a built-in function settles with no learned history, as the text still to insert; empty
    * otherwise. Consulted only after history and the model have nothing.
    */
   static String grammarFact(PredictionEngine.SQLContext context, Collection<String> columns, boolean completeColumns) {
      return grammarFact(context, columns, completeColumns, "");
   }

   /** As above; {@code version}: the server's product version, which gates newer Oracle words. */
   static String grammarFact(PredictionEngine.SQLContext context, Collection<String> columns, boolean completeColumns, String version) {
      if (context == null) return "";
      String cteColumn = unboundCteColumn(context.leftText());
      if (!cteColumn.isEmpty()) return PredictionEngine.validInsertion(context, cteColumn) ? cteColumn : "";
      if (context.parser().syntax() == null || context.tokens().isEmpty()) return "";
      String structure = structureFact(context, columns, completeColumns);
      if (!structure.isEmpty()) return structure;
      String prefix = context.partialToken();
      if (!prefix.matches("[A-Za-z]+") || !context.leftText().endsWith(prefix)
            || !context.rightText().isEmpty() && Character.isUnicodeIdentifierPart(context.rightText().codePointAt(0))) return "";
      String typed = prefix.toUpperCase(Locale.ROOT);
      String dialect = context.dialect().toLowerCase(Locale.ROOT);
      boolean mysql = dialect.contains("mysql") || dialect.contains("maria") || dialect.contains("starrocks");
      var words = context.tokens();
      int end = words.size() - 1;
      String last = words.get(end);
      // A column that could still be meant wins over a built-in word.
      var target = context.parser().target();
      boolean columnPossible = target != null && (!completeColumns && target.localColumns() == null
         || (target.localColumns() == null ? columns : target.localColumns()).stream()
            .anyMatch(name -> name.regionMatches(true, 0, prefix, 0, prefix.length())));
      String word = dialect.contains("postgres") && !columnPossible ? postgresWord(words, typed, version) : null;
      if (word == null && oracle(dialect) && !columnPossible) word = oracleWord(words, typed, version);
      if (word != null) {
         // PostgreSQL or Oracle grammar, decided above.
      } else if (mysql && end > 0 && last.equals("NUMBER") && words.get(end - 1).equals("INTERVAL")) {
         var units = INTERVAL_UNITS.stream().filter(unit -> unit.startsWith(typed)).toList();
         if (units.size() == 1) word = units.getFirst();
      } else if (typed.length() >= 3 && mysql && !columnPossible && "CURDATE".startsWith(typed)
            && (last.equals("=") || last.equals("<") || last.equals(">"))) {
         word = "CURDATE()";
      } else if (typed.length() >= 3 && (mysql || dialect.contains("postgres")) && !columnPossible && "INTERVAL".startsWith(typed)
            && end > 0 && (last.equals("+") || last.equals("-")) && endsOperand(words, end - 1)) {
         word = "INTERVAL";
      } else if (typed.length() >= 2 && "FROM".startsWith(typed) && selectListEnds(words)) {
         word = "FROM";
      } else if (typed.length() >= 3 && "LIKE".startsWith(typed) && conditionOperand(words)) {
         word = "LIKE";
      } else if (typed.length() >= 3 && dialect.contains("postgres") && "ILIKE".startsWith(typed) && conditionOperand(words)) {
         word = "ILIKE";
      } else if (typed.length() >= 2 && dialect.contains("starrocks") && (last.equals("LEFT") || last.equals("RIGHT"))
            && java.util.Set.of("FROM", "ON").contains(activeClause(words))
            && ("ANTI".startsWith(typed) || "SEMI".startsWith(typed))) {
         word = "ANTI".startsWith(typed) ? "ANTI" : "SEMI";
      } else if (typed.length() >= 3 && dialect.contains("starrocks") && !columnPossible && "LATERAL".startsWith(typed)
            && (last.equals("JOIN") && end > 0 && words.get(end - 1).equals("CROSS")
               || last.equals(",") && activeClause(words).equals("FROM"))) {
         word = "LATERAL";
      } else {
         String clause = activeClause(words);
         boolean operand = !last.equals("AS") && endsOperand(words, end);
         if (operand && "JOIN".startsWith(typed) && typed.length() >= 2 && (clause.equals("FROM") || clause.equals("ON"))) word = "JOIN";
         else if (typed.equals("O") && joinedAlias(words)) word = "ON";
         // #181: with an alias already written two letters suffice; without one they may still be that alias.
         else if (operand && typed.length() >= 2 && (clause.equals("FROM") || clause.equals("ON"))
               && ("LEFT".startsWith(typed) || "RIGHT".startsWith(typed))
               && (typed.length() >= 3 || end > 0 && !words.get(end - 1).equals("JOIN")
                  && (words.get(end - 1).equals("AS") || endsOperand(words, end - 1)))) word = "LEFT".startsWith(typed) ? "LEFT" : "RIGHT";
         // PostgreSQL and StarRocks: NULLS FIRST|LAST after a sort key.
         else if (operand && typed.length() >= 2 && clause.equals("ORDER") && "NULLS".startsWith(typed)
               && (dialect.contains("postgres") || dialect.contains("starrocks"))) word = "NULLS";
         else if (operand && typed.length() >= 3 && java.util.Set.of("FROM", "WHERE", "ON").contains(clause) && "GROUP".startsWith(typed)) word = "GROUP";
         else if (operand && typed.length() >= 3 && java.util.Set.of("FROM", "WHERE", "ON", "GROUP", "HAVING").contains(clause)
               && "ORDER".startsWith(typed)) word = "ORDER";
         // StarRocks 2.5+: QUALIFY follows FROM or WHERE.
         else if (operand && typed.length() >= 2 && dialect.contains("starrocks") && java.util.Set.of("FROM", "WHERE").contains(clause)
               && "QUALIFY".startsWith(typed)) word = "QUALIFY";
         else if (operand && typed.length() >= 2 && clause.equals("ORDER") && "DESC".startsWith(typed)) word = "DESC";
         else if (typed.length() >= 2 && (clause.equals("ORDER") || clause.equals("GROUP")) && (last.equals("BY") || last.equals(","))
               && columns.stream().noneMatch(name -> name.regionMatches(true, 0, prefix, 0, prefix.length()))) {
            String suffix = selectAliasSuffix(context.leftText(), prefix);
            return suffix.isEmpty() || !PredictionEngine.validInsertion(context, suffix) ? "" : suffix;
         }
      }
      if (word == null || word.length() <= typed.length()) return "";
      String suffix = word.substring(typed.length());
      if (prefix.equals(prefix.toLowerCase(Locale.ROOT))) suffix = suffix.toLowerCase(Locale.ROOT);
      return PredictionEngine.validInsertion(context, suffix) ? suffix : "";
   }

   /** The only Oracle word the statement allows for {@code typed}; three letters after an operand, where an alias fits. */
   private static String oracleWord(List<String> words, String typed, String version) {
      int end = words.size() - 1;
      boolean alias = endsOperand(words, end) && !words.getFirst().equals("MERGE")
         && !java.util.Set.of("START", "CONNECT", "NOCYCLE", "SIBLINGS", "FETCH", "FIRST", "NEXT", "ROWS", "ROW", "PERCENT", "WITHIN",
            "NUMBER", ")").contains(words.get(end));
      if (typed.length() < (alias ? 3 : 2)) return null;
      var matches = oracleNext(words, version).stream().filter(word -> word.startsWith(typed)).toList();
      // One word at a time, like GROUP and ORDER; the list rows carry the whole phrase.
      var first = matches.stream().map(word -> word.split(" ")[0]).distinct().toList();
      return first.size() == 1 ? first.getFirst() : null;
   }

   /** #152: the one word a half-written construct ({@link SqlStructures}) leaves, as the text still to insert. */
   private static String structureFact(PredictionEngine.SQLContext context, Collection<String> columns, boolean completeColumns) {
      String prefix = context.partialToken();
      if (!context.rightText().isBlank() && !context.rightText().startsWith(")")) return "";
      var offers = SqlStructures.offers(context.leftText(), prefix, context.dialect()).stream().filter(offer -> !offer.skeleton()).toList();
      if (offers.isEmpty() || offers.stream().anyMatch(SqlStructures.Offer::open)) return "";
      String word = offers.getFirst().text();
      if (prefix.isEmpty()) {
         if (!offers.getFirst().certain()) return "";
      } else {
         var target = context.parser().target();
         if (prefix.length() < 2 || target != null && (!completeColumns && target.localColumns() == null
               || (target.localColumns() == null ? columns : target.localColumns()).stream()
                  .anyMatch(name -> name.regionMatches(true, 0, prefix, 0, prefix.length())))) return "";
         // The typed letters must leave one first word.
         String first = word.split(" ")[0];
         if (!offers.stream().allMatch(offer -> offer.text().split(" ")[0].equalsIgnoreCase(first))) return "";
         if (offers.size() > 1) word = first;
      }
      // Of a phrase only the next word is certain: FULL JOIN or FULL OUTER JOIN, AS ( or PostgreSQL's AS MATERIALIZED (.
      word = word.split(" ")[0];
      if (word.length() <= prefix.length()) return "";
      // #182: UNION ALL stays a PostgreSQL-only ghost; StarRocks keeps it as a list row.
      if (word.equalsIgnoreCase("ALL") && !context.dialect().toLowerCase(Locale.ROOT).contains("postgres")) return "";
      String suffix = word.substring(prefix.length());
      return PredictionEngine.validInsertion(context, suffix) ? suffix : "";
   }

   // postgresql.org/docs/current/functions-aggregate.html and sqlite.org/lang_aggfunc.html; WITHIN stands for WITHIN GROUP (...).
   // ponytail: user-defined aggregates get no FILTER; read the catalog kind if that is ever missed.
   private static final java.util.Set<String> AGGREGATES = java.util.Set.of("COUNT", "SUM", "AVG", "MIN", "MAX",
      "ARRAY_AGG", "STRING_AGG", "JSON_AGG", "JSONB_AGG", "JSON_OBJECT_AGG", "JSONB_OBJECT_AGG", "BOOL_AND", "BOOL_OR",
      "ANY_VALUE", "EVERY", "BIT_AND", "BIT_OR", "BIT_XOR", "XMLAGG", "RANGE_AGG", "RANGE_INTERSECT_AGG", "JSON_ARRAYAGG",
      "JSON_OBJECTAGG", "JSON_AGG_STRICT", "JSONB_AGG_STRICT", "JSON_OBJECT_AGG_STRICT", "JSONB_OBJECT_AGG_STRICT",
      "JSON_OBJECT_AGG_UNIQUE", "JSONB_OBJECT_AGG_UNIQUE", "JSON_OBJECT_AGG_UNIQUE_STRICT", "JSONB_OBJECT_AGG_UNIQUE_STRICT",
      "CORR", "COVAR_POP", "COVAR_SAMP", "REGR_AVGX", "REGR_AVGY", "REGR_COUNT", "REGR_INTERCEPT", "REGR_R2", "REGR_SLOPE",
      "REGR_SXX", "REGR_SXY", "REGR_SYY", "STDDEV", "STDDEV_POP", "STDDEV_SAMP", "VARIANCE", "VAR_POP", "VAR_SAMP",
      "GROUP_CONCAT", "TOTAL", "JSON_GROUP_ARRAY", "JSON_GROUP_OBJECT", "WITHIN");
   private static final java.util.Set<String> POSTGRES_WINDOW_ONLY = java.util.Set.of("ROW_NUMBER", "RANK", "DENSE_RANK",
      "PERCENT_RANK", "CUME_DIST", "NTILE", "LAG", "LEAD", "FIRST_VALUE", "LAST_VALUE", "NTH_VALUE");

   /**
    * #182: PostgreSQL words that the written statement settles (ON CONFLICT 9.5+, FILTER 9.4+, the rest older); null when
    * none does.
    */
   private static String postgresWord(List<String> words, String typed, String version) {
      if (typed.length() < 2) return null;
      int end = words.size() - 1;
      String last = words.get(end), previous = end > 0 ? words.get(end - 1) : "";
      boolean insert = words.getFirst().equals("INSERT"), three = typed.length() >= 3;
      boolean conflict = insert && words.contains("CONFLICT");
      if (words.getFirst().equals("MERGE")) {
         var matches = oracleAtLeast(version, "15") ? postgresMerge(words).stream().filter(next -> next.startsWith(typed)).toList()
            : List.<String>of();
         if (matches.size() == 1) return matches.getFirst();
      }
      String word = null;
      if (insert && !conflict && last.equals("ON") && !words.contains("JOIN")) word = "CONFLICT";
      else if (conflict && last.equals("DO")) word = "NOTHING".startsWith(typed) ? "NOTHING" : "UPDATE";
      else if (conflict && last.equals("UPDATE") && previous.equals("DO")) word = "SET";
      else if (three && conflict && words.contains("SET") && (last.equals("=") || last.equals("("))) word = "EXCLUDED";
      else if (three && end == 0 && last.equals("WITH")) word = "RECURSIVE";
      else if (last.equals("UNION")) word = "ALL";
      else if (three && (last.equals("JOIN") || last.equals(",") && activeClause(words).equals("FROM"))) word = "LATERAL";
      else if (last.equals("(") && previous.equals("FILTER")) word = "WHERE";
      else if (last.equals("WITHIN")) word = "GROUP";
      else if (three && "RETURNING".startsWith(typed) && returningFits(words)) word = "RETURNING";
      else if (last.equals(")")) {
         String call = closedCall(words);
         if (three && "WITHIN".startsWith(typed) && java.util.Set.of("PERCENTILE_CONT", "PERCENTILE_DISC", "MODE").contains(call))
            word = "WITHIN";
         else if (AGGREGATES.contains(call) && "FILTER".startsWith(typed)) word = "FILTER";
         else if (POSTGRES_WINDOW_ONLY.contains(call)) word = "OVER";
      }
      if (word == null && three && "WINDOW".startsWith(typed) && endsOperand(words, end) && !last.equals("AS")
            && java.util.Set.of("FROM", "WHERE", "GROUP", "HAVING").contains(activeClause(words))) {
         // Only a statement that already refers to a named window (OVER w) needs the clause.
         for (int i = 0; i < end; i++) if (words.get(i).equals("OVER") && !words.get(i + 1).equals("(")) return "WINDOW";
      }
      return word != null && word.startsWith(typed) ? word : null;
   }

   /** The name of the call that the last word, {@code )}, closes; "WITHIN" for {@code WITHIN GROUP (...)}; else empty. */
   private static String closedCall(List<String> words) {
      int open = words.size() - 1, depth = 0;
      if (open < 0 || !words.get(open).equals(")")) return "";
      for (; open > 0; open--) {
         if (words.get(open).equals(")")) depth++;
         else if (words.get(open).equals("(") && --depth == 0) break;
      }
      String call = open > 0 ? words.get(open - 1) : "";
      return call.equals("GROUP") && open > 1 && words.get(open - 2).equals("WITHIN") ? "WITHIN" : call;
   }

   /** The end of an INSERT's VALUES or of an UPDATE's or DELETE's condition, outside any bracket. */
   private static boolean returningFits(List<String> words) {
      int end = words.size() - 1;
      if (words.stream().filter("("::equals).count() != words.stream().filter(")"::equals).count()
            || words.get(end).equals("AS") || !endsOperand(words, end)) return false;
      return switch (words.getFirst()) {
         case "INSERT" -> words.get(end).equals(")") && words.contains("VALUES") && !words.contains("CONFLICT");
         case "UPDATE", "DELETE" -> words.contains("WHERE");
         default -> false;
      };
   }

   /** postgresql.org/docs/15/sql-merge.html: the words a MERGE (PostgreSQL 15+) allows next. */
   private static List<String> postgresMerge(List<String> words) {
      int end = words.size() - 1;
      String last = words.get(end), previous = end > 0 ? words.get(end - 1) : "";
      if (last.equals("MERGE")) return List.of("INTO");
      if (last.equals("WHEN") && words.contains("USING")) return List.of("MATCHED", "NOT");
      if (last.equals("NOT") && previous.equals("WHEN")) return List.of("MATCHED");
      if (last.equals("MATCHED")) return List.of("THEN", "AND");
      if (last.equals("THEN") && previous.equals("MATCHED"))
         return end > 1 && words.get(end - 2).equals("NOT") ? List.of("INSERT", "DO") : List.of("UPDATE", "DELETE", "DO");
      if (last.equals("DO") && previous.equals("THEN")) return List.of("NOTHING");
      if (last.equals("UPDATE") && previous.equals("THEN")) return List.of("SET");
      return !words.contains("USING") && words.contains("INTO") && !last.equals("INTO") && !last.equals("AS") && endsOperand(words, end)
         ? List.of("USING") : List.of();
   }

   private static final java.util.regex.Pattern SINGLE_CTE =
      java.util.regex.Pattern.compile("(?is)^\\s*WITH\\s+\\w+\\s+AS\\s*\\(");
   private static final java.util.regex.Pattern QUALIFIED_TAIL = java.util.regex.Pattern.compile("\\b([A-Za-z_]\\w*)\\.([A-Za-z_]\\w+)$");

   /**
    * #163: {@code alias.pre|} in the main query of a single CTE, before the alias is declared: the CTE's only output
    * alias with that prefix.
    */
   private static String unboundCteColumn(String left) {
      var head = SINGLE_CTE.matcher(left);
      var tail = QUALIFIED_TAIL.matcher(left);
      if (!head.find() || !tail.find()) return "";
      int end = head.end();
      for (int depth = 1; end < left.length() && depth > 0; end++) {
         if (left.charAt(end) == '(') depth++;
         else if (left.charAt(end) == ')') depth--;
      }
      if (end >= tail.start() || left.substring(end).stripLeading().startsWith(",")
            || java.util.regex.Pattern.compile("(?i)\\b(FROM|JOIN)\\s+[\\w.]+\\s+(AS\\s+)?" + tail.group(1) + "\\b")
               .matcher(left).find()) return "";
      return selectAliasSuffix(left.substring(head.end(), end), tail.group(2));
   }

   /** {@code JOIN [schema.]table alias} just typed: only the join condition may start with O. */
   private static boolean joinedAlias(List<String> words) {
      int i = words.size() - 1;
      if (i < 2 || !endsOperand(words, i) || words.get(i - 1).equals(".")) return false;
      i -= words.get(i - 1).equals("AS") ? 2 : 1;
      if (i < 1 || !endsOperand(words, i)) return false;
      while (i >= 2 && words.get(i - 1).equals(".")) i -= 2;
      return i >= 1 && words.get(i - 1).equals("JOIN");
   }

   private static final java.util.regex.Pattern SELECT_ALIAS =
      java.util.regex.Pattern.compile("(?i)\\bAS\\s+([a-z_]\\w*)\\s*(?=,|\\bFROM\\b)");

   /** The rest of the only select-list alias that starts with {@code prefix}. */
   private static String selectAliasSuffix(String left, String prefix) {
      var names = SELECT_ALIAS.matcher(left).results().map(match -> match.group(1))
         .filter(name -> name.regionMatches(true, 0, prefix, 0, prefix.length())).distinct().toList();
      return names.size() == 1 ? names.getFirst().substring(prefix.length()) : "";
   }

   static boolean endsOperand(List<String> words, int i) {
      String word = words.get(i);
      if (word.equals(")") || word.startsWith("`")) return true;
      if (word.equals("*")) return i > 0 && java.util.Set.of(".", ",", "SELECT", "DISTINCT").contains(words.get(i - 1));
      return word.matches("[A-Z_][A-Z0-9_$]*") && !OPERAND_WANTED.contains(word);
   }

   /** A complete select item of a SELECT that has no FROM yet, outside any call parenthesis and CASE. */
   private static boolean selectListEnds(List<String> words) {
      if (!endsOperand(words, words.size() - 1)) return false;
      int depth = 0, cases = 0;
      for (int i = words.size() - 1; i >= 0; i--) {
         String word = words.get(i);
         if (word.equals(")")) depth++;
         else if (word.equals("(") && depth-- == 0) return false;
         else if (depth > 0) continue;
         else if (word.equals("END")) cases++;
         else if (word.equals("CASE") && cases-- == 0) return false;
         else if (word.equals("SELECT")) return true;
         else if (word.equals("FROM") || word.equals(";")) return false;
      }
      return false;
   }

   /** The last operand (a column or a function call) opens a condition, so a predicate operator is due. */
   private static boolean conditionOperand(List<String> words) {
      if (!java.util.Set.of("WHERE", "ON", "HAVING").contains(activeClause(words))) return false;
      int i = words.size() - 1;
      if (words.get(i).equals("NOT")) i--;
      if (i < 1 || !endsOperand(words, i)) return false;
      if (words.get(i).equals(")")) {
         for (int depth = 0; i >= 0; i--) {
            if (words.get(i).equals(")")) depth++;
            else if (words.get(i).equals("(") && --depth == 0) break;
         }
         // Only a call: IN (...), EXISTS (...) and a bracketed condition are already predicates.
         if (--i < 1 || !endsOperand(words, i) || words.get(i).equals("EXISTS")) return false;
      }
      while (i >= 2 && words.get(i - 1).equals(".")) i -= 2;
      return i >= 1 && CONDITION_START.contains(words.get(i - 1));
   }

   static String activeClause(List<String> words) {
      int depth = 0;
      for (int i = words.size() - 1; i >= 0; i--) {
         String word = words.get(i);
         if (word.equals(")")) depth++;
         else if (word.equals("(") && depth-- == 0) return "";
         else if (depth == 0 && java.util.Set.of("SELECT", "FROM", "WHERE", "ON", "HAVING", "GROUP", "ORDER").contains(word))
            return word;
      }
      return "";
   }

   private static boolean windowCall(List<String> words) {
      int depth = 0;
      for (int i = words.size() - 1; i > 0; i--) {
         if (words.get(i).equals(")")) depth++;
         if (words.get(i).equals("(") && --depth == 0) return WINDOW_CALLS.contains(words.get(i - 1));
      }
      return false;
   }

   /** {@code withMain}: the SELECT list of a WITH statement's main query, which consumes CTEs no template can know. */
   record Site(String prefix, SqlSyntax.Slot slot, boolean withMain) {
      Site(String prefix, SqlSyntax.Slot slot) { this(prefix, slot, false); }
   }

   static enum Slot {
      START,
      SELECT_LIST,
      SELECT_FROM,
      RELATION,
      EXPRESSION,
      CLAUSE,
      BY,
      INTO,
      JOIN;
   }
}
