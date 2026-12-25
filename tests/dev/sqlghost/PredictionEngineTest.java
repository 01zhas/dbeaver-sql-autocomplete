package dev.sqlghost;

import java.time.Duration;
import java.util.List;
import java.util.Map;

public class PredictionEngineTest {
   private static final long NOW = 10_000_000;
   private static final String QUERY = "SELECT * FROM Album a WHERE a.Title IS NULL";
   private static final String PREFIX = "SELECT * FROM Album a WHERE a.Title IS ";

   static void check(boolean condition, String reason) {
      if (!condition) throw new AssertionError(reason);
   }

   private static PredictionEngine.SQLContext context(String sql) {
      return PredictionEngine.context("sample", "sqlite", "main", sql, sql.length(), "1");
   }

   public static void main(String[] args) throws Exception {
      check(PredictionEngine.current(2, 2, "editor-2", "editor-2", null), "Current request may render");
      check(!PredictionEngine.current(1, 2, "editor-2", "editor-2", null), "Old asynchronous result must be discarded");
      check(!PredictionEngine.current(2, 2, "editor-2", "editor-3", null), "Changed cursor or connection must discard result");
      check(!PredictionEngine.current(2, 2, "editor-2", "editor-2", "editor-2"), "Esc must suppress unchanged request");
      var index = new HistoryIndex();
      var engine = new PredictionEngine(index);
      var normalized = SqlCompletionContext.normalizeAliases(QUERY, HistoryIndex.tokenize(QUERY));
      check(normalized.equals(List.of("SELECT","*","FROM","ALBUM","ALIAS_1","WHERE","ALIAS_1",".","TITLE","IS","NULL")),
         "Scope-aware alias normalization: " + normalized);
      var literals = HistoryIndex.tokenize("SELECT 3.14, 6e3, 'secret', \"CaseName\"").stream().map(HistoryIndex.Lexeme::token).toList();
      check(literals.equals(List.of("SELECT","NUMBER",",","NUMBER",",","STRING",",","\"CaseName\"")), "Literal normalization: " + literals);
      var ctx = context(PREFIX);
      var keys = List.of("NULL", "NOT");
      index.observe("sample", "sqlite", "one", QUERY, NOW, HistoryIndex.ObservationType.PARTIAL_ACCEPTANCE);
      index.observe("sample", "sqlite", "one", QUERY, NOW, HistoryIndex.ObservationType.EXECUTION);
      index.observe("sample", "sqlite", "one", QUERY, NOW, HistoryIndex.ObservationType.EXECUTION);
      var counts = index.lookup("sample", "sqlite", ctx.site(), ctx.tokens(), ctx.normalizedTokens(), keys, keys, NOW).exact();
      check(counts.raw()[0] == 1, "Deduplicate and keep maximum observation weight");
      PredictionMathTest.near(counts.weighted()[0], 1);
      var replay = index.latest("sample", "sqlite", ctx.tokens(), "", System.nanoTime() + Duration.ofSeconds(1).toNanos());
      check(replay.size() == 1 && replay.getFirst().statementTokens().getLast().equals("NULL"),
         "Patricia exact history returns complete statements");
      // MUT-40 (#127): among exact histories under one prefix the most recently seen statement comes first, whatever the observation order.
      for (boolean newerFirst : new boolean[] {false, true}) {
         var ordered = new HistoryIndex();
         String older = QUERY, newer = QUERY + " AND a.Title IS NOT NULL";
         ordered.observe("sample", "sqlite", "old", newerFirst ? newer : older, newerFirst ? NOW : NOW - 60_000, HistoryIndex.ObservationType.EXECUTION);
         ordered.observe("sample", "sqlite", "new", newerFirst ? older : newer, newerFirst ? NOW - 60_000 : NOW, HistoryIndex.ObservationType.EXECUTION);
         var recent = ordered.latest("sample", "sqlite", ctx.tokens(), "", System.nanoTime() + Duration.ofSeconds(1).toNanos());
         check(recent.size() == 2, "both exact histories are replay candidates: " + recent.size());
         long first = recent.get(0).latest(), second = recent.get(1).latest();
         check(first == NOW && second == NOW - 60_000,
            "the most recently observed exact history comes first (newerFirst=" + newerFirst + "): " + first + ", " + second);
      }
      var indexAfterRestart = new HistoryIndex();
      indexAfterRestart.restore("sample", "sqlite", "old", QUERY, NOW, HistoryIndex.ObservationType.EXECUTION);
      var restoredSupport = indexAfterRestart.lookup("sample", "sqlite", ctx.site(), ctx.tokens(), ctx.normalizedTokens(), keys, keys,
         NOW + RankingConfig.SESSION_HALF_LIFE).exact().weighted()[0];
      check(restoredSupport > .99, "Restored observations must not enter session memory");
      var expired = index.lookup("sample", "sqlite", ctx.site(), ctx.tokens(), ctx.normalizedTokens(), keys, keys,
         NOW + RankingConfig.SESSION_HALF_LIFE).exact().weighted()[0];
      check(expired < .75 && expired > .73, "Lazy multi-horizon decay: " + expired);
      var isolated = index.lookup("other", "sqlite", ctx.site(), ctx.tokens(), ctx.normalizedTokens(), keys, keys, NOW);
      check(isolated.exact().raw()[0] == 0, "Connection isolation");

      var scopedIndex = new HistoryIndex();
      for (int i = 0; i < 5; i++) scopedIndex.observe(new PredictionHistoryFile.Entry("sample", "sqlite", "scoped-" + i,
         QUERY, NOW, HistoryIndex.ObservationType.EXECUTION, "catalog-a", "schema-a"), true);
      var alternatives = List.of(new PredictionEngine.Candidate("NULL", "NULL", PredictionEngine.TokenType.KEYWORD, "NULL", "", false, false),
         new PredictionEngine.Candidate("NOT", "NOT", PredictionEngine.TokenType.KEYWORD, "NOT", "", false, false));
      var scopedEngine = new PredictionEngine(scopedIndex);
      var ownContext = PredictionEngine.scopedContext("sample", "sqlite", "catalog-a", "schema-a", PREFIX, PREFIX.length(), "editor");
      check(ConfidenceGate.confident(scopedEngine.distribution(ownContext, alternatives, Map.of(), NOW), .65),
         "Matching schema and catalog should retain the learned preference");
      // Another schema or catalog is a weak fallback only while it has nothing of its own (owner decision 2026-12-25) ...
      for (var scope : List.of(List.of("catalog-a", "schema-b"), List.of("catalog-b", "schema-a"))) {
         var foreign = PredictionEngine.scopedContext("sample", "sqlite", scope.get(0), scope.get(1), PREFIX, PREFIX.length(), "editor");
         var fallback = scopedEngine.distribution(foreign, alternatives, Map.of(), NOW);
         check(fallback.getFirst().origins().size() > 0 && fallback.getFirst().candidate().token().equals("NULL"), "fallback to the connection's habits: " + scope);
      }
      // ... and never over habits the asked scope already has: five other executions in schema-b outvote schema-a's five.
      var rivalQuery = QUERY.replace("NULL", "NOT NULL");
      for (int i = 0; i < 12; i++) scopedIndex.observe(new PredictionHistoryFile.Entry("sample", "sqlite", "own-" + i,
         rivalQuery, NOW, HistoryIndex.ObservationType.EXECUTION, "catalog-a", "schema-b"), true);
      var own = PredictionEngine.scopedContext("sample", "sqlite", "catalog-a", "schema-b", PREFIX, PREFIX.length(), "editor");
      check(!scopedEngine.distribution(own, alternatives, Map.of(), NOW).getFirst().candidate().token().equals("NULL")
         || !ConfidenceGate.confident(scopedEngine.distribution(own, alternatives, Map.of(), NOW), .65),
         "another schema's habit must not override the asked scope's own");
      var legacy = new HistoryIndex();
      for (int i = 0; i < 5; i++) legacy.restore("sample", "sqlite", "legacy-" + i, QUERY, NOW, HistoryIndex.ObservationType.EXECUTION);
      check(!ConfidenceGate.confident(new PredictionEngine(legacy).distribution(ownContext, alternatives, Map.of(), NOW), .65),
         "Legacy observations with unknown scope must not leak into a known schema");

      for (int i = 0; i < 80; i++) index.observe("sample", "sqlite", "execution" + i, QUERY, NOW, HistoryIndex.ObservationType.EXECUTION);
      var candidate = new PredictionEngine.Candidate("NULL", "NULL", PredictionEngine.TokenType.KEYWORD, "NULL", "", false, false);
      var rival = new PredictionEngine.Candidate("NOT", "NOT", PredictionEngine.TokenType.KEYWORD, "NOT", "", false, false);
      var ranked = engine.distribution(ctx, List.of(candidate, rival), Map.of(), NOW);
      check(ranked.getFirst().origins().contains(PredictionEngine.Origin.EXACT_HISTORY), "Explain exact source: " + ranked);
      check(ConfidenceGate.confident(ranked, .65), "Dominant learned continuation: " + ranked);
      var empty = engine.predict(ctx, state -> ranked, System.nanoTime() - 1);
      check(empty.insertionText().isEmpty(), "Expired budget");
      var completion = engine.predict(ctx, state -> state.leftText().equals(PREFIX) ? ranked : List.of(),
         System.nanoTime() + Duration.ofSeconds(1).toNanos());
      check(completion.insertionText().equals("NULL"), "Stop at first lower confidence: " + completion);
      String padded = " ".repeat(2 * SqlCompletionContext.WINDOW - PREFIX.length()) + PREFIX;
      var windowEdge = PredictionEngine.context("sample", "sqlite", "main", padded, padded.length(), "edge");
      check(windowEdge != null, "Window-edge context");
      var safeAtEdge = engine.predict(windowEdge, state -> ranked, Long.MAX_VALUE);
      check(safeAtEdge.insertionText().equals("NULL"), "Keep validated first token when next context exceeds window: " + safeAtEdge);
      var replayAtEdge = engine.latestExact(windowEdge, state -> ranked, Long.MAX_VALUE);
      check(replayAtEdge.insertionText().equals("NULL"), "Exact replay must keep a validated token at the window edge: " + replayAtEdge);
      var templateAtEdge = engine.predictTemplate(windowEdge,
         (state, expected) -> ranked.stream().map(PredictionEngine.Ranked::candidate).toList(), Long.MAX_VALUE, null, null);
      check(templateAtEdge.insertionText().equals("NULL"), "Template replay must retain a validated token at the window edge: " + templateAtEdge);
      var invalid = new PredictionEngine.Candidate("wrong", "wrong.", PredictionEngine.TokenType.ALIAS, "wrong", "", false, false);
      check(engine.distribution(ctx, List.of(invalid), Map.of(), NOW).isEmpty(), "Unknown alias must never be ranked");
      check(!PredictionEngine.validInsertion(PredictionEngine.context("sample", "sqlite", "main", PREFIX + "NULL", PREFIX.length(), "1"), "NULL"),
         "Avoid duplicating tokens to right of cursor");
      var rightNull = PredictionEngine.context("sample", "sqlite", "main", PREFIX + "NULL", PREFIX.length(), "1");
      check(PredictionEngine.validatedInsertion(rightNull, "NOT NULL").equals("NOT "),
         "Trim only equal SQL tokens at a right-text overlap");
      check(!PredictionEngine.validInsertion(ctx, "'previous secret'"), "Reject historical literals");

      var large = new java.util.ArrayList<PredictionEngine.Ranked>();
      for (int i = 0; i < 160; i++) {
         var word = new PredictionEngine.Candidate("K" + i, "K" + i, PredictionEngine.TokenType.KEYWORD, "K" + i, "", true, false);
         large.add(new PredictionEngine.Ranked(word, List.of(PredictionEngine.Origin.GRAMMAR), 1, 0, 0, 0, 1.0/160, 0, 0, 0, 1.0/160));
      }
      var bounded = ProbabilityRanker.bounded(large);
      check(bounded.size() == 65 && bounded.getFirst().candidate().tokenType() == PredictionEngine.TokenType.OTHER, "OTHER retains dropped mass");
      PredictionMathTest.near(bounded.getFirst().finalScore(), .60);
      PredictionMathTest.near(bounded.stream().mapToDouble(PredictionEngine.Ranked::finalScore).sum(), 1);
      check(!ConfidenceGate.confident(bounded, .65), "No rendering OTHER");
      var newlineTable = context("SELECT * FROM\n");
      var fresh = new PredictionEngine(new HistoryIndex());
      for (var example : Map.of("SELECT x FROM t WHER", "E", "SELECT x FROM t GROU", "P BY",
            "SELECT x FROM t ORDE", "R BY", "select x from t wher", "e",
            "SELECT x FROM t LIMI", "T", "select x from t limi", "t").entrySet()) {
         var clause = context(example.getKey());
         var result = fresh.predict(clause, state -> fresh.distribution(state,
            PredictionEngine.candidates(state, List.of(), List.of(), List.of()), Map.of(), NOW), Long.MAX_VALUE);
         check(result.insertionText().equals(example.getValue()), "Unambiguous clause continuation: " + example + " got " + result);
      }
      String limitSql = "SELECT x FROM t LIMI";
      for (String dialect : List.of("postgresql", "mysql", "sqlite", "starrocks", "oracle")) {
         var state = PredictionEngine.context("sample", dialect, "main", limitSql, limitSql.length(), "editor");
         var result = fresh.predict(state, current -> fresh.distribution(current,
            PredictionEngine.candidates(current, List.of(), List.of(), List.of()), Map.of(), NOW), Long.MAX_VALUE);
         check(result.insertionText().equals(dialect.equals("oracle") ? "" : "T"), "LIMIT dialect isolation: " + dialect + " " + result);
      }
      for (String sql : List.of("SELECT x FROM t WHERE x = 1 LIMI", "select x from t where x = 'value' limi")) {
         var state = context(sql);
         var result = fresh.predict(state, current -> fresh.distribution(current,
            PredictionEngine.candidates(current, List.of(), List.of(), List.of(), false, true), Map.of(), NOW), Long.MAX_VALUE);
         check(result.insertionText().equals(sql.endsWith("limi") ? "t" : "T"), "LIMIT after a complete condition: " + sql + " " + result);
      }
      for (var example : Map.of("SELECT x FROM t WHERE x IS NO", "T",
            "SELECT x FROM t WHERE x IS NU", "LL", "select x from t where x is no", "t").entrySet()) {
         var predicate = context(example.getKey());
         var result = fresh.predict(predicate, state -> fresh.distribution(state,
            PredictionEngine.candidates(state, List.of(), List.of(), List.of()), Map.of(), NOW), Long.MAX_VALUE);
         check(result.insertionText().equals(example.getValue()), "Unambiguous IS completion: " + example + " got " + result);
      }
      var ambiguousIs = context("SELECT x FROM t WHERE x IS N");
      check(fresh.predict(ambiguousIs, state -> fresh.distribution(state,
         PredictionEngine.candidates(state, List.of(), List.of(), List.of()), Map.of(), NOW), Long.MAX_VALUE)
         .insertionText().isEmpty(), "Ambiguous IS N must not choose NULL or NOT");
      for (String sql : List.of("SELECT x FROM t WHERE x IS DI", "SELECT x FROM t WHERE x IS NOT DI")) {
         var mysql = PredictionEngine.context("sample", "mysql", "main", sql, sql.length(), "editor");
         var result = fresh.predict(mysql, state -> fresh.distribution(state,
            PredictionEngine.candidates(state, List.of(), List.of(), List.of(), false, true), Map.of(), NOW), Long.MAX_VALUE);
         check(result.insertionText().isEmpty(), "MySQL must not suggest PostgreSQL IS DISTINCT FROM: " + result);
         var injected = new PredictionEngine.Candidate("DISTINCT", "STINCT", PredictionEngine.TokenType.KEYWORD,
            "DISTINCT", "", true, false);
         check(!PredictionEngine.semanticValid(mysql, injected), "Semantic validation must reject an injected MySQL IS DISTINCT");
      }
      for (var example : Map.of("SELECT * FROM Album a WHERE a.flag IS TR", "UE",
            "select * from Album a where a.flag is fa", "lse",
            "SELECT * FROM Album a WHERE a.flag IS T", "RUE",
            "select * from Album a where a.flag is f", "alse").entrySet()) {
         var state = context(example.getKey());
         var result = fresh.predict(state, current -> fresh.distribution(current,
            PredictionEngine.candidates(current, List.of(), List.of(), List.of(), false, true), Map.of(), NOW), Long.MAX_VALUE);
         check(result.insertionText().equals(example.getValue()), "Cold metadata must not hide deterministic SQL: " + example + " got " + result);
      }
      var coldColumn = context("SELECT * FROM Album a WHERE a.Ti");
      check(PredictionEngine.candidates(coldColumn, List.of("Title"), List.of(), List.of(), false, true).isEmpty(),
         "An incomplete metadata snapshot must not create a verified column suggestion");
      String withRight = "SELECT x FROM t WHERE x IS NOT NULL";
      var beforeRight = PredictionEngine.context("sample", "sqlite", "main", withRight, withRight.indexOf("NOT") + 2, "editor");
      check(fresh.predict(beforeRight, state -> fresh.distribution(state,
         PredictionEngine.candidates(state, List.of(), List.of(), List.of()), Map.of(), NOW), Long.MAX_VALUE)
         .insertionText().isEmpty(), "Do not duplicate an IS continuation already to the right");
      var duplicateWhere = context("SELECT x FROM t WHERE x = 1 WHER");
      var duplicateChoices = PredictionEngine.candidates(duplicateWhere, List.of(), List.of(), List.of());
      check(fresh.predict(duplicateWhere, state -> fresh.distribution(state, duplicateChoices, Map.of(), NOW), Long.MAX_VALUE)
         .insertionText().isEmpty(), "A second WHERE must not become deterministic");
      for (String unsafe : List.of("SELECT x FROM t LIMIT 1 ORDE", "SELECT x FROM t OFFSET 1 ORDE",
            "SELECT x FROM t FETCH FIRST 1 ROWS ONLY WHER", "SELECT x FROM t ORDER BY x GROU",
            "SELECT x FROM t JOIN u ON t.x = u.x WHER", "SELECT x WHER", "SELECT x FROM t LIM",
            "DELETE FROM t LIMI", "SELECT x FROM t LIMIT 1 LIMI", "SELECT x FROM t WHERE x = LIMI",
            "SELECT x FROM t WHERE x = 1 AND LIMI")) {
         var state = context(unsafe);
         var options = PredictionEngine.candidates(state, List.of(), List.of(), List.of());
         check(fresh.predict(state, current -> fresh.distribution(current, options, Map.of(), NOW), Long.MAX_VALUE)
            .insertionText().isEmpty(), "Unsafe or complex clause must not become deterministic: " + unsafe);
      }
      var verifiedTable = PredictionEngine.candidates(newlineTable, List.of("Album"), List.of(), List.of(), true);
      var newlineRanking = fresh.distribution(newlineTable, verifiedTable, Map.of(), NOW);
      check(ConfidenceGate.confident(newlineRanking, RankingConfig.MIN_FIRST_PROBABILITY)
            && newlineRanking.getFirst().candidate().insertionText().equals("Album"),
         "A single verified table remains available after FROM newline");
      check(fresh.distribution(newlineTable, PredictionEngine.candidates(newlineTable, List.of(), List.of(), List.of(), false),
         Map.of(), NOW).isEmpty(), "No table may be fabricated while metadata is unavailable");
      var table = context("SELECT * FROM pay");
      var complete = new IdentifierIndex(List.of("payments", "customers"));
      var matches = complete.matching(table.partialToken(), Long.MAX_VALUE);
      var tableChoices = PredictionEngine.candidates(table, matches, List.of(), List.of(), true);
      var tableRank = engine.distribution(table, tableChoices, Map.of(), NOW);
      check(ConfidenceGate.confident(tableRank, .65) && tableRank.getFirst().candidate().insertionText().equals("ments"),
         "Verified unique table from complete prefix index");
      check(!ConfidenceGate.confident(engine.distribution(table,
         PredictionEngine.candidates(table, matches, List.of(), List.of()), Map.of(), NOW), .65),
         "A partial metadata index does not prove uniqueness");
      var weights = Map.of("a", List.of(new SchemaGraph.Edge("b", SchemaGraph.RelationType.OWNERSHIP, 0, 1)),
         "b", List.of(new SchemaGraph.Edge("a", SchemaGraph.RelationType.OWNERSHIP, 0, 1),
            new SchemaGraph.Edge("c", SchemaGraph.RelationType.DEPENDENCY, 0, .60)));
      PredictionMathTest.near(SchemaGraph.score(weights, List.of("a"), "c"), .75 * .60);
      PredictionMathTest.near(SchemaGraph.score(weights, List.of("a"), "a"), 0);
      var liveGraph = new SchemaGraph();
      liveGraph.verifyTables("sample", "main", List.of("Album", "Artist", "Other"));
      liveGraph.foreignKey("sample", "main.album", "main.artist");
      for (int i = 0; i < 15; i++) {
         liveGraph.completed("sample", "main", "SELECT * FROM Album a JOIN Artist ar ON a.ArtistId = ar.ArtistId");
         liveGraph.completed("sample", "main", "SELECT * FROM Other");
      }
      var schema = liveGraph.snapshot("sample");
      check(schema.get("main.album").stream().anyMatch(edge -> edge.relation() == SchemaGraph.RelationType.OBSERVED_JOIN),
         "Observed verified join goes into local graph: " + schema);
      check(liveGraph.snapshot("other").isEmpty(), "Graph connection isolation");

      var path = java.nio.file.Files.createTempDirectory("sqlghost-history");
      try {
         var file = new PredictionHistoryFile(path.resolve("history.tsv"));
         var item = new PredictionHistoryFile.Entry("sample", "sqlite", "id", "SELECT NUMBER", NOW, HistoryIndex.ObservationType.EXECUTION);
         file.remember(item);
         file.write();
         var read = new PredictionHistoryFile(path.resolve("history.tsv"));
         check(read.read().equals(List.of(item)), "Persist typed observations and original timestamps");
         read.clear("sample");
         read.write();
         check(new PredictionHistoryFile(path.resolve("history.tsv")).read().isEmpty(), "Persistent clear");
      } catch (java.io.IOException error) {
         throw new AssertionError(error);
      } finally {
         java.nio.file.Files.deleteIfExists(path.resolve("history.tsv"));
         java.nio.file.Files.deleteIfExists(path);
      }
      // #42: replay stops where the user's statement broke the line instead of offering it flattened onto one line.
      String multiline = "SELECT a.Title FROM Album a\n  WHERE a.Title IS NULL\nORDER BY a.Title";
      check(HistoryIndex.sanitizedStatement("SELECT 'x'\n  -- note\n  FROM t").equals("SELECT ''\n  FROM t"),
         "Persisted statements keep indentation and omit comments: " + HistoryIndex.sanitizedStatement("SELECT 'x'\n  -- note\n  FROM t"));
      check(HistoryIndex.sanitizedStatement("SELECT 'x' -- note\nFROM t /* a\nb */ WHERE").equals("SELECT '' FROM t WHERE"),
         "A line break that only ends a comment is not layout: " + HistoryIndex.sanitizedStatement("SELECT 'x' -- note\nFROM t /* a\nb */ WHERE"));
      java.util.function.BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> any = (state, token) -> {
         var target = state.parser().target();
         var type = target == null ? PredictionEngine.TokenType.KEYWORD
            : target.tableSearch() ? PredictionEngine.TokenType.TABLE : PredictionEngine.TokenType.COLUMN;
         String word = token.equals("ALBUM") ? "Album" : token.equals("TITLE") ? "Title" : token;
         return List.of(new PredictionEngine.Candidate(word, word, type, word, "", false, true),
            new PredictionEngine.Candidate(token, token, PredictionEngine.TokenType.KEYWORD, token, "", false, false));
      };
      for (boolean restored : List.of(false, true)) {
         var layout = new HistoryIndex();
         String stored = restored ? HistoryIndex.sanitizedStatement(multiline) : multiline;
         layout.observe("sample", "sqlite", "layout", stored, NOW, HistoryIndex.ObservationType.EXECUTION);
         var layoutEngine = new PredictionEngine(layout);
         String typed = "SELECT a.Title FROM ";
         var restore = PredictionEngine.multiline;
         try {
            // #44: both modes in one run; the preference decides at prediction time.
            for (boolean multilineOn : new boolean[] {false, true}) {
               PredictionEngine.multiline = () -> multilineOn;
               var beforeBreak = layoutEngine.latestExact(context(typed), any, Long.MAX_VALUE, true, null, null).insertionText();
               var atBreak = layoutEngine.latestExact(context(typed + "Album a"), any, Long.MAX_VALUE, true, null, null).insertionText();
               var lineTwo = layoutEngine.latestExact(context(typed + "Album a\n  "), any, Long.MAX_VALUE, true, null, null).insertionText();
               if (multilineOn) {
                  check(beforeBreak.startsWith("Album a\n  WHERE"), "Replay original indentation: " + beforeBreak);
                  check(atBreak.startsWith("\n  WHERE"), "Replay starts at a line boundary: " + atBreak);
               } else {
                  check(beforeBreak.equals("Album a"), "Stop before a line break: " + beforeBreak);
                  check(atBreak.isEmpty(), "No flattened continuation at a line end: " + atBreak);
                  check(!lineTwo.contains("ORDER"), "Stop at second line break: " + lineTwo);
               }
            }
         } finally {
            PredictionEngine.multiline = restore;
         }
         var nextLine = layoutEngine.latestExact(context(typed + "Album a\n  "), any, Long.MAX_VALUE, true, null, null).insertionText();
         check(nextLine.startsWith("WHERE a.Title"), "Continue on the current line: " + nextLine);
         var flat = new HistoryIndex();
         flat.observe("sample", "sqlite", "flat", multiline.replace("\n  ", " ").replace("\n", " "), NOW, HistoryIndex.ObservationType.EXECUTION);
         var oneLine = new PredictionEngine(flat).latestExact(context(typed), any, Long.MAX_VALUE, true, null, null).insertionText();
         check(oneLine.startsWith("Album a WHERE"), "Single-line history still continues across clauses: " + oneLine);
      }
      // #50: exact replay verifies an alias the remembered statement declares later against that statement and live
      // metadata; a dropped relation, a missing column or a typed right context keeps it unverified.
      String windowed = "SELECT t.Name, ROW_NUMBER() OVER (PARTITION BY t.AlbumId ORDER BY t.Milliseconds DESC) AS rn FROM Track t";
      String partition = "SELECT t.Name, ROW_NUMBER() OVER (PARTITION BY ";
      var forward = new HistoryIndex();
      forward.observe("sample", "sqlite", "forward", windowed, NOW, HistoryIndex.ObservationType.EXECUTION);
      var forwardEngine = new PredictionEngine(forward);
      for (var catalog : List.of(Map.of("TRACK", List.of("Name", "AlbumId", "Milliseconds")), Map.<String, List<String>>of(),
            Map.of("TRACK", List.of("Name", "Milliseconds")))) {
         java.util.function.BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> live = (state, token) -> {
            var target = state.parser().target();
            if (target == null || target.tableSearch() || target.relation() == null)
               return List.of("ORDER", "BY", "DESC", "AS", "FROM").contains(token) ? List.of(
                  new PredictionEngine.Candidate(token, token, PredictionEngine.TokenType.KEYWORD, token, "", false, false)) : List.of();
            return catalog.getOrDefault(HistoryIndex.key(target.relation().table().key()), List.of()).stream()
               .filter(column -> column.toLowerCase().startsWith(target.prefix().toLowerCase()))
               .map(column -> new PredictionEngine.Candidate(column, column.substring(target.prefix().length()),
                  PredictionEngine.TokenType.COLUMN, column, "t", false, true)).toList();
         };
         var offer = forwardEngine.latestExact(context(partition), live, Long.MAX_VALUE, true, null, null).insertionText();
         boolean albumKnown = catalog.getOrDefault("TRACK", List.of()).contains("AlbumId");
         check(albumKnown ? offer.startsWith("t.AlbumId ORDER BY t.Milliseconds") : !offer.contains("AlbumId"),
            "Forward alias verified only against live metadata " + catalog + ": " + offer);
         String edited = partition + ")\nFROM Album t";
         var editedContext = PredictionEngine.context("sample", "sqlite", "main", edited, partition.length(), "1");
         var rightOffer = forwardEngine.latestExact(editedContext, live, Long.MAX_VALUE, true, null, null).insertionText();
         check(!rightOffer.contains("AlbumId"), "Typed right context decides bindings: " + rightOffer);
      }
      // #50: list separators and closing brackets replay from history, attached to the expression they end, and never
      // duplicate a bracket the editor already closed to the right.
      var listed = new HistoryIndex();
      listed.observe("sample", "sqlite", "listed", "SELECT t.Name, t.Milliseconds FROM Track t WHERE t.AlbumId IN (SELECT a.AlbumId FROM Album a) ORDER BY t.Name",
         NOW, HistoryIndex.ObservationType.EXECUTION);
      var listedEngine = new PredictionEngine(listed);
      var columns = Map.of("TRACK", List.of("Name", "Milliseconds", "AlbumId"), "ALBUM", List.of("AlbumId", "Title"));
      java.util.function.BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> catalogued = (state, token) -> {
         var target = state.parser().target();
         if (target != null && target.tableSearch()) return columns.keySet().stream().map(key -> key.charAt(0) + key.substring(1).toLowerCase())
            .filter(name -> name.toLowerCase().startsWith(target.prefix().toLowerCase()))
            .map(name -> new PredictionEngine.Candidate(name, name.substring(target.prefix().length()), PredictionEngine.TokenType.TABLE,
               "main." + name.toLowerCase(), "", false, true)).toList();
         if (target != null && target.relation() != null)
            return columns.getOrDefault(HistoryIndex.key(target.relation().table().key()), List.of()).stream()
               .filter(column -> column.toLowerCase().startsWith(target.prefix().toLowerCase()))
               .map(column -> new PredictionEngine.Candidate(column, column.substring(target.prefix().length()),
                  PredictionEngine.TokenType.COLUMN, column, "", false, true)).toList();
         return List.of("FROM", "WHERE", "IN", "SELECT", "ORDER", "BY").contains(token) ? List.of(
            new PredictionEngine.Candidate(token, token, PredictionEngine.TokenType.KEYWORD, token, "", false, false)) : List.of();
      };
      String listPrefix = "SELECT t.Name";
      var listOffer = listedEngine.latestExact(context(listPrefix + " "), catalogued, Long.MAX_VALUE, true, null, null).insertionText();
      check(!listOffer.startsWith(" ,") && !listOffer.startsWith(","), "A comma is not offered after a space it would follow: " + listOffer);
      var attachedComma = listedEngine.latestExact(context(listPrefix), catalogued, Long.MAX_VALUE, true, null, null).insertionText();
      check(attachedComma.startsWith(", t.Milliseconds"), "Comma attached to the typed column: " + attachedComma);
      String inner = "SELECT t.Name, t.Milliseconds FROM Track t WHERE t.AlbumId IN (SELECT a.AlbumId FROM Album a";
      var closing = listedEngine.latestExact(context(inner), catalogued, Long.MAX_VALUE, true, null, null).insertionText();
      check(closing.equals(") ORDER BY t.Name"), "Closing bracket then the rest of the history: " + closing);
      var autoClosed = PredictionEngine.context("sample", "sqlite", "main", inner + ")", inner.length(), "1");
      var rightOffer = listedEngine.latestExact(autoClosed, catalogued, Long.MAX_VALUE, true, null, null).insertionText();
      check(!rightOffer.startsWith(")"), "No second bracket before an auto-closed one: " + rightOffer);
      // #50: exact replay continues ORDER BY with an output alias the typed statement declares, and nothing else.
      var aliased = new HistoryIndex();
      aliased.observe("sample", "sqlite", "aliased", "SELECT t.AlbumId, count(*) AS tracks FROM Track t GROUP BY t.AlbumId ORDER BY tracks DESC",
         NOW, HistoryIndex.ObservationType.EXECUTION);
      String sortPrefix = "SELECT t.AlbumId, count(*) AS tracks FROM Track t GROUP BY t.AlbumId ORDER BY ";
      var sortOffer = new PredictionEngine(aliased).latestExact(context(sortPrefix), catalogued, Long.MAX_VALUE, true, null, null).insertionText();
      check(sortOffer.equals("tracks DESC"), "Output alias of the typed statement: " + sortOffer);
      var renamed = new PredictionEngine(aliased).latestExact(context(sortPrefix.replace("AS tracks", "AS n")), catalogued, Long.MAX_VALUE, true,
         null, null).insertionText();
      check(renamed.isEmpty(), "A history word that is not an output alias here: " + renamed);
      // #44: stored indents are relative to the statement's first line. Typing on an indented line, the next line keeps
      // the remembered offset from the statement margin instead of adding the current line's indent again.
      if (PredictionEngine.MULTILINE_SPIKE) {
         var indented = new HistoryIndex();
         indented.observe("sample", "sqlite", "indented", "SELECT a.Title\n  FROM Album a\n  WHERE a.Title IS NULL\nORDER BY a.Title",
            NOW, HistoryIndex.ObservationType.EXECUTION);
         java.util.function.BiFunction<PredictionEngine.SQLContext, String, List<PredictionEngine.Candidate>> album = (state, token) -> {
            var target = state.parser().target();
            if (target != null && target.tableSearch()) return List.of(
               new PredictionEngine.Candidate("Album", "Album".substring(target.prefix().length()), PredictionEngine.TokenType.TABLE, "main.album", "", false, true));
            if (target != null && target.relation() != null) return List.of(
               new PredictionEngine.Candidate("Title", "Title".substring(target.prefix().length()), PredictionEngine.TokenType.COLUMN, "a.title", "a", false, true));
            return List.of("WHERE", "IS", "NULL", "ORDER", "BY").contains(token) ? List.of(
               new PredictionEngine.Candidate(token, token, PredictionEngine.TokenType.KEYWORD, token, "", false, false)) : List.of();
         };
         var fromLine = new PredictionEngine(indented).latestExact(context("SELECT a.Title\n  FROM "), album, Long.MAX_VALUE, true, null, null)
            .insertionText();
         check(fromLine.startsWith("Album a\n  WHERE a.Title") && !fromLine.contains("\n    "), "Relative indentation from an indented line: "
            + fromLine.replace("\n", "\\n"));
      }
      // #43: a sort modifier needs a sort expression before it.
      var desc = new PredictionEngine.Candidate("DESC", "DESC", PredictionEngine.TokenType.KEYWORD, "DESC", "", false, false);
      for (String pending : List.of("SELECT a, count(*) n FROM t GROUP BY a ORDER BY ", "SELECT a FROM t ORDER BY a, ",
            "SELECT row_number() OVER (ORDER BY "))
         check(!PredictionEngine.semanticValid(context(pending), desc), "No DESC without a sort expression: " + pending);
      for (String sorted : List.of("SELECT a, count(*) n FROM t GROUP BY a ORDER BY n ", "SELECT a FROM t ORDER BY count(*) "))
         check(PredictionEngine.semanticValid(context(sorted), desc), "DESC after a sort expression: " + sorted);
      // #43: history continued ORDER BY with an output alias, which is not a statistical candidate; shorter contexts
      // must not fill the gap with a word the user never wrote there.
      var sorted = new HistoryIndex();
      String grouped = "SELECT Title, count(*) AS n, sum(AlbumId) AS total FROM Album GROUP BY Title HAVING sum(AlbumId) > 1 ORDER BY total DESC";
      for (int i = 0; i < 10; i++) sorted.observe("sample", "sqlite", "sorted-" + i, grouped, NOW + i, HistoryIndex.ObservationType.EXECUTION);
      var sortedEngine = new PredictionEngine(sorted);
      String atOrder = grouped.substring(0, grouped.indexOf("ORDER BY ") + 9);
      var orderGuess = sortedEngine.predict(context(atOrder), state -> sortedEngine.distribution(state,
         PredictionEngine.candidates(state, List.of("AlbumId", "Title"), List.of("sum", "count"), List.of(), true), Map.of(), NOW + 20),
         Long.MAX_VALUE).insertionText();
      check(orderGuess.isEmpty(), "No statistical guess where history used an output alias: " + orderGuess);
      // #43 R2: one source set filtered Album by AlbumId, a join filtered it by Title as often. After "WHERE a." the
      // single-source history alone must not decide; a clear majority for the relation still does.
      String single = "SELECT a.Title FROM Album a WHERE a.AlbumId > 0";
      String joined = "SELECT a.Title FROM Album a JOIN Artist r ON r.ArtistId = a.ArtistId WHERE a.Title = 'x'";
      String typed = "SELECT a.AlbumId FROM Album a WHERE a.";
      for (int[] runs : new int[][] {{3, 3}, {3, 0}, {6, 1}}) {
         var competing = new HistoryIndex();
         int id = 0;
         for (int i = 0; i < runs[0]; i++) competing.observe("sample", "sqlite", "c-" + id++, single, NOW + id, HistoryIndex.ObservationType.EXECUTION);
         for (int i = 0; i < runs[1]; i++) competing.observe("sample", "sqlite", "c-" + id++, joined, NOW + id, HistoryIndex.ObservationType.EXECUTION);
         var competingEngine = new PredictionEngine(competing);
         String guess = competingEngine.predict(context(typed), state -> competingEngine.distribution(state,
            PredictionEngine.candidates(state, List.of("AlbumId", "Title", "ArtistId"), List.of(), List.of(), true), Map.of(), NOW + 20),
            Long.MAX_VALUE).insertionText();
         boolean contested = runs[1] * 2 > runs[0];
         check(contested ? guess.isEmpty() : guess.startsWith("AlbumId"),
            "Competing column history " + runs[0] + ":" + runs[1] + " gave '" + guess + "'");
      }
      System.out.println("Prediction indexes, semantic guards and graph formulas passed");
   }
}
