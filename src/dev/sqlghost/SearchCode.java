package dev.sqlghost;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Words found in the code of a routine, view or table definition (names of columns, variables, called objects), so a
 * name that only appears inside "Etlt_Sales" or in the column list of "Sales" can be found. Filled lazily: only a
 * definition the user opened is read (DBeaver's own DDL text, in a background job) and stored as distinct words, never
 * the code itself. One item per (object, word); the key is the object's node URI, a separator, then the word.
 */
final class SearchCode {
   static final char SEP = '\u0001';
   static final int MAX_WORDS_PER_OBJECT = 400, MIN = 2, MAX = 64;
   private static final Pattern WORD = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_$]*");
   private static final Set<String> KEYWORDS = Set.of("create", "or", "replace", "procedure", "function", "view", "table", "as", "begin", "end",
      "declare", "select", "from", "where", "and", "not", "null", "insert", "into", "values", "update", "set", "delete", "join", "left",
      "right", "inner", "outer", "on", "group", "order", "by", "having", "union", "all", "distinct", "case", "when", "then", "else", "if",
      "elsif", "loop", "while", "for", "return", "returns", "language", "plpgsql", "int", "integer", "varchar", "text", "date", "timestamp",
      "numeric", "decimal", "boolean", "bigint", "char", "default", "primary", "key", "foreign", "references", "constraint", "unique",
      "index", "with", "the", "like", "between", "exists", "limit", "offset", "desc", "asc", "true", "false", "out", "inout", "exec",
      "execute", "call", "real", "float", "double", "blob", "smallint", "tinyint", "nvarchar", "number", "varchar2", "bit", "money", "commit", "rollback", "transaction", "cursor", "open", "close", "fetch", "next", "dbo", "public");

   private SearchCode() {}

   static Path file(String datasource) {
      return SearchState.stateDir().resolve("symbols-v2-" + datasource + ".tsv");
   }

   static String source(String datasource) {
      return "code:" + datasource;
   }

   /** Distinct words of a definition, in order of first appearance, without SQL keywords and the object's own name. */
   static List<String> words(String text, String ownName) {
      return words(text, ownName, false);
   }

   static List<String> words(String text, String ownName, boolean quotedIdentifiers) {
      StringBuilder clean = new StringBuilder();
      collect(text, clean, true, quotedIdentifiers);
      return identifierWords(clean, ownName);
   }

   static List<String> identifierWords(CharSequence clean, String ownName) {
      java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
      String own = ownName == null ? "" : ownName.replaceAll("\\(.*", "").toLowerCase(Locale.ROOT);
      Matcher m = WORD.matcher(clean);
      var seen = new java.util.HashSet<String>();
      while (m.find() && out.size() < MAX_WORDS_PER_OBJECT) {
         String w = m.group();
         String lower = w.toLowerCase(Locale.ROOT);
         if (w.length() < MIN || w.length() > MAX || KEYWORDS.contains(lower) || lower.equals(own)) continue;
         if (seen.add(lower)) out.add(w);
      }
      return new ArrayList<>(out);
   }

   // Tokenize once, so a comment marker inside a string cannot expose the next literal.
   // Only enter a dollar-quoted body following AS in a routine, never a dollar-quoted value.
   private static void collect(String sql, StringBuilder clean, boolean outer, boolean quotedIdentifiers) {
      if (sql == null || sql.indexOf((char) 92) >= 0 || sql.contains("q'") || sql.contains("Q'")
            || sql.indexOf('#') >= 0 || sql.indexOf("/*") != sql.lastIndexOf("/*")) return;
      // In PostgreSQL brackets are array syntax. The shared lexer would otherwise consume
      // the entire expression, including strings, as a single SQL Server identifier.
      if (sql.indexOf('[') >= 0) {
         if (!quotedIdentifiers) return;
         sql = sql.replace('[', ' ').replace(']', ' ');
      }
      Matcher tokens = SqlCompletionContext.TOKEN.matcher(sql);
      boolean routine = false;
      String previous = "";
      while (tokens.find()) {
         String token = tokens.group();
         if (tokens.group("ignored") != null) {
            String tag = tokens.group("dollar");
            if (outer && routine && previous.equalsIgnoreCase("as") && tag != null
                  && token.length() >= 2 * tag.length() && token.endsWith(tag)) {
               collect(token.substring(tag.length(), token.length() - tag.length()), clean, false, quotedIdentifiers);
            }
            if (!token.startsWith("--") && !token.startsWith("/*")) previous = "";
            continue;
         }
         if (tokens.group("word") != null) {
            if (token.equalsIgnoreCase("procedure") || token.equalsIgnoreCase("function")) routine = true;
            clean.append(token).append(' ');
         } else if (tokens.group("quoted") != null && token.length() > 2
               && (token.charAt(0) == '`' || quotedIdentifiers && token.charAt(0) == '"')) {
            // SQL strings can use double quotes in SQLite and MySQL. Only split known identifiers.
            clean.append(token, 1, token.length() - 1).append(' ');
         }
         previous = token;
      }
   }

   /** Replaces everything known about one object by the words of its current definition. */
   static void store(String datasource, String objectUri, String objectName, String typeLabel, List<String> identifiers) {
      List<SearchItem> add = new ArrayList<>();
      String detail = objectName + (typeLabel == null || typeLabel.isEmpty() ? "" : " · " + typeLabel) + " · code";
      for (String w : identifiers) add.add(new SearchItem(SearchItem.Kind.OBJECT, w, detail, objectUri + SEP + w));
      SearchState.INDEX.patch(source(datasource), i -> i.key().startsWith(objectUri + SEP), add);
   }

   /** The object is gone (or renamed): its words go with it. */
   static void drop(String datasource, String objectUri) {
      SearchState.INDEX.patch(source(datasource), i -> i.key().equals(objectUri) || i.key().startsWith(objectUri + SEP), List.of());
   }

   static String objectUri(String key) {
      int s = key.indexOf(SEP);
      return s < 0 ? key : key.substring(0, s);
   }

   static void restore(String datasource) {
      List<SearchItem> snap = SearchSnapshot.load(file(datasource));
      if (!snap.isEmpty() && SearchState.INDEX.size(source(datasource)) == 0) SearchState.INDEX.replace(source(datasource), snap);
   }

   static void save(String datasource, int retentionDays) {
      List<SearchItem> items = new ArrayList<>(SearchState.INDEX.items(source(datasource)));
      for (SearchItem i : items) SearchState.STATS.touch(i.id());
      java.util.Set<String> expired = new java.util.HashSet<>();
      for (SearchItem i : items) if (SearchState.STATS.expired(i.id(), retentionDays)) expired.add(i.key());
      if (!expired.isEmpty()) {
         SearchState.INDEX.patch(source(datasource), i -> expired.contains(i.key()), List.of());
         items.removeIf(i -> expired.contains(i.key()));
      }
      try {
         SearchSnapshot.save(file(datasource), items);
      } catch (Exception ignored) {
         // optional
      }
   }
}
