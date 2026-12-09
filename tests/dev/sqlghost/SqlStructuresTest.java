package dev.sqlghost;

import java.util.List;

/** #152 F/G: continuations of half-written constructs, their Ghost Text and where they must stay silent. */
public final class SqlStructuresTest {
   private static final String PG = "postgresql", SR = "starrocks";

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static List<String> offers(String dialect, String left, String prefix) {
      return SqlStructures.offers(left + prefix, prefix, dialect).stream().map(SqlStructures.Offer::text).toList();
   }

   private static void first(String dialect, String left, String prefix, String expected) {
      var found = offers(dialect, left, prefix);
      check(!found.isEmpty() && found.getFirst().equals(expected), left + prefix + " -> " + found);
   }

   private static String ghost(String dialect, String sql) {
      return SqlSyntax.grammarFact(PredictionEngine.context("c", dialect, "s", sql, sql.length(), ""), List.of(), true);
   }

   private static List<String> list(String dialect, String sql) {
      var analysis = SqlCompletionContext.analyzeStatement(sql, sql.length(), true, dialect);
      var context = new Recommendation.Context(1, 1, "c", dialect, "", "s", sql, sql.length(),
         analysis == null || analysis.syntax() == null ? "" : analysis.syntax().prefix(), analysis, Familiarity.NONE, true,
         System.nanoTime() + 10_000_000_000L);
      return IdentifierProvider.syntax(List.of(), List.of(), java.util.Map.of()).provide(context).candidates().stream()
         .map(Recommendation::insertion).toList();
   }

