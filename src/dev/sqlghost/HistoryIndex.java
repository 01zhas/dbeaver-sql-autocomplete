package dev.sqlghost;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.apache.commons.collections4.trie.PatriciaTrie;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

import static dev.sqlghost.RankingConfig.*;

final class HistoryIndex {
   private static final Pattern NUMBER = Pattern.compile("[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?");
   private static final Pattern LEXER = Pattern.compile(
      SqlCompletionContext.TOKEN.pattern().replace("|\\S", "|(?<![\\p{L}0-9_$])[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?|\\S"));
   private static final int MAX_INDEXED_CHARACTERS = 2 * SqlCompletionContext.WINDOW;
   private final Map<String, ConnectionIndex> connections = new ConcurrentHashMap<>();

   // Only a private rebuild index can update a row before readers can reach it.
   private final boolean rebuilding;

   HistoryIndex() { this(false); }
   private HistoryIndex(boolean rebuilding) { this.rebuilding = rebuilding; }

   record Site(String clause, String expected, List<String> sources) {}
   record Lexeme(String token, int start, int end) {}
   record NGram(String dialect, String catalog, String schema, Site site, List<Integer> prefix) {}
   /**
    * #43: the column written after {@code <word> <qualifier>.} for the relation the qualifier binds, over every source
    * set. Site n-grams are keyed by the exact source set and cannot see competing choices made in other queries.
    */
   /** Scope marker for counts kept for the whole connection, whatever database or schema was the default. */
   static final int ANY_CONTEXT_LENGTH = 3, FULL_ORDERS = 1, MAX_NGRAM_ROWS = 150_000, MAX_PREFIX_ROWS = 100_000;
   static final String ANY = "\u0001any";
   private record QualifiedSlot(String dialect, String catalog, String schema, String relation, String before) {}
   /** Exact and template statements are kept per dialect and default catalog/schema; null scope means unknown legacy data. */
   private record StatementKey(String dialect, String catalog, String schema) {}
   record Observation(String connectionId, String dialect, String id, List<String> normalizedTokens, long timestamp,
         String statementFingerprint, ObservationType observationType) {}
   enum ObservationType {
      EXECUTION(EXECUTED), MANUAL_INPUT(MANUAL), ACCEPTANCE(ACCEPTED), PARTIAL_ACCEPTANCE(PARTIAL);
      final double weight;
      ObservationType(double weight) { this.weight = weight; }
   }
   private record Count(long raw, double session, double shortTerm, double longTerm, long updated, long latest) {
      Count add(double weight, long now, boolean sessionObservation) {
         long time = Math.max(now, updated);
         return new Count(raw + (weight > 0 ? 1 : 0),
            read(0,time) + (sessionObservation ? PredictionMath.decay(weight, time-now, HALF_LIVES[0]) : 0),
            read(1,time) + PredictionMath.decay(weight, time-now, HALF_LIVES[1]),
            read(2,time) + PredictionMath.decay(weight, time-now, HALF_LIVES[2]), time, Math.max(latest, now));
      }
      double read(int level, long now) {
         double value = switch (level) { case 0 -> session; case 1 -> shortTerm; default -> longTerm; };
         return PredictionMath.decay(value, now - updated, HALF_LIVES[level]);
      }
   }
   private static final Count EMPTY = new Count(0, 0, 0, 0, 0, 0);
   record HistoryRecord(List<String> statementTokens, Count counter, String fingerprint, String catalog, String schema, List<String> spelling, Map<Integer, SqlCompletionContext.AliasUse> aliases,
         Map<Integer, String> lineBreaks) {
      long observations() { return counter.raw(); }
      long latest() { return counter.latest(); }
      /** Decayed weight (session, short-term, long-term mixed as in ranking), for competing continuations (#64). */
      double weight(long now) {
         double sum = 0;
         for (int level = 0; level < HISTORY_WEIGHTS.length; level++) sum += HISTORY_WEIGHTS[level] * counter.read(level, now);
         return sum;
      }

      /**
       * #158: this statement about other objects. Table and column names (a word after {@code .}, FROM or JOIN) are
       * typed placeholders bound by the words already typed; everything else, a schema included, must be the same.
       * Aliases are placeholders already. Null when the shapes differ. The caller verifies every replayed name against metadata.
       */
      HistoryRecord transferred(List<String> typed, List<String> typedSpelling) {
         if (spelling == null || typed.size() >= statementTokens.size() || spelling.size() != statementTokens.size()) return null;
         var names = new HashMap<String, Integer>();
         for (int i = 0; i < typed.size(); i++) {
            String old = statementTokens.get(i), now = typed.get(i);
            if (named(statementTokens, i) && named(typed, i)) {
               Integer first = names.putIfAbsent(old, i);
               if (first != null && !typed.get(first).equals(now)) return null;
            } else if (!old.equals(now)) return null;
         }
         var words = new ArrayList<>(statementTokens);
         var written = new ArrayList<>(spelling);
         for (int i = 0; i < words.size(); i++) {
            Integer at = i < typed.size() || named(statementTokens, i) ? names.get(words.get(i)) : null;
            if (at == null) continue;
            words.set(i, typed.get(at));
            written.set(i, typedSpelling.get(at));
         }
         var bound = new HashMap<Integer, SqlCompletionContext.AliasUse>();
         aliases.forEach((position, use) -> {
            var table = use.relation().table();
            Integer at = names.get(key(table.quoted() ? '"' + table.text() + '"' : table.text()));
            bound.put(position, at == null ? use : new SqlCompletionContext.AliasUse(use.declaration(), use.declarationEnd(),
               new SqlCompletionContext.Relation(use.relation().catalog(), use.relation().schema(),
                  relationName(typedSpelling.get(at))), use.spelling()));
         });
         return new HistoryRecord(List.copyOf(words), counter, fingerprint, catalog, schema, List.copyOf(written),
            Map.copyOf(bound), lineBreaks);
      }

      private static SqlCompletionContext.Name relationName(String spelled) {
         boolean quoted = "\"`[".indexOf(spelled.charAt(0)) >= 0;
         return new SqlCompletionContext.Name(quoted ? spelled.substring(1, spelled.length() - 1) : spelled, quoted);
      }

      private static boolean named(List<String> words, int i) {
         if (i == 0 || i >= words.size()) return false;
         String before = words.get(i - 1), word = words.get(i);
         return (before.equals(".") || before.equals("FROM") || before.equals("JOIN"))
            && (i + 1 >= words.size() || !words.get(i + 1).equals("."))
            && (Character.isJavaIdentifierStart(word.charAt(0)) || "\"`[".indexOf(word.charAt(0)) >= 0)
            && !word.startsWith("ALIAS_");
      }
   }
   private static final String DELIMITER = "\u001f";
   private static final long HASH_START = 0xcbf29ce484222325L;

