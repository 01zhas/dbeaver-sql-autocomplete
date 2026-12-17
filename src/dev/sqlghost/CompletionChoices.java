package dev.sqlghost;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

final class CompletionChoices {
   static final int LIMIT = 8;

   static List<CompletionChoices.Choice> combine(List<String> var0, String var1, String var2, List<SqlHistory.Suggestion> var3) {
      return combine(var0, var1, var2, var3, 8);
   }

   static List<CompletionChoices.Choice> combine(List<String> var0, String var1, String var2, List<SqlHistory.Suggestion> var3, int var4) {
      ArrayList var5 = new ArrayList(Math.min(var4, var0.size() + var3.size()));
      HashSet var6 = new HashSet();

      List<String> rankedNames = new ArrayList<>(var0);
      rankedNames.sort(Comparator.comparingInt(suffix -> historyRank(suffix, var3)));
      for (String var8 : rankedNames) {
         if (var5.size() == var4) {
            break;
         }
         String var9 = var1.startsWith("\"") ? var8 : switch (var8.charAt(0)) {
            case '"', '[', '`' -> var8;
            default -> var8.toLowerCase(Locale.ROOT);
         };
         if (var6.add(var9)) {
            var5.add(new CompletionChoices.Choice(var8, var1 + var8 + "  ·  " + var2, null, true));
         }
      }

      for (SqlHistory.Suggestion var11 : var3) {
         if (var5.size() == var4) {
            break;
         }

         if (var6.add(var11.suffix().toLowerCase(Locale.ROOT))) {
            String label = "…" + var11.suffix();
            var5.add(new CompletionChoices.Choice(var11.suffix(), label + "  ·  History", var11, false));
         }
      }

      return List.copyOf(var5);
   }

   /**
    * The prefix matches of {@code names}, familiar ones first. Ranks before the limit applies, so a familiar name is not
    * cut off behind unfamiliar equal matches; {@code exact} (the learned continuation) stays first.
    */
   static List<String> familiarSuffixes(List<String> names, String prefix, String exact, int limit, Familiarity familiar) {
      return JdbcNames.suffixes(names, prefix, exact, Integer.MAX_VALUE).stream()
         .sorted(Comparator.<String, Boolean>comparing(suffix -> !suffix.equalsIgnoreCase(exact))
            .thenComparingInt(suffix -> familiar.rank(prefix + suffix)))
         .limit(limit).toList();
   }

   private static int historyRank(String suffix, List<SqlHistory.Suggestion> history) {
      for (int i = 0; i < history.size(); i++) {
         if (SqlHistory.firstToken(history.get(i).suffix()).equalsIgnoreCase(suffix)) return i;
      }
      return history.size();
   }

   /**
    * Whether {@code next}, right of the caret, closes the identifier quote still open on the line: the editor typed it
    * by itself, so it is part of the name being completed.
    */
   static boolean closesOpenQuote(String linePrefix, String next, String dialect) {
      if (next.isEmpty()) return false;
      char quote = next.charAt(0);
      if (quote == ']') {
         if (!SqlCompletionContext.bracketsNames(dialect)) return false;
         // The last token must be a bracket name still open: a `[` inside a string or comment is not one.
         var tokens = SqlCompletionContext.TOKEN.matcher(linePrefix);
         String last = "";
         while (tokens.find()) last = tokens.end() == linePrefix.length() && tokens.start("quoted") >= 0 ? tokens.group() : "";
         return last.startsWith("[") && (last.length() - last.replaceAll("]+$", "").length()) % 2 == 0;
      }
      return (quote == '"' || quote == '`') && linePrefix.chars().filter(c -> c == quote).count() % 2 == 1;
   }

