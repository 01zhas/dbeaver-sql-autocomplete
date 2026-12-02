package dev.sqlghost;

/** Determines whether a newly indented line may continue the preceding SQL. */
final class EditorPredictionEligibility {
   private EditorPredictionEligibility() {}

   static boolean mayPredict(String linePrefix, String document, int cursor) {
      if (!linePrefix.isBlank()) return true;
      if (cursor < 0 || cursor > document.length()) return false;
      int lineStart = cursor;
      while (lineStart > 0 && document.charAt(lineStart - 1) != '\n' && document.charAt(lineStart - 1) != '\r') lineStart--;
      if (lineStart == 0) return false;
      int previousEnd = lineStart - 1;
      if (document.charAt(previousEnd) == '\n' && previousEnd > 0 && document.charAt(previousEnd - 1) == '\r') previousEnd--;
      int previousStart = previousEnd;
      while (previousStart > 0 && document.charAt(previousStart - 1) != '\n' && document.charAt(previousStart - 1) != '\r') previousStart--;
      String previous = document.substring(previousStart, previousEnd).strip();
      // Statement boundaries belong to the SQL lexer: a trailing semicolon may
      // instead be part of a comment or a quoted token.
      return !previous.isEmpty();
   }
}
