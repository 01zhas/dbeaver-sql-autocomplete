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

   private static boolean blank(String text, int start, int end) {
      for (int i = start; i < end; i++) if (!SqlCompletionContext.isBoundaryWhitespace(text.charAt(i))) return false;
      return true;
   }

   /** The compact column list opens after a typed {@code qualifier.} or keeps filtering while the user continues the name. */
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
