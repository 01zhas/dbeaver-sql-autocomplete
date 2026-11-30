package dev.sqlghost;

import java.util.Locale;
import net.jqwik.api.ForAll;
import net.jqwik.api.Label;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Assertions;

class EditorRobustnessProperties {
   @Property(tries = 32)
   @Label("CT-097 sampled malformed suffixes fail safely")
   void malformedInputsFailSafely(@ForAll @IntRange(min = 0, max = 31) int variant) {
      String[] endings = {"'open", "/* open", "-- hidden", "(SELECT f(a, 'x,y'", "\"open", "`open", "$$open", "'a; b'"};
      String sql = "SELECT a.col FROM public.items a WHERE a.col = " + endings[variant % endings.length];
      Assertions.assertDoesNotThrow(() -> SqlCompletionContext.analyze(sql, sql.length(), true));
   }

   @Property(tries = 3)
   @Label("CT-115 locale-independent binding")
   void validBindingIsIndependentOfDefaultLocale(@ForAll @IntRange(min = 0, max = 2) int selection) {
      Locale[] locales = {Locale.ROOT, Locale.US, Locale.forLanguageTag("tr-TR")};
      Locale original = Locale.getDefault();
      String sql = "SELECT a.| FROM public.items a";
      try {
         Locale.setDefault(locales[selection]);
         var analysis = SqlCompletionContext.analyze(sql.replace("|", ""), sql.indexOf('|'), true);
         Assertions.assertNotNull(analysis);
         Assertions.assertNotNull(analysis.target());
         Assertions.assertEquals("items", analysis.target().relation().table().key());
         Assertions.assertEquals("public", analysis.target().relation().schema().key());
      } finally {
         Locale.setDefault(original);
      }
   }

   @Property(tries = 2)
   @Label("CT-118")
   void largeDocumentsRetainOnlyLocallyProvableBinding(@ForAll @IntRange(min = 100_000, max = 1_000_000) int size) {
      String prefix = "/*" + "x".repeat(size) + "*/\r\n";
      String sql = prefix + "SELECT a.| FROM public.items a";
      int cursor = sql.indexOf('|');
      var analysis = SqlCompletionContext.analyze(sql.replace("|", ""), cursor, true);
      if (analysis != null && analysis.target() != null) {
         Assertions.assertEquals("items", analysis.target().relation().table().key());
         Assertions.assertEquals("public", analysis.target().relation().schema().key());
      }
   }

   @Property(tries = 16)
   @Label("CT-120 CT-122 CT-124")
   void longJoinInAndNestedExpressionRemainSafe(@ForAll @IntRange(min = 101, max = 250) int width) {
      StringBuilder joins = new StringBuilder();
      for (int i = 1; i <= width; i++) joins.append(" JOIN t").append(i).append(" j").append(i)
         .append(" ON j").append(i).append(".id = a.id");
      String in = " AND a.id IN (" + "1,".repeat(width) + "1)";
      String expression = " AND " + "f(".repeat(width) + "a.id" + ")".repeat(width) + " > 0";
      String sql = "SELECT a.id FROM items a" + joins + " WHERE a.id = 1" + in + expression;
      Assertions.assertDoesNotThrow(() -> SqlCompletionContext.analyze(sql, sql.length(), true));
   }
}