   /** FNV-1a, 64 bit, continued over {@code text}: the hash of a prefix is the hash of its words one after another. */
   private static long hash(long state, String text) {
      for (int i = 0; i < text.length(); i++) {
         state = (state ^ text.charAt(i)) * 0x100000001b3L;
         state ^= state >>> 29; // spreads short words into the high bits as well; the same steps run for write and read
      }
      return state;
   }
   /**
    * Next-word counts of one context. Most contexts are followed by one or two words, so up to {@link #SMALL} counts sit
    * in two short arrays (about a quarter of a hash map's size); a busier row becomes a hash map.
    */
   private static final class Row {
      static final int SMALL = 6;
      private int[] tokens = new int[1];
      private Count[] counts = new Count[1];
      private int size;
      private Int2ObjectOpenHashMap<Count> big;

      Row() {}

      Row copy() {
         var row = new Row();
         if (big != null) row.big = new Int2ObjectOpenHashMap<>(big);
         else { row.tokens = tokens.clone(); row.counts = counts.clone(); row.size = size; }
         return row;
      }

      Count getOrDefault(int token, Count fallback) {
         if (big != null) return big.getOrDefault(token, fallback);
         for (int i = 0; i < size; i++) if (tokens[i] == token) return counts[i];
         return fallback;
      }

      void put(int token, Count count) {
         if (big != null) { big.put(token, count); return; }
         for (int i = 0; i < size; i++) if (tokens[i] == token) { counts[i] = count; return; }
         if (size == SMALL) {
            big = new Int2ObjectOpenHashMap<>(SMALL * 2);
            for (int i = 0; i < size; i++) big.put(tokens[i], counts[i]);
            big.put(token, count);
            tokens = null;
            counts = null;
            return;
         }
         if (size == tokens.length) {
            tokens = java.util.Arrays.copyOf(tokens, Math.min(SMALL, size * 2));
            counts = java.util.Arrays.copyOf(counts, tokens.length);
         }
         tokens[size] = token;
         counts[size++] = count;
      }

      boolean anyObserved() {
         if (big != null) { for (var count : big.values()) if (count.raw() > 0) return true; return false; }
         for (int i = 0; i < size; i++) if (counts[i].raw() > 0) return true;
         return false;
      }
   }

   private static final class StatementIndex {
      final PatriciaTrie<HistoryRecord> statements = new PatriciaTrie<>();
      final java.util.concurrent.locks.StampedLock publication = new java.util.concurrent.locks.StampedLock();
      final Map<String, List<HistoryRecord>> recent = new java.util.concurrent.ConcurrentHashMap<>();
      /** Next-word counts by statement prefix. The key is a 64-bit hash of the prefix text, not the text: a statement of n words
       *  would otherwise keep n prefixes of up to n words each (quadratic memory, the largest part of the index). */
      final Map<Long, Row> prefixes = new ConcurrentHashMap<>();