   public static void main(String[] args) {
      for (String dialect : List.of(PG, SR)) {
         first(dialect, "WITH recent ", "", "AS (");
         first(dialect, "WITH a AS (SELECT 1), b ", "", "AS (");
         first(dialect, "WITH recent (id, total) ", "", "AS (");
         first(dialect, "WITH recent AS (SELECT id FROM t) ", "", "SELECT");
         first(dialect, "with recent as (select id from t) ", "se", "select");
         first(dialect, "SELECT a FROM t UNION ALL ", "", "SELECT");
         first(dialect, "SELECT a FROM t UNION ", "", "ALL");
         first(dialect, "SELECT CASE WHEN a = 1 ", "", "THEN");
         first(dialect, "SELECT CASE a WHEN 1 ", "", "THEN");
         first(dialect, "SELECT CASE WHEN a = 1 THEN 'x' ", "", "WHEN");
         first(dialect, "SELECT CASE WHEN a = 1 THEN 'x' ELSE 'y' ", "", "END");
         first(dialect, "SELECT sum(a) OVER (ORDER BY d ", "", "ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW");
         first(dialect, "SELECT sum(a) OVER (ORDER BY d ROWS BETWEEN UNBOUNDED ", "", "PRECEDING");
         first(dialect, "SELECT sum(a) OVER (ORDER BY d ROWS BETWEEN 6 PRECEDING ", "", "AND");
         first(dialect, "SELECT sum(a) OVER (ORDER BY d ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ", "", "ROW");
         check(offers(dialect, "SELECT * FROM t a ", "fu").contains("full join"), "full join");
         check(offers(dialect, "SELECT * FROM t a ", "").isEmpty(), "full join is not offered unasked");
         // Silence where the construct does not ask for a word.
         for (String left : List.of("SELECT a ", "SELECT CASE WHEN a ", "SELECT CASE WHEN a = 1 THEN ",
               "SELECT CASE WHEN a THEN 1 END ", "WITH a AS (SELECT 1) SELECT * FROM a ", "SELECT sum(a) OVER (PARTITION BY d "))
            check(offers(dialect, left, "").isEmpty(), left + offers(dialect, left, ""));
      }
      first(PG, "SELECT a::", "", "TEXT");
      first(PG, "SELECT CAST(a AS ", "", "TEXT");
      first(SR, "SELECT CAST(a AS ", "", "STRING");
      check(offers(SR, "SELECT a::", "").isEmpty(), "StarRocks has no :: cast");
      check(offers("mysql", "SELECT CASE WHEN a = 1 ", "").isEmpty() && offers("sqlite", "WITH a ", "").isEmpty()
         && offers("oracle", "SELECT CAST(a AS ", "").isEmpty(), "other dialects are unchanged");

      String insert = "INSERT INTO sales.product (product_id, \"Name\", price) VALUES (1, 'x', 2) ON CONFLICT (product_id) ";
      first(PG, insert, "", "DO UPDATE SET \"Name\" = EXCLUDED.\"Name\", price = EXCLUDED.price");
      first(PG, insert + "DO UPDATE SET ", "", "\"Name\" = EXCLUDED.\"Name\", price = EXCLUDED.price");
      check(offers(SR, insert, "").isEmpty(), "StarRocks has no ON CONFLICT");

      check(ghost(PG, "SELECT CASE WHEN a = 1 THEN 2 ELSE 3 ").equalsIgnoreCase("END"), "ghost END before a letter");
      check(ghost(SR, "WITH r AS (SELECT 1) ").equalsIgnoreCase("SELECT"), "ghost main SELECT");
      check(ghost(PG, "SELECT a::te").equals("xt"), "ghost type");
      check(ghost(PG, "SELECT a::in").isEmpty(), "int, integer and interval stay open");
      check(ghost(PG, "SELECT sum(a) OVER (ORDER BY d ro").equals("ws"), "only the next word of a frame is a ghost");
      check(ghost(PG, "SELECT CASE WHEN a = 1 THEN 2 ").isEmpty(), "three words remain possible");
      check(ghost(PG, insert).isEmpty(), "an upsert is never a ghost");

      // Precision: a letter group that other valid words share, or a complete word, is no evidence for the guess (#152).
      check(ghost(SR, "SELECT CAST(a AS va").isEmpty() && offers(SR, "SELECT CAST(a AS ", "va").contains("varchar"),
         "VARCHAR, VARBINARY and VARIANT start with va: a list row, no ghost");
      check(ghost(SR, "SELECT CAST(a AS ti").isEmpty() && ghost(SR, "SELECT CAST(a AS bi").isEmpty(), "tinyint/timestamp, bigint/binary");
      check(ghost(SR, "SELECT CAST(a AS do").equals("uble"), "one name left");
      check(ghost(PG, "SELECT a::timestamp").isEmpty(), "a complete type is not extended to timestamptz");
      check(ghost(PG, "WITH x AS (SELECT 1) ").isEmpty(), "PostgreSQL also continues with INSERT, UPDATE, DELETE, MERGE or a comma");
      check(ghost(PG, "WITH x ").isEmpty() && ghost(SR, "WITH x ").equalsIgnoreCase("AS"), "a column list may follow the name in PostgreSQL");
      check(ghost(PG, "WITH x (a) ").equalsIgnoreCase("AS"), "only AS: PostgreSQL 12 allows MATERIALIZED before the bracket");
      check(ghost(SR, "SELECT CASE WHEN a = 1 THEN 2 ELSE f(x) ").isEmpty(), "an operator may follow a call");
      check(ghost(SR, "SELECT CASE WHEN CAST(a AS ARRAY<INT>) ").isEmpty(), "type brackets are no comparison");
      check(ghost(SR, "SELECT CASE WHEN a = 1 AND f(x) ").isEmpty(), "the last condition holds no comparison");
      check(ghost(SR, "SELECT CASE WHEN a = 1 AND b = 2 ").equalsIgnoreCase("THEN"), "the last condition is complete");
      check(ghost(SR, "(SELECT a FROM t) UNION ALL ").isEmpty() && ghost(PG, "(SELECT a FROM t) UNION ALL ").isEmpty()
         && offers(SR, "(SELECT a FROM t) UNION ALL ", "").contains("SELECT"), "a bracketed query is followed by a bracket");
      check(ghost(PG, "SELECT sum(a) OVER (ORDER BY d ROWS BETWEEN UNBOUNDED PRECEDING AND CUR").equals("RENT"), "one word of a phrase");

      check(list(PG, insert).contains("DO UPDATE SET \"Name\" = EXCLUDED.\"Name\", price = EXCLUDED.price"), "upsert row " + list(PG, insert));
      check(list(SR, "SELECT CASE WHEN a = 1 THEN 'x' ").stream().anyMatch("END"::equalsIgnoreCase), "END row");
      check(list(PG, "SELECT 1 -- case when a = 1 ").stream().noneMatch("THEN"::equalsIgnoreCase), "nothing inside a comment");
      check(list(PG, "SELECT 'case when a = 1 ").stream().noneMatch("THEN"::equalsIgnoreCase), "nothing inside a literal");
      System.out.println("SqlStructuresTest passed");
   }
}
