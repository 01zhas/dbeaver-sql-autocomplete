package dev.sqlghost;

/** Determines whether a newly indented line may continue the preceding SQL. */
final class EditorPredictionEligibility {
   private EditorPredictionEligibility() {}

   static boolean mayPredict(String linePrefix, String document, int cursor) {
      if (!blank(linePrefix, 0, linePrefix.length())) return true;
      if (cursor < 0 || cursor > document.length()) return false;
      int lineStart = cursor;
      while (lineStart > 0 && !SqlCompletionContext.isLineBreak(document.charAt(lineStart - 1))) lineStart--;
      if (lineStart == 0) return false;
      int previousEnd = lineStart - 1;
      if (document.charAt(previousEnd) == '\n' && previousEnd > 0 && document.charAt(previousEnd - 1) == '\r') previousEnd--;
      int previousStart = previousEnd;
      while (previousStart > 0 && !SqlCompletionContext.isLineBreak(document.charAt(previousStart - 1))) previousStart--;
      // Statement boundaries belong to the SQL lexer: a trailing semicolon may
      // instead be part of a comment or a quoted token.
      return !blank(document, previousStart, previousEnd);
   }

   /**
    * #17: suggestions of every kind (Ghost Text, learned values, lists) need one plain caret in an editable, focused
    * editor. Block selection (column editing) and multiple carets edit several places at once, so nothing is offered.
    */
   static boolean singleCaret(boolean focused, boolean editable, boolean blockSelection, int selectionRanges, int selectionCount) {
      return focused && editable && !blockSelection && selectionRanges == 2 && selectionCount == 0;
   }

   private static boolean blank(String text, int start, int end) {
      for (int i = start; i < end; i++) if (!SqlCompletionContext.isBoundaryWhitespace(text.charAt(i))) return false;
      return true;
   }

   /** The compact column list opens after a typed {@code qualifier.} or keeps filtering while the user continues the name. */
   /**
    * #33: the list also opens at a name typed in a FROM or JOIN relation slot, or at a column name whose single
    * source is known ({@code resolved} is the explicit analysis, which binds a one-letter column). Learned exact or
    * template replay still wins; the list replaces only single-token statistical Ghost Text.
    */
   static boolean automaticNameList(boolean explicit, boolean nativeAssistActive, boolean typedThisRevision,
         SqlCompletionContext.Analysis resolved, String left) {
      if (explicit || nativeAssistActive || !typedThisRevision || resolved == null || resolved.target() == null) return false;
      String prefix = resolved.target().prefix();
      if (prefix.isEmpty() || !left.endsWith(prefix)) return false;
      char last = left.charAt(left.length() - 1);
      if (!Character.isLetterOrDigit(last) && last != '_' && last != '$') return false;
      if (resolved.target().tableSearch()) return true;
      return namePosition(prefix, left);
   }

   /** #33: a column typed where two or more relations are visible opens the list with owning aliases. */
   static boolean automaticSourceList(boolean explicit, boolean nativeAssistActive, boolean typedThisRevision,
         SqlCompletionContext.Sources sources, String left) {
      if (explicit || nativeAssistActive || !typedThisRevision || sources == null || sources.sources().size() < 2) return false;
      String prefix = sources.prefix();
      if (prefix.isEmpty() || !left.endsWith(prefix)) return false;
      char last = left.charAt(left.length() - 1);
      return (Character.isLetterOrDigit(last) || last == '_' || last == '$') && namePosition(prefix, left);
   }

   /** 3.1.1: true when the text right of the caret continues the name being typed (the caret is inside a name). */
   static boolean continuesName(String next) {
      if (next.isEmpty()) return false;
      char c = next.charAt(0);
      return Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '"';
   }

   private static final java.util.regex.Pattern RELATION_KEYWORD = java.util.regex.Pattern.compile("(?i)(?:^|[^\\w$.])(?:FROM|JOIN)$");