      void update(List<String> tokens, List<Integer> ids, double increment, long timestamp, boolean newObservation,
            boolean replayable, boolean sessionObservation, String catalog, String schema, List<String> spelling,
            Map<Integer, SqlCompletionContext.AliasUse> aliases, Map<Integer, String> lineBreaks, boolean rebuilding) {
         update(tokens, ids, increment, timestamp, newObservation, replayable, sessionObservation, catalog, schema, spelling, aliases,
            lineBreaks, rebuilding, true);
      }

      void update(List<String> tokens, List<Integer> ids, double increment, long timestamp, boolean newObservation,
            boolean replayable, boolean sessionObservation, String catalog, String schema, List<String> spelling,
            Map<Integer, SqlCompletionContext.AliasUse> aliases, Map<Integer, String> lineBreaks, boolean rebuilding, boolean countPrefixes) {
         StringBuilder prefix = new StringBuilder();
         long hash = HASH_START;
         for (int i = 0; i < tokens.size(); i++) {
            // Memory ceiling: a prefix never seen before is not counted once the index holds this many; known ones keep counting.
            if (countPrefixes && (prefixes.size() < MAX_PREFIX_ROWS || prefixes.containsKey(hash)))
               increment(prefixes, hash, ids.get(i), increment, timestamp, newObservation, sessionObservation, rebuilding);
            String piece = escaped(tokens.get(i)) + DELIMITER;
            prefix.append(piece);
            hash = hash(hash, piece);
         }
         if (!replayable) return;
         long stamp = publication.writeLock();
         try {
            String key = spelling == null ? prefix.toString() : prefix + escaped(java.util.Objects.toString(catalog, "")) + DELIMITER
               + escaped(java.util.Objects.toString(schema, ""));
            if (!aliases.isEmpty()) {
               key += aliases.entrySet().stream().sorted(Map.Entry.comparingByKey())
                  .map(entry -> DELIMITER + entry.getKey() + ":" + entry.getValue().declaration())
                  .collect(java.util.stream.Collectors.joining());
            }
            var existing = statements.get(key);
            statements.put(key, new HistoryRecord(tokens,
               HistoryIndex.update(existing == null ? EMPTY : existing.counter(), increment, timestamp, newObservation, sessionObservation),
               key, catalog, schema, spelling, Map.copyOf(aliases), lineBreaks));
            recent.clear();
         } finally { publication.unlockWrite(stamp); }
      }

      List<HistoryRecord> latest(String prefix, long deadline) {
         long stamp = publication.tryReadLock();
         if (stamp == 0) return List.of();
         try {
            var cached = recent.get(prefix);
            if (cached != null) return cached;
            var order = java.util.Comparator.<HistoryRecord>comparingLong(record -> record.counter().latest()).reversed()
               .thenComparing(java.util.Comparator.<HistoryRecord>comparingLong(record -> record.counter().raw()).reversed())
               .thenComparing(HistoryRecord::fingerprint);
            var top = new java.util.PriorityQueue<HistoryRecord>(MAX_CANDIDATES, order.reversed());
            var view = prefix.isEmpty() ? statements : statements.prefixMap(prefix);
            for (var record : view.values()) {
               if (System.nanoTime() >= deadline || Thread.currentThread().isInterrupted()) return List.of();
               if (top.size() < MAX_CANDIDATES) top.add(record);
               else if (order.compare(record, top.element()) < 0) {
                  top.remove();
                  top.add(record);
               }
            }
            var result = top.stream().sorted(order).toList();
            if (recent.size() < MAX_CANDIDATES) recent.putIfAbsent(prefix, result);
            return result;
         } finally { publication.unlockRead(stamp); }
      }
   }

   private static final class ConnectionIndex {
      final Object2IntOpenHashMap<String> vocabulary = new Object2IntOpenHashMap<>();
      final Map<String,Integer> interned = new ConcurrentHashMap<>();
      final Map<NGram,Row> ngrams = new ConcurrentHashMap<>();
      final Map<QualifiedSlot,Row> qualified = new ConcurrentHashMap<>();
      final Map<StatementKey,StatementIndex> exact = new ConcurrentHashMap<>();
      final Map<StatementKey,StatementIndex> templates = new ConcurrentHashMap<>();
      final Map<String,Double> observed = new HashMap<>();
      final Map<ValueKey, Map<String, Count>> values = new ConcurrentHashMap<>();
      volatile long revision;
   }

   static final int MAX_VALUE_SITES = 4096, MAX_VALUES_PER_SITE = 64;
   private record ValueKey(String dialect, String catalog, String schema, LiteralValues.Site site) {}
   /** A learned literal value as written, ranked by decayed frequency and recency. */
   record Value(String spelling, double score, long observations, long latest) {}

