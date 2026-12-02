package dev.sqlghost;

import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import static org.junit.jupiter.api.Assertions.*;

final class ContextBoundaryAcceptanceTest {
   private static Stream<String> logicalBlankLines() {
      String[] endings = {"\n", "\r\n", "\r", "\u0085", "\u2028", "\u2029"};
      String[] spaces = {"", " ", "\t", "\u00a0", "\u2003", "\u200b", "\ufeff", "\u2060", " \t\u00a0\u200b\ufeff\u2060"};
      return java.util.Arrays.stream(endings).flatMap(left -> java.util.Arrays.stream(endings)
         .flatMap(right -> java.util.Arrays.stream(spaces)
            .filter(space -> !(left.equals("\r") && right.equals("\n") && space.isEmpty()))
            .map(space -> left + space + right)));
   }

   private static Stream<String> singleLineBreaks() {
      return Stream.of("\n", "\r\n", "\r", "\u0085", "\u2028", "\u2029");
   }

   @ParameterizedTest @MethodSource("singleLineBreaks")
   void singleLineBreakIsNotAnEditorBoundary(String newline) {
      String sql = "SELECT * FROM old_table old" + newline + "SELECT * FROM Album a";
      assertEquals(0, SqlCompletionContext.activeStatement(sql, sql.length()).start());
   }

   @ParameterizedTest @MethodSource("logicalBlankLines")
   void separatesEditorBlocksButNotQuotedTokensOrComments(String separator) {
      String first = "SELECT * FROM old_table old";
      String second = "SELECT * FROM Album a WHERE a.";
      String sql = first + separator + second;
      var bounds = SqlCompletionContext.activeStatement(sql, sql.length());
      assertEquals((first + separator).length(), bounds.start());
      var context = SqlCompletionContext.analyze(sql, sql.length(), true);
      assertNotNull(context);
      assertNotNull(context.target());
      assertEquals("Album", context.target().relation().table().text());
      assertFalse(context.visibleAliases().contains("old"));
      String commented = "SELECT * FROM old_table old -- comment" + separator + second;
      assertEquals(commented.length() - second.length(),
         SqlCompletionContext.activeStatement(commented, commented.length()).start());
      for (String wrapped : new String[]{"SELECT 'x" + separator + "y' FROM Album a WHERE a.",
            "SELECT \"x" + separator + "y\" FROM Album a WHERE a.",
            "SELECT `x" + separator + "y` FROM Album a WHERE a.",
            "SELECT [x" + separator + "y] FROM Album a WHERE a.",
            "SELECT $tag$x" + separator + "y$tag$ FROM Album a WHERE a.",
            "SELECT /* x" + separator + "y */ a.id FROM Album a WHERE a."}) {
         assertEquals(0, SqlCompletionContext.activeStatement(wrapped, wrapped.length()).start());
      }
   }
}
