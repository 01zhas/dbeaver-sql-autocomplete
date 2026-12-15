package dev.sqlghost;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Applies an opt-in keyword style to SQL completions without recasing names or literal contents. */
final class CompletionCase {
   private static final Set<String> STRUCTURAL = Set.of("OVER", "PARTITION", "ROWS", "RANGE", "UNBOUNDED", "PRECEDING",
      "FOLLOWING", "CURRENT", "ROW", "WINDOW", "USING", "LATERAL", "INTERSECT", "EXCEPT", "GROUPING", "SETS", "INTERVAL");
   private static final Set<String> NAME_AFTER = Set.of(".", ":", "@", "FROM", "JOIN", "AS", "INTO", "UPDATE", "TABLE", "VIEW", "WITH");
   private static final Set<String> FUNCTION_NAMES = Set.of("COUNT", "SUM", "AVG", "MIN", "MAX");
   // History and model sequences may contain case-sensitive identifiers that also spell SQL keywords.
   private static final Set<String> SQL_ROWS = Set.of("SQL", "SQL template", "Template", "Snippet", "Query template");

   record Edit(int replace, String text) {}

   /** DBeaver's SQL Completion "Insert case" (0 default, 1 upper, 2 lower) as "auto"/"upper"/"lower"; names follow it. */
   static String nativeNameCase() {
      var store = CompletionProvider.dbeaver();
      if (store == null) return "auto";
      try {
         return switch (store.getInt("SQLEditor.ContentAssistant.insert.case")) { case 1 -> "upper"; case 2 -> "lower"; default -> "auto"; };
      } catch (RuntimeException unavailable) {
         return "auto";
      }
   }

   static CompletionChoices.Choice display(CompletionChoices.Choice choice, String prefix, String mode, boolean inline) {
      return display(choice, prefix, mode, inline, nativeNameCase());
   }

   /** Unquoted, uniformly cased names of tables and columns take {@code names}; a mixed-case name needs its quotes and stays. */
   private static CompletionChoices.Choice name(CompletionChoices.Choice choice, String prefix, String names, boolean inline) {
      int split = choice.label().lastIndexOf("  ·  ");
      if (split < 0) return choice;
      String name = choice.label().substring(0, split);
      int end = 0;
      while (end < name.length() && (Character.isLetterOrDigit(name.charAt(end)) || name.charAt(end) == '_' || name.charAt(end) == '$')) end++;
      String word = name.substring(0, end);
      if (word.isEmpty() || !word.chars().allMatch(c -> c < 128) || !(word.equals(word.toUpperCase(Locale.ROOT))
            || word.equals(word.toLowerCase(Locale.ROOT)))) return choice;
      String styled = "upper".equals(names) ? word.toUpperCase(Locale.ROOT) : word.toLowerCase(Locale.ROOT);
      String label = styled + name.substring(end) + choice.label().substring(split);
      String suffix = choice.suffix();
      int replace = choice.replace();
      if (replace > 0) {
         int stop = 0;
         while (stop < suffix.length() && (Character.isLetterOrDigit(suffix.charAt(stop)) || suffix.charAt(stop) == '_' || suffix.charAt(stop) == '$')) stop++;
         if (!suffix.regionMatches(true, 0, word, 0, word.length()) || stop != word.length()) return choice;
         suffix = styled + suffix.substring(stop);
      } else {
         int typed = name.length() - suffix.length();
         if (typed < 0 || typed > end || !name.regionMatches(true, typed, suffix, 0, suffix.length()) || typed > prefix.length()
               || !prefix.regionMatches(true, prefix.length() - typed, name, 0, typed)) return choice;
         if (inline) suffix = ("upper".equals(names) ? suffix.toUpperCase(Locale.ROOT) : suffix.toLowerCase(Locale.ROOT));
         else {
            // The list replaces what is typed, so the whole name follows the setting.
            suffix = styled + suffix.substring(Math.min(suffix.length(), Math.max(0, end - typed)));
            replace = typed;
         }
      }
      return new CompletionChoices.Choice(suffix, label, choice.learned(), choice.identifier(), choice.column(),
         choice.cursorBack(), choice.function(), choice.columnAlias(), replace);
   }