   private static void recordValues(ConnectionIndex index, String dialect, String catalog, String schema, String sql,
         double increment, long timestamp, boolean sessionObservation) {
      for (var observed : LiteralValues.extract(sql)) {
         var key = new ValueKey(dialect, catalog, schema, observed.site());
         if (!index.values.containsKey(key) && index.values.size() >= MAX_VALUE_SITES) continue;
         var row = new HashMap<>(index.values.getOrDefault(key, Map.of()));
         row.merge(observed.value(), EMPTY.add(increment, timestamp, sessionObservation),
            (old, ignored) -> old.add(increment, timestamp, sessionObservation));
         if (row.size() > MAX_VALUES_PER_SITE) row.entrySet().stream()
            .min(java.util.Comparator.comparingDouble(entry -> entry.getValue().read(2, timestamp)))
            .ifPresent(weakest -> row.remove(weakest.getKey()));
         index.values.put(key, Map.copyOf(row));
      }
   }

   List<Value> values(String connection, String dialect, String catalog, String schema, LiteralValues.Site site, long now) {
      var index = connection == null ? null : connections.get(connection);
      var row = index == null ? null : index.values.get(new ValueKey(Principals.tag(connection, dialect), catalog, schema, site));
      if (row == null) return List.of();
      return row.entrySet().stream().map(entry -> new Value(entry.getKey(),
            entry.getValue().read(1, now) + entry.getValue().read(2, now), entry.getValue().raw(), entry.getValue().latest()))
         .sorted(java.util.Comparator.comparingDouble(Value::score).reversed()
            .thenComparing(java.util.Comparator.comparingLong(Value::latest).reversed()).thenComparing(Value::spelling))
         .toList();
   }
   record Counts(double[] weighted, long[] raw, long[] latest) {}
   /**
    * {@code aliasSlot}: the longest observed context was followed only by an alias declaration, never by a candidate.
    * {@code unsupported}: it was followed only by words that are not candidates (an alias, an output alias, a literal).
    */
   record Evidence(List<Counts> ngrams, Counts template, Counts exact, boolean aliasSlot, boolean unsupported) {}

   record Stats(int observations, int tokens, int ngramRows, int exactStatements, int templateStatements) {}

   Stats stats() {
      int observations = 0, tokens = 0, ngrams = 0, exact = 0, templates = 0;
      for (var index : connections.values()) synchronized (index) {
         observations += index.observed.size();
         tokens += index.vocabulary.size();
         // The connection-wide copies (ANY) are not counted: they mirror the scoped rows.
         ngrams += (int) index.ngrams.keySet().stream().filter(key -> !ANY.equals(key.schema())).count();
         for (var entry : index.exact.entrySet()) if (!ANY.equals(entry.getKey().schema())) exact += entry.getValue().statements.size();
         for (var entry : index.templates.entrySet()) if (!ANY.equals(entry.getKey().schema())) templates += entry.getValue().statements.size();
      }
      return new Stats(observations, tokens, ngrams, exact, templates);
   }

   void clear(String connection) { connections.remove(connection); }

   void replaceConnection(String connection, List<PredictionHistoryFile.Entry> entries, java.util.Set<String> sessionIds) {
      var replacement = new HistoryIndex(true);
      for (var entry : entries) replacement.observe(entry, sessionIds.contains(entry.id()));
      var index = replacement.connections.get(connection);
      if (index == null) connections.remove(connection);
      else connections.put(connection, index);
   }

   static List<Lexeme> tokenize(String sql) {
      var result = new ArrayList<Lexeme>();
      var matcher = LEXER.matcher(sql);
      while (matcher.find()) {
         String token = matcher.group();
         if (matcher.group("ignored") != null) {
            if (token.startsWith("--") || token.startsWith("/*")) continue;
            token = "STRING";
         } else if (NUMBER.matcher(token).matches()) token = "NUMBER";
         else if (matcher.group("quoted") == null) token = key(token);
         result.add(new Lexeme(token, matcher.start(), matcher.end()));
      }
      return List.copyOf(result);
   }

   static String key(String token) {
      return token.startsWith("\"") || token.startsWith("`") || token.startsWith("[")
         ? token : token.toUpperCase(Locale.ROOT);
   }

   private static String safeSpelling(String sql, Lexeme token) {
      return switch (token.token()) {
         case "STRING" -> "''";
         case "NUMBER" -> "0";
         default -> sql.substring(token.start(), token.end());
      };
   }

