package dev.sqlghost;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

import static dev.sqlghost.RankingConfig.*;

final class PredictionEngine {
   private final HistoryIndex history;
   PredictionEngine(HistoryIndex history) { this.history = history; }
   /** Whether exact history may replay through a literal using the single learned value for that comparison (#50). */
   volatile java.util.function.BooleanSupplier replayValues = () -> false;

   enum TokenType { KEYWORD, TABLE, COLUMN, ALIAS, ALIAS_DECLARATION, ALIAS_REFERENCE, OPERATOR, CTE, OTHER }
   enum ParserConfidence { SCOPED_TOKEN_ANALYSIS, INCOMPLETE }
   enum Origin { GRAMMAR, METADATA, EXACT_HISTORY, TEMPLATE, NGRAM, GRAPH }
   record SQLContext(String connectionId, String dialect, String activeSchema, String statement, int cursorOffset,
         String leftText, String rightText, List<String> tokens, List<String> normalizedTokens,
         String partialToken, HistoryIndex.Site site, java.util.Set<TokenType> expectedTokenTypes,
         List<String> visibleSources, List<String> visibleAliases, List<String> visibleColumns, List<String> visibleCTEs,
         String scopeId, ParserConfidence parserConfidence, SqlCompletionContext.Analysis parser,
         String historyCatalog, String historySchema) {}
   record Candidate(String token, String insertionText, TokenType tokenType, String objectId, String sourceId,
         boolean deterministic, boolean metadataVerified, boolean uniqueVerified) {
      Candidate(String token, String insertionText, TokenType tokenType, String objectId, String sourceId,
            boolean deterministic, boolean metadataVerified) {
         this(token, insertionText, tokenType, objectId, sourceId, deterministic, metadataVerified, false);
      }
   }
   record Ranked(Candidate candidate, List<Origin> origins, double lexicalScore, double historyProbability,
         double templateProbability, double graphScore, double markovProbability, double exactProbability,
         long rawContextObservations, long exactHistoryRecency, double finalScore) {}
   record Result(String insertionText, double score, List<Ranked> explanation) {
      static final Result EMPTY = new Result("", 0, List.of());
   }

   static SQLContext context(String connection, String dialect, String schema, String sql, int cursor, String scopeId) {
      return context(connection, dialect, schema, sql, cursor, scopeId, null, null);
   }

   static SQLContext scopedContext(String connection, String dialect, String catalog, String schema, String sql, int cursor, String scopeId) {
      return context(connection, dialect, schema, sql, cursor, scopeId, catalog, schema);
   }

   private static SQLContext context(String connection, String dialect, String schema, String sql, int cursor, String scopeId,
         String historyCatalog, String historySchema) {
      var parser = SqlCompletionContext.analyzeStatement(sql, cursor, false, dialect);
      if (parser == null) return null;
      String left = sql.substring(0, cursor);
      String partial = parser.target() != null ? parser.target().prefix() : parser.syntax() == null ? "" : parser.syntax().prefix();
      var words = HistoryIndex.tokenize(left.substring(0, left.length() - partial.length()));
      var normalized = SqlCompletionContext.normalizeAliases(sql, words);
      var site = HistoryIndex.site(sql, cursor - partial.length());
      var expected = java.util.EnumSet.noneOf(TokenType.class);
      if (parser.syntax() != null && parser.syntax().slot() != SqlSyntax.Slot.RELATION) expected.add(TokenType.KEYWORD);
      if (!parser.visibleAliases().isEmpty()) expected.add(TokenType.ALIAS);
      var target = parser.target();
      if (target != null) expected.add(target.tableSearch() ? TokenType.TABLE
         : target.localColumns() == null ? TokenType.COLUMN : TokenType.CTE);
      List<String> columns = target != null && target.localColumns() != null ? target.localColumns() : List.of();
      return new SQLContext(connection, dialect, schema, sql, cursor, left, sql.substring(cursor),
         words.stream().map(HistoryIndex.Lexeme::token).toList(), normalized, partial, site, java.util.Set.copyOf(expected),
         site.sources(), parser.visibleAliases(), columns, SqlCompletionContext.visibleCtes(sql, cursor), scopeId,
         expected.isEmpty() ? ParserConfidence.INCOMPLETE : ParserConfidence.SCOPED_TOKEN_ANALYSIS, parser, historyCatalog, historySchema);
   }

   static List<Candidate> candidates(SQLContext context, List<String> verifiedNames,
         java.util.Collection<String> functions, java.util.Collection<String> dialectKeywords) {
      return candidates(context, verifiedNames, functions, dialectKeywords, false);
   }

   static List<Candidate> candidates(SQLContext context, List<String> verifiedNames,
         java.util.Collection<String> functions, java.util.Collection<String> dialectKeywords, boolean completeMetadata) {
      var result = new ArrayList<Candidate>();
      var analysis = context.parser();
      String prefix = context.partialToken();
      var target = analysis.target();
      if (target != null) {
         var names = target.localColumns() == null ? verifiedNames : target.localColumns();
         TokenType kind = target.tableSearch() ? TokenType.TABLE : target.localColumns() != null ? TokenType.CTE : TokenType.COLUMN;
         String source = target.tableSearch() ? "" : SchemaGraph.canonical(
            target.relation().schema() == null ? context.activeSchema() : target.relation().schema().key(), target.relation().table().key());
         var matching = names.stream().distinct().filter(name -> name.length() > prefix.length() && lexicalScore(prefix, name) > 0).toList();
         boolean unique = matching.size() == 1 && (completeMetadata || target.localColumns() != null);
         for (String name : matching) {
               String schema = target.schema() == null ? context.activeSchema() : target.schema().key();
               String id = source.isEmpty() ? SchemaGraph.canonical(schema, name.toLowerCase(Locale.ROOT)) : source + "." + HistoryIndex.key(name);
               result.add(new Candidate(name, name.substring(prefix.length()), kind, id, source, false, true, unique));
         }
      }
      var site = analysis.syntax();
      if (site != null && site.slot() != SqlSyntax.Slot.START && site.slot() != SqlSyntax.Slot.SELECT_LIST
            && site.slot() != SqlSyntax.Slot.SELECT_FROM) {
         boolean deterministic = site.slot() == SqlSyntax.Slot.BY || site.slot() == SqlSyntax.Slot.INTO || site.slot() == SqlSyntax.Slot.JOIN;
         for (var choice : SqlSyntax.choices(site, functions, true, context.leftText(), context.dialect(), List.of(), dialectKeywords)) {
            String token = SqlHistory.firstToken(prefix + choice.suffix()).strip();
            if (token.length() <= prefix.length() || !grammarAllows(context, token)) continue;
            String suffix = token.substring(prefix.length());
            if (prefix.isEmpty() && !context.leftText().isEmpty() &&
                  Character.isJavaIdentifierPart(context.leftText().charAt(context.leftText().length()-1))) suffix = " " + suffix;
            result.add(new Candidate(token, suffix, TokenType.KEYWORD, HistoryIndex.key(token), "",
               deterministic || safeSimpleClause(context, token) || safeIsCompletion(context, token), false));
         }
      }
      for (var alternative : CompletionChoices.predicateAliases(analysis)) {
         String name = analysis.visibleAliases().stream()
            .filter(alias -> alternative.label().startsWith(alias + ".")).findFirst().orElse(null);
         if (name != null) result.add(new Candidate(name, alternative.suffix(), TokenType.ALIAS, name, "", false, false));
      }
      return List.copyOf(result);
   }

   static List<Candidate> candidates(SQLContext context, List<String> verifiedNames,
         java.util.Collection<String> functions, java.util.Collection<String> dialectKeywords,
         boolean completeMetadata, boolean requireComplete) {
      var target = context.parser().target();
      if (requireComplete && target != null && target.localColumns() == null && !completeMetadata)
         return candidates(context, List.of(), functions, dialectKeywords, false).stream()
            .filter(candidate -> candidate.tokenType() == TokenType.KEYWORD && candidate.deterministic()).toList();
      return candidates(context, verifiedNames, functions, dialectKeywords, completeMetadata);
   }

