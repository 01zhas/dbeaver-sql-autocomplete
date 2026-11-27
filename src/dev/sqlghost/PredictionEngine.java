package dev.sqlghost;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import static dev.sqlghost.RankingConfig.*;

final class PredictionEngine {
   private final HistoryIndex history;
   PredictionEngine(HistoryIndex history) { this.history = history; }

   enum TokenType { KEYWORD, TABLE, COLUMN, ALIAS, CTE, OTHER }
   enum ParserConfidence { SCOPED_TOKEN_ANALYSIS, INCOMPLETE }
   enum Origin { GRAMMAR, METADATA, EXACT_HISTORY, TEMPLATE, NGRAM, GRAPH }
   record SQLContext(String connectionId, String dialect, String activeSchema, String statement, int cursorOffset,
         String leftText, String rightText, List<String> tokens, List<String> normalizedTokens,
         String partialToken, HistoryIndex.Site site, java.util.Set<TokenType> expectedTokenTypes,
         List<String> visibleSources, List<String> visibleAliases, List<String> visibleColumns, List<String> visibleCTEs,
         String scopeId, ParserConfidence parserConfidence, SqlCompletionContext.Analysis parser) {}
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
      var parser = SqlCompletionContext.analyzeStatement(sql, cursor, false);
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
         expected.isEmpty() ? ParserConfidence.INCOMPLETE : ParserConfidence.SCOPED_TOKEN_ANALYSIS, parser);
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
            result.add(new Candidate(token, suffix, TokenType.KEYWORD, HistoryIndex.key(token), "", deterministic, false));
         }
      }
      for (var alternative : CompletionChoices.predicateAliases(analysis)) {
         String name = analysis.visibleAliases().stream()
            .filter(alias -> alternative.label().startsWith(alias + ".")).findFirst().orElse(null);
         if (name != null) result.add(new Candidate(name, alternative.suffix(), TokenType.ALIAS, name, "", false, false));
      }
      return List.copyOf(result);
   }

   private static boolean grammarAllows(SQLContext context, String word) {
      var tokens = context.tokens();
      String last = tokens.isEmpty() ? "" : tokens.getLast();
      String candidate = word.toUpperCase(Locale.ROOT);
      if (last.equals("IS")) return java.util.Set.of("NULL", "NOT", "TRUE", "FALSE", "DISTINCT").contains(candidate);
      if (last.equals("NOT") && tokens.size() >= 2 && tokens.get(tokens.size()-2).equals("IS"))
         return java.util.Set.of("NULL", "TRUE", "FALSE", "DISTINCT").contains(candidate);
      return true;
   }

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
      var evidence = history.lookup(context.connectionId(), context.dialect(), context.site(), context.tokens(),
         context.normalizedTokens(), allKeys, normalizedKeys, now);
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
            raw(evidence,index), lastObserved, finalScores[n]));
      }
      return ProbabilityRanker.bounded(result);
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
         case OTHER -> false;
      };
   }

   private static boolean isPlaceholder(String token) {
      return token.equals("NUMBER") || token.equals("STRING") || token.matches("ALIAS_[0-9]+");
   }

   Result latestExact(SQLContext context, Function<SQLContext, List<Ranked>> rank, long deadline) {
      return latestExact(context, rank, deadline, true);
   }

   Result latestExact(SQLContext context, Function<SQLContext, List<Ranked>> rank, long deadline, boolean identifiersConfirmed) {
      if (context == null || context.tokens().isEmpty()) return Result.EMPTY;
      for (var match : history.latest(context.connectionId(), context.dialect(), context.tokens(), context.partialToken(), deadline)) {
         var state = context;
         var validated = new ArrayList<Ranked>();
         String suffix = "";
         for (int i = context.tokens().size(); i < match.statementTokens().size()
               && validated.size() < MAX_SUGGESTION_TOKENS; i++) {
            if (System.nanoTime() >= deadline || Thread.currentThread().isInterrupted()) return Result.EMPTY;
            String expected = match.statementTokens().get(i);
            if (isPlaceholder(expected)) break;
            SQLContext current = state;
            var candidate = rank.apply(current).stream()
               .filter(row -> (identifiersConfirmed || row.candidate().tokenType() == TokenType.KEYWORD)
                  && HistoryIndex.key(row.candidate().token()).equals(expected)
                  && semanticValid(current, row.candidate())).findFirst().orElse(null);
            if (candidate == null) break;
            boolean virtualSpace = state.leftText().length() > context.leftText().length() + suffix.length();
            String part = candidate.candidate().insertionText();
            String addition = virtualSpace && Character.isJavaIdentifierPart(part.charAt(0)) ? " " + part : part;
            String nextSuffix = suffix + addition;
            if (nextSuffix.length() > MAX_SUGGESTION_CHARS || !validInsertion(context, nextSuffix)) break;
            char last = nextSuffix.charAt(nextSuffix.length() - 1);
            String boundary = Character.isJavaIdentifierPart(last) || last == '"' || last == '`' || last == ']' ? " " : "";
            var next = context(context.connectionId(), context.dialect(), context.activeSchema(),
               context.leftText() + nextSuffix + boundary + context.rightText(),
               context.cursorOffset() + nextSuffix.length() + boundary.length(), context.scopeId());
            if (next == null) break;
            validated.add(candidate);
            suffix = nextSuffix;
            state = next;
         }
         if (!suffix.isEmpty()) return new Result(suffix, 1, List.copyOf(validated));
      }
      return Result.EMPTY;
   }

   Result predict(SQLContext context, Function<SQLContext, List<Ranked>> rank, long deadline) {
      if (context == null) return Result.EMPTY;
      SQLContext current = context;
      var generated = new ArrayList<Ranked>();
      String insertion = "";
      double probability = 1;
      for (int depth = 0; depth < MAX_SUGGESTION_TOKENS && System.nanoTime() < deadline && !Thread.currentThread().isInterrupted(); depth++) {
         var ranked = rank.apply(current);
         if (System.nanoTime() >= deadline || Thread.currentThread().isInterrupted()
               || !ConfidenceGate.confident(ranked, depth == 0 ? MIN_FIRST_PROBABILITY : MIN_NEXT_PROBABILITY)) break;
         var top = ranked.getFirst();
         var token = top.candidate();
         if (!semanticValid(current, token)) break;
         boolean virtualSpace = current.leftText().length() > context.leftText().length() + insertion.length();
         String separator = virtualSpace && Character.isJavaIdentifierPart(token.insertionText().charAt(0)) ? " " : "";
         String proposed = insertion + separator + token.insertionText();
         double nextProbability = probability * top.finalScore();
         if (proposed.length() > MAX_SUGGESTION_CHARS || nextProbability < MIN_SEQUENCE_PROBABILITY
               || !validInsertion(context, proposed)) break;
         char last = proposed.charAt(proposed.length() - 1);
         String boundary = Character.isJavaIdentifierPart(last) || last == '"' || last == '`' || last == ']' ? " " : "";
         var next = context(context.connectionId(), context.dialect(), context.activeSchema(),
            context.leftText() + proposed + boundary + context.rightText(),
            context.cursorOffset() + proposed.length() + boundary.length(), context.scopeId());
         if (next == null) break;
         generated.add(top);
         insertion = proposed;
         probability = nextProbability;
         current = next;
      }
      return generated.isEmpty() ? Result.EMPTY : new Result(insertion, probability, List.copyOf(generated));
   }

   record Previous(SQLContext context, Result result) {}

   Result stabilize(Result next, Previous previous, SQLContext current, Function<SQLContext,List<Ranked>> rank, long deadline) {
      if (previous == null || current == null
            || !java.util.Objects.equals(previous.context().connectionId(), current.connectionId())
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
      if (context == null || insertion.isBlank()) return "";
      var proposed = HistoryIndex.tokenize(context.partialToken() + insertion);
      if (proposed.isEmpty() || proposed.stream().anyMatch(word -> isPlaceholder(word.token()) || word.token().equals(";"))) return "";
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
         return trimmed.isBlank() ? "" : trimmed;
      }
      return insertion;
   }
}