   /**
    * Token positions preceded by a line break in the user's statement (#42). The line break that only ends a line comment
    * is not layout: comments are not replayed, so {@code x -- note\nWHERE} continues as {@code x WHERE}.
    */
   static Map<Integer, String> lineBreaks(String sql, List<Lexeme> lexemes) {
      var breaks = new HashMap<Integer, String>();
      String base = lexemes.isEmpty() ? "" : indentation(sql.substring(0, lexemes.getFirst().start()));
      for (int i = 1; i < lexemes.size(); i++) {
         String originalGap = sql.substring(lexemes.get(i-1).end(), lexemes.get(i).start());
         String gap = originalGap.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("--[^\\r\\n]*(?:\\r\\n|[\\r\\n])?", " ");
         int end = Math.max(gap.lastIndexOf('\n'), gap.lastIndexOf('\r'));
         if (end < 0) continue;
         int originalEnd = Math.max(originalGap.lastIndexOf('\n'), originalGap.lastIndexOf('\r'));
         String tail = originalGap.substring(originalEnd + 1);
         String indent = indentation(tail);
         breaks.put(i, indent.startsWith(base) ? indent.substring(base.length()) : indent);
      }
      return breaks;
   }

   static String indentation(String line) {
      int i = 0;
      while (i < line.length() && i < 128 && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) i++;
      return line.substring(0, i);
   }

   /** Tokens with literals masked. Only horizontal indentation survives a line break. */
   static String sanitizedStatement(String sql) {
      var lexemes = tokenize(sql);
      var breaks = lineBreaks(sql, lexemes);
      var result = new StringBuilder();
      for (int i = 0; i < lexemes.size(); i++) {
         if (i > 0) {
            String indent = breaks.get(i);
            if (indent == null) result.append(' ');
            else result.append('\n').append(indent);
         }
         result.append(safeSpelling(sql, lexemes.get(i)));
      }
      return result.toString();
   }

   static Site site(String sql, int offset) {
      var analysis = SqlCompletionContext.analyzeStatement(sql, offset, true);
      if (analysis == null) return new Site("", "", List.of());
      var syntax = analysis.syntax();
      var target = analysis.target();
      String expected = target == null ? "SYNTAX" : target.tableSearch() ? "TABLE" : "COLUMN";
      var sources = SqlCompletionContext.sourceSignature(sql, offset);
      String clause = syntax == null ? "QUALIFIED" : syntax.slot().name();
      return new Site(clause, expected, sources);
   }

   void observe(String connection, String dialect, String observationId, String sql, long timestamp, ObservationType type) {
      observe(connection, dialect, null, null, observationId, sql, timestamp, type, true);
   }

   void restore(String connection, String dialect, String observationId, String sql, long timestamp, ObservationType type) {
      observe(connection, dialect, null, null, observationId, sql, timestamp, type, false);
   }

   void observe(PredictionHistoryFile.Entry entry, boolean sessionObservation) {
      // Structure is always learned from the sanitized text; literal values only from rows that retained them.
      observe(entry.connection(), entry.dialect(), entry.catalog(), entry.schema(), entry.id(),
         entry.literals() ? sanitizedStatement(entry.sql()) : entry.sql(), entry.timestamp(), entry.type(), sessionObservation,
         entry.literals() ? entry.sql() : null);
   }

   private void observe(String connection, String dialect, String catalog, String schema, String observationId, String sql, long timestamp,
         ObservationType type, boolean sessionObservation) {
      observe(connection, dialect, catalog, schema, observationId, sql, timestamp, type, sessionObservation, null);
   }