   private static boolean safeIsCompletion(SQLContext context, String token) {
      if (context.partialToken().isEmpty() || !context.rightText().isBlank()) return false;
      if (context.partialToken().length() == 1 && !token.equalsIgnoreCase("TRUE") && !token.equalsIgnoreCase("FALSE")) return false;
      var words = context.tokens();
      if (words.isEmpty()) return false;
      String last = words.getLast();
      boolean is = last.equals("IS") || last.equals("NOT") && words.size() > 1 && words.get(words.size() - 2).equals("IS");
      return is && grammarAllows(context, token);
   }

   private static boolean safeSimpleClause(SQLContext context, String token) {
      var words = context.tokens();
      boolean afterCondition = token.equalsIgnoreCase("LIMIT") && context.parser().syntax().slot() == SqlSyntax.Slot.EXPRESSION
         && words.contains("WHERE") && !words.isEmpty() && List.of("NUMBER", "STRING", "TRUE", "FALSE", "NULL").contains(words.getLast());
      if (context.parser().syntax().slot() != SqlSyntax.Slot.CLAUSE && !afterCondition
            || context.partialToken().length() < 3 || !context.rightText().isBlank()) return false;
      if (!words.contains("FROM") || !java.util.Collections.disjoint(words,
            List.of("(", ")", "JOIN", "OFFSET", "FETCH", "INTERSECT", "EXCEPT", "RETURNING", "FOR", "WINDOW", "QUALIFY"))) return false;
      return switch (token.toUpperCase(Locale.ROOT)) {
         case "WHERE" -> java.util.Collections.disjoint(words, List.of("WHERE", "GROUP", "HAVING", "ORDER", "LIMIT", "UNION"));
         case "GROUP" -> java.util.Collections.disjoint(words, List.of("GROUP", "HAVING", "ORDER", "LIMIT", "UNION"));
         case "ORDER" -> java.util.Collections.disjoint(words, List.of("ORDER", "LIMIT", "UNION"));
         case "LIMIT" -> context.partialToken().length() >= 4 && words.getFirst().equals("SELECT")
            && java.util.Collections.disjoint(words, List.of("LIMIT", "UNION"))
            && List.of("postgres", "mysql", "sqlite", "starrocks").stream()
               .anyMatch(name -> context.dialect().toLowerCase(Locale.ROOT).contains(name));
         default -> false;
      };
   }

   private static boolean grammarAllows(SQLContext context, String word) {
      var tokens = context.tokens();
      if (!SqlSyntax.allowsKeyword(context.dialect(), tokens, word)) return false;
      String last = tokens.isEmpty() ? "" : tokens.getLast();
      String candidate = word.toUpperCase(Locale.ROOT);
      // #161: after AS the user names an alias; only CREATE ... AS SELECT continues with a keyword.
      if (last.equals("AS") && !insideCast(tokens)) return candidate.startsWith("SELECT") || candidate.startsWith("WITH");
      if (last.equals("IS")) return java.util.Set.of("NULL", "NOT", "TRUE", "FALSE", "DISTINCT").contains(candidate);
      if (last.equals("NOT") && tokens.size() >= 2 && tokens.get(tokens.size()-2).equals("IS"))
         return java.util.Set.of("NULL", "TRUE", "FALSE", "DISTINCT").contains(candidate);
      // A sort modifier follows a sort expression, never the BY, comma or operator that still waits for one (#43).
      if (SORT_MODIFIERS.contains(candidate)) return !tokens.isEmpty() && !EXPRESSION_PENDING.contains(last);
      return true;
   }

   private static final java.util.Set<String> SORT_MODIFIERS = java.util.Set.of("ASC", "DESC", "NULLS");
   private static final java.util.Set<String> EXPRESSION_PENDING = java.util.Set.of("BY", ",", "(", "SELECT", "DISTINCT", "WHERE",
      "HAVING", "ON", "AND", "OR", "NOT", "CASE", "WHEN", "THEN", "ELSE", "=", "<", ">", "+", "-", "*", "/", "%", "ASC", "DESC", "NULLS");

   static Map<String,List<SchemaGraph.Edge>> ownershipGraph(List<Candidate> candidates) {
      Map<String,List<SchemaGraph.Edge>> graph = new LinkedHashMap<>();
      for (Candidate candidate : candidates) {
         if (candidate.tokenType() != TokenType.COLUMN || !candidate.metadataVerified()) continue;
         graph.computeIfAbsent(candidate.sourceId(), ignored -> new ArrayList<>())
            .add(SchemaGraph.Edge.observed(candidate.objectId(), SchemaGraph.RelationType.OWNERSHIP, 0, 0, 0));
      }
      return graph;
   }

   List<Ranked> distribution(SQLContext context, List<Candidate> offered, Map<String,List<SchemaGraph.Edge>> graph, long now) {
      return distribution(context, offered, SchemaGraph.asGraph(graph), now);
   }

   List<Ranked> distribution(SQLContext context, List<Candidate> offered,
         org.jgrapht.Graph<String,org.jgrapht.graph.DefaultWeightedEdge> graph, long now) {
      var valid = new LinkedHashMap<List<String>, Candidate>();
      for (Candidate candidate : offered) {
         if (!semanticValid(context, candidate) || lexicalScore(context.partialToken(), candidate.token()) == 0) continue;
         valid.putIfAbsent(List.of(candidate.tokenType().name(), candidate.objectId(), candidate.insertionText()), candidate);
      }
      if (valid.isEmpty()) return List.of();
      var candidates = new ArrayList<>(valid.values());
      var allKeys = candidates.stream().map(c -> HistoryIndex.key(c.token())).toList();
      var normalizedKeys = candidates.stream().map(candidate -> normalizedCandidate(context, candidate)).toList();
      var evidence = history.lookup(context.connectionId(), context.dialect(), context.historyCatalog(), context.historySchema(), context.site(), context.tokens(),
         context.normalizedTokens(), allKeys, normalizedKeys, now);
      // The user declares an alias here; aliases are not statistical candidates, so stop instead of skipping it.
      if (evidence.aliasSlot()) return List.of();
      // With nothing typed, history that continued here only with non-candidates gives no evidence for any candidate (#43).
      // A typed prefix has already excluded those continuations itself.
      if (evidence.unsupported() && context.partialToken().isEmpty()) return List.of();
      int count = candidates.size();
      double[] prior = new double[count], lexical = new double[count], graphScores = new double[count];
      var localGraph = SchemaGraph.asGraph(ownershipGraph(candidates));
      var graphSources = context.site().sources().stream().map(source -> SchemaGraph.canonical(context.activeSchema(), source)).toList();
      var relevance = SchemaGraph.scores(graph, localGraph, graphSources);
      for (int n = 0; n < count; n++) {
         var candidate = candidates.get(n);
         prior[n] = context.site().clause().equals("START") && candidate.token().equalsIgnoreCase("SELECT") ? SELECT_PRIOR : DEFAULT_PRIOR;
         lexical[n] = lexicalScore(context.partialToken(), candidate.token());
         graphScores[n] = relevance.getOrDefault(candidate.objectId(), 0.0);
      }
      prior = PredictionMath.normalize(prior);
      var ngrams = evidence.ngrams();
      double[] markov = NGramModelAdapter.predict(prior, evidence);
      double[] templateCounts = evidence.template().weighted();
      double[] exactCounts = evidence.exact().weighted();
      double[] exact = PredictionMath.normalize(exactCounts);
      double[] template = PredictionMath.normalize(templateCounts);
      double[] finalScores = PredictionMath.mix(new double[][]{
         markov, PredictionMath.informative(graphScores), PredictionMath.informative(lexical)}, SOURCE_WEIGHTS);
      boolean[] contested = contested(context, normalizedKeys, now);
      var result = new ArrayList<Ranked>();
      for (int n = 0; n < count; n++) {
         int index = n;
         Candidate candidate = candidates.get(index);
         var origins = new ArrayList<Origin>();
         if (candidate.tokenType() == TokenType.KEYWORD || candidate.deterministic()) origins.add(Origin.GRAMMAR);
         if (candidate.metadataVerified()) origins.add(Origin.METADATA);
         if (evidence.exact().raw()[index] > 0) origins.add(Origin.EXACT_HISTORY);
         if (evidence.template().raw()[index] > 0) origins.add(Origin.TEMPLATE);
         if (ngrams.stream().anyMatch(row -> row.raw()[index] > 0)) origins.add(Origin.NGRAM);
         if (graphScores[n] > 0) origins.add(Origin.GRAPH);
         long lastObserved = Math.max(evidence.template().latest()[index], evidence.exact().latest()[index]);
         for (var level : ngrams) lastObserved = Math.max(lastObserved, level.latest()[index]);
         result.add(new Ranked(candidate, List.copyOf(origins), lexical[n], exact == null ? 0 : exact[n],
            template == null ? 0 : template[n], graphScores[n], markov[n], exact == null ? 0 : exact[n],
            contested[index] ? 0 : raw(evidence,index), lastObserved, finalScores[n]));
      }
      return ProbabilityRanker.bounded(result);
   }