   /**
    * The line still edits the same name: after {@code qualifier.}, or a name typed without a qualifier (a FROM or
    * JOIN relation, or a column of a single source, #33). Only identifier characters may change after that point.
    */
   static boolean continuesQualifiedPrefix(String before, String after) {
      int start = before.length();
      while (start > 0 && identifierPart(before.charAt(start - 1))) start--;
      boolean qualified = start > 0 && before.charAt(start - 1) == '.';
      if (!qualified && start == before.length()) return false;
      if (!after.startsWith(before.substring(0, start))) return false;
      for (int i = start; i < after.length(); i++) if (!identifierPart(after.charAt(i))) return false;
      return true;
   }

   private static boolean identifierPart(char c) {
      return Character.isUnicodeIdentifierPart(c) || c == '$';
   }

   /** SELECT output aliases offered first at ORDER BY (#34). */
   static List<Choice> outputAliases(List<String> aliases, String prefix) {
      return aliases.stream().filter(alias -> alias.length() > prefix.length() && alias.regionMatches(true, 0, prefix, 0, prefix.length()))
         .map(alias -> new Choice(alias.substring(prefix.length()), alias + "  ·  Output alias", null, false)).toList();
   }

   /**
    * Rank of a candidate for the picker's filter text (#35), lower is better, -1 for no match: 0 exact name, 1 name
    * prefix, 2 every query word starts an identifier fragment ({@code cust id} → {@code customer_id}, camelCase too),
    * 3 every word inside the name, 4 every word starts a word of the label or cached details (descriptions, remarks).
    * Uses only text already in memory.
    */
   static int searchRank(String query, String name, String details) {
      String q = query.strip().toLowerCase(java.util.Locale.ROOT), n = name.toLowerCase(java.util.Locale.ROOT);
      if (q.isEmpty()) return 0;
      if (n.equals(q)) return 0;
      if (n.startsWith(q)) return 1;
      String[] words = q.split("[\\s_.]+");
      var fragments = java.util.Arrays.stream(name.split("[_\\s.$]+|(?<=\\p{Ll})(?=\\p{Lu})|(?<=\\p{L})(?=\\p{N})|(?<=\\p{N})(?=\\p{L})"))
         .map(fragment -> fragment.toLowerCase(java.util.Locale.ROOT)).filter(fragment -> !fragment.isEmpty()).toList();
      if (java.util.Arrays.stream(words).allMatch(word -> fragments.stream().anyMatch(fragment -> fragment.startsWith(word)))) return 2;
      if (java.util.Arrays.stream(words).allMatch(n::contains)) return 3;
      var text = java.util.Arrays.stream((details == null ? "" : details).toLowerCase(java.util.Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
         .filter(word -> !word.isEmpty()).toList();
      if (java.util.Arrays.stream(words).allMatch(word -> text.stream().anyMatch(candidate -> candidate.startsWith(word)))) return 4;
      return -1;
   }

   /**
    * #54: tables and views found by a fragment of their name, after the prefix matches: delimiter-boundary matches,
    * then other contiguous matches, shorter names first. Each replaces the typed fragment, in the list only.
    */
   static List<Choice> relationFragments(List<String> names, String fragment, SqlCompletionContext.Name schema, int limit) {
      return relationFragments(names, fragment, schema, limit, Familiarity.NONE);
   }

   static List<Choice> relationFragments(List<String> names, String fragment, SqlCompletionContext.Name schema, int limit,
         Familiarity familiar) {
      String typed = fragment.toLowerCase(java.util.Locale.ROOT);
      return names.stream().distinct()
         .filter(name -> !name.toLowerCase(java.util.Locale.ROOT).startsWith(typed) && searchRank(fragment, name, null) >= 2)
         .sorted(Comparator.<String>comparingInt(name -> searchRank(fragment, name, null)).thenComparingInt(familiar::rank)
            .thenComparingInt(String::length).thenComparing(Comparator.naturalOrder()))
         .limit(limit)
         .map(name -> new Choice(name, name + "  ·  Table", null, true,
            new ColumnInspector.Ref(new SqlCompletionContext.Relation(null, schema, new SqlCompletionContext.Name(name, false)), null),
            0, null, null, fragment.length()))
         .toList();
   }

   /**
    * #73: names that need quoting, listed in quoted spelling by the loader, found by the unquoted fragment typed so far.
    * Each replaces the typed fragment with the quoted identifier, in the list only. An empty fragment needs no row of
    * its own: the quoted spelling is then an ordinary suffix choice.
    */
   static List<Choice> quotedNames(List<String> names, String fragment, String kind, java.util.function.Function<String, ColumnInspector.Ref> ref,
         String columnAlias, int limit) {
      if (fragment.isEmpty() || SqlCompletionContext.openQuote(fragment) != 0) return List.of();
      String typed = fragment.toLowerCase(java.util.Locale.ROOT);
      return names.stream().distinct()
         .filter(name -> name.length() > 2 && name.startsWith("\"") && name.endsWith("\""))
         .map(name -> new String[] {name, name.substring(1, name.length() - 1).replace("\"\"", "\"")})
         .filter(pair -> pair[1].toLowerCase(java.util.Locale.ROOT).startsWith(typed) || searchRank(fragment, pair[1], null) >= 2)
         .sorted(Comparator.<String[]>comparingInt(pair -> pair[1].toLowerCase(java.util.Locale.ROOT).startsWith(typed) ? 0 : 1)
            .thenComparingInt(pair -> pair[1].length()).thenComparing(pair -> pair[1]))
         .limit(limit)
         .map(pair -> new Choice(pair[0], pair[0] + "  ·  " + kind, null, true, ref.apply(pair[1]), 0, null, columnAlias, fragment.length()))
         .toList();
   }

   static final String SAVED = "Saved name (check)";

   /**
    * #86 (ADR-001): table names from the persistent index that the live list does not already show, as replacing rows
    * labelled {@value #SAVED}. They are hints only: accepting one first checks the name live (see GhostTextAddIn).
    * Names that need quoting in PostgreSQL are inserted quoted.
    */
   static List<Choice> savedNames(List<String> saved, List<String> live, String fragment, SqlCompletionContext.Name schema, int limit) {
      return savedNames(saved, live, fragment, schema, limit, null);
   }

   static List<Choice> savedNames(List<String> saved, List<String> live, String fragment, SqlCompletionContext.Name schema, int limit,
         String dialect) {
      String quote = SqlCompletionContext.quotesNames("\"", dialect) ? "\"" : "`";
      if (SqlCompletionContext.openQuote(fragment) != 0) return List.of();
      var shown = new java.util.HashSet<String>();
      for (String name : live) shown.add(name.replace("\"", "").toLowerCase(java.util.Locale.ROOT));
      return saved.stream().distinct()
         .filter(name -> !shown.contains(name.toLowerCase(java.util.Locale.ROOT)))
         .limit(limit)
         .map(name -> {
            boolean plain = name.matches("[a-z_][a-z0-9_$]*");
            String text = plain ? name : quote + name.replace(quote, quote + quote) + quote;
            return new Choice(text, name + "  ·  " + SAVED, null, true,
               new ColumnInspector.Ref(new SqlCompletionContext.Relation(null, schema, new SqlCompletionContext.Name(name, !plain)), null),
               0, null, null, fragment.length());
         })
         .toList();
   }

   static boolean saved(Choice choice) {
      return choice != null && choice.label().endsWith("  ·  " + SAVED);
   }

   /**
    * 3.1.1 (#35, #69): columns of the resolved relation found by a fragment typed in the editor, after the prefix
    * matches: segment-boundary matches, then other contiguous matches, shorter names first. Each replaces the typed
    * fragment, in the list only. Names come from the cached complete column list: no request per keystroke.
    */
   static List<Choice> columnFragments(List<String> names, String fragment, SqlCompletionContext.Relation relation, String columnAlias, int limit) {
      return columnFragments(names, fragment, relation, columnAlias, limit, Familiarity.NONE);
   }

   static List<Choice> columnFragments(List<String> names, String fragment, SqlCompletionContext.Relation relation, String columnAlias, int limit,
         Familiarity familiar) {
      if (fragment.isEmpty() || SqlCompletionContext.openQuote(fragment) != 0) return List.of();
      String typed = fragment.toLowerCase(java.util.Locale.ROOT);
      return names.stream().distinct()
         .filter(name -> !name.toLowerCase(java.util.Locale.ROOT).startsWith(typed) && searchRank(fragment, name, null) >= 2)
         .sorted(Comparator.<String>comparingInt(name -> searchRank(fragment, name, null)).thenComparingInt(familiar::rank)
            .thenComparingInt(String::length).thenComparing(Comparator.naturalOrder()))
         .limit(limit)
         .map(name -> new Choice(name, name + "  ·  Column", null, true, new ColumnInspector.Ref(relation, name), 0, null, columnAlias,
            fragment.length()))
         .toList();
   }

   /** 3.1.1 (#68): schemas in a relation slot, ranked by identifier relevance; choosing one inserts {@code name.} and reopens the list. */
   static List<Choice> schemas(List<String> names, String typed, int limit) {
      return names.stream().distinct()
         .sorted(Comparator.<String>comparingInt(name -> searchRank(typed, name.replace("\"", ""), null)).thenComparingInt(String::length)
            .thenComparing(Comparator.naturalOrder()))
         .limit(limit)
         .map(name -> new Choice(name + ".", name + "  ·  Schema", null, true, null, 0, null, null, typed.length()))
         .toList();
   }

   /** 3.1.1 (#69): the identifier typed in full ranks first in the list (prefix retrieval needs a longer name). */
   static List<Choice> exactFirst(List<Choice> choices, List<String> names, String typed, String kind, java.util.function.Function<String, ColumnInspector.Ref> ref, int limit) {
      if (typed.isEmpty() || SqlCompletionContext.openQuote(typed) != 0) return choices;
      String exact = names.stream().filter(name -> name.equalsIgnoreCase(typed)).findFirst().orElse(null);
      if (exact == null) return choices;
      var result = new java.util.ArrayList<Choice>();
      result.add(new Choice(exact, exact + "  ·  " + kind, null, true, ref.apply(exact), 0, null, null, typed.length()));
      for (Choice choice : choices) if (result.size() < limit) result.add(choice);
      return List.copyOf(result);
   }

   /** #36: all ungrouped SELECT expressions as one choice (when several), then each one; inserted at an empty name position. */
   static List<Choice> groupingExpressions(List<String> expressions) {
      var result = new java.util.ArrayList<Choice>();
      if (expressions.size() > 1) {
         String all = String.join(", ", expressions);
         result.add(new Choice(all, all + "  ·  Ungrouped SELECT expressions", null, false));
      }
      for (String expression : expressions) result.add(new Choice(expression, expression + "  ·  SELECT expression", null, false));
      return List.copyOf(result);
   }

   static List<Choice> aliases(List<String> aliases, String prefix, String separator) {
      return aliases.stream().filter(alias -> alias.regionMatches(true, 0, prefix, 0, prefix.length()))
         .map(alias -> new Choice(separator + alias.substring(prefix.length()) + ".", alias + ".  ·  Alias", null, false)).toList();
   }

   static List<Choice> predicateAliases(SqlCompletionContext.Analysis context) {
      if (context == null || context.visibleAliases().isEmpty()) return List.of();
      var site = context.syntax();
      boolean needsSpace = site.slot() == SqlSyntax.Slot.CLAUSE;
      return aliases(context.visibleAliases(), needsSpace ? "" : site.prefix(), needsSpace ? " " : "");
   }

   static int cycle(int var0, int var1, int var2) {
      return Math.floorMod(var0 + var1, var2);
   }

   /** #168: rows already listed keep their order; a row new in {@code next} goes after them, and a gone row leaves. */
   static List<CompletionChoices.Choice> keepOrder(List<CompletionChoices.Choice> shown, List<CompletionChoices.Choice> next) {
      var rest = new java.util.ArrayList<>(next);
      var kept = new java.util.ArrayList<CompletionChoices.Choice>();
      for (var old : shown) {
         for (int i = 0; i < rest.size(); i++) {
            var row = rest.get(i);
            if (row.label().equals(old.label()) && java.util.Objects.equals(row.column(), old.column())
                  && row.identifier() == old.identifier()) { kept.add(rest.remove(i)); break; }
         }
      }
      kept.addAll(rest);
      return kept;
   }

   /**
    * #186: the selection stays on its row when the user chose it or the list only narrowed or reordered (typing); a row
    * that arrives late, such as columns loaded after the list opened, lets the best row be selected instead.
    */
   static boolean keepSelection(List<CompletionChoices.Choice> shown, List<CompletionChoices.Choice> next, boolean chosen) {
      // Typing changes what a row inserts (its suffix), not which row it is.
      return chosen || next.stream().allMatch(row -> shown.stream().anyMatch(old -> old.label().equals(row.label())
         && java.util.Objects.equals(old.column(), row.column())));
   }

   /**
    * #148: accepting {@code choice} at the caret would leave the text and the caret as they are. This follows what
    * {@code GhostTextAddIn.insert} does with a replacing row: the typed word (with its opening quote) and a closing quote
    * the editor added are replaced by the suffix, and the caret ends {@code cursorBack} before its end. Equal labels or
    * equal names ignoring case do not decide it: a changed case, added quotes or a longer name are edits.
    *
    * @param linePrefix the text left of the caret on its line
    * @param next the character right of the caret, or empty
    */
   static boolean noOp(Choice choice, String linePrefix, String next, String dialect) {
      int replace = choice.replace();
      String suffix = choice.suffix();
      if (replace <= 0 || suffix.isEmpty() || replace > linePrefix.length() || SqlSnippets.is(choice) || saved(choice)) return false;
      String replaced = linePrefix.substring(linePrefix.length() - replace);
      char quote = SqlCompletionContext.openQuote(replaced);
      boolean quoted = quote != 0 && suffix.endsWith(String.valueOf(SqlCompletionContext.closing(quote)));
      if (!(quoted ? replaced.substring(1) : replaced).chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '_' || c == '$'))
         return false;
      int right = suffix.endsWith(next) && closesOpenQuote(linePrefix, next, dialect) ? 1 : 0;
      return suffix.equals(replaced + (right == 1 ? next : "")) && Math.min(choice.cursorBack(), suffix.length()) == right;
   }

   static int selectionIndex(List<CompletionChoices.Choice> var0, CompletionChoices.Choice var1) {
      if (var0.isEmpty()) {
         return -1;
      } else {
         return var1 == null ? 0 : Math.max(0, var0.indexOf(var1));
      }
   }

   static List<CompletionChoices.Choice> filter(List<CompletionChoices.Choice> var0, String var1) {
      String var2 = var1.strip().toLowerCase(Locale.ROOT);
      if (var2.isEmpty()) {
         return var0;
      } else {
         ArrayList<Match> var3 = new ArrayList<>();

         for (CompletionChoices.Choice var5 : var0) {
            String var6 = var5.label().toLowerCase(Locale.ROOT);
            int var7 = var6.indexOf(var2);
            if (var7 >= 0) {
               var3.add(new CompletionChoices.Match(var5, Math.min(var7, 100)));
            } else {
               int var8 = 0;

               for (int var9 = 0; var9 < var2.length() && var8 >= 0; var9++) {
                  int var10 = var6.indexOf(var2.charAt(var9), var8);
                  var8 = var10 < 0 ? -1 : var10 + 1;
               }

               if (var8 >= 0) {
                  var3.add(new CompletionChoices.Match(var5, 1000 + var8));
               }
            }
         }

         var3.sort(Comparator.comparingInt(CompletionChoices.Match::score));
         return var3.stream().map(CompletionChoices.Match::choice).toList();
      }
   }

   /**
    * #33: columns of several visible relations for an unqualified prefix. A name owned by one relation is completed
    * in place; a name two relations share is inserted qualified ({@code al.ArtistId}), replacing the typed prefix.
    * {@code names} holds each source's verified column names, in the order of {@code sources}.
    */
   static List<Choice> sourceColumns(SqlCompletionContext.Sources sources, List<List<String>> names, int limit) {
      return sourceColumns(sources, names, limit, Familiarity.NONE);
   }

   static List<Choice> sourceColumns(SqlCompletionContext.Sources sources, List<List<String>> names, int limit, Familiarity familiar) {
      if (sources == null || names.size() != sources.sources().size()) return List.of();
      String prefix = sources.prefix();
      // #33: a partial quoted identifier matches quoted spellings case-sensitively and inserts the quoted name.
      char quote = SqlCompletionContext.openQuote(prefix);
      boolean quoted = quote != 0;
      String typed = quoted ? prefix.substring(1) : prefix;
      if (typed.indexOf(quoted ? SqlCompletionContext.closing(quote) : '"') >= 0) return List.of();
      var owners = new java.util.HashMap<String, Integer>();
      for (List<String> columns : names)
         for (String name : new java.util.LinkedHashSet<>(columns.stream().map(n -> n.toLowerCase(Locale.ROOT)).toList()))
            owners.merge(name, 1, Integer::sum);
      record Candidate(Choice choice, String name, int source) {}
      var candidates = new ArrayList<Candidate>();
      var seen = new HashSet<String>();
      for (int i = 0; i < names.size(); i++) {
         var source = sources.sources().get(i);
         for (String name : names.get(i)) {
            if (quoted ? !name.startsWith(typed) : name.length() < prefix.length() || !name.regionMatches(true, 0, prefix, 0, prefix.length())) continue;
            // No qualifier (#152, no FROM yet): one bare row per name, from the first source that has it.
            boolean declared = source.qualifier() != null;
            boolean shared = declared && owners.getOrDefault(name.toLowerCase(Locale.ROOT), 0) > 1;
            if (!seen.add((declared ? i : -1) + "\u0000" + name.toLowerCase(Locale.ROOT))) continue;
            var ref = new ColumnInspector.Ref(source.relation(), name);
            String table = source.relation().table().text();
            if (quoted) {
               String text = (shared ? source.qualifier() + "." : "") + SqlCompletionContext.quote(name, quote);
               candidates.add(new Candidate(new Choice(text, text + "  ·  " + (shared || !declared ? table : source.qualifier()), null, false, ref, 0, null, null,
                  prefix.length()), name, i));
            } else if (shared) {
               String text = source.qualifier() + "." + name;
               candidates.add(new Candidate(new Choice(text, text + "  ·  " + table, null, false, ref, 0, null, null, prefix.length()), name, i));
            } else if (name.length() > prefix.length()) {
               candidates.add(new Candidate(new Choice(name.substring(prefix.length()), name + "  ·  " + (declared ? source.qualifier() : table), null, true, ref),
                  name, i));
            }
         }
      }
      candidates.sort(Comparator.<Candidate>comparingInt(c -> familiar.rank(c.name())).thenComparingInt(c -> c.name().length())
         .thenComparing(Candidate::name, String.CASE_INSENSITIVE_ORDER).thenComparingInt(Candidate::source));
      return candidates.stream().limit(limit).map(Candidate::choice).toList();
   }

   /**
    * #139: a row never shows or inserts a token that mixes the typed case with the catalog's ({@code am} + {@code OUNT}).
    * Where the database ignores case, a single-case name follows the case typed; where case may matter, the typed prefix
    * is replaced by the catalog spelling (list only). Mixed-case names ({@code OrderId}) stay as they are where case is ignored.
    */
   static List<Choice> consistentCase(List<Choice> choices, String typed, List<String> names, String dialect) {
      if (typed.isEmpty() || SqlCompletionContext.openQuote(typed) != 0) return choices;
      String id = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      boolean anyName = id.contains("postgres") || id.contains("sqlite");
      boolean columnNames = anyName || id.contains("mysql") || id.contains("maria") || id.contains("starrocks");
      var exact = new HashSet<>(names);
      var folded = new java.util.HashMap<String, String>();
      for (String name : names) folded.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
      return choices.stream().map(choice -> {
         if (!choice.identifier() || choice.replace() != 0 || choice.suffix().isEmpty()) return choice;
         String joined = typed + choice.suffix();
         String name = exact.contains(joined) ? null : folded.get(joined.toLowerCase(Locale.ROOT));
         if (name == null || name.startsWith(typed)) return choice;
         int detail = choice.label().indexOf("  ·  ");
         String rest = detail < 0 ? "" : choice.label().substring(detail);
         boolean column = choice.column() != null && !choice.column().table();
         ColumnInspector.Ref ref = choice.column() == null ? null : column
            ? new ColumnInspector.Ref(choice.column().relation(), name)
            : new ColumnInspector.Ref(new SqlCompletionContext.Relation(null, choice.column().relation().schema(),
               new SqlCompletionContext.Name(name, false)), null);
         if (!(anyName || column && columnNames))
            return new Choice(name, name + rest, choice.learned(), true, ref, choice.cursorBack(), choice.function(), choice.columnAlias(), typed.length());
         boolean single = name.equals(name.toLowerCase(Locale.ROOT)) || name.equals(name.toUpperCase(Locale.ROOT));
         String suffix = !single ? choice.suffix()
            : typed.equals(typed.toLowerCase(Locale.ROOT)) ? choice.suffix().toLowerCase(Locale.ROOT)
            : typed.equals(typed.toUpperCase(Locale.ROOT)) ? choice.suffix().toUpperCase(Locale.ROOT) : choice.suffix();
         return suffix.equals(choice.suffix()) ? choice
            : new Choice(suffix, typed + suffix + rest, choice.learned(), true, ref, choice.cursorBack(), choice.function(), choice.columnAlias());
      }).toList();
   }

   record Choice(String suffix, String label, SqlHistory.Suggestion learned, boolean identifier, ColumnInspector.Ref column,
         int cursorBack, DatabaseCapabilities.FunctionInfo function, String columnAlias, int replace) {
      /** {@code replace}: characters left of the caret that the insertion replaces (a typed prefix, #33); list only, never inline. */
      Choice(String suffix, String label, SqlHistory.Suggestion learned, boolean identifier, ColumnInspector.Ref column,
            int cursorBack, DatabaseCapabilities.FunctionInfo function, String columnAlias) {
         this(suffix, label, learned, identifier, column, cursorBack, function, columnAlias, 0);
      }
      Choice(String suffix, String label, SqlHistory.Suggestion learned, boolean identifier, ColumnInspector.Ref column,
            int cursorBack, DatabaseCapabilities.FunctionInfo function) {
         this(suffix, label, learned, identifier, column, cursorBack, function, null);
      }
      Choice(String suffix, String label, SqlHistory.Suggestion learned, boolean identifier) {
         this(suffix, label, learned, identifier, null, 0);
      }
      Choice(String suffix, String label, SqlHistory.Suggestion learned, boolean identifier, ColumnInspector.Ref column) {
         this(suffix, label, learned, identifier, column, 0);
      }
      Choice(String suffix, String label, SqlHistory.Suggestion learned, boolean identifier, ColumnInspector.Ref column, int cursorBack) {
         this(suffix, label, learned, identifier, column, cursorBack, null);
      }
   }

   private record Match(CompletionChoices.Choice choice, int score) {
   }
}
