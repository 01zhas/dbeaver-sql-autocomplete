package dev.sqlghost;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;

/** Detects table-alias positions and suggests short, non-conflicting aliases. */
final class AliasSuggestions {
   private static final Set<String> RESERVED = Set.of(
      "AS", "FROM", "JOIN", "UPDATE", "INTO", "WHERE", "ON", "GROUP", "ORDER", "HAVING",
      "LIMIT", "OFFSET", "FETCH", "UNION", "INTERSECT", "EXCEPT", "RETURNING", "SET", "VALUES",
      "LEFT", "RIGHT", "INNER", "OUTER", "FULL", "CROSS", "NATURAL", "USING", "LATERAL",
      "ONLY", "SELECT", "WITH", "RECURSIVE", "AND", "OR", "NOT", "IN", "IS", "IF", "NULL", "TRUE", "FALSE",
      "LIKE", "ILIKE", "BETWEEN", "EXISTS", "ALL", "DISTINCT", "CASE", "WHEN", "THEN", "ELSE", "END", "BY",
      "CREATE", "ALTER", "DROP", "TABLE", "VIEW", "DELETE", "INSERT", "WINDOW", "QUALIFY", "FOR", "OVER",
      "PARTITION", "CONNECT", "START", "DO"
   );
   private static final Set<String> TABLE_PREFIXES = Set.of("tbl", "table", "dim", "fact", "stg", "staging", "vw", "view");

   record Site(String relation, String table, String prefix, Set<String> used,
         SqlCompletionContext.Relation object, int tableStart, int tableEnd) {
      Site(String relation, String table, String prefix, Set<String> used) {
         this(relation, table, prefix, used, null, 0, 0);
      }
   }
   record Binding(String relation, String alias) {}
   record ResolvedBinding(SqlCompletionContext.Relation relation, String alias) {}
   private record Token(String text, int start, int end, int scope, int statement, boolean identifier, boolean quoted) {
      boolean is(String word) { return !quoted && text.equalsIgnoreCase(word); }
      String name() {
         if (!quoted) return text;
         char close = text.charAt(0) == '[' ? ']' : text.charAt(0);
         if (text.length() < 2 || text.charAt(text.length() - 1) != close) return "";
         return text.substring(1, text.length() - 1).replace("" + close + close, "" + close);
      }
   }
   private record Scan(List<Token> tokens, int scope, int statement) {}
   private record Relation(String key, SqlCompletionContext.Relation identity, int next) {}