   /**
    * #43: after {@code <word> <qualifier>.} a column whose history comes from one source set may compete with other
    * columns written for the same relation at the same place in other queries. Such a column keeps its rank but gives
    * no context evidence unless it holds the same majority there that an inline offer needs.
    */
   private boolean[] contested(SQLContext context, List<String> keys, long now) {
      var result = new boolean[keys.size()];
      String left = context.leftText().substring(0, context.leftText().length() - context.partialToken().length());
      var slot = HistoryIndex.qualifiedSlot(left, HistoryIndex.tokenize(left));
      if (slot == null) return result;
      var counts = history.qualified(context.connectionId(), context.dialect(), context.historyCatalog(), context.historySchema(),
         slot, keys, now);
      double total = java.util.Arrays.stream(counts.weighted()).sum();
      for (int n = 0; n < result.length; n++)
         result[n] = total - counts.weighted()[n] > 1e-9 && counts.weighted()[n] < MIN_FIRST_PROBABILITY * total;
      return result;
   }

   private static String normalizedCandidate(SQLContext context, Candidate candidate) {
      if (candidate.tokenType() != TokenType.ALIAS) return HistoryIndex.key(candidate.token());
      String text = context.leftText() + candidate.insertionText();
      var tokens = HistoryIndex.tokenize(text);
      var normalized = SqlCompletionContext.normalizeAliases(text + context.rightText(), tokens);
      return normalized.size() < 2 ? HistoryIndex.key(candidate.token()) : normalized.get(normalized.size()-2);
   }

   private static long raw(HistoryIndex.Evidence evidence, int index) {
      long raw = Math.max(evidence.template().raw()[index], evidence.exact().raw()[index]);
      for (var level : evidence.ngrams()) raw = Math.max(raw, level.raw()[index]);
      return raw;
   }

   static double lexicalScore(String prefix, String candidate) {
      if (candidate.startsWith(prefix)) return 1;
      if (!prefix.startsWith("\"") && !prefix.startsWith("`") && !prefix.startsWith("[")
            && candidate.regionMatches(true, 0, prefix, 0, prefix.length())) return CASE_INSENSITIVE_MATCH;
      return 0;
   }

   static boolean semanticValid(SQLContext context, Candidate candidate) {
      if (!context.expectedTokenTypes().contains(candidate.tokenType()) || candidate.insertionText().isBlank() || isPlaceholder(candidate.token()))
         return false;
      if (context.partialToken().isEmpty() && !context.leftText().isEmpty()
            && Character.isJavaIdentifierPart(context.leftText().charAt(context.leftText().length()-1))
            && Character.isJavaIdentifierPart(candidate.insertionText().charAt(0))) return false;
      return switch (candidate.tokenType()) {
         case KEYWORD -> grammarAllows(context, candidate.token());
         case TABLE -> context.parser().target() != null && context.parser().target().tableSearch() && candidate.metadataVerified();
         case COLUMN -> context.parser().target() != null && !context.parser().target().tableSearch() && candidate.metadataVerified();
         case CTE -> context.parser().target() != null && context.parser().target().localColumns() != null && candidate.metadataVerified();
         case ALIAS -> context.visibleAliases().contains(candidate.token());
         case ALIAS_DECLARATION, ALIAS_REFERENCE, OPERATOR, OTHER -> false;
      };
   }

   private static boolean isPlaceholder(String token) {
      return token.equals("NUMBER") || token.equals("STRING") || token.matches("ALIAS_[0-9]+");
   }

   Result latestExact(SQLContext context, Function<SQLContext, List<Ranked>> rank, long deadline) {
      return latestExact(context, rank, deadline, true);
   }

   Result latestExact(SQLContext context, Function<SQLContext, List<Ranked>> rank, long deadline, boolean identifiersConfirmed) {
      return latestExact(context, (state, token) -> rank.apply(state).stream().map(Ranked::candidate).toList(),
         deadline, identifiersConfirmed, null, null);
   }

   Result latestExact(SQLContext context, BiFunction<SQLContext, String, List<Candidate>> offered,
         long deadline, boolean identifiersConfirmed, String catalog, String schema) {
      return latestExact(context, offered, deadline, identifiersConfirmed, catalog, schema, System.currentTimeMillis());
   }

   Result latestExact(SQLContext context, BiFunction<SQLContext, String, List<Candidate>> offered,
         long deadline, boolean identifiersConfirmed, String catalog, String schema, long now) {
      // At a statement start three typed characters select the remembered statements (#156).
      if (context == null || context.tokens().isEmpty() && context.partialToken().length() < 3) return Result.EMPTY;
      var matches = history.latest(context.connectionId(), context.dialect(), catalog, schema,
            context.tokens(), context.partialToken(), deadline);
      if (matches.isEmpty()) return Result.EMPTY;
      int start = context.tokens().size();
      // CT-044 as revised (#64): follow the latest statement, but stop before a token where remembered continuations
      // compete (its branch under 65% of the decayed weight); older statements stand in only on the same path.
      var latest = matches.getFirst().statementTokens();
      int cut = contestedAt(latest, matches, start, now);
      if (cut <= start) return Result.EMPTY;
      double habit = habit(matches, latest, start, cut, now);
      for (var match : matches) {
         if (!samePath(match.statementTokens(), latest, start, cut)) continue;
         boolean verified = identifiersConfirmed && sameDefaults(match, catalog, schema);
         var words = cut < match.statementTokens().size() ? match.statementTokens().subList(0, cut) : match.statementTokens();
         var result = replay(context, offered, deadline, verified,
            words, match.spelling(), match.lineBreaks(), Origin.EXACT_HISTORY,
            verified ? state -> singleValue(state, catalog, schema, match.latest()) : null);
         if (result != Result.EMPTY) return new Result(result.insertionText(), habit, result.explanation());
         if (expired(deadline)) return result;
      }
      return Result.EMPTY;
   }

   /**
    * #64 (CT-044 revised): the first token index at or after {@code start} where the statements that agree with
    * {@code latest} so far continue differently and {@code latest}'s continuation holds less than
    * {@link ConfidenceGate#MIN_FIRST_PROBABILITY} of their decayed weight; {@code Integer.MAX_VALUE} when none does.
    * The end of a statement counts as a continuation.
    */
   static int contestedAt(List<String> latest, List<HistoryIndex.HistoryRecord> matches, int start, long now) {
      var alive = matches;
      for (int i = start; i <= latest.size(); i++) {
         String token = i < latest.size() ? latest.get(i) : null;
         double same = 0, total = 0;
         var next = new ArrayList<HistoryIndex.HistoryRecord>();
         for (var match : alive) {
            var other = match.statementTokens();
            double weight = match.weight(now);
            total += weight;
            if (java.util.Objects.equals(i < other.size() ? other.get(i) : null, token)) { same += weight; next.add(match); }
         }
         if (total - same > 1e-9 && same < MIN_FIRST_PROBABILITY * total) return i;
         if (token == null) break;
         alive = next;
      }
      return Integer.MAX_VALUE;
   }

   /**
    * #167: how habitual a replayed continuation is, u / (u + 1) over the decayed uses u of the statements on its path:
    * one execution is at most .5, two just now exceed {@link RankingConfig#MIN_FIRST_PROBABILITY}; unused habits fade.
    */
   private static double habit(List<HistoryIndex.HistoryRecord> matches, List<String> latest, int start, int cut, long now) {
      double uses = 0;
      for (var match : matches)
         if (samePath(match.statementTokens(), latest, start, cut)) uses += match.weight(now);
      uses /= HistoryIndex.ObservationType.EXECUTION.weight;
      return uses / (uses + 1);
   }

