package dev.sqlghost;

import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class DatabaseCapabilityAcceptanceTest {
   @Test
   @DisplayName("DBK-002 cold-start StarRocks function in a SELECT expression")
   void starRocksFunctionWithoutHistory() throws Exception {
      String sql = "SELECT get_json_s";
      assertEquals("tring(", complete("StarRocks", "3.5.8", "mysql", sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-011 and DBK-012 server product wins over compatible protocol")
   void separatesStarRocksAndMySql() throws Exception {
      String sql = "SELECT get_json_s";
      assertEquals("", complete("MySQL", "8.0.44", "mysql", sql, sql.length()));
      assertEquals("", complete("MariaDB", "11.4.5", "mysql", sql, sql.length()));
      assertEquals("tring(", complete("StarRocks", "3.5.8", "mysql", sql, sql.length()));
      assertEquals("", complete("MySQL", "8.0.44", "mysql", sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-011 product identity wins over driver, dialect, and version text")
   void actualProductIdentityWins() throws Exception {
      String sql = "SELECT get_json_s";
      assertEquals("", complete("MySQL", "3.5.8", "starrocks", sql, sql.length()));
      assertEquals("", complete("MariaDB", "11.4.5", "starrocks", sql, sql.length()));
      assertEquals("", complete("Doris", "2.1.0", "starrocks", sql, sql.length()));
      assertEquals("tring(", complete("", "3.5.8", "starrocks", sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-011 and DBK-013 capability cache identities separate products, schemas, and versions")
   void capabilityCacheIdentityIncludesDatabaseScope() {
      var base = new DatabaseCapabilities.DatabaseIdentity("same", "starrocks", "3.5.8", "mysql", "mysql", "db", "schema_a");
      assertNotEquals(base, new DatabaseCapabilities.DatabaseIdentity("same", "mysql", "3.5.8", "mysql", "mysql", "db", "schema_a"));
      assertNotEquals(base, new DatabaseCapabilities.DatabaseIdentity("same", "starrocks", "3.5.9", "mysql", "mysql", "db", "schema_a"));
      assertNotEquals(base, new DatabaseCapabilities.DatabaseIdentity("same", "starrocks", "3.5.8", "mysql", "mysql", "db", "schema_b"));
      assertNotEquals(base, new DatabaseCapabilities.DatabaseIdentity("other", "starrocks", "3.5.8", "mysql", "mysql", "db", "schema_a"));
   }

   @Test
   @DisplayName("DBK-059 incomplete catalog cannot establish automatic uniqueness")
   void incompleteFunctionCatalogDoesNotClaimUniqueMatch() {
      String sql = "SELECT get_json_s";
      var context = PredictionEngine.context("candidate", "mysql", "", sql, sql.length(), "capability-test");
      var incomplete = new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "ge", List.of(), List.of(), false);
      assertEquals("", incomplete.best(context, Long.MAX_VALUE));
      var complete = new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "ge", List.of(), List.of(), true);
      assertEquals("tring(", complete.best(context, Long.MAX_VALUE));
   }

   @ParameterizedTest
   @CsvSource({
      "StarRocks,3.5.8,mysql,SELECT get_json_s,tring(",
      "StarRocks,3.5.8,starrocks,SELECT parse_js,on(",
      "StarRocks,3.5.8,mysql,SELECT json_obj,ect(",
      "MySQL,8.0.44,mysql,SELECT get_json_s,EMPTY",
      "PostgreSQL,16.4,postgresql,SELECT get_json_s,EMPTY"
   })
   @DisplayName("DBK-001/015 prefix lookup resolves different pinned functions")
   void resolvesDifferentFunctionPrefixes(String product, String version, String dialect, String sql, String expected) throws Exception {
      assertEquals("EMPTY".equals(expected) ? "" : expected, complete(product, version, dialect, sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-013 and DBK-014 unverified server versions abstain")
   void refusesUnsupportedOrUnknownVersions() throws Exception {
      String sql = "SELECT get_json_s";
      assertEquals("", complete("StarRocks", "", "mysql", sql, sql.length()));
      assertEquals("", complete("StarRocks", "90.0.1", "mysql", sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-015 rendering respects the prefix case")
   void completesUppercaseFunction() throws Exception {
      String sql = "SELECT GET_JSON_S";
      assertEquals("TRING(", complete("StarRocks", "3.5.8", "mysql", sql, sql.length()));
   }

   @Test
   @DisplayName("DBK-021 existing opening parentheses and arguments survive")
   void preservesExistingFunctionCallRightSide() throws Exception {
      String left = "SELECT get_json_s";
      String right = "(e.payload, '$.id') FROM events e";
      String suffix = complete("StarRocks", "3.5.8", "mysql", left + right, left.length());
      assertEquals("tring", suffix);
      assertEquals("SELECT get_json_string(e.payload, '$.id') FROM events e", left + suffix + right);
   }

   @Test
   @DisplayName("DBK-022 verified names never invent a JSONPath or enter quoted SQL")
   void functionProviderRespectsExpressionContext() throws Exception {
      for (String sql : List.of("SELECT 'get_json_s", "SELECT * FROM get_json_s", "SELECT e.get_json_s",
            "SELECT 1 -- get_json_s", "SELECT get_json_s FROM events")) {
         assertEquals("", complete("StarRocks", "3.5.8", "mysql", sql, sql.length()), sql);
      }
   }

   @Test
   @DisplayName("QA-DBK-003 QA-DBK-004 QA-DBK-006 structured pack overloads")
   void structuredPackOverloads() {
      var snapshot = new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "", List.of(), List.of(), false);
      for (String name : List.of("pi", "get_json_string", "json_array")) {
         String sql = "SELECT " + name;
         var context = PredictionEngine.context("db", "mysql", "", sql, sql.length(), "test");
         var overloads = snapshot.popup(context, Long.MAX_VALUE).getFirst().function().overloads();
         switch (name) {
            case "pi" -> assertEquals(List.of(), overloads.getFirst().structured().arguments());
            case "get_json_string" -> {
               assertEquals(2, overloads.size());
               assertEquals(2, overloads.getFirst().structured().arguments().size());
            }
            case "json_array" -> assertEquals(true, overloads.stream()
               .flatMap(value -> value.structured().arguments().stream()).anyMatch(DatabaseCapabilities.Argument::variadic));
         }
      }
      assertEquals(DatabaseCapabilities.SignatureCompleteness.UNKNOWN,
         DatabaseCapabilities.decode("example\t\tUNKNOWN\t?\tUnknown\tJDBC").structured().signatureCompleteness());
   }

   @Test
   @DisplayName("QA-DBK-016 QA-DBK-017 QA-DBK-018 typed and unknown arguments")
   void matchesOnlyConfirmedArgumentTypes() {
      var snapshot = new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "", List.of(), List.of(), false);
      var call = new SqlCompletionContext.FunctionCall("get_json_string", 0);
      var function = snapshot.arguments(call);
      assertEquals(2, function.overloads().size());
      assertEquals(DatabaseCapabilities.Compatibility.COMPATIBLE, function.compatibility("VARCHAR"));
      assertEquals(DatabaseCapabilities.Compatibility.COMPATIBLE, function.compatibility("JSON"));
      assertEquals(DatabaseCapabilities.Compatibility.INCOMPATIBLE, function.compatibility("INTEGER"));
      assertEquals(DatabaseCapabilities.Compatibility.UNKNOWN, function.compatibility(""));
      assertEquals(null, new DatabaseCapabilities.Snapshot("starrocks", "", "", List.of(), List.of(), false).arguments(call));
      assertEquals(true, function.details().contains("Current argument: 1"));
   }

   @Test
   @DisplayName("QA-DBK-019 QA-DBK-020 nested functions and literal commas")
   void detectsArgumentWithExistingSqlTokens() {
      assertEquals(new SqlCompletionContext.FunctionCall("get_json_string", 1),
         call("SELECT get_json_string(concat('a,b', 'c'), /* , */ |)"));
      assertEquals(new SqlCompletionContext.FunctionCall("concat", 0),
         call("SELECT get_json_string(concat(e.pay|, 'x'), '$.id') FROM events e"));
      assertEquals(null, call("SELECT get_json_string((SELECT x| FROM other), 'arg') FROM events e"));
      assertEquals(null, call("SELECT other.get_json_string(e.pay|) FROM events e"));
      String sql = "SELECT get_json_string(e.pay), 1 FROM events e";
      int cursor = sql.indexOf("pay") + 3;
      var context = PredictionEngine.context("db", "mysql", "", sql, cursor, "editor");
      assertEquals("payload", context.partialToken() + PredictionEngine.validatedInsertion(context, "load"));
      assertEquals("events", context.parser().target().relation().table().text());
   }

   private static SqlCompletionContext.FunctionCall call(String marked) {
      return SqlCompletionContext.functionCall(marked.replace("|", ""), marked.indexOf('|'));
   }

   @Test
   @DisplayName("QA-DBK-007 QA-DBK-008 QA-DBK-009 function kinds respect SQL context")
   void filtersFunctionKindsInPopupAndAutomaticSuggestions() {
      var snapshot = new DatabaseCapabilities.Snapshot("postgresql", "16", "", List.of(
         "sum_qa\tpg_catalog\tAGGREGATE_FUNCTION\tinteger\tbigint\tNATIVE",
         "rank_qa\tpg_catalog\tWINDOW_FUNCTION\t\tbigint\tNATIVE",
         "series_qa\tpg_catalog\tTABLE_FUNCTION\tinteger\tinteger\tNATIVE",
         "mystery_qa\tpg_catalog\tUNKNOWN\t?\tUnknown\tNATIVE"), List.of(), true);
      var aggregate = markedContext("SELECT sum_q|", "postgresql");
      assertEquals("a(", snapshot.best(aggregate, Long.MAX_VALUE));
      var where = markedContext("SELECT x FROM t WHERE sum_q|", "postgresql");
      assertEquals("", snapshot.best(where, Long.MAX_VALUE));
      assertEquals(List.of(), snapshot.popup(where, Long.MAX_VALUE));
      // A window function is offered in the select list before OVER is written (the user is asking for it); never outside it.
      assertEquals(List.of("a("), snapshot.popup(markedContext("SELECT rank_q|", "postgresql"), Long.MAX_VALUE).stream()
         .map(CompletionChoices.Choice::suffix).toList());
      assertEquals(List.of(), snapshot.popup(markedContext("SELECT x FROM t WHERE rank_q|", "postgresql"), Long.MAX_VALUE));
      assertEquals("a", snapshot.best(markedContext("SELECT rank_q|() OVER ()", "postgresql"), Long.MAX_VALUE));
      assertEquals("a(", snapshot.best(markedContext("SELECT * FROM series_q|", "postgresql"), Long.MAX_VALUE));
      assertEquals(List.of(), snapshot.popup(markedContext("SELECT series_q|", "postgresql"), Long.MAX_VALUE));
      assertEquals("", snapshot.best(markedContext("SELECT mystery_q|", "postgresql"), Long.MAX_VALUE));
   }

   @ParameterizedTest
   @CsvSource({
      "postgresql,SELECT x FROM t GROUP B|,Y",
      "sqlite,SELECT x FROM t WHERE x is nu|,ll",
      "mysql,SELECT x FROM t WHERE x IS No|,T",
      "postgresql,SELECT x FROM t WHERE x IS N|,EMPTY",
      "postgresql,SELECT x FROM t WHERE x IS NOT NU|,LL",
      "sqlite,SELECT caSe| FROM t,' WHEN '",
      "postgresql,SELECT CAS|T(x AS int),EMPTY",
      "postgresql,SELECT CAS|(x AS int),T",
      "postgresql,SELECT x FROM t WHERE x BET|,WEEN ",
      "postgresql,SELECT x FROM t WHERE EXIS|,TS (",
      "mysql,SELECT sum(x) OV|,ER (",
      "postgresql,SELECT sum(x) OVER (PARTITION B|),Y",
      "postgresql,SELECT x FROM t GROUP BY GROUPING|,' SETS ('",
      "sqlite,SELECT x FROM t GROUP BY GROUPING|,EMPTY",
      "mysql,SELECT x FROM t GROUP BY GROUPING|,EMPTY",
      "postgresql,SELECT x FROM t GROUP B| BY x,EMPTY"
   })
   @DisplayName("QA-DBK-025 dialect templates and right text")
   void completesVerifiedSyntax(String dialect, String sql, String expected) {
      var choice = SqlSyntax.dialectTemplate(markedContext(sql, dialect));
      assertEquals(expected.equals("EMPTY") ? "" : expected.stripTrailing(),
         choice == null ? "" : choice.suffix().stripTrailing());
   }

   @Test
   @DisplayName("QA-DBK-025 Tab and Right Arrow use the existing template acceptance path")
   void templateAcceptanceUsesExistingTokenFragments() {
      var choice = SqlSyntax.dialectTemplate(markedContext("SELECT CA|", "postgresql"));
      // CAST and CASE share this prefix.
      assertEquals(null, choice);
      choice = SqlSyntax.dialectTemplate(markedContext("SELECT CAS|E", "postgresql"));
      assertEquals(null, choice);
      choice = SqlSyntax.dialectTemplate(markedContext("SELECT CASE|", "postgresql"));
      assertEquals(" WHEN ", choice.suffix());
      assertEquals(" WHEN", GhostKeyAcceptance.nextTokenFragment("SELECT CASE", choice.suffix()));
      assertEquals(0, choice.cursorBack());
   }

   private static PredictionEngine.SQLContext markedContext(String sql, String dialect) {
      return PredictionEngine.context("db", dialect, "", sql.replace("|", ""), sql.indexOf('|'), "test");
   }

   private static String complete(String product, String version, String dialect, String sql, int cursor) throws Exception {
      return DatabaseCapabilities.builtInCompletion(product, version, dialect, sql, cursor);
   }
}