   static Site detect(String sql, int cursor) {
      Scan scan = scan(sql, cursor, true);
      if (scan == null) return null;
      List<Token> tokens = scan.tokens();
      int last = -1;
      for (int i = 0; i < tokens.size(); i++) {
         Token token = tokens.get(i);
         if (token.end() <= cursor && token.scope() == scan.scope() && token.statement() == scan.statement()) last = i;
      }
      if (last < 0) return null;
      Token tail = tokens.get(last);
      String prefix = "";
      if (tail.end() == cursor) {
         if (!tail.identifier() || tail.quoted() || RESERVED.contains(tail.text().toUpperCase(Locale.ROOT))) return null;
         prefix = tail.text();
         last--;
         if (last < 0 || !whitespace(sql, tokens.get(last).end(), tail.start())) return null;
      } else if (!whitespace(sql, tail.end(), cursor)) {
         return null;
      }
      if (last >= 0 && tokens.get(last).is("AS")) {
         Token as = tokens.get(last--);
         if (last < 0 || !whitespace(sql, tokens.get(last).end(), as.start())) return null;
      }
      if (last < 0 || !tokens.get(last).identifier()) return null;
      int tableEnd = last;
      while (last >= 2 && tokens.get(last - 1).is(".") && tokens.get(last - 2).identifier()) last -= 2;
      if (tableEnd - last > 4 || last == 0) return null;
      Token source = tokens.get(last - 1);
      if (!(source.is("FROM") || source.is("JOIN") || source.is("UPDATE")
            || source.is(",") && isFromComma(tokens, last - 1, scan.scope(), scan.statement()))) return null;
      if (source.scope() != scan.scope() || source.statement() != scan.statement()) return null;
      Relation relation = relation(tokens, last);
      if (relation == null || relation.next() != tableEnd + 1) return null;
      int following = tableEnd + 1;
      if (following < tokens.size() && tokens.get(following).is("AS")) following++;
      if (following < tokens.size()) {
         var next = tokens.get(following);
         if (next.start() >= cursor && next.scope() == scan.scope() && next.statement() == scan.statement()
               && next.identifier() && (next.quoted() || !RESERVED.contains(next.text().toUpperCase(Locale.ROOT)))) return null;
      }

      Set<String> used = new HashSet<>();
      boolean inFrom = false;
      for (int i = 0; i < tokens.size(); i++) {
         Token token = tokens.get(i);
         if (token.scope() != scan.scope() || token.statement() != scan.statement()) continue;
         if (token.is("FROM")) inFrom = true;
         else if (endsFrom(token)) inFrom = false;
         if (token.is("FROM") || token.is("JOIN") || token.is("UPDATE") || inFrom && token.is(",")) {
            Relation other = relation(tokens, i + 1);
            if (other == null || i + 1 == last) continue;
            String alias = alias(tokens, other.next(), token.scope(), token.statement(), true);
            if (alias != null) used.add(alias.toLowerCase(Locale.ROOT));
            else used.add(other.identity().table().key().toLowerCase(Locale.ROOT));
         }
      }
      return new Site(relation.key(), relation.identity().table().text(), prefix, Set.copyOf(used),
         relation.identity(), tokens.get(tableEnd).start(), tokens.get(tableEnd).end());
   }

   static List<Binding> bindings(String sql) {
      return resolvedBindings(sql).stream().map(entry -> new Binding(relationKey(entry.relation()), entry.alias())).toList();
   }

   static String relationKey(SqlCompletionContext.Relation relation) {
      return java.util.stream.Stream.of(relation.catalog(), relation.schema(), relation.table())
         .filter(java.util.Objects::nonNull).map(name -> name.text().toLowerCase(Locale.ROOT))
         .collect(java.util.stream.Collectors.joining("."));
   }

   static List<ResolvedBinding> resolvedBindings(String sql) {
      Scan scan = scan(sql, sql.length(), false);
      if (scan == null) return List.of();
      List<ResolvedBinding> result = new ArrayList<>();
      List<Token> tokens = scan.tokens();
      Set<String> fromScopes = new HashSet<>();
      for (int i = 0; i < tokens.size(); i++) {
         Token token = tokens.get(i);
         String scope = token.statement() + ":" + token.scope();
         if (token.is("FROM")) fromScopes.add(scope);
         else if (endsFrom(token)) fromScopes.remove(scope);
         if (!(token.is("FROM") || token.is("JOIN") || token.is("UPDATE")
               || token.is(",") && fromScopes.contains(scope))) continue;
         Relation relation = relation(tokens, i + 1);
         if (relation == null) continue;
         String alias = alias(tokens, relation.next(), token.scope(), token.statement(), false);
         if (alias != null) result.add(new ResolvedBinding(relation.identity(), alias));
      }
      return result;
   }

   static List<String> suggest(Site site, List<String> learned) {
      LinkedHashSet<String> candidates = new LinkedHashSet<>();
      for (String alias : learned) addCandidate(candidates, alias, site);
      String split = site.table().replaceAll("([a-z0-9])([A-Z])", "$1_$2");
      String[] words = split.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+");
      List<String> meaningful = new ArrayList<>();
      for (String word : words) {
         if (!word.isEmpty() && (meaningful.size() > 0 || !TABLE_PREFIXES.contains(word))) meaningful.add(word);
      }
      if (meaningful.isEmpty()) meaningful.add(site.table().toLowerCase(Locale.ROOT));
      StringBuilder initials = new StringBuilder();
      for (String word : meaningful) {
         if (initials.length() == 3) break;
         initials.append(word.charAt(0));
      }
      String base = initials.toString();
      if (base.isEmpty() || !Character.isLetter(base.charAt(0))) base = "t";
      boolean upper = !site.prefix().isEmpty() && site.prefix().equals(site.prefix().toUpperCase(Locale.ROOT));
      if (upper) base = base.toUpperCase(Locale.ROOT);
      addCandidate(candidates, base, site);
      String first = meaningful.get(0);
      if (first.length() >= 3 && Character.isLetter(first.charAt(0))) {
         String shortName = first.substring(0, 3);
         addCandidate(candidates, upper ? shortName.toUpperCase(Locale.ROOT) : shortName, site);
      }
      for (int i = 2; i <= 99 && candidates.size() < 4; i++) addCandidate(candidates, base + i, site);
      return List.copyOf(candidates).stream().limit(4).toList();
   }