   /** Whether {@code words} agree with {@code latest} on [start, end): an older statement may stand in only on the latest's path. */
   private static boolean samePath(List<String> words, List<String> latest, int start, int end) {
      for (int i = start; i < end && i < Math.max(words.size(), latest.size()); i++)
         if (!java.util.Objects.equals(i < words.size() ? words.get(i) : null, i < latest.size() ? latest.get(i) : null)) return false;
      return true;
   }

   Result predictTemplate(SQLContext context, BiFunction<SQLContext, String, List<Candidate>> offered,
         long deadline, String catalog, String schema) {
      return predictTemplate(context, offered, deadline, catalog, schema, System.currentTimeMillis());
   }

   Result predictTemplate(SQLContext context, BiFunction<SQLContext, String, List<Candidate>> offered,
         long deadline, String catalog, String schema, long now) {
      if (context == null || context.tokens().isEmpty() || expired(deadline)) return Result.EMPTY;
      var currentAliases = new java.util.HashMap<Integer, SqlCompletionContext.AliasUse>();
      var prefix = HistoryIndex.tokenize(context.leftText().substring(0, context.leftText().length() - context.partialToken().length()));
      var normalized = SqlCompletionContext.normalizeAliases(context.statement(), prefix, currentAliases);
      var templates = history.latestTemplates(context.connectionId(), context.dialect(), catalog, schema,
            normalized, context.partialToken(), deadline);
      var eligible = templates.stream().filter(match -> match.observations() >= 2 && sameDefaults(match, catalog, schema)).toList();
      var result = replayTemplates(context, offered, deadline, now, normalized, currentAliases, eligible);
      if (result != Result.EMPTY || !normalized.contains("FROM")) return result;
      // #158: no statement starts like this one; one of the same shape about other tables or columns may.
      var typed = prefix.stream().map(lexeme -> context.leftText().substring(lexeme.start(), lexeme.end())).toList();
      var shapes = history.latestTemplates(context.connectionId(), context.dialect(), catalog, schema, List.of(), "", deadline)
         .stream().filter(match -> match.observations() >= 2 && sameDefaults(match, catalog, schema))
         .map(match -> match.transferred(normalized, typed)).filter(java.util.Objects::nonNull)
         .filter(match -> match.statementTokens().get(normalized.size()).startsWith(HistoryIndex.key(context.partialToken())))
         .toList();
      return replayTemplates(context, offered, deadline, now, normalized, currentAliases, shapes);
   }

   private static Result replayTemplates(SQLContext context, BiFunction<SQLContext, String, List<Candidate>> offered,
         long deadline, long now, List<String> normalized, Map<Integer, SqlCompletionContext.AliasUse> currentAliases,
         List<HistoryIndex.HistoryRecord> eligible) {
      if (eligible.isEmpty()) return Result.EMPTY;
      var latest = eligible.getFirst().statementTokens();
      int cut = contestedAt(latest, eligible, normalized.size(), now);
      if (cut <= normalized.size()) return Result.EMPTY;
      double habit = habit(eligible, latest, normalized.size(), cut, now);
      for (var match : eligible) {
         if (expired(deadline)) break;
         if (!samePath(match.statementTokens(), latest, normalized.size(), cut)) continue;
         var spelling = SqlCompletionContext.bindTemplate(context.statement(), context.cursorOffset(), normalized, currentAliases, match);
         if (spelling == null) continue;
         var words = spelling.stream().map(HistoryIndex::key).toList();
         var result = replay(context, offered, deadline, true, cut < words.size() ? words.subList(0, cut) : words,
            spelling, match.lineBreaks(), Origin.TEMPLATE, null);
         if (result != Result.EMPTY) return new Result(result.insertionText(), habit, result.explanation());
      }
      return Result.EMPTY;
   }

   private static boolean sameDefaults(HistoryIndex.HistoryRecord match, String catalog, String schema) {
      return java.util.Objects.equals(catalog, match.catalog()) && java.util.Objects.equals(schema, match.schema());
   }

   private static Result replay(SQLContext context, BiFunction<SQLContext, String, List<Candidate>> offered,
         long deadline, boolean identifiersVerified, List<String> words, List<String> spelling, java.util.Map<Integer, String> lineBreaks, Origin origin,
         Function<SQLContext, String> literal) {
      int start = context.tokens().size();
      var state = context;
      // Exact history may reference aliases the remembered statement declares later (#50); verify those against it.
      java.util.function.IntFunction<SQLContext> later = origin == Origin.EXACT_HISTORY && identifiersVerified && spelling != null
         && context.rightText().isBlank() ? at -> rememberedState(context, spelling, at) : null;
      var explanation = new ArrayList<Ranked>();
      boolean ownStyle = spelling != null && typedAsRemembered(context, spelling);
      String suffix = "";
      Candidate previous = null;
      boolean literals = false;
      int offset = start;
      if (!expired(deadline) && !context.partialToken().isEmpty() && offset < words.size()
            && HistoryIndex.key(context.partialToken()).equals(words.get(offset))) {
         if (context.parser().target() != null && !context.parser().target().tableSearch() && identifiersVerified
               && verifiedTypedIdentifier(context, offered)) {
            previous = new Candidate(context.partialToken(), "", TokenType.COLUMN, "", "", false, true);
         }
         state = simulated(context, "", " ");
         offset++;
      }
      for (int i = offset; state != null && i < words.size() && i - start < MAX_SUGGESTION_TOKENS; i++) {
         if (expired(deadline)) break;
         String expected = words.get(i);
         Candidate candidate;
         int consumed = 1;
         if (isPlaceholder(expected)) {
            // A remembered literal continues only with the one learned value for this comparison (#50).
            String value = literal == null || expected.startsWith("ALIAS_") ? null : literal.apply(state);
            if (value == null || !(expected.equals("STRING") ? value.startsWith("'") : value.matches("-?[0-9]+(\\.[0-9]+)?"))) break;
            candidate = replayToken(value, value, TokenType.OTHER);
         } else if (identifiersVerified && i + 1 < words.size() && words.get(i+1).equals(".")) {
            candidate = qualifier(state, expected);
            if (candidate != null) consumed++;
         } else {
            candidate = null;
         }
         if (candidate == null && identifiersVerified && spelling != null) {
            candidate = qualifiedTable(state, offered, words, spelling, i);
            if (candidate != null) consumed = 3;
         }
         if (candidate == null && identifiersVerified && origin == Origin.EXACT_HISTORY && spelling != null)
            candidate = remembered(state, offered, words, spelling, i);
         if (candidate == null && identifiersVerified && origin == Origin.EXACT_HISTORY) {
            candidate = aliasDeclaration(state, offered, spelling.get(i), previous);
            if (candidate != null && !HistoryIndex.key(candidate.token()).equals(expected)) candidate = null;
         }
         if (candidate == null && previous != null && previous.tokenType() == TokenType.COLUMN) {
            String operator = i + 1 < words.size() ? expected + words.get(i+1) : "";
            if (List.of(">=", "<=", "<>", "!=").contains(operator)) {
               candidate = replayToken(operator, operator, TokenType.OPERATOR);
               consumed++;
            } else if (List.of("=", "<", ">").contains(expected)) {
               candidate = replayToken(expected, expected, TokenType.OPERATOR);
            }
         }
         if (candidate == null) {
            candidate = candidateAt(state, offered, expected, identifiersVerified);
            if (candidate == null && identifiersVerified) candidate = unqualifiedColumn(state, offered, expected, spelling == null ? null : spelling.get(i));
            if (candidate == null && identifiersVerified) candidate = quotedColumn(state, offered, expected, spelling == null ? null : spelling.get(i));
            if (candidate == null) candidate = structuralKeyword(state, expected, spelling == null ? null : spelling.get(i));
            if (candidate == null && identifiersVerified) candidate = outputAlias(state, spelling == null ? null : spelling.get(i));
            if (candidate != null && candidate.tokenType() == TokenType.ALIAS) {
               if (i + 1 >= words.size() || !words.get(i+1).equals(".") || !candidate.insertionText().endsWith(".")) break;
               consumed++;
            }
         }
         if (candidate == null && (expected.equals(",") || expected.equals(")")) && punctuationAllowed(state, expected))
            candidate = replayToken(expected, expected, TokenType.OPERATOR);
         if (candidate == null && later != null && !expired(deadline)) {
            var look = later.apply(i);
            if (look != null && i + 1 < words.size() && words.get(i+1).equals(".")) {
               candidate = qualifier(look, expected);
               if (candidate != null) consumed = 2;
            } else if (look != null) {
               candidate = candidateAt(look, offered, expected, true);
               // The look-ahead only binds names declared later. A keyword found there would ignore the missing space (colFROM).
               if (candidate != null && (candidate.tokenType() == TokenType.ALIAS || candidate.tokenType() == TokenType.KEYWORD)) candidate = null;
            }
         }
         if (candidate == null || i - start + consumed > MAX_SUGGESTION_TOKENS || expired(deadline)) break;
         String part = candidate.insertionText();
         // Keywords and function names keep the spelling of the executed statement (#155).
         if (ownStyle && consumed == 1 && candidate.tokenType() == TokenType.KEYWORD)
            part = respelled(state.partialToken(), spelling.get(i), part);
         boolean virtualSpace = state.leftText().length() > context.leftText().length() + suffix.length();
         boolean lineBreak = lineBreaks != null && lineBreaks.containsKey(i) && (virtualSpace || !suffix.isEmpty());
         // Inline ghost text is one line unless the multiline preview is enabled: stop at the user's line break (#42, #44).
         if (lineBreak && !multiline()) break;
         boolean attached = candidate.tokenType() == TokenType.OPERATOR && (part.equals(",") || part.equals(")")
            || part.equals("(") && i > 0 && !SPACED_PARENTHESIS.contains(words.get(i - 1)));
         if (attached && !part.equals("(") && suffix.isEmpty() && !context.leftText().isEmpty()
               && Character.isWhitespace(context.leftText().charAt(context.leftText().length() - 1))) break;
         if (part.equals("(") && !attached && suffix.isEmpty() && !context.leftText().isEmpty()
               && !Character.isWhitespace(context.leftText().charAt(context.leftText().length() - 1))) part = " (";
         String separator = lineBreak ? "\n" + replayIndent(context, lineBreaks, start, lineBreaks.get(i)) :
            !attached && (virtualSpace || suffix.isEmpty() && (afterClosingQuote(context, part) || afterComparison(context, part)))
               && !part.startsWith(" ") ? " " : "";
         String nextSuffix = suffix + separator + (lineBreak ? part.stripLeading() : part);
         if (candidate.tokenType() == TokenType.OTHER && isPlaceholder(expected)) literals = true;
         if (nextSuffix.length() > MAX_SUGGESTION_CHARS || !nextSuffix.equals(validatedInsertion(context, nextSuffix, literals))) break;
         if (!context.rightText().isEmpty() && Character.isJavaIdentifierPart(nextSuffix.codePointBefore(nextSuffix.length()))
               && Character.isJavaIdentifierPart(context.rightText().codePointAt(0))) break;
         char last = nextSuffix.charAt(nextSuffix.length() - 1);
         String boundary = Character.isJavaIdentifierPart(last) || last == '"' || last == '`' || last == ']' || candidate.tokenType() == TokenType.OPERATOR && last != '(' || isPlaceholder(expected) ? " " : "";
         // Preserve the already validated continuation even if the next simulated
         // context cannot be built or the remaining time budget expires.
         explanation.add(replayEvidence(candidate, origin));
         suffix = nextSuffix;
         var next = simulated(context, nextSuffix, boundary);
         if (next == null || expired(deadline)) break;
         state = next;
         previous = candidate;
         i += consumed - 1;
      }
      if (!suffix.isEmpty()) return new Result(suffix, 1, List.copyOf(explanation));
      return Result.EMPTY;
   }