   private void observe(String connection, String dialect, String catalog, String schema, String observationId, String sql, long timestamp,
         ObservationType type, boolean sessionObservation, String valueSql) {
      if (connection == null || sql.isBlank() || sql.length() > MAX_INDEXED_CHARACTERS) return;
      var lexemes = tokenize(sql);
      if (!lexemes.isEmpty() && lexemes.getLast().token().equals(";")) {
         sql = sql.substring(0, lexemes.getLast().start());
         lexemes = lexemes.subList(0, lexemes.size()-1);
      }
      if (lexemes.isEmpty() || lexemes.size() > MAX_STATEMENT_TOKENS
            || lexemes.stream().anyMatch(token -> token.token().equals(";"))) return;
      String statement = sql;
      var exactTokens = lexemes.stream().map(Lexeme::token).toList();
      var templateAliases = new HashMap<Integer, SqlCompletionContext.AliasUse>();
      boolean completed = type == ObservationType.EXECUTION || type == ObservationType.MANUAL_INPUT;
      var normalized = SqlCompletionContext.normalizeAliases(sql, lexemes, completed ? templateAliases : null);
      var event = new Observation(connection, dialect, observationId, normalized, timestamp,
         String.join("\u001f", exactTokens), type);
      var index = connections.computeIfAbsent(connection, ignored -> new ConnectionIndex());
      synchronized (index) {
         double previous = index.observed.getOrDefault(event.id(), 0.0);
         double increment = type.weight - previous;
         if (increment <= 0) return;
         index.observed.put(event.id(), type.weight);
         index.revision++;
         if (valueSql != null) recordValues(index, dialect, catalog, schema, valueSql, increment, timestamp, sessionObservation);
         try {
            List<Integer> exactIds = intern(index, exactTokens);
            List<Integer> templateIds = intern(index, normalized);
            List<String> spelling = completed ? lexemes.stream().map(token -> safeSpelling(statement, token)).toList() : null;
            var lineBreaks = completed ? lineBreaks(statement, lexemes) : null;
            var scope = new StatementKey(dialect, catalog, schema);
            index.exact.computeIfAbsent(scope, ignored -> new StatementIndex()).update(exactTokens, exactIds, increment,
               timestamp, previous == 0, completed, sessionObservation, catalog, schema,
               spelling, Map.of(), lineBreaks, rebuilding);
            index.templates.computeIfAbsent(scope, ignored -> new StatementIndex()).update(normalized, templateIds, increment,
               timestamp, previous == 0, completed, sessionObservation, catalog, schema,
               spelling, templateAliases, lineBreaks, rebuilding);
            if (catalog != null || schema != null) { // the connection's own counts, read only where the scope has none (lookup)
               var any = new StatementKey(dialect, ANY, ANY);
               index.exact.computeIfAbsent(any, ignored -> new StatementIndex()).update(exactTokens, exactIds, increment,
                  timestamp, previous == 0, completed, sessionObservation, ANY, ANY, spelling, Map.of(), lineBreaks, rebuilding, false);
               index.templates.computeIfAbsent(any, ignored -> new StatementIndex()).update(normalized, templateIds, increment,
                  timestamp, previous == 0, completed, sessionObservation, ANY, ANY, spelling, templateAliases, lineBreaks, rebuilding, false);
            }
            for (int i = 0; i < lexemes.size(); i++) {
               String left = sql.substring(0, lexemes.get(i).start());
               Site site = site(left, left.length());
               List<Lexeme> contextLexemes = lexemes.subList(Math.max(0, i-MAX_CONTEXT_LENGTH), i);
               var scopedPrefix = intern(index, SqlCompletionContext.normalizeAliases(left, contextLexemes));
               String throughTarget = sql.substring(0, lexemes.get(i).end());
               var targetKey = SqlCompletionContext.normalizeAliases(throughTarget, lexemes.subList(i, i+1)).getFirst();
               int targetId = intern(index, List.of(targetKey)).getFirst();
               var slot = i < 2 ? null : qualifiedSlot(left, lexemes.subList(0, i));
               // Also counted for the whole connection (ANY): what was learned in another database, or before the default
               // schema was known, still tells the next word until the asked scope has habits of its own (#166 stays for
               // statements, lines and values).
               boolean legacy = catalog == null && schema == null;
               for (String[] where : legacy ? new String[][] {{catalog, schema}} : new String[][] {{catalog, schema}, {ANY, ANY}}) {
                  // The connection-wide copy keeps short contexts only: it is a fallback, and long ones would double the memory.
                  int most = where[0] == ANY ? Math.min(scopedPrefix.size(), ANY_CONTEXT_LENGTH) : scopedPrefix.size();
                  for (int order = 0; order <= most; order++) {
                     var key = new NGram(dialect, where[0], where[1], site, List.copyOf(scopedPrefix.subList(scopedPrefix.size()-order, scopedPrefix.size())));
                     // Memory ceiling: once the connection holds this many rows, a context never seen before is learned only
                     // while it is short; known contexts keep counting. Long contexts are mostly seen once and cost the most.
                     if (order > FULL_ORDERS && index.ngrams.size() >= MAX_NGRAM_ROWS && !index.ngrams.containsKey(key)) continue;
                     increment(index.ngrams, key, targetId, increment, timestamp, previous == 0, sessionObservation, rebuilding);
                  }
                  if (slot != null) increment(index.qualified, new QualifiedSlot(dialect, where[0], where[1], slot.get(0), slot.get(1)),
                     targetId, increment, timestamp, previous == 0, sessionObservation, rebuilding);
               }
            }
         } finally {
            index.revision++;
         }
      }
   }

   private static List<Integer> intern(ConnectionIndex index, List<String> tokens) {
      return tokens.stream().map(token -> index.interned.computeIfAbsent(token, ignored -> {
         int id = index.vocabulary.size();
         index.vocabulary.put(token, id);
         return id;
      })).toList();
   }

   private static Count update(Count current, double increment, long timestamp, boolean newObservation, boolean sessionObservation) {
      Count next = current.add(increment, timestamp, sessionObservation);
      return newObservation ? next : new Count(current.raw(), next.session(), next.shortTerm(), next.longTerm(), next.updated(), next.latest());
   }

   private static <K> void increment(Map<K,Row> rows, K key, int token, double weight,
         long time, boolean isNew, boolean sessionObservation, boolean rebuilding) {
      var previous = rows.get(key);
      var row = previous == null ? new Row()
         : rebuilding ? previous : previous.copy();
      row.put(token, update(row.getOrDefault(token, EMPTY), weight, time, isNew, sessionObservation));
      rows.put(key, row);
   }

   private static String escaped(String token) {
      return token.replace("\u001e", "\u001eE").replace(DELIMITER, "\u001eF");
   }

