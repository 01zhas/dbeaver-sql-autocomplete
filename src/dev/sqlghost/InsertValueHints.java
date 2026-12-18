package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;

/**
 * Inlay hints for {@code INSERT INTO t (a, b) VALUES (1, 2)}: the column name in front of each value ({@code a: 1, b: 2}).
 * Pure text analysis (no metadata, no I/O): the names come from the statement's own column list.
 * A row whose value count differs from the column count gets no hints, because a wrong label is worse than none.
 */
final class InsertValueHints {
   record Hint(int offset, String label) {}

   static final int MAX_HINTS = 400;
   static final int MAX_TEXT = 400_000;

   private InsertValueHints() {}

   static List<Hint> compute(String text) {
      var hints = new ArrayList<Hint>();
      if (text == null || text.length() > MAX_TEXT) return hints;
      var tokens = tokenize(text);
      for (int i = 0; i < tokens.size() && hints.size() < MAX_HINTS; i++) {
         if (!tokens.get(i).is("INSERT")) continue;
         i = insert(text, tokens, i, hints);
      }
      return hints;
   }

   private record Token(int start, int end, String text, boolean word) {
      boolean is(String keyword) { return word && text.equalsIgnoreCase(keyword); }
      boolean punct(char c) { return !word && text.length() == 1 && text.charAt(0) == c; }
   }

   /** Returns the index of the last token consumed. */
   private static int insert(String text, List<Token> tokens, int at, List<Hint> hints) {
      int i = at + 1;
      // INSERT [OR REPLACE|IGNORE] [INTO|OVERWRITE [TABLE]] name [. name]* ( columns ) VALUES
      while (i < tokens.size() && tokens.get(i).word && !tokens.get(i).is("VALUES") && !tokens.get(i).is("SELECT")) i++;
      // Skip a possibly dotted / quoted table name up to '('.
      while (i < tokens.size() && !tokens.get(i).punct('(') && !tokens.get(i).punct(';')
         && !tokens.get(i).is("VALUES") && !tokens.get(i).is("SELECT")) i++;
      if (i >= tokens.size() || !tokens.get(i).punct('(')) return Math.max(at, i - 1);
      var columns = new ArrayList<String>();
      int close = group(tokens, i, columns, text, null);
      if (close < 0 || columns.isEmpty()) return Math.max(at, i);
      i = close + 1;
      if (i >= tokens.size() || !tokens.get(i).is("VALUES") && !tokens.get(i).is("VALUE")) return Math.max(at, i - 1);
      i++;
      while (i < tokens.size() && tokens.get(i).punct('(') && hints.size() < MAX_HINTS) {
         var starts = new ArrayList<Integer>();
         close = group(tokens, i, null, text, starts);
         if (close < 0) return tokens.size();
         if (starts.size() == columns.size() && starts.stream().allMatch(o -> o >= 0)) {
            for (int c = 0; c < columns.size(); c++) hints.add(new Hint(starts.get(c), columns.get(c) + ":"));
         }
         i = close + 1;
         if (i < tokens.size() && tokens.get(i).punct(',')) i++; else break;
      }
      return Math.max(at, i - 1);
   }

   /**
    * Walks the parenthesised list that opens at {@code open}. Fills the identifier names (column list) or the start
    * offset of every top-level item (value list). Returns the index of the closing paren, or -1 when unbalanced.
    */
   private static int group(List<Token> tokens, int open, List<String> names, String text, List<Integer> starts) {
      int depth = 0;
      boolean itemStart = true;
      for (int i = open; i < tokens.size(); i++) {
         var t = tokens.get(i);
         if (t.punct('(')) {
            if (depth == 1 && itemStart && starts != null) { starts.add(t.start); itemStart = false; }
            depth++;
            continue;
         }
         if (t.punct(')')) {
            depth--;
            if (depth == 0) {
               if (itemStart && starts != null && !starts.isEmpty()) starts.add(-1); // trailing empty item: invalid row
               return i;
            }
            continue;
         }
         if (depth == 1 && t.punct(',')) { itemStart = true; continue; }
         if (depth == 1 && itemStart) {
            if (starts != null) starts.add(t.start);
            if (names != null) names.add(unquote(t.text));
            itemStart = false;
         }
         if (t.punct(';')) return -1;
      }
      return -1;
   }

   private static String unquote(String name) {
      if (name.length() >= 2) {
         char first = name.charAt(0), last = name.charAt(name.length() - 1);
         if (first == '[' && last == ']') return name.substring(1, name.length() - 1).replace("]]", "]");
         if (first == '"' && last == '"' || first == '`' && last == '`') return name.substring(1, name.length() - 1);
      }
      return name;
   }

   /** Words, quoted names/strings, numbers and single punctuation characters; comments and whitespace are dropped. */
   private static List<Token> tokenize(String s) {
      var out = new ArrayList<Token>();
      int n = s.length(), i = 0;
      while (i < n) {
         char c = s.charAt(i);
         if (Character.isWhitespace(c)) { i++; continue; }
         if (c == '-' && i + 1 < n && s.charAt(i + 1) == '-') { while (i < n && s.charAt(i) != '\n') i++; continue; }
         if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
            int end = s.indexOf("*/", i + 2);
            i = end < 0 ? n : end + 2;
            continue;
         }
         if (c == '[' && !out.isEmpty() && out.get(out.size() - 1).is("ARRAY")) {
            // Keep nested brackets and commas inside one VALUES expression.
            int depth = 1, j = i + 1;
            char quote = 0;
            while (j < n && depth > 0) {
               char ch = s.charAt(j++);
               if (quote != 0) {
                  if (ch == quote) quote = 0;
               } else if (ch == (char) 39 || ch == '"') quote = ch;
               else if (ch == '[') depth++;
               else if (ch == ']') depth--;
            }
            out.add(new Token(i, j, s.substring(i, j), false));
            i = j;
            continue;
         }
         if (c == '\'' || c == '"' || c == '`' || c == '[') {
            char close = c == '[' ? ']' : c;
            int j = i + 1;
            while (j < n) {
               if (s.charAt(j) == close) { if (j + 1 < n && s.charAt(j + 1) == close) { j += 2; continue; } break; }
               j++;
            }
            int end = Math.min(j + 1, n);
            out.add(new Token(i, end, s.substring(i, end), false));
            i = end;
            continue;
         }
         if (c == '$' && i + 1 < n && (s.charAt(i + 1) == '$' || Character.isLetter(s.charAt(i + 1)))) {
            int tagEnd = s.indexOf('$', i + 1);
            if (tagEnd > 0 && s.substring(i + 1, tagEnd).chars().allMatch(ch -> Character.isLetterOrDigit(ch) || ch == '_')) {
               String tag = s.substring(i, tagEnd + 1);
               int end = s.indexOf(tag, tagEnd + 1);
               end = end < 0 ? n : end + tag.length();
               out.add(new Token(i, end, s.substring(i, end), false));
               i = end;
               continue;
            }
         }
         if (Character.isLetterOrDigit(c) || c == '_') {
            int j = i + 1;
            while (j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_' || s.charAt(j) == '$')) j++;
            out.add(new Token(i, j, s.substring(i, j), true));
            i = j;
            continue;
         }
         out.add(new Token(i, i + 1, String.valueOf(c), false));
         i++;
      }
      return out;
   }
}