   /**
    * Whether the words before the caret are written exactly as in the remembered statement. Otherwise the user is
    * writing in another style, which the grammar candidate's spelling follows (CAS-006).
    */
   private static boolean typedAsRemembered(SQLContext context, List<String> spelling) {
      var typed = HistoryIndex.tokenize(context.leftText().substring(0, context.leftText().length() - context.partialToken().length()));
      for (int i = 0; i < typed.size() && i < spelling.size(); i++) {
         var word = typed.get(i);
         if (!word.token().equals("STRING") && !word.token().equals("NUMBER")
               && !context.leftText().substring(word.start(), word.end()).equals(spelling.get(i))) return false;
      }
      return true;
   }

   private static boolean afterComparison(SQLContext context, String part) {
      String left = context.leftText();
      return context.partialToken().isEmpty() && !left.isEmpty() && "=<>".indexOf(left.charAt(left.length() - 1)) >= 0
         && !part.isEmpty() && (part.charAt(0) == '\'' || Character.isJavaIdentifierPart(part.charAt(0)));
   }

   /**
    * Indentation for a replayed line: stored indents are relative to the statement's first line, so anchor on the
    * user's current line and replace that line's remembered indent with the target line's.
    */
   private static String replayIndent(SQLContext context, java.util.Map<Integer, String> lineBreaks, int start, String target) {
      String left = context.leftText();
      int line = Math.max(left.lastIndexOf('\n'), left.lastIndexOf('\r'));
      String text = left.substring(line + 1), current = HistoryIndex.indentation(text);
      int last = text.isBlank() ? start : context.partialToken().isEmpty() ? start - 1 : start;
      String remembered = "";
      if (line >= 0) {
         int first = -1;
         for (int k : lineBreaks.keySet()) if (k <= last && k > first) first = k;
         remembered = first < 0 ? "" : lineBreaks.get(first);
      }
      String base = current.endsWith(remembered) ? current.substring(0, current.length() - remembered.length()) : current;
      return base + target;
   }

   static final boolean MULTILINE_SPIKE = Boolean.getBoolean("sqlghost.spike.multiline");
   /** #44: whether suggestions may span the line breaks of the remembered statement; the bundle sets it from the preference. */
   static volatile java.util.function.BooleanSupplier multiline = () -> MULTILINE_SPIKE;

   static boolean multiline() {
      return multiline.getAsBoolean();
   }
   private static final Set<String> CLAUSE_ENDS = Set.of(",", ")", "FROM", "WHERE", "GROUP", "ORDER", "HAVING", "LIMIT", "JOIN",
      "ON", "AND", "OR", "AS", "WHEN", "THEN", "ELSE", "END", "UNION", "WINDOW");

   /**
    * The remembered statement with the cursor before word {@code at}: its own text on the left and the rest of the
    * statement from the next clause boundary on the right, so aliases it declares later bind as they did when it ran.
    */
   private static SQLContext rememberedState(SQLContext context, List<String> spelling, int at) {
      if (at <= 0 || at >= spelling.size()) return null;
      var left = new StringBuilder();
      for (int k = 0; k < at; k++) appendWord(left, spelling, k);
      int resume = at + 1;
      while (resume < spelling.size() && !CLAUSE_ENDS.contains(HistoryIndex.key(spelling.get(resume)))) resume++;
      var right = new StringBuilder();
      for (int k = resume; k < spelling.size(); k++) appendWord(right, spelling, k);
      String prefix = left.toString();
      if (!prefix.endsWith(".") && !prefix.endsWith("(")) prefix += " ";
      String rest = right.isEmpty() ? "" : " " + right.toString().strip();
      return context(context.connectionId(), context.dialect(), context.activeSchema(), prefix + rest, prefix.length(),
         context.scopeId(), context.historyCatalog(), context.historySchema());
   }

   private static void appendWord(StringBuilder text, List<String> spelling, int k) {
      String word = spelling.get(k);
      if (!text.isEmpty() && !word.equals(".") && !word.equals(",") && !word.equals(")")
            && text.charAt(text.length() - 1) != '.' && text.charAt(text.length() - 1) != '(') text.append(' ');
      text.append(word);
   }

   private static final Set<String> SPACED_PARENTHESIS = Set.of("AS", "OVER", "IN", "EXISTS");
   private static final Set<String> OPERATORS = Set.of("+", "-", "*", "/", "%", "=", "<", ">");
   private static final Set<String> TIME_UNITS = Set.of("SECOND", "MINUTE", "HOUR", "DAY", "WEEK", "MONTH", "QUARTER", "YEAR");

   private static String respelled(String typed, String word, String part) {
      if (!word.startsWith(typed) || !part.strip().equalsIgnoreCase(word.substring(typed.length()))) return part;
      return (part.startsWith(" ") ? " " : "") + word.substring(typed.length());
   }

