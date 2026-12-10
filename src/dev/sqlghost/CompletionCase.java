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
   private static final Set<String> SQL_ROWS = Set.of("SQL", "SQL template", "Template", "Snippet", "Query template", "History", "Suggestion");

   record Edit(int replace, String text) {}

   static CompletionChoices.Choice display(CompletionChoices.Choice choice, String prefix, String mode, boolean inline) {
      if (!enabled(choice, mode)) return choice;
      int split = choice.label().lastIndexOf("  ·  ");
      boolean syntax = !choice.label().endsWith("  ·  History") && !choice.label().endsWith("  ·  Suggestion");
      String label = format("", choice.label().substring(0, split), mode, false, syntax).text() + choice.label().substring(split);
      String left = prefix.substring(0, Math.max(0, prefix.length() - choice.replace()));
      String suffix = format(left, choice.suffix(), mode, true, syntax).text();
      if (inline && !suffix.isEmpty()) {
         // The caret suffix should read naturally with the letters on screen. Acceptance recases the whole keyword.
         var edit = format(left, choice.suffix(), mode, false, syntax);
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
      if ("auto".equals(mode)) return choices;
      return choices.stream().map(choice -> display(choice, prefix, mode, false)).toList();
   }

   static Edit insertion(CompletionChoices.Choice choice, String prefix, String fragment, String mode) {
      if (!enabled(choice, mode) || choice.replace() != 0) return new Edit(choice.replace(), fragment);
      // Determine the complete first token even if a partial acceptance stops before the rest of the preview.
      boolean syntax = !choice.label().endsWith("  ·  History") && !choice.label().endsWith("  ·  Suggestion");
      var full = format(prefix, choice.suffix(), mode, false, syntax);
      return new Edit(full.replace(), full.text().substring(0, full.replace() + fragment.length()));
   }

   private static boolean enabled(CompletionChoices.Choice choice, String mode) {
      if (choice == null || !("upper".equals(mode) || "lower".equals(mode)) || choice.identifier()
            || choice.column() != null || choice.function() != null) return false;
      int split = choice.label().lastIndexOf("  ·  ");
      return split >= 0 && SQL_ROWS.contains(choice.label().substring(split + 5));
   }

   private static boolean callFollows(String sql, int offset) {
      while (offset < sql.length() && Character.isWhitespace(sql.charAt(offset))) offset++;
      return offset < sql.length() && sql.charAt(offset) == '(';
   }

   private static Edit format(String prefix, String suffix, String mode, boolean keepTyped, boolean syntax) {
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
               && (SqlHistory.completionKeyword(key) || syntax && (STRUCTURAL.contains(key) || SqlSyntax.completionKeyword(key)))
               && (!FUNCTION_NAMES.contains(key) || callFollows(text, tokens.end()))) {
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