   /**
    * #33: an empty slot just entered by typing a space or comma: after FROM or JOIN the list of relations opens; at a
    * projection start ({@code projectionStart}) the columns of the statement's known source or sources open. With no
    * resolvable source nothing opens, so no column is invented.
    */
   static boolean automaticEmptySlot(boolean explicit, boolean nativeAssistActive, boolean typedThisRevision,
         SqlCompletionContext.Analysis resolved, SqlCompletionContext.Sources sources, String left, boolean projectionStart) {
      if (explicit || nativeAssistActive || !typedThisRevision || left.isEmpty()) return false;
      char last = left.charAt(left.length() - 1);
      var schemaSlot = resolved == null ? null : resolved.target();
      // 3.1.1 (#68): `FROM schema.` lists the relations of that schema.
      if (last == '.' && schemaSlot != null && schemaSlot.tableSearch() && schemaSlot.schema() != null && schemaSlot.prefix().isEmpty())
         return true;
      if (last != ' ' && last != '\t' && last != ',') return false;
      var target = resolved == null ? null : resolved.target();
      if (target != null && target.tableSearch())
         return target.prefix().isEmpty() && target.schema() == null && last != ','
            && RELATION_KEYWORD.matcher(left.stripTrailing()).find();
      if (!projectionStart) return false;
      return target != null && target.prefix().isEmpty()
         || target == null && sources != null && sources.prefix().isEmpty() && sources.sources().size() >= 2;
   }

   /** A column name only where a name is expected; after a complete operand the user is typing a keyword. */
   private static boolean namePosition(String prefix, String left) {
      String before = left.substring(0, left.length() - prefix.length());
      if (before.endsWith(".")) return true;
      before = before.stripTrailing();
      if (before.isEmpty()) return false;
      char previous = before.charAt(before.length() - 1);
      if (",(=<>+-/%|".indexOf(previous) >= 0) return true;
      int start = before.length();
      while (start > 0 && Character.isLetter(before.charAt(start - 1))) start--;
      return start < before.length() && NAME_BEFORE.contains(before.substring(start).toUpperCase(java.util.Locale.ROOT))
         && (start == 0 || !Character.isLetterOrDigit(before.charAt(start - 1)) && before.charAt(start - 1) != '_' && before.charAt(start - 1) != '.');
   }

   private static final java.util.Set<String> NAME_BEFORE = java.util.Set.of("SELECT", "WHERE", "AND", "OR", "ON", "BY",
      "HAVING", "NOT", "CASE", "WHEN", "THEN", "ELSE", "DISTINCT");

   /**
    * #68 (owner follow-up): schema names are listed from metadata that is already cached. Only a deliberate request may
    * start schema discovery (a request that, on a slow connection, competes with the active schema's relations): an
    * explicitly opened list, or a typed fragment of at least three characters. An automatic list with a shorter prefix
    * never sends it.
    */
   static boolean schemaDiscovery(boolean automaticList, String prefix) {
      return !automaticList || prefix.replace("\"", "").length() >= 3;
   }

   static boolean automaticColumnPicker(boolean explicit, boolean nativeAssistActive, boolean typedThisRevision,
         SqlCompletionContext.Analysis analysis, String linePrefix, boolean continuingPicker) {
      return !explicit && !nativeAssistActive && typedThisRevision && analysis != null
         && (linePrefix.endsWith(".") && analysis.atQualifiedColumnStart() || continuingPicker);
   }

   static boolean endsWithWhere(String text, int end) {
      while (end > 0 && SqlCompletionContext.isBoundaryWhitespace(text.charAt(end - 1))) end--;
      int start = end - 5;
      if (start < 0 || !text.regionMatches(true, start, "WHERE", 0, 5)) return false;
      if (start == 0) return true;
      int previous = text.codePointBefore(start);
      return !Character.isUnicodeIdentifierPart(previous) && previous != '$';
   }
}