   /** {@code schema.table} of the remembered statement, when verified metadata of that schema has the table (#156). */
   private static Candidate qualifiedTable(SQLContext state, BiFunction<SQLContext, String, List<Candidate>> offered,
         List<String> words, List<String> spelling, int i) {
      var target = state.parser().target();
      String typed = state.partialToken(), schema = spelling.get(i);
      if (target == null || !target.tableSearch() || i + 2 >= words.size() || !words.get(i + 1).equals(".")
            || !schema.startsWith(typed)) return null;
      var probe = simulated(state, schema.substring(typed.length()) + ".", "");
      if (probe == null || probe.parser().target() == null || !probe.parser().target().tableSearch()
            || probe.parser().target().schema() == null) return null;
      var table = candidateAt(probe, offered, words.get(i + 2), true);
      if (table == null || table.tokenType() != TokenType.TABLE) return null;
      return new Candidate(table.token(), schema.substring(typed.length()) + "." + table.insertionText(), TokenType.TABLE,
         table.objectId(), table.sourceId(), false, true);
   }

   /**
    * Words of the user's own executed statement that no provider offers (#156): names the statement declares (CTE,
    * output alias), its CTE references, verified function calls, parentheses and operators. Never a literal.
    */
   private static Candidate remembered(SQLContext state, BiFunction<SQLContext, String, List<Candidate>> offered,
         List<String> words, List<String> spelling, int i) {
      String expected = words.get(i), word = spelling.get(i), typed = state.partialToken();
      var tokens = state.tokens();
      String last = tokens.isEmpty() ? "" : tokens.getLast();
      String next = i + 1 < words.size() ? words.get(i + 1) : "";
      if (!HistoryIndex.key(word).equals(expected)) return null;
      if (typed.isEmpty() && expected.equals("(")) {
         boolean call = !last.isEmpty() && Character.isJavaIdentifierStart(last.charAt(0)) && !EXPRESSION_PENDING.contains(last);
         return call || SPACED_PARENTHESIS.contains(last) ? replayToken(word, word, TokenType.OPERATOR) : null;
      }
      if (typed.isEmpty() && OPERATORS.contains(expected) && !last.isEmpty() && !EXPRESSION_PENDING.contains(last)
            && !OPERATORS.contains(next)) return replayToken(word, word, TokenType.OPERATOR);
      if (!word.startsWith(typed) || word.length() <= typed.length()
            || !word.chars().allMatch(c -> c < 128 && Character.isJavaIdentifierPart(c))) return null;
      boolean accepted = next.equals("(") && offered.apply(state, expected).stream().anyMatch(candidate ->
            candidate.tokenType() == TokenType.OTHER && candidate.metadataVerified()
               && HistoryIndex.key(candidate.token()).equals(expected))
         // A CTE name being declared, an output alias, a reference to a CTE of this statement, an interval unit.
         || (last.equals("WITH") || last.equals("RECURSIVE")) && next.equals("AS")
         || last.equals("AS") && !insideCast(tokens) && (next.isEmpty() || next.equals(",") || next.equals("FROM") || next.equals(")"))
         || (last.equals("FROM") || last.equals("JOIN")) && !next.equals(".")
            && state.visibleCTEs().stream().anyMatch(name -> HistoryIndex.key(name).equals(expected))
         || tokens.size() > 1 && tokens.get(tokens.size() - 2).equals("INTERVAL") && TIME_UNITS.contains(expected);
      return accepted ? replayToken(word, word.substring(typed.length()), TokenType.KEYWORD) : null;
   }

   private static Candidate aliasDeclaration(SQLContext context, BiFunction<SQLContext, String, List<Candidate>> offered,
         String alias, Candidate previous) {
      if (context.parser().target() != null && context.parser().target().tableSearch()) return null;
      var site = AliasSuggestions.detect(context.statement(), context.cursorOffset());
      if (site == null || site.object() == null || alias.length() <= site.prefix().length()
            || !AliasSuggestions.validDeclaration(site, alias) || lexicalScore(site.prefix(), alias) == 0) return null;
      if (site.object().schema() == null && context.visibleCTEs().contains(site.object().table().key())) return null;
      if (previous == null || previous.tokenType() != TokenType.TABLE) {
         String table = context.leftText().substring(site.tableStart(), site.tableEnd());
         if (!verifiedIdentifierBeforeCursor(context, offered, table, site.tableEnd(), TokenType.TABLE)) return null;
      }
      return replayToken(alias, alias.substring(site.prefix().length()), TokenType.ALIAS_DECLARATION);
   }

   private static boolean verifiedTypedIdentifier(SQLContext context, BiFunction<SQLContext, String, List<Candidate>> offered) {
      return verifiedIdentifierBeforeCursor(context, offered, context.partialToken(), context.cursorOffset(), TokenType.COLUMN);
   }

   private static boolean verifiedIdentifierBeforeCursor(SQLContext context, BiFunction<SQLContext, String, List<Candidate>> offered,
         String name, int end, TokenType kind) {
      int cut = name.offsetByCodePoints(name.length(), -1);
      if (cut == 0 && name.charAt(0) == '"') return false;
      String left = context.leftText().substring(0, end - name.length() + cut);
      var probe = context(context.connectionId(), context.dialect(), context.activeSchema(), left, left.length(), context.scopeId(),
         context.historyCatalog(), context.historySchema());
      return probe != null && offered.apply(probe, HistoryIndex.key(name)).stream().anyMatch(candidate ->
         candidate.tokenType() == kind && candidate.metadataVerified()
            && HistoryIndex.key(candidate.token()).equals(HistoryIndex.key(name)) && semanticValid(probe, candidate));
   }

   private static Candidate candidateAt(SQLContext context, BiFunction<SQLContext, String, List<Candidate>> offered,
         String expected, boolean identifiersVerified) {
      var matches = offered.apply(context, expected).stream().filter(candidate ->
         (identifiersVerified || candidate.tokenType() == TokenType.KEYWORD)
         && HistoryIndex.key(candidate.token()).equals(expected) && semanticValid(context, candidate))
         .distinct().limit(2).toList();
      return matches.size() == 1 ? matches.getFirst() : null;
   }

   /**
    * An unqualified column with nothing typed yet binds no relation (the editor waits for two characters). Replay knows
    * the word, so it probes exactly as if the user had typed its first two characters: the single relation in scope
    * must bind and verified metadata must contain exactly this column.
    */
   private static Candidate unqualifiedColumn(SQLContext state, BiFunction<SQLContext, String, List<Candidate>> offered,
         String expected, String spelling) {
      String typed = state.partialToken();
      if (spelling == null || !HistoryIndex.key(spelling).equals(expected) || state.parser().target() != null || state.parser().syntax() == null || state.parser().syntax().slot() != SqlSyntax.Slot.EXPRESSION
            || typed.length() >= 2 || expected.length() < 2 || !expected.chars().allMatch(c -> c < 128 && Character.isJavaIdentifierPart(c))
            || !expected.startsWith(HistoryIndex.key(typed))) return null;
      var probe = simulated(state, spelling.substring(typed.length(), 2), "");
      if (probe == null || probe.parser().target() == null || probe.parser().target().tableSearch()
            || probe.parser().target().relation() == null || !HistoryIndex.key(probe.partialToken()).equals(expected.substring(0, 2))) return null;
      var matches = offered.apply(probe, expected).stream().filter(candidate -> candidate.tokenType() == TokenType.COLUMN
         && candidate.metadataVerified() && HistoryIndex.key(candidate.token()).equals(expected) && semanticValid(probe, candidate))
         .distinct().limit(2).toList();
      if (matches.size() != 1) return null;
      var column = matches.getFirst();
      String head = probe.partialToken().substring(typed.length());
      return new Candidate(column.token(), head + column.insertionText(), TokenType.COLUMN, column.objectId(), column.sourceId(), false, true);
   }

