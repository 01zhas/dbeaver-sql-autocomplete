package dev.sqlghost;

import java.util.Locale;
import net.jqwik.api.ForAll;
import net.jqwik.api.Label;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Assertions;

class EditorRobustnessProperties {
   @Property(tries = 32)
   @Label("CT-096 CT-097 CT-101 CT-102 CT-103 CT-109 CT-110 CT-111 CT-115")
   void malformedAndLocaleSensitiveInputsFailSafely(@ForAll @IntRange(min = 0, max = 31) int variant) {
      String[] endings = {"'open", "/* open", "-- hidden", "(SELECT f(a, 'x,y'", "\"open", "`open", "$$open", "'a; b'"};
      String sql = "SELECT a.col FROM public.items a WHERE a.col = " + endings[variant % endings.length];
      Locale original = Locale.getDefault();
      try {
         for (Locale locale : new Locale[]{Locale.ROOT, Locale.US, Locale.forLanguageTag("tr-TR")}) {
            Locale.setDefault(locale);
            var analysis = SqlCompletionContext.analyze(sql, sql.length(), true);
            if (analysis != null && analysis.target() != null)
               Assertions.assertEquals("items", analysis.target().relation().table().key());
         }
      } finally {
         Locale.setDefault(original);
      }
   }

   @Property(tries = 2)
   @Label("CT-118 CT-129 CT-149 CT-150")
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
   @Label("CT-099 CT-120 CT-122 CT-123 CT-124 CT-128 CT-130")
   void longJoinInAndNestedExpressionRemainSafe(@ForAll @IntRange(min = 1, max = 100) int width) {
      String joins = " JOIN t" + width + " j" + width + " ON j" + width + ".id = a.id";
      String in = " AND a.id IN (" + "1,".repeat(width) + "1)";
      String expression = " AND " + "f(".repeat(width) + "a.id" + ")".repeat(width) + " > 0";
      String sql = "SELECT a.id FROM items a" + joins.repeat(Math.min(width, 20)) + " WHERE a.id = 1" + in + expression;
      var analysis = SqlCompletionContext.analyze(sql, sql.length(), true);
      Assertions.assertNotNull(analysis);
   }
}