   static List<String> learned(Site site, List<String> aliases, List<String> visibleAliases,
         List<String> metadataNames, boolean metadataComplete) {
      if (site == null || site.object() == null || aliases.isEmpty() || !metadataComplete
            || metadataNames.stream().noneMatch(name -> sameMetadataName(site.object().table(), name))) return List.of();
      Set<String> used = new HashSet<>(site.used());
      visibleAliases.forEach(alias -> used.add(alias.toLowerCase(Locale.ROOT)));
      var scoped = new Site(site.relation(), site.table(), site.prefix(), Set.copyOf(used), site.object(),
         site.tableStart(), site.tableEnd());
      return suggest(scoped, aliases).stream()
         .filter(candidate -> aliases.stream().anyMatch(alias -> alias.equalsIgnoreCase(candidate))).toList();
   }

   private static boolean sameMetadataName(SqlCompletionContext.Name identifier, String metadataName) {
      String actual = metadataName;
      if (actual.length() >= 2 && actual.charAt(0) == '\"' && actual.charAt(actual.length()-1) == '\"')
         actual = actual.substring(1, actual.length()-1).replace("\"\"", "\"");
      return identifier.quoted() ? actual.equals(identifier.text()) : actual.equalsIgnoreCase(identifier.text());
   }

   private static void addCandidate(Set<String> candidates, String alias, Site site) {
      String prefix = site.prefix();
      if (alias == null || alias.length() <= prefix.length() || !alias.regionMatches(true, 0, prefix, 0, prefix.length())) return;
      if (!prefix.isEmpty()) {
         String suffix = alias.substring(prefix.length());
         String upper = prefix.toUpperCase(Locale.ROOT), lower = prefix.toLowerCase(Locale.ROOT);
         if (!upper.equals(lower)) {
            if (prefix.equals(upper)) suffix = suffix.toUpperCase(Locale.ROOT);
            else if (prefix.equals(lower)) suffix = suffix.toLowerCase(Locale.ROOT);
         }
         alias = prefix + suffix;
      }
      if (!validDeclaration(site, alias)) return;
      candidates.add(alias);
   }

   static boolean validDeclaration(Site site, String alias) {
      if (alias == null || !alias.matches("[\\p{L}_][\\p{L}\\p{M}\\p{N}_$]*")) return false;
      return !RESERVED.contains(alias.toUpperCase(Locale.ROOT)) && !site.used().contains(alias.toLowerCase(Locale.ROOT));
   }

   private static String alias(List<Token> tokens, int index, int scope, int statement, boolean includeQuoted) {
      if (index < tokens.size() && tokens.get(index).is("AS")) index++;
      if (index >= tokens.size()) return null;
      Token token = tokens.get(index);
      if (token.scope() != scope || token.statement() != statement || !token.identifier() || token.quoted() && !includeQuoted
            || !token.quoted() && RESERVED.contains(token.text().toUpperCase(Locale.ROOT))) return null;
      String name = token.name();
      return name.isEmpty() ? null : name;
   }