   /** A quoted column replays in the user's quoted spelling when its exact text is the one verified column offered. */
   private static Candidate quotedColumn(SQLContext state, BiFunction<SQLContext, String, List<Candidate>> offered,
         String expected, String spelling) {
      if (spelling == null || !spelling.equals(expected) || !state.partialToken().isEmpty() || state.parser().target() == null
            || state.parser().target().tableSearch()) return null;
      var matches = offered.apply(state, expected).stream().filter(candidate -> candidate.tokenType() == TokenType.COLUMN
         && candidate.metadataVerified() && PredictionPipeline.sameName(candidate.token(), expected)).distinct().limit(2).toList();
      if (matches.size() != 1 || HistoryIndex.key(spelling).equals(HistoryIndex.key(matches.getFirst().token()))) return null;
      var column = matches.getFirst();
      return new Candidate(spelling, spelling, TokenType.COLUMN, column.objectId(), column.sourceId(), false, true);
   }

   /**
    * Clause and window keywords that are never unquoted column names. With nothing typed the expression grammar offers
    * only a short generic list, so replay of the user's own statement accepts these by name; grammar and insertion
    * validation still apply.
    */
   private static final java.util.Set<String> STRUCTURAL_KEYWORDS = java.util.Set.of("HAVING", "LIMIT", "OFFSET", "FETCH",
      "PARTITION", "OVER", "ROWS", "RANGE", "UNBOUNDED", "PRECEDING", "FOLLOWING", "BETWEEN", "WINDOW", "UNION", "INTERSECT",
      "EXCEPT", "ORDER", "GROUP", "WHERE", "ELSE", "END", "THEN", "WHEN", "ASC", "DESC", "NULLS", "SELECT", "WITH", "FROM", "AS",
      "INTERVAL");

   private static Candidate structuralKeyword(SQLContext state, String expected, String spelling) {
      if (spelling == null || !HistoryIndex.key(spelling).equals(expected) || state.parser().target() != null
            || state.parser().syntax() == null || state.parser().syntax().slot() == SqlSyntax.Slot.RELATION) return null;
      var tokens = state.tokens();
      boolean castType = !tokens.isEmpty() && tokens.getLast().equals("AS") && insideCast(tokens)
         && spelling.chars().allMatch(c -> c < 128 && Character.isJavaIdentifierPart(c));
      if (!castType && !STRUCTURAL_KEYWORDS.contains(expected)) return null;
      String typed = state.partialToken();
      if (!spelling.regionMatches(true, 0, typed, 0, typed.length()) || spelling.length() <= typed.length()
            || !grammarAllows(state, spelling)) return null;
      String suffix = spelling.substring(typed.length());
      if (typed.isEmpty() && !state.leftText().isEmpty()
            && Character.isJavaIdentifierPart(state.leftText().charAt(state.leftText().length() - 1))) suffix = " " + suffix;
      return replayToken(spelling, suffix, TokenType.KEYWORD);
   }

   /** Whether the innermost open parenthesis of {@code tokens} belongs to {@code CAST(}. */
   private static boolean insideCast(List<String> tokens) {
      int depth = 0;
      for (int i = tokens.size() - 1; i >= 0; i--) {
         String token = tokens.get(i);
         if (token.equals(")")) depth++;
         else if (token.equals("(") && depth-- == 0) return i > 0 && tokens.get(i - 1).equals("CAST");
      }
      return false;
   }

   private static Candidate qualifier(SQLContext state, String expected) {
      // Any expression position (predicates, GROUP/ORDER/PARTITION BY, lists, CASE, operators): the alias must be bound
      // in the active scope and the qualified result must parse as a column target.
      if (state.parser().syntax() == null || state.parser().syntax().slot() != SqlSyntax.Slot.EXPRESSION) return null;
      String name = SqlCompletionContext.visibleQualifier(state.statement(), state.cursorOffset(), expected);
      if (name == null || lexicalScore(state.partialToken(), name) == 0) return null;
      String suffix = name.substring(state.partialToken().length()) + ".";
      var probe = simulated(state, suffix, "");
      if (probe == null || probe.parser().target() == null || probe.parser().target().tableSearch()) return null;
      return replayToken(name, suffix, TokenType.ALIAS_REFERENCE);
   }

   /** A word typed right after a closed quoted literal or identifier needs a separating space. */
   private static boolean afterClosingQuote(SQLContext context, String part) {
      String left = context.leftText();
      return context.partialToken().isEmpty() && !left.isEmpty() && "'\"`]".indexOf(left.charAt(left.length() - 1)) >= 0
         && !part.isEmpty() && Character.isJavaIdentifierPart(part.charAt(0));
   }

   /**
    * A list separator or closing bracket replayed from history only where the expression before it is complete, and a
    * bracket only when one is open (#50). The words around it are verified as usual.
    */
   private static boolean punctuationAllowed(SQLContext state, String punctuation) {
      var tokens = state.tokens();
      if (tokens.isEmpty() || !state.partialToken().isEmpty()) return false;
      String last = tokens.getLast();
      if (last.equals(".")) return false;
      if (punctuation.equals(",")) return !EXPRESSION_PENDING.contains(last);
      int depth = 0;
      for (String token : tokens) depth += token.equals("(") ? 1 : token.equals(")") ? -1 : 0;
      return depth > 0 && (last.equals("(") || last.equals("*") || SORT_MODIFIERS.contains(last) || !EXPRESSION_PENDING.contains(last));
   }

   /** A SELECT output alias of the statement being typed, where its ORDER BY (or GROUP BY, by dialect) accepts one (#50). */
   private static Candidate outputAlias(SQLContext state, String spelling) {
      if (spelling == null) return null;
      String typed = state.partialToken();
      for (String alias : SqlCompletionContext.outputAliases(state.statement(), state.cursorOffset(), state.dialect()))
         if (alias.equalsIgnoreCase(spelling) && alias.regionMatches(true, 0, typed, 0, typed.length()) && alias.length() > typed.length())
            return replayToken(alias, alias.substring(typed.length()), TokenType.COLUMN);
      return null;
   }

   private static Candidate replayToken(String token, String suffix, TokenType kind) {
      return new Candidate(token, suffix, kind, token, "", true, false);
   }

   /**
    * The learned value at the replayed caret when it is the only one for that comparison and was learned at or after the
    * remembered statement's latest execution (so that run used it); null otherwise (#50).
    */
   private String singleValue(SQLContext state, String catalog, String schema, long statementLatest) {
      if (!replayValues.getAsBoolean() || !state.partialToken().isEmpty()) return null;
      var values = LiteralValues.suggestions(history, state.connectionId(), state.dialect(), catalog, schema,
         state.statement(), state.cursorOffset(), System.currentTimeMillis());
      return values.size() == 1 && values.getFirst().latest() >= statementLatest ? values.getFirst().insertion() : null;
   }

   private static Ranked replayEvidence(Candidate candidate, Origin origin) {
      return new Ranked(candidate, List.of(origin), 1, 1, 0, 0, 0, 1, 0, 0, 1);
   }

   private static SQLContext simulated(SQLContext context, String insertion, String boundary) {
      return context(context.connectionId(), context.dialect(), context.activeSchema(),
         context.leftText() + insertion + boundary + context.rightText(),
         context.cursorOffset() + insertion.length() + boundary.length(), context.scopeId(), context.historyCatalog(), context.historySchema());
   }

   private static boolean expired(long deadline) {
      return System.nanoTime() >= deadline || Thread.currentThread().isInterrupted();
   }

   Result predict(SQLContext context, Function<SQLContext, List<Ranked>> rank, long deadline) {
      if (context == null) return Result.EMPTY;
      SQLContext current = context;
      var generated = new ArrayList<Ranked>();
      String insertion = "";
      double probability = 1;
      double accumulatedLog = 0;
      for (int depth = 0; depth < MAX_SUGGESTION_TOKENS && System.nanoTime() < deadline && !Thread.currentThread().isInterrupted(); depth++) {
         var ranked = rank.apply(current);
         if (System.nanoTime() >= deadline || Thread.currentThread().isInterrupted()
               || !ConfidenceGate.confident(ranked, depth == 0 ? MIN_FIRST_PROBABILITY : MIN_NEXT_PROBABILITY)) break;
         var top = ranked.getFirst();
         var token = top.candidate();
         if (!semanticValid(current, token)) break;
         boolean virtualSpace = current.leftText().length() > context.leftText().length() + insertion.length();
         String separator = (virtualSpace || insertion.isEmpty() && afterClosingQuote(context, token.insertionText()))
            && Character.isJavaIdentifierPart(token.insertionText().charAt(0)) ? " " : "";
         String proposed = insertion + separator + token.insertionText();
         double nextLog = accumulatedLog + Math.log(top.finalScore());
         double nextProbability = Math.exp(nextLog / (depth + 1));
         if (proposed.length() > MAX_SUGGESTION_CHARS || nextProbability < MIN_SEQUENCE_PROBABILITY
               || !validInsertion(context, proposed)) break;
         char last = proposed.charAt(proposed.length() - 1);
         String boundary = Character.isJavaIdentifierPart(last) || last == '"' || last == '`' || last == ']' ? " " : "";
         var next = context(context.connectionId(), context.dialect(), context.activeSchema(),
            context.leftText() + proposed + boundary + context.rightText(),
            context.cursorOffset() + proposed.length() + boundary.length(), context.scopeId(), context.historyCatalog(), context.historySchema());
         generated.add(top);
         insertion = proposed;
         probability = nextProbability;
         accumulatedLog = nextLog;
         if (next == null) break;
         current = next;
      }
      return generated.isEmpty() ? Result.EMPTY : new Result(insertion, probability, List.copyOf(generated));
   }

