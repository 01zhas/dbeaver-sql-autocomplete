package dev.sqlghost;

import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.*;

final class ContextContractsAcceptanceTest {
   private record Probe(String sql, String relation, String schema) {}

   static Stream<Arguments> scopedSources() {
      return Stream.of(
         new Probe("WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq) SELECT s.| FROM seq s", "seq", null),
         new Probe("SELECT (SELECT i.| FROM archive.items i WHERE i.owner_id = u.id) FROM public.users u", "items", "archive"),
         new Probe("SELECT u.| FROM public.users u UNION ALL SELECT o.id FROM sales.orders o", "users", "public"),
         new Probe("SELECT u.id FROM public.users u INTERSECT SELECT o.| FROM sales.orders o", "orders", "sales"),
         new Probe("SELECT u.id FROM public.users u EXCEPT SELECT o.| FROM sales.orders o", "orders", "sales")
      ).map(Arguments::of);
   }

   @ParameterizedTest
   @MethodSource("scopedSources")
   void cteNestedAndSetOperationContextsResolveCurrentBinding(Probe probe) {
      int cursor = probe.sql().indexOf('|');
      var analysis = SqlCompletionContext.analyze(probe.sql().replace("|", ""), cursor, true);
      assertNotNull(analysis, probe.sql());
      assertNotNull(analysis.target(), probe.sql());
      assertEquals(probe.relation(), analysis.target().relation().table().text(), probe.sql());
      assertEquals(probe.schema(), analysis.target().relation().schema() == null ? null : analysis.target().relation().schema().text(), probe.sql());
   }

   @ParameterizedTest
   @MethodSource("quotedIdentifiers")
   void quotedIdentifiersRetainExactSpelling(String sql, String expected) {
      int cursor = sql.indexOf('|');
      var analysis = SqlCompletionContext.analyze(sql.replace("|", ""), cursor, true);
      assertNotNull(analysis);
      assertNotNull(analysis.target());
      assertTrue(analysis.target().relation().table().quoted());
      assertEquals(expected, analysis.target().relation().table().text());
   }

   static Stream<Arguments> quotedIdentifiers() {
      return Stream.of(
         Arguments.of("SELECT u.| FROM \"Sales\".\"Customer Orders\" u", "Customer Orders"),
         Arguments.of("SELECT u.| FROM `Sales`.`Customer Orders` u", "Customer Orders")
      );
   }

   @org.junit.jupiter.api.Test
   void aliasesDoNotCrossStatementOrNestedScopeBoundaries() {
      var adjacent = SqlCompletionContext.analyze("SELECT * FROM users old; SELECT old.",
         "SELECT * FROM users old; SELECT old.".length(), true);
      assertNotNull(adjacent);
      assertNull(adjacent.target(), "alias from prior statement must not resolve");
      var nested = SqlCompletionContext.analyze(
         "SELECT outer_u.| FROM users outer_u WHERE EXISTS (SELECT 1 FROM orders outer_u)",
         "SELECT outer_u.".length(), true);
      assertNotNull(nested);
      assertNotNull(nested.target());
      assertEquals("users", nested.target().relation().table().text());
   }
}