   private static String canonical(List<String> tokens) {
      return tokens.isEmpty() ? "" : tokens.stream().map(HistoryIndex::escaped)
         .collect(java.util.stream.Collectors.joining(DELIMITER, "", DELIMITER));
   }

   List<HistoryRecord> latest(String connection, String dialect, List<String> prefix, String partial, long deadline) {
      return latest(connection, dialect, null, null, prefix, partial, deadline);
   }

   List<HistoryRecord> latest(String connection, String dialect, String catalog, String schema, List<String> prefix, String partial, long deadline) {
      dialect = Principals.tag(connection, dialect);
      var index = connection == null ? null : connections.get(connection);
      var statements = index == null ? null : index.exact.get(new StatementKey(dialect, catalog, schema));
      var found = statements == null ? List.<HistoryRecord>of() : statements.latest(canonical(prefix) + escaped(key(partial)), deadline);
      if (!found.isEmpty() || index == null || catalog == null && schema == null) return found;
      var any = index.exact.get(new StatementKey(dialect, ANY, ANY));
      return any == null ? found : any.latest(canonical(prefix) + escaped(key(partial)), deadline);
   }

   List<HistoryRecord> latestTemplates(String connection, String dialect, List<String> prefix, String partial, long deadline) {
      return latestTemplates(connection, dialect, null, null, prefix, partial, deadline);
   }

   List<HistoryRecord> latestTemplates(String connection, String dialect, String catalog, String schema, List<String> prefix,
         String partial, long deadline) {
      dialect = Principals.tag(connection, dialect);
      var index = connection == null ? null : connections.get(connection);
      var statements = index == null ? null : index.templates.get(new StatementKey(dialect, catalog, schema));
      var found = statements == null ? List.<HistoryRecord>of() : statements.latest(canonical(prefix) + escaped(key(partial)), deadline);
      if (!found.isEmpty() || index == null || catalog == null && schema == null) return found;
      var any = index.templates.get(new StatementKey(dialect, ANY, ANY));
      return any == null ? found : any.latest(canonical(prefix) + escaped(key(partial)), deadline);
   }

   Evidence lookup(String connection, String dialect, Site site, List<String> exact, List<String> template,
         List<String> candidates, List<String> normalizedCandidates, long now) {
      return lookup(connection, dialect, null, null, site, exact, template, candidates, normalizedCandidates, now);
   }

   Evidence lookup(String connection, String dialect, String catalog, String schema, Site site, List<String> exact, List<String> template,
         List<String> candidates, List<String> normalizedCandidates, long now) {
      dialect = Principals.tag(connection, dialect);
      var index = connection == null ? null : connections.get(connection);
      if (index == null) return emptyEvidence(candidates.size());
      long revision = index.revision;
      if ((revision & 1) != 0) return emptyEvidence(candidates.size());
      List<Integer> templateIds = ids(index, template);
      List<Integer> targets = ids(index, candidates), normalizedTargets = ids(index, normalizedCandidates);
      List<Counts> levels = new ArrayList<>();
      Row deepest = null;
      String gramCatalog = catalog, gramSchema = schema;
      for (int attempt = 0; attempt < 2; attempt++) {
         levels.clear();
         deepest = null;
         boolean seen = false;
         for (int order = 0; order <= Math.min(MAX_CONTEXT_LENGTH, template.size()); order++) {
            var prefix = templateIds.subList(templateIds.size()-order, templateIds.size());
            var row = prefix.contains(-1) ? null : index.ngrams.get(new NGram(dialect, gramCatalog, gramSchema, site, prefix));
            if (row != null && order > 0) deepest = row;
            var counts = read(row == null ? id -> EMPTY : id -> row.getOrDefault(id, EMPTY), normalizedTargets, now);
            if (java.util.Arrays.stream(counts.raw()).anyMatch(raw -> raw > 0)) seen = true;
            levels.add(counts);
         }
         // Nothing known in this scope for these words: use what the whole connection learned, never over a scope's own habits.
         if (seen || catalog == null && schema == null || ANY.equals(gramCatalog)) break;
         gramCatalog = ANY;
         gramSchema = ANY;
      }
      var result = new Evidence(List.copyOf(levels),
         statementCounts(index.templates, dialect, catalog, schema, template, normalizedTargets, now),
         statementCounts(index.exact, dialect, catalog, schema, exact, targets, now),
         aliasSlot(index, deepest, normalizedTargets), unsupported(deepest, normalizedTargets));
      return revision == index.revision ? result : emptyEvidence(candidates.size());
   }

