package dev.sqlghost;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.List;
import java.util.Map.Entry;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SqlHistory {
   static final int MAX_LINE_LENGTH = 512;
   /** A multi-line query leaves about 17 entries, so 500 forgot a habit after some 30 other queries, within the same day. */
   static final int MAX_ENTRIES = 5000;
   private static final int MIN_PREFIX_LENGTH = 3;
   private static final int MAX_STATEMENT_LENGTH = 262144;
   private static final int HISTORY_OVERLAP = 128;
   private static final int MAX_SUGGESTION_LENGTH = 80;
   private static final Pattern WORD = Pattern.compile("[\\p{L}_][\\p{L}\\p{M}\\p{N}_$]*");
   private static final Pattern NEXT_TOKEN = Pattern.compile("[\\t ]*(?:[\\p{L}\\p{M}\\p{N}_$]+|\\S)|[\\t ]+");
   private static final Pattern SENSITIVE_START = Pattern.compile("['\"`#;]|--|/\\*|\\$[A-Za-z_0-9]*\\$|(?<![\\p{L}\\p{N}_$])\\p{N}");
   private static final Pattern HISTORY_BOUNDARY = Pattern.compile(
      "--[^\\r\\n]*|/\\*(?s:.*?)(?:\\*/|\\z)|'(?:''|\\\\.|[^'\\\\]++|\\\\)*+(?:'|\\z)"
      + "|(?<dollar>\\$[a-zA-Z_0-9]*\\$)(?s:.*?)(?:\\k<dollar>|\\z)"
      + "|\"(?:\"\"|[^\"]++)*+(?:\"|\\z)|`(?:``|[^`]++)*+(?:`|\\z)"
      + "|\\[(?:\\]\\]|[^\\]]++)*+(?:\\]|\\z)|#[^\\r\\n]*|;"
      + "|(?<![\\p{L}\\p{M}\\p{N}_$])\\p{N}+(?:\\.\\p{N}+)?"
   );
   private static final Set<String> SQL_KEYWORDS = Set.of(
      "SELECT", "FROM", "WHERE", "JOIN", "LEFT", "RIGHT", "FULL", "INNER", "OUTER", "CROSS",
      "ON", "GROUP", "ORDER", "BY", "HAVING", "LIMIT", "OFFSET", "FETCH", "UNION", "ALL",
      "DISTINCT", "INSERT", "INTO", "UPDATE", "DELETE", "VALUES", "SET", "WITH", "RECURSIVE",
      "AS", "AND", "OR", "NOT", "NULL", "IS", "IN", "BETWEEN", "LIKE", "ILIKE", "EXISTS",
      "CASE", "WHEN", "THEN", "ELSE", "END", "RETURNING", "CREATE", "ALTER", "DROP", "TABLE",
      "VIEW", "TRUE", "FALSE", "ASC", "DESC", "CAST", "COUNT", "SUM", "AVG", "MIN", "MAX"
   );
   private final LinkedHashMap<SqlHistory.Key, SqlHistory.Learned> entries = new LinkedHashMap<>(16, 0.75F, true);
   private long revision;
   private volatile java.util.Map<String, java.util.Map<String, Integer>> statementCounts = java.util.Map.of();
   private long aliasCacheRevision = -1;
   private final LinkedHashMap<AliasKey, List<String>> aliasCache = new LinkedHashMap<>(16, 0.75f, true);

   private final java.util.Map<String, Set<String>> words = new java.util.HashMap<>();

   /**
    * Lower-case words of this connection's executed statements and accepted names. Read on the UI thread, so later lines
    * are added to the set; a word whose line was displaced stays familiar until the connection is cleared.
    */
   synchronized Set<String> usedWords(String connection) {
      return java.util.Collections.unmodifiableSet(words.computeIfAbsent(connection, id -> {
         Set<String> result = java.util.concurrent.ConcurrentHashMap.newKeySet();
         for (Learned entry : entries.values()) if (entry.connection().equals(id)) result.addAll(Familiarity.words(entry.line()));
         return result;
      }));
   }

   /**
    * #166: the namespace of one connection, dialect, catalog and schema; the other methods take it as their "connection".
    * Rows of older files carry the bare connection id, so they stay in the file but match no scope.
    */
   static String scope(String connection, String dialect, String catalog, String schema) {
      return connection == null ? null : String.join("\0", connection, java.util.Objects.toString(Principals.tag(connection, dialect), ""),
         java.util.Objects.toString(catalog, ""), java.util.Objects.toString(schema, ""));
   }

   /** Removes every scope of the connection. */
   synchronized void clear(String connection) {
      words.clear(); // also words whose rows were displaced before
      if (entries.keySet().removeIf(key -> key.connection().equals(connection) || key.connection().startsWith(connection + "\0"))) {
         revision++;
         rebuildStatementCounts();
      }
   }

   synchronized void remember(String connection, String sql) {
      remember(connection, sql, null, null, null);
   }

   synchronized void remember(String connection, String sql, String dialect, String catalog, String schema) {
      if (connection == null || sql == null || sql.length() > MAX_STATEMENT_LENGTH) return;
      String tagged = Principals.tag(connection, dialect);
      if (dialect != null) connection = scope(connection, dialect, catalog, schema);
      boolean persistable = true;
      Iterator<String> lines = sql.lines().iterator();
      while (lines.hasNext()) {
         String text = lines.next().strip();
         if (text.length() <= MAX_LINE_LENGTH) {
            record(connection, text, 1, 0, persistable);
         } else {
            rememberLongLine(connection, text, persistable);
         }
         persistable &= !SENSITIVE_START.matcher(text).find();
      }
      if (sql.indexOf('\n') >= 0 || sql.indexOf('\r') >= 0) {
         String statement = sql.strip();
         if (statement.endsWith(";")) statement = statement.substring(0, statement.length() - 1).stripTrailing();
         if (statement.length() <= MAX_LINE_LENGTH && !SENSITIVE_START.matcher(statement).find()
               && !statement.contains("[")) {
            record(connection, statement.replaceAll("\\s+", " "), 1, 0, true);
         }
      }
      // Alias-only entries reuse the existing history file and contain no SQL values.
      var legacyBindings = new HashSet<AliasSuggestions.Binding>();
      for (var binding : new HashSet<>(AliasSuggestions.resolvedBindings(sql))) {
         String key = AliasSuggestions.relationKey(binding.relation());
         if (legacyBindings.add(new AliasSuggestions.Binding(key, binding.alias()))
               && key.matches("[\\p{L}_][\\p{L}\\p{M}\\p{N}_$]*(?:\\.[\\p{L}_][\\p{L}\\p{M}\\p{N}_$]*){0,2}")) {
            record(connection, "FROM " + key + " " + binding.alias(), 1, 0, true);
         }
         if (dialect != null)
            record(connection, "FROM " + scopedAliasKey(binding.relation(), tagged, catalog, schema) + " " + binding.alias(), 1, 0, true);
      }
      rebuildStatementCounts();
   }

   private void rememberLongLine(String connection, String line, boolean persistable) {
      if (!persistable) return;
      Matcher boundary = HISTORY_BOUNDARY.matcher(line);
      int start = 0;
      while (boundary.find()) {
         rememberSpan(connection, line, start, boundary.start());
         start = boundary.end();
      }
      rememberSpan(connection, line, start, line.length());
   }

   private void rememberSpan(String connection, String line, int start, int safeEnd) {
      while (start < safeEnd) {
         int end = Math.min(start + MAX_LINE_LENGTH, safeEnd);
         if (end < safeEnd) {
            while (end > start && isWord(line.charAt(end - 1)) && isWord(line.charAt(end))) end--;
         }
         if (end <= start) break;
         record(connection, line.substring(start, end).strip(), 1, 0, true);
         if (end == safeEnd) break;
         int next = Math.max(start + 1, end - HISTORY_OVERLAP);
         while (next < end && isWord(line.charAt(next - 1)) && isWord(line.charAt(next))) next++;
         start = next;
      }
   }

   synchronized void accept(String var1, SqlHistory.Suggestion var2) {
      SqlHistory.Learned var3 = this.entries.get(new SqlHistory.Key(var1, normalize(var2.line())));
      if (var3 != null) {
         this.record(var1, var2.line(), 0, 1, var3.persistable());
      }
   }

   synchronized void acceptIdentifier(String var1, String var2) {
      this.record(var1, var2.strip(), 0, 1, true);
   }

   synchronized void acceptAlias(String connection, AliasSuggestions.Site site, String alias,
         String dialect, String catalog, String schema) {
      if (connection == null || site == null || site.object() == null || !AliasSuggestions.validDeclaration(site, alias)) return;
      record(scope(connection, dialect, catalog, schema), "FROM " + scopedAliasKey(site, Principals.tag(connection, dialect), catalog, schema) + " " + alias, 0, 1, true);
   }

   synchronized List<String> learnedAliases(String connection, AliasSuggestions.Site site,
         String dialect, String catalog, String schema) {
      if (site == null || site.object() == null) return List.of();
      String namespace = scope(connection, dialect, catalog, schema), digest = scopedAliasKey(site, Principals.tag(connection, dialect), catalog, schema);
      var result = new java.util.LinkedHashSet<>(learnedAliases(namespace, digest));
      // Rows of older files under the bare connection: only the digest ones prove their scope.
      result.addAll(learnedAliases(connection, digest));
      boolean legacyScoped = (schema == null || schema.isBlank() || site.object().schema() != null)
         && (catalog == null || catalog.isBlank() || site.object().catalog() != null);
      if (legacyScoped) result.addAll(learnedAliases(namespace, site.relation()));
      return List.copyOf(result);
   }

   private static String scopedAliasKey(AliasSuggestions.Site site, String dialect, String catalog, String schema) {
      return scopedAliasKey(site.object(), dialect, catalog, schema);
   }

   private static String scopedAliasKey(SqlCompletionContext.Relation relation, String dialect, String catalog, String schema) {
      String scope = java.util.Objects.toString(dialect, "") + "\0"
         + (relation.catalog() == null ? java.util.Objects.toString(catalog, "") : scopedName(relation.catalog())) + "\0"
         + (relation.schema() == null ? java.util.Objects.toString(schema, "") : scopedName(relation.schema())) + "\0"
         + scopedName(relation.table());
      try {
         byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(scope.getBytes(java.nio.charset.StandardCharsets.UTF_8));
         return "sqlghost_" + java.util.HexFormat.of().formatHex(digest);
      } catch (java.security.NoSuchAlgorithmException impossible) {
         throw new IllegalStateException(impossible);
      }
   }

   private static String scopedName(SqlCompletionContext.Name name) {
      return name.quoted() ? "q:" + name.text() : "u:" + name.text().toLowerCase(Locale.ROOT);
   }

   private void record(String var1, String var2, int var3, int var4, boolean var5) {
      if (!var1.isEmpty() && !Principals.unknown(var1) && var1.length() <= 1024 && var2.length() > 3 && var2.length() <= 512 && !var2.startsWith("--") && !var2.startsWith("/*")) {
         SqlHistory.Key var6 = new SqlHistory.Key(var1, normalize(var2));
         this.entries
            .merge(
               var6,
               new SqlHistory.Learned(var1, var2, var3, var4, var5),
               (var2x, var3x) -> new SqlHistory.Learned(
                  var1,
                  var2,
                  Math.min(var2x.uses() + var3x.uses(), 1000),
                  Math.min(var2x.accepts() + var3x.accepts(), 1000),
                  var2x.persistable() || var3x.persistable()
               )
            );
         if (this.entries.size() > MAX_ENTRIES) {
            Iterator var7 = this.entries.keySet().iterator();
            var7.next();
            var7.remove();
         }

         Set<String> known = words.get(var1);
         if (known != null) known.addAll(Familiarity.words(var2));
         this.revision++;
      }
   }

   SqlHistory.Suggestion suggest(String var1, String var2) {
      return this.suggestions(var1, var2).stream().findFirst().orElse(null);
   }

   synchronized List<Suggestion> recentContinuations(String connection, String statement) {
      if (connection == null || statement == null) return List.of();
      String prefix = statement.stripLeading();
      String normalized = normalize(prefix);
      if (normalized.length() < MIN_PREFIX_LENGTH) return List.of();
      List<Suggestion> choices = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      for (var entry : entries.reversed().entrySet()) {
         if (!entry.getKey().connection().equals(connection)
               || matchingOffset(entry.getKey().normalizedLine(), normalized, true) < 0) continue;
         String line = entry.getValue().line();
         String suffix = formatHistorySuffix(prefix, line, originalSuffix(line, normalized.length()));
         if (suffix != null && !suffix.isBlank() && !repeatsComparison(prefix, suffix) && seen.add(suffix)) {
            choices.add(new Suggestion(line, suffix));
            if (choices.size() == CompletionChoices.LIMIT) break;
         }
      }
      return List.copyOf(choices);
   }

   java.util.Map<String, Integer> statementStarts(String connection) {
      return connection == null ? java.util.Map.of() : statementCounts.getOrDefault(connection, java.util.Map.of());
   }

   private void rebuildStatementCounts() {
      java.util.Map<String, java.util.Map<String, Integer>> counts = new java.util.HashMap<>();
      for (Learned entry : entries.values()) {
         if (entry.uses() == 0) continue;
         String keyword = firstToken(entry.line()).strip().toUpperCase(Locale.ROOT);
         counts.computeIfAbsent(entry.connection(), ignored -> new java.util.HashMap<>())
            .merge(keyword, entry.uses(), Integer::sum);
      }
      counts.replaceAll((connection, entries) -> java.util.Map.copyOf(entries));
      statementCounts = java.util.Map.copyOf(counts);
   }

   synchronized List<SqlHistory.Suggestion> suggestions(String var1, String var2) {
      return suggestions(var1, var2, true);
   }

   synchronized List<SqlHistory.Suggestion> suggestions(String var1, String var2, boolean scanEarlierTokens) {
      String var3 = normalize(var2.stripLeading());
      if (var1 != null && var3.length() >= 3 && !var3.startsWith("--") && !var3.startsWith("/*")) {
         List var4 = this.find(var1, var3, true);
         if (!var4.isEmpty()) {
            return present(var2, var4);
         } else if (scanEarlierTokens) {
            int var5 = 0;

            for (int var6 = Math.max(1, var3.length() - 96); var6 <= var3.length() - 6; var6++) {
               if (!isWord(var3.charAt(var6 - 1)) && isWord(var3.charAt(var6))) {
                  List var7 = this.find(var1, var3.substring(var6), false);
                  if (!var7.isEmpty()) {
                     return present(var2, var7);
                  }

                  if (++var5 == 8) {
                     break;
                  }
               }
            }

            return List.of();
         } else return List.of();
      } else {
         return List.of();
      }
   }

   private static List<Suggestion> present(String prefix, List<Suggestion> matches) {
      List<Suggestion> result = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      for (Suggestion match : matches) {
         String suffix = formatHistorySuffix(prefix, match.line(), match.suffix());
         if (suffix != null && !suffix.isBlank() && !repeatsComparison(prefix, suffix) && seen.add(suffix)) {
            result.add(new Suggestion(match.line(), suffix));
         }
      }
      return List.copyOf(result);
   }

   private static boolean repeatsComparison(String prefix, String suffix) {
      return prefix.matches("(?s).*\\b[A-Za-z_][A-Za-z0-9_$]*\\.[A-Za-z_][A-Za-z0-9_$]*\\s*=\\s*[A-Za-z_][A-Za-z0-9_$]*\\.[A-Za-z_][A-Za-z0-9_$]*\\s*$")
         && suffix.matches("(?s)^\\s*=.*");
   }

   private static String formatHistorySuffix(String prefix, String learnedLine, String suffix) {
      Matcher tokens = NEXT_TOKEN.matcher(suffix);
      int end = 0;
      while (tokens.find() && tokens.start() == end) {
         String token = tokens.group();
         String trimmed = token.stripLeading();
         int contentStart = tokens.start() + token.length() - trimmed.length();
         if (trimmed.startsWith("'") || trimmed.startsWith("\"") || trimmed.startsWith("`")
               || trimmed.startsWith("[") || trimmed.startsWith("$") || trimmed.startsWith("#")
               || suffix.startsWith("--", contentStart) || suffix.startsWith("/*", contentStart)
               || trimmed.startsWith(";")) break;
         if (tokens.end() > MAX_SUGGESTION_LENGTH) break;
         end = tokens.end();
      }
      if (end == 0) return null;
      String fragment = suffix.substring(0, end).stripTrailing();
      if (fragment.isEmpty()) return null;

      String next = firstToken(fragment);
      String style = keywordStyle(prefix);
      if (!prefix.isEmpty() && !next.isEmpty() && isWord(prefix.charAt(prefix.length() - 1))
            && isWord(next.charAt(0))) {
         int typedStart = prefix.length() - 1;
         while (typedStart > 0 && isWord(prefix.charAt(typedStart - 1))) typedStart--;
         String typed = prefix.substring(typedStart);
         int continuationEnd = 0;
         while (continuationEnd < next.length() && isWord(next.charAt(continuationEnd))) continuationEnd++;
         String completion = next.substring(0, continuationEnd);
         String token = typed + completion;
         if (!identifierPosition(prefix, typedStart) && SQL_KEYWORDS.contains(token.toUpperCase(Locale.ROOT))) {
            if (typed.equals(typed.toLowerCase(Locale.ROOT))) style = "lower";
            else if (typed.equals(typed.toUpperCase(Locale.ROOT))) style = "upper";
            if ("lower".equals(style)) completion = completion.toLowerCase(Locale.ROOT);
            else if ("upper".equals(style)) completion = completion.toUpperCase(Locale.ROOT);
            fragment = completion + fragment.substring(continuationEnd);
            end = completion.length();
         } else {
            int matchedEnd = learnedLine.length() - suffix.length();
            int learnedStart = matchedEnd;
            while (learnedStart > 0 && isWord(learnedLine.charAt(learnedStart - 1))) learnedStart--;
            if (!learnedLine.substring(learnedStart, matchedEnd).equals(typed)) return null;
            end = next.length();
         }
      } else {
         end = 0;
      }

      if (style == null) return fragment;
      StringBuilder formatted = new StringBuilder(fragment.substring(0, end));
      Matcher words = WORD.matcher(fragment);
      int position = end;
      while (words.find()) {
         if (words.start() < end) continue;
         formatted.append(fragment, position, words.start());
         String word = words.group();
         String beforeWord = prefix + fragment.substring(0, words.start());
         if (!identifierPosition(beforeWord, beforeWord.length()) && SQL_KEYWORDS.contains(word.toUpperCase(Locale.ROOT))) {
            word = "lower".equals(style) ? word.toLowerCase(Locale.ROOT) : word.toUpperCase(Locale.ROOT);
         }
         formatted.append(word);
         position = words.end();
      }
      return formatted.append(fragment, position, fragment.length()).toString();
   }

   private static boolean identifierPosition(String text, int start) {
      int previous = start - 1;
      while (previous >= 0 && Character.isWhitespace(text.charAt(previous))) previous--;
      if (previous < 0) return false;
      if (text.charAt(previous) == '.') return true;
      int end = previous + 1;
      while (previous >= 0 && isWord(text.charAt(previous))) previous--;
      String word = text.substring(previous + 1, end).toUpperCase(Locale.ROOT);
      return Set.of("FROM", "JOIN", "UPDATE", "INTO", "AS", "TABLE").contains(word);
   }

   static boolean completionKeyword(String keyword) {
      return SQL_KEYWORDS.contains(keyword);
   }

   static String keywordStyle(String prefix) {
      Matcher words = WORD.matcher(prefix);
      String style = null;
      while (words.find()) {
         String word = words.group();
         if (!SQL_KEYWORDS.contains(word.toUpperCase(Locale.ROOT))) continue;
         if (word.equals(word.toLowerCase(Locale.ROOT))) style = "lower";
         else if (word.equals(word.toUpperCase(Locale.ROOT))) style = "upper";
      }
      return style;
   }

   private List<SqlHistory.Suggestion> find(String var1, String var2, boolean var3) {
      ArrayList<Ranked> var4 = new ArrayList<>();
      Iterator var5 = this.entries.reversed().entrySet().iterator();

      while (true) {
         SqlHistory.Learned var8;
         int var9;
         String var10;
         while (true) {
            if (!var5.hasNext()) {
               return var4.stream().map(SqlHistory.Ranked::suggestion).toList();
            }

            Entry var6 = (Entry)var5.next();
            if (((SqlHistory.Key)var6.getKey()).connection().equals(var1)) {
               int var7 = matchingOffset(((SqlHistory.Key)var6.getKey()).normalizedLine(), var2, var3);
               if (var7 >= 0) {
                  var8 = (SqlHistory.Learned)var6.getValue();
                  var9 = Math.min(var8.uses(), 8) + 4 * Math.min(var8.accepts(), 8);
                  if (var4.size() != 8 || var9 > ((SqlHistory.Ranked)var4.getLast()).score()) {
                     var10 = originalSuffix(var8.line(), var7 + var2.length());
                     int var11 = 0;

                     while (var11 < var4.size() && !((SqlHistory.Ranked)var4.get(var11)).suggestion().suffix().equalsIgnoreCase(var10)) {
                        var11++;
                     }

                     if (var11 >= var4.size()) {
                        break;
                     }

                     if (((SqlHistory.Ranked)var4.get(var11)).score() < var9) {
                        var4.remove(var11);
                        break;
                     }
                  }
               }
            }
         }

         int var12 = 0;

         while (var12 < var4.size() && ((SqlHistory.Ranked)var4.get(var12)).score() >= var9) {
            var12++;
         }

         var4.add(var12, new SqlHistory.Ranked(new SqlHistory.Suggestion(var8.line(), var10), var9));
         if (var4.size() > 8) {
            var4.removeLast();
         }
      }
   }

   private static int matchingOffset(String var0, String var1, boolean var2) {
      if (var2) {
         return var0.length() > var1.length() && var0.startsWith(var1) ? 0 : -1;
      } else {
         for (int var3 = var0.indexOf(var1); var3 >= 0 && var3 + var1.length() < var0.length(); var3 = var0.indexOf(var1, var3 + 1)) {
            if (var3 == 0 || !isWord(var0.charAt(var3 - 1))) {
               return var3;
            }
         }

         return -1;
      }
   }

   private static String normalize(String var0) {
      StringBuilder var1 = new StringBuilder(var0.length());
      boolean var2 = false;

      for (int var3 = 0; var3 < var0.length(); var3++) {
         char var4 = var0.charAt(var3);
         if (Character.isWhitespace(var4)) {
            if (!var2) {
               var1.append(' ');
            }

            var2 = true;
         } else {
            var1.append(Character.toLowerCase(var4));
            var2 = false;
         }
      }

      return var1.toString();
   }

   private static String originalSuffix(String var0, int var1) {
      int var2 = 0;

      while (var1-- > 0) {
         if (Character.isWhitespace(var0.charAt(var2++))) {
            while (var2 < var0.length() && Character.isWhitespace(var0.charAt(var2))) {
               var2++;
            }
         }
      }

      return var0.substring(var2);
   }

   private static boolean isWord(char var0) {
      return Character.isLetterOrDigit(var0) || var0 == '_' || var0 == '$';
   }

   synchronized List<String> learnedAliases(String connection, String relation) {
      if (connection == null) return List.of();
      if (aliasCacheRevision != revision) {
         aliasCache.clear();
         aliasCacheRevision = revision;
      }
      AliasKey key = new AliasKey(connection, relation);
      List<String> cached = aliasCache.get(key);
      if (cached != null) return cached;
      java.util.Map<String, Integer> scores = new java.util.LinkedHashMap<>();
      for (Learned item : entries.reversed().values()) {
         if (!connection.equals(item.connection()) || !item.line().startsWith("FROM " + relation + " ")) continue;
         for (AliasSuggestions.Binding binding : AliasSuggestions.bindings(item.line())) {
            String aliasOnlyEntry = "FROM " + binding.relation() + " " + binding.alias();
            if (binding.relation().equals(relation) && item.line().equals(aliasOnlyEntry)
                  && (item.uses() >= 2 || item.accepts() > 0)) {
               scores.merge(binding.alias(), Math.min(item.uses(), 8) + 4 * Math.min(item.accepts(), 8), Integer::sum);
            }
         }
      }
      List<String> result = scores.entrySet().stream()
         .sorted(java.util.Map.Entry.<String, Integer>comparingByValue().reversed())
         .map(java.util.Map.Entry::getKey)
         .toList();
      aliasCache.put(key, result);
      if (aliasCache.size() > 128) aliasCache.remove(aliasCache.keySet().iterator().next());
      return result;
   }

   synchronized long revision() {
      return this.revision;
   }

   synchronized List<SqlHistory.Learned> snapshot() {
      ArrayList var1 = new ArrayList();

      for (SqlHistory.Learned var3 : this.entries.values()) {
         if (var3.persistable()) {
            Matcher var4 = SENSITIVE_START.matcher(var3.line());
            String var5 = var4.find() ? var3.line().substring(0, var4.start()).stripTrailing() : var3.line();
            if (var5.length() > 3) {
               var1.add(new SqlHistory.Learned(var3.connection(), var5, var3.uses(), var3.accepts(), true));
            }
         }
      }

      return var1;
   }

   synchronized void restore(List<SqlHistory.Learned> var1) {
      for (SqlHistory.Learned var3 : var1) {
         if (var3.uses() >= 0 && var3.uses() <= 1000 && var3.accepts() >= 0 && var3.accepts() <= 1000 && !SENSITIVE_START.matcher(var3.line()).find()) {
            this.record(var3.connection(), var3.line(), var3.uses(), var3.accepts(), true);
         }
      }
      rebuildStatementCounts();
   }

   static String firstToken(String var0) {
      Matcher var1 = NEXT_TOKEN.matcher(var0);
      return var1.lookingAt() ? var1.group() : var0;
   }

   private record AliasKey(String connection, String relation) {}

   private record Key(String connection, String normalizedLine) {
   }

   record Learned(String connection, String line, int uses, int accepts, boolean persistable) {
   }

   private record Ranked(SqlHistory.Suggestion suggestion, int score) {
   }

   record Suggestion(String line, String suffix) {
   }
}