   record Previous(SQLContext context, Result result) {}

   Result stabilize(Result next, Previous previous, SQLContext current, Function<SQLContext,List<Ranked>> rank, long deadline) {
      if (previous == null || current == null
            || !java.util.Objects.equals(previous.context().connectionId(), current.connectionId())
            || !java.util.Objects.equals(previous.context().historyCatalog(), current.historyCatalog())
            || !java.util.Objects.equals(previous.context().historySchema(), current.historySchema())
            || !previous.context().scopeId().equals(current.scopeId())
            || !previous.context().site().sources().equals(current.site().sources())
            || !previous.context().rightText().equals(current.rightText())) return next;
      String proposed = previous.context().leftText() + previous.result().insertionText();
      if (!current.leftText().startsWith(previous.context().leftText()) || !proposed.startsWith(current.leftText())) return next;
      String remaining = proposed.substring(current.leftText().length());
      if (!validInsertion(current, remaining)) return next;
      Result evaluated = predict(current, context -> {
         var ranked = rank.apply(context);
         if (ranked.isEmpty()) return ranked;
         String pending = proposed.substring(Math.min(proposed.length(), context.leftText().length()));
         return pending.startsWith(ranked.getFirst().candidate().insertionText()) ? ranked : List.of();
      }, deadline);
      if (!evaluated.insertionText().equals(remaining)) return next;
      if (next != Result.EMPTY && next.score() >= evaluated.score() + STABILITY_MARGIN) return next;
      return evaluated;
   }

   static boolean current(long request, long latest, Object snapshot, Object live, Object dismissed) {
      return request == latest && snapshot.equals(live) && !snapshot.equals(dismissed);
   }

   static boolean validInsertion(SQLContext context, String insertion) {
      return insertion.equals(validatedInsertion(context, insertion));
   }

   static String validatedInsertion(SQLContext context, String insertion) {
      return validatedInsertion(context, insertion, false);
   }

   /** With {@code literals}, real literals (a resolved learned value, #50) pass; placeholder words never do. */
   private static String validatedInsertion(SQLContext context, String insertion, boolean literals) {
      if (context == null || insertion.isBlank()) return "";
      String text = context.partialToken() + insertion;
      var proposed = HistoryIndex.tokenize(text);
      if (proposed.isEmpty() || proposed.stream().anyMatch(word -> word.token().equals(";")
            || isPlaceholder(literals ? text.substring(word.start(), word.end()) : word.token()))) return "";
      return fitRight(context, insertion, proposed);
   }

   /** Right-context compatibility alone, for rule templates that deliberately insert literal placeholders. */
   static boolean fitsRight(SQLContext context, String insertion) {
      return context != null && !insertion.isBlank()
         && insertion.equals(fitRight(context, insertion, HistoryIndex.tokenize(context.partialToken() + insertion)));
   }

   private static String fitRight(SQLContext context, String insertion, List<HistoryIndex.Lexeme> proposed) {
      var right = HistoryIndex.tokenize(context.rightText());
      for (int overlap = Math.min(proposed.size(), right.size()); overlap > 0; overlap--) {
         boolean duplicate = true;
         for (int i = 0; i < overlap; i++)
            duplicate &= proposed.get(proposed.size()-overlap+i).token().equals(right.get(i).token());
         if (!duplicate) continue;
         int cut = proposed.get(proposed.size()-overlap).start() - context.partialToken().length();
         if (cut <= 0 || right.getFirst().start() > 0 && !context.rightText().substring(0, right.getFirst().start()).isBlank()) return "";
         String trimmed = insertion.substring(0, cut);
         if (!context.rightText().isEmpty() && Character.isWhitespace(context.rightText().charAt(0))) trimmed = trimmed.stripTrailing();
         return trimmed.isBlank() ? "" : clauseCompatible(context, trimmed, right);
      }
      return clauseCompatible(context, insertion, right);
   }

   // Clause order of one query scope; JOIN repeats and ON belongs to the JOIN before it.
   private static final Map<String, Integer> CLAUSE_RANK = Map.of("FROM", 1, "JOIN", 2, "ON", 3, "WHERE", 4,
      "GROUP", 5, "HAVING", 6, "ORDER", 7, "LIMIT", 8, "OFFSET", 9);
   private static final Set<String> JOIN_MODIFIERS = Set.of("LEFT", "RIGHT", "INNER", "OUTER", "FULL", "CROSS", "NATURAL");

   /** Cuts the insertion before a clause that repeats or cannot precede a clause already right of the caret in this scope. */
   private static String clauseCompatible(SQLContext context, String insertion, List<HistoryIndex.Lexeme> right) {
      int rightMin = Integer.MAX_VALUE;
      boolean rightFrom = false, rightOnFirst = false, joinSeen = false;
      for (int i = 0, depth = 0; i < right.size(); i++) {
         String token = right.get(i).token();
         if (token.equals("(")) depth++;
         else if (token.equals(")") && depth-- == 0) break;
         else if (depth == 0 && (token.equals(";") || token.equals("UNION") || token.equals("INTERSECT") || token.equals("EXCEPT"))) break;
         else if (depth == 0) {
            String clause = clause(right, i, i > 0 ? right.get(i-1).token() : "");
            if (clause == null) continue;
            if (clause.equals("ON") && !joinSeen) rightOnFirst = true;
            if (clause.equals("JOIN")) joinSeen = true;
            rightFrom |= clause.equals("FROM");
            rightMin = Math.min(rightMin, CLAUSE_RANK.get(clause));
         }
      }
      if (rightMin == Integer.MAX_VALUE) return insertion;
      var proposed = HistoryIndex.tokenize(context.partialToken() + insertion);
      String before = context.tokens().isEmpty() ? "" : context.tokens().getLast();
      for (int i = 0, depth = 0; i < proposed.size(); i++) {
         String token = proposed.get(i).token();
         if (token.equals("(")) depth++;
         else if (token.equals(")") && depth-- == 0) break;
         else if (depth == 0) {
            String clause = clause(proposed, i, i > 0 ? proposed.get(i-1).token() : before);
            if (clause == null) continue;
            int rank = CLAUSE_RANK.get(clause);
            boolean conflict = switch (clause) {
               case "JOIN" -> rightFrom || rightOnFirst;
               case "ON" -> rightFrom || rightOnFirst;
               default -> rightMin <= rank;
            };
            if (!conflict) continue;
            int start = i;
            if (clause.equals("JOIN")) while (start > 0 && JOIN_MODIFIERS.contains(proposed.get(start-1).token())) start--;
            int cut = proposed.get(start).start() - context.partialToken().length();
            String kept = cut <= 0 ? "" : insertion.substring(0, cut).stripTrailing();
            return kept.isBlank() ? "" : kept;
         }
      }
      return insertion;
   }

   private static String clause(List<HistoryIndex.Lexeme> tokens, int i, String previous) {
      String token = tokens.get(i).token();
      if (token.equals("FROM") && previous.equals("DISTINCT")) return null;
      if (token.equals("GROUP") || token.equals("ORDER"))
         return i + 1 < tokens.size() && tokens.get(i+1).token().equals("BY") ? token : null;
      return CLAUSE_RANK.containsKey(token) ? token : null;
   }
}