   /**
    * The relation bound by the qualifier just before {@code left}'s end and the word before that qualifier, or null when
    * {@code left} does not end with {@code <qualifier>.} bound to a relation.
    */
   static List<String> qualifiedSlot(String left, List<Lexeme> lexemes) {
      int n = lexemes.size();
      if (n < 2 || !lexemes.get(n-1).token().equals(".")) return null;
      var analysis = SqlCompletionContext.analyzeStatement(left, left.length(), true);
      var target = analysis == null ? null : analysis.target();
      if (target == null || target.tableSearch()) return null;
      var relation = target.relation();
      String key = java.util.stream.Stream.of(relation.catalog(), relation.schema(), relation.table())
         .filter(java.util.Objects::nonNull).map(SqlCompletionContext.Name::key).collect(java.util.stream.Collectors.joining("."));
      return List.of(key, n < 3 ? "" : key(lexemes.get(n-3).token()));
   }

   /** Decayed counts of {@code candidates} at a {@link #qualifiedSlot}; empty for an unknown slot. */
   Counts qualified(String connection, String dialect, String catalog, String schema, List<String> slot, List<String> candidates, long now) {
      dialect = Principals.tag(connection, dialect);
      var index = connection == null || slot == null ? null : connections.get(connection);
      if (index == null) return emptyEvidence(candidates.size()).template();
      var own = index.qualified.get(new QualifiedSlot(dialect, catalog, schema, slot.get(0), slot.get(1)));
      var row = own != null || catalog == null && schema == null ? own
         : index.qualified.get(new QualifiedSlot(dialect, ANY, ANY, slot.get(0), slot.get(1)));
      return read(id -> row == null ? EMPTY : row.getOrDefault(id, EMPTY), ids(index, candidates), now);
   }

   private static Evidence emptyEvidence(int size) {
      Counts empty = new Counts(new double[size], new long[size], new long[size]);
      return new Evidence(List.of(), empty, empty, false, false);
   }

   private static boolean aliasSlot(ConnectionIndex index, Row row, List<Integer> targets) {
      if (row == null || targets.stream().anyMatch(id -> row.getOrDefault((int) id, EMPTY).raw() > 0)) return false;
      for (int slot = 1; slot <= 8; slot++) {
         Integer id = index.interned.get("ALIAS_" + slot);
         if (id != null && row.getOrDefault((int) id, EMPTY).raw() > 0) return true;
      }
      return false;
   }

   /**
    * #43: the longest observed context was followed only by words that are not candidates here (an output alias, a
    * literal); shorter contexts would then rank a word the user never wrote at this point.
    */
   private static boolean unsupported(Row row, List<Integer> targets) {
      if (row == null || targets.stream().anyMatch(id -> row.getOrDefault((int) id, EMPTY).raw() > 0)) return false;
      return row.anyObserved();
   }

   private static List<Integer> ids(ConnectionIndex index, List<String> tokens) {
      return tokens.stream().map(token -> index.interned.getOrDefault(token, -1)).toList();
   }

   /** Counts of the asked scope; when it has none for these words, the connection's (weak fallback, see {@link #ANY}). */
   private static Counts statementCounts(Map<StatementKey, StatementIndex> statements, String dialect, String catalog, String schema,
         List<String> prefix, List<Integer> targets, long now) {
      var own = prefixCounts(statements.get(new StatementKey(dialect, catalog, schema)), prefix, targets, now);
      if (catalog == null && schema == null || java.util.Arrays.stream(own.raw()).anyMatch(raw -> raw > 0)) return own;
      return prefixCounts(statements.get(new StatementKey(dialect, ANY, ANY)), prefix, targets, now);
   }

   private static Counts prefixCounts(StatementIndex index, List<String> prefix, List<Integer> targets, long now) {
      var row = index == null ? null : index.prefixes.get(hash(HASH_START, canonical(prefix)));
      return read(id -> row == null ? EMPTY : row.getOrDefault(id, EMPTY), targets, now);
   }

   private static Counts read(java.util.function.IntFunction<Count> lookup, List<Integer> targets, long now) {
      double[][] weights = new double[HALF_LIVES.length][targets.size()];
      long[] raw = new long[targets.size()], latest = new long[targets.size()];
      for (int i = 0; i < targets.size(); i++) {
         Count count = lookup.apply(targets.get(i));
         raw[i] = count.raw();
         latest[i] = count.latest();
         for (int level = 0; level < HALF_LIVES.length; level++) weights[level][i] = count.read(level, now);
      }
      double totalWeight = 0, mass = 0;
      for (int level = 0; level < HALF_LIVES.length; level++) {
         double total = Arrays.stream(weights[level]).sum();
         if (total > 0) {
            totalWeight += HISTORY_WEIGHTS[level];
            mass += HISTORY_WEIGHTS[level] * total;
         }
         weights[level] = PredictionMath.normalize(weights[level]);
      }
      double[] combined = PredictionMath.mix(weights, HISTORY_WEIGHTS);
      if (combined == null) combined = new double[targets.size()];
      else for (int i = 0; i < combined.length; i++) combined[i] *= mass / totalWeight;
      return new Counts(combined, raw, latest);
   }
}