   private static Relation relation(List<Token> tokens, int index) {
      if (index >= tokens.size() || !tokens.get(index).identifier()) return null;
      Token first = tokens.get(index);
      if (!first.quoted() && RESERVED.contains(first.text().toUpperCase(Locale.ROOT))) return null;
      List<SqlCompletionContext.Name> names = new ArrayList<>();
      while (index < tokens.size() && tokens.get(index).identifier()
            && tokens.get(index).scope() == first.scope() && tokens.get(index).statement() == first.statement()) {
         Token token = tokens.get(index++);
         if (token.name().isEmpty()) return null;
         names.add(new SqlCompletionContext.Name(token.name(), token.quoted()));
         if (index + 1 >= tokens.size() || !tokens.get(index).is(".") || !tokens.get(index + 1).identifier()) break;
         index++;
         if (names.size() == 3) return null;
      }
      if (index < tokens.size() && tokens.get(index).is("(")) return null;
      var identity = new SqlCompletionContext.Relation(names.size() == 3 ? names.getFirst() : null,
         names.size() >= 2 ? names.get(names.size() - 2) : null, names.getLast());
      return new Relation(names.stream().map(name -> name.text().toLowerCase(Locale.ROOT))
         .collect(java.util.stream.Collectors.joining(".")), identity, index);
   }

   private static boolean isFromComma(List<Token> tokens, int comma, int scope, int statement) {
      for (int i = comma - 1; i >= 0; i--) {
         Token token = tokens.get(i);
         if (token.scope() != scope || token.statement() != statement) continue;
         if (token.is("FROM")) return true;
         if (endsFrom(token) || token.is("SELECT") || token.is("JOIN")) return false;
      }
      return false;
   }

   private static boolean endsFrom(Token token) {
      return token.is("WHERE") || token.is("ON") || token.is("GROUP") || token.is("ORDER")
         || token.is("HAVING") || token.is("LIMIT") || token.is("UNION") || token.is("RETURNING")
         || token.is("SET") || token.is("VALUES");
   }

   private static boolean whitespace(String text, int start, int end) {
      if (end <= start) return false;
      for (int i = start; i < end; i++) if (!Character.isWhitespace(text.charAt(i))) return false;
      return true;
   }

   private static Scan scan(String sql, int cursor, boolean rejectIgnoredAtCursor) {
      if (cursor < 0 || cursor > sql.length() || sql.length() > (rejectIgnoredAtCursor ? 8192 : 262144)) return null;
      List<Token> tokens = new ArrayList<>();
      ArrayDeque<Integer> scopes = new ArrayDeque<>();
      scopes.push(0);
      int nextScope = 0, statement = 0, cursorScope = 0, cursorStatement = 0;
      Matcher matcher = SqlCompletionContext.TOKEN.matcher(sql);
      while (matcher.find()) {
         if (matcher.start() < cursor && cursor < matcher.end()) return null;
         boolean ignored = matcher.group("ignored") != null;
         if (ignored) {
            if (rejectIgnoredAtCursor && matcher.start() < cursor && cursor <= matcher.end()) return null;
            continue;
         }
         String text = matcher.group();
         if (text.equals("#")) {
            int lineEnd = sql.indexOf('\n', matcher.start());
            if (lineEnd < 0) lineEnd = sql.length();
            if (rejectIgnoredAtCursor && matcher.start() < cursor && cursor <= lineEnd) return null;
            matcher.region(lineEnd, sql.length());
            continue;
         }
         boolean quoted = matcher.group("quoted") != null;
         if (quoted && text.length() < 2) return null;
         if (text.equals(")") && scopes.size() > 1) scopes.pop();
         if (text.equals(";") && scopes.size() == 1) statement++;
         // shortcut: very large statements index their first 8192 tokens; use a streaming parser if more coverage is needed.
         if (tokens.size() == 8192) {
            if (rejectIgnoredAtCursor) return null;
            break;
         }
         tokens.add(new Token(text, matcher.start(), matcher.end(), scopes.peek(), statement,
            matcher.group("word") != null || quoted, quoted));
         if (text.equals("(")) scopes.push(++nextScope);
         if (matcher.end() <= cursor) {
            cursorScope = scopes.peek();
            cursorStatement = statement;
         }
      }
      return new Scan(tokens, cursorScope, cursorStatement);
   }
}