   static CompletionChoices.Choice display(CompletionChoices.Choice choice, String prefix, String mode, boolean inline, String names) {
      if (choice != null && ("upper".equals(names) || "lower".equals(names)) && (choice.identifier() || choice.column() != null)
            && choice.function() == null) return name(choice, prefix, names, inline);
      if (!enabled(choice, mode)) return choice;
      int split = choice.label().lastIndexOf("  ·  ");
      String label = format("", choice.label().substring(0, split), mode, false).text() + choice.label().substring(split);
      String left = prefix.substring(0, Math.max(0, prefix.length() - choice.replace()));
      String suffix = format(left, choice.suffix(), mode, true).text();
      if (inline && !suffix.isEmpty()) {
         // The caret suffix should read naturally with the letters on screen. Acceptance recases the whole keyword.
         var edit = format(left, choice.suffix(), mode, false);
         if (edit.replace() > 0) {
            String typed = left.substring(left.length() - edit.replace());
            String token = edit.text();
            int end = edit.replace();
            while (end < token.length() && Character.isUnicodeIdentifierPart(token.charAt(end))) end++;
            String remaining = token.substring(edit.replace(), end);
            if (typed.equals(typed.toLowerCase(Locale.ROOT))) remaining = remaining.toLowerCase(Locale.ROOT);
            else if (typed.equals(typed.toUpperCase(Locale.ROOT))) remaining = remaining.toUpperCase(Locale.ROOT);
            suffix = remaining + token.substring(end);
         }
      }
      return suffix.equals(choice.suffix()) && label.equals(choice.label()) ? choice
         : new CompletionChoices.Choice(suffix, label, choice.learned(), choice.identifier(), choice.column(),
            choice.cursorBack(), choice.function(), choice.columnAlias(), choice.replace());
   }

   static List<CompletionChoices.Choice> rows(List<CompletionChoices.Choice> choices, String prefix, String mode) {
      return rows(choices, prefix, mode, nativeNameCase());
   }

   static List<CompletionChoices.Choice> rows(List<CompletionChoices.Choice> choices, String prefix, String mode, String names) {
      if ("auto".equals(mode) && "auto".equals(names)) return choices;
      return choices.stream().map(choice -> display(choice, prefix, mode, false, names)).toList();
   }

   static Edit insertion(CompletionChoices.Choice choice, String prefix, String fragment, String mode) {
      if (!enabled(choice, mode) || choice.replace() != 0) return new Edit(choice.replace(), fragment);
      // Determine the complete first token even if a partial acceptance stops before the rest of the preview.
      var full = format(prefix, choice.suffix(), mode, false);
      return new Edit(full.replace(), full.text().substring(0, full.replace() + fragment.length()));
   }

   private static boolean enabled(CompletionChoices.Choice choice, String mode) {
      if (choice == null || !("upper".equals(mode) || "lower".equals(mode)) || choice.identifier()
            || choice.column() != null || choice.function() != null) return false;
      int split = choice.label().lastIndexOf("  ·  ");
      return split >= 0 && SQL_ROWS.contains(choice.label().substring(split + 5));
   }

   private static char nextNonSpace(String sql, int offset) {
      while (offset < sql.length() && Character.isWhitespace(sql.charAt(offset))) offset++;
      return offset < sql.length() ? sql.charAt(offset) : 0;
   }

   private static Edit format(String prefix, String suffix, String mode, boolean keepTyped) {
      int caret = prefix.length(), replace = 0;
      String text = prefix + suffix;
      var tokens = SqlCompletionContext.TOKEN.matcher(text);
      var result = new StringBuilder(suffix);
      String previous = "";
      while (tokens.find()) {
         if (tokens.group("word") == null) {
            if (tokens.group("ignored") == null) previous = tokens.group();
            continue;
         }
         String word = tokens.group(), key = word.toUpperCase(Locale.ROOT);
         if (tokens.end() > caret && (!NAME_AFTER.contains(previous) || "WITH".equals(previous) && "RECURSIVE".equals(key))
               && word.chars().allMatch(c -> c < 128)
               && (SqlHistory.completionKeyword(key) || STRUCTURAL.contains(key) || SqlSyntax.completionKeyword(key))
               && (!FUNCTION_NAMES.contains(key) || nextNonSpace(text, tokens.end()) == '(')
               && nextNonSpace(text, tokens.end()) != '.') {
            String styled = "upper".equals(mode) ? key : word.toLowerCase(Locale.ROOT);
            // SQL keywords here are ASCII. Keep all offsets stable for linked fields and token-by-token inserts.
            int start = tokens.start() - caret;
            if (start < 0) {
               int typed = -start;
               result.replace(0, tokens.end() - caret, styled.substring(typed));
               if (!keepTyped && !styled.startsWith(word.substring(0, typed))) {
                  result.insert(0, styled.substring(0, typed));
                  replace = typed;
               }
            } else result.replace(start + replace, tokens.end() - caret + replace, styled);
         }
         previous = key;
      }
      return new Edit(replace, result.toString());
   }
}
