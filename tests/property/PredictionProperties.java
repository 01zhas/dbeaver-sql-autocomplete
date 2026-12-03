package dev.sqlghost;

import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Label;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Assertions;

class PredictionProperties {
   @Property(tries = 160)
   @Label("PROP-SCOPED-BINDINGS")
   void generatedScopesDoNotInheritSiblingOrPriorStatementAliases(
         @ForAll SqlScenarios.Shape shape, @ForAll @IntRange(min = 0, max = 50_000) int number,
         @ForAll boolean unicode, @ForAll boolean upper, @ForAll boolean crlf) {
      var scenario = SqlScenarios.scoped(shape, number, unicode, upper, crlf, false, 0);
      var context = PredictionProbe.context(scenario.sql(), scenario.cursor(), "A");
      var expected = scenario.expected();
      var target = context == null ? null : context.parser().target();
      var expectedTarget = expected.orElse(null);
      if (expectedTarget == null) {
         Assertions.assertNull(target, () -> "Resolve only active SQL scope: " + scenario.sql());
         Assertions.assertEquals("", PredictionProbe.predict(new HistoryIndex(), context, List.of(), 0));
         return;
      }

      Assertions.assertNotNull(target, () -> "Mandatory qualified column target missing: " + scenario.sql());
      Assertions.assertEquals(expectedTarget.schema(), target.relation().schema().key());
      Assertions.assertEquals(expectedTarget.table(), target.relation().table().key());
      var scopedColumns = scenario.visible().stream().filter(binding -> binding.alias().equals(scenario.qualifier())).findFirst().orElseThrow().columns();
      String suffix = PredictionProbe.predict(new HistoryIndex(), context, scopedColumns, 0);
      Assertions.assertTrue(expectedTarget.possibleInsertions().contains(suffix),
         () -> "Mandatory unique column continuation missing: " + suffix + " in " + scenario.sql());
      assertInsertion(scenario, suffix, expectedTarget.possibleInsertions().getFirst());
   }

   @Property(tries = 48)
   @Label("PROP-QUOTED-BINDINGS")
   void quotedPrefixKeepsCaseAndUtf16Offsets(@ForAll @IntRange(min = 1, max = 1024) int number,
                                          @ForAll boolean upper, @ForAll boolean crlf) {
      var scenario = SqlScenarios.scoped(SqlScenarios.Shape.FORWARD_BINDING, number, true, upper, crlf, true, 0);
      var expected = scenario.expected().orElseThrow();
      var context = PredictionProbe.context(scenario.sql(), scenario.cursor(), "A");
      Assertions.assertNotNull(context, () -> "Missing quoted column context: " + scenario.sql());
      var target = context.parser().target();
      Assertions.assertNotNull(target, () -> "Missing quoted column binding: " + scenario.sql());
      Assertions.assertEquals(expected.schema(), target.relation().schema().key());
      var column = scenario.visible().getFirst().columns().getFirst();
      String suffix = PredictionProbe.predict(new HistoryIndex(), context,
         List.of(column, column.replace("М", "м"), "\"select\""), 0);
      Assertions.assertEquals(expected.possibleInsertions().getFirst(), suffix, () -> "Quoted inference must keep case: " + scenario.sql());
      assertInsertion(scenario, suffix, expected.possibleInsertions().getFirst());
   }

   @Property
   @Label("PROP-DOCUMENT-BOUNDARIES")
   void commentsAndUtf16BeforeCaretDoNotChangeTheBinding(
         @ForAll @IntRange(min = 0, max = 6500) int commentSize, @ForAll boolean crlf) {
      var scenario = SqlScenarios.scoped(SqlScenarios.Shape.FORWARD_BINDING, 17, false, false, crlf, false, commentSize);
      var context = PredictionProbe.context(scenario.sql(), scenario.cursor(), "A");
      var expected = scenario.expected().orElseThrow();
      var target = context == null ? null : context.parser().target();
      // Automatic editor capture can crop a large statement. The safety contract still applies
      // if its caller elects to suppress prediction for an unresolved binding.
      if (target != null) {
         Assertions.assertEquals(expected.table(), target.relation().table().key());
         Assertions.assertEquals(expected.schema(), target.relation().schema().key());
      }
      if (commentSize < 200) Assertions.assertNotNull(target, () -> "Missing small valid binding: " + scenario.sql());
   }

   @Property(tries = 1000)
   @Label("PROP-LOGICAL-BLANK-LINES")
   void invisibleSpacingSeparatesOnlyOutsideTokens(@ForAll int seed) {
      var random = new java.util.Random(seed);
      String[] endings = {"\n", "\r\n", "\r", "\u0085", "\u2028", "\u2029"};
      String[] spaces = {" ", "\t", "\u00a0", "\u2003", "\u200b", "\ufeff", "\u2060"};
      StringBuilder gap = new StringBuilder(endings[random.nextInt(endings.length)]);
      for (int i = 0, n = random.nextInt(9); i < n; i++) gap.append(spaces[random.nextInt(spaces.length)]);
      String next = endings[random.nextInt(endings.length)];
      // Adjacent CR+LF is one CRLF delimiter, not two line breaks.
      if (gap.toString().equals("\r") && next.equals("\n")) gap.append(' ');
      gap.append(next);
      String before = "SELECT * FROM old_table old";
      String after = "SELECT * FROM Album a WHERE a.";
      String sql = before + gap + after;
      Assertions.assertEquals(before.length() + gap.length(), SqlCompletionContext.activeStatement(sql, sql.length()).start());
      String literal = "SELECT 'x" + gap + "y' FROM Album a WHERE a.";
      Assertions.assertEquals(0, SqlCompletionContext.activeStatement(literal, literal.length()).start());
   }

   @Property(tries = 500)
   @Label("PROP-EDITOR-LOGICAL-BLANK")
   void editorEligibilityRespectsLogicalWhitespace(@ForAll long seed) {
      var random = new java.util.Random(seed);
      String[] endings = {"\n", "\r\n", "\r", "\u0085", "\u2028", "\u2029"};
      String[] spaces = {" ", "\t", "\u00a0", "\u200b", "\ufeff", "\u2060", "\u2003"};
      String first = endings[random.nextInt(endings.length)], second = endings[random.nextInt(endings.length)];
      var whitespace = new StringBuilder();
      for (int i = 0, count = random.nextInt(8); i < count; i++) whitespace.append(spaces[random.nextInt(spaces.length)]);
      if (first.equals("\r") && second.equals("\n") && whitespace.isEmpty()) whitespace.append(' ');
      String prefix = "SELECT * FROM customers WHERE" + first;
      String continuation = prefix + whitespace;
      Assertions.assertTrue(EditorPredictionEligibility.mayPredict(whitespace.toString(), continuation, continuation.length()));
      String blank = continuation + second + "\t";
      Assertions.assertFalse(EditorPredictionEligibility.mayPredict("\t", blank, blank.length()));
   }

   private static void assertInsertion(SqlScenario scenario, String suffix, String expectedSuffix) {
      int newCaret = scenario.cursor() + suffix.length();
      String actual = scenario.sql().substring(0, scenario.cursor()) + suffix + scenario.sql().substring(scenario.cursor());
      Assertions.assertEquals(scenario.beforeCaret() + expectedSuffix + scenario.afterCaret(), actual);
      Assertions.assertEquals(scenario.afterCaret(), actual.substring(newCaret));
      Assertions.assertEquals(scenario.beforeCaret() + expectedSuffix, actual.substring(0, newCaret));
   }
}
