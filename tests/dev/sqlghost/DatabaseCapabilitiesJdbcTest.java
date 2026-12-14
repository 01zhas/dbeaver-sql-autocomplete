package dev.sqlghost;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Exercises the production native catalog adapters against real JDBC connections. */
public final class DatabaseCapabilitiesJdbcTest {
   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static List<String> nativeRows(Connection db, String product, String prefix) throws Exception {
      var rows = new ArrayList<String>();
      DatabaseCapabilities.nativeFunctions(db, product, db.getCatalog(), db.getSchema(), prefix, rows);
      return rows;
   }

   private static void checkRow(List<String> rows, String name, String kind, String args, String result) {
      check(rows.stream().anyMatch(row -> {
         String[] fields = row.split("\\t", -1);
         return fields[0].equalsIgnoreCase(name) && fields[2].equals(kind)
            && fields[3].toLowerCase(Locale.ROOT).contains(args.toLowerCase(Locale.ROOT))
            && fields[4].toLowerCase(Locale.ROOT).contains(result.toLowerCase(Locale.ROOT));
      }), "Missing catalog row " + name + " in " + rows);
   }

   private static void sqlite() throws Exception {
      try (var db = DriverManager.getConnection("jdbc:sqlite::memory:")) {
         var rows = nativeRows(db, "sqlite", "ab");
         checkRow(rows, "abs", "SCALAR_FUNCTION", "arguments", "unknown");
         check(rows.stream().allMatch(row -> row.endsWith("NATIVE")), "SQLite source attribution");
      }
   }

   private static void postgres(String url) throws Exception {
      try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
         sql.execute("CREATE OR REPLACE FUNCTION sg_catalog_test(integer) RETURNS integer LANGUAGE SQL IMMUTABLE AS 'SELECT $1'");
         sql.execute("CREATE OR REPLACE FUNCTION sg_catalog_test(text) RETURNS text LANGUAGE SQL IMMUTABLE AS 'SELECT $1'");
         sql.execute("CREATE FUNCTION sg_structured(a numeric(10,2), b text DEFAULT '') RETURNS text LANGUAGE SQL AS 'SELECT b'");
         sql.execute("CREATE FUNCTION sg_variadic(VARIADIC values_ integer[]) RETURNS integer LANGUAGE SQL AS 'SELECT 1'");
         try {
            var signatures = nativeRows(db, "postgresql", "sg").stream().map(DatabaseCapabilities::decode)
               .filter(function -> !function.name().equals("sg_catalog_test"))
               .collect(java.util.stream.Collectors.toMap(DatabaseCapabilities.Descriptor::name, DatabaseCapabilities.Descriptor::structured));
            var args = signatures.get("sg_structured").arguments();
            check(args.size() == 2 && args.getFirst().type().equals("numeric") && args.getLast().optional(), "Structured defaults: " + args);
            check(signatures.get("sg_variadic").arguments().getFirst().variadic(), "Missing variadic marker");
            var builtins = nativeRows(db, "postgresql", "ab");
            checkRow(builtins, "abs", "SCALAR_FUNCTION", "integer", "integer");
            var strings = nativeRows(db, "postgresql", "st").stream().map(row -> row.substring(0, row.indexOf('\t'))).toList();
            check(strings.contains("string_agg") && !strings.contains("string_agg_finalfn"), "internal support functions: " + strings);
            var functions = nativeRows(db, "postgresql", "sg");
            check(functions.stream().filter(row -> row.startsWith("sg_catalog_test\t")).count() == 2,
               "PostgreSQL overloads were not preserved: " + functions);
            checkRow(functions, "sg_catalog_test", "SCALAR_FUNCTION", "integer", "integer");
            checkRow(functions, "sg_catalog_test", "SCALAR_FUNCTION", "text", "text");
         } finally {
            sql.execute("DROP FUNCTION IF EXISTS sg_structured(numeric, text)");
            sql.execute("DROP FUNCTION IF EXISTS sg_variadic(integer[])");
            sql.execute("DROP FUNCTION IF EXISTS sg_catalog_test(integer)");
            sql.execute("DROP FUNCTION IF EXISTS sg_catalog_test(text)");
         }
      }
   }

   private static void mysql(String url, String user, String password) throws Exception {
      try (var db = DriverManager.getConnection(url, user, password); var sql = db.createStatement()) {
         sql.execute("CREATE FUNCTION sg_catalog_test(x INT) RETURNS INT DETERMINISTIC RETURN x + 1");
         try {
            var routines = nativeRows(db, "mysql", "sg");
            checkRow(routines, "sg_catalog_test", "SCALAR_FUNCTION", "x int", "int");
            var signature = routines.stream().map(DatabaseCapabilities::decode)
               .filter(function -> function.name().equals("sg_catalog_test")).findFirst().orElseThrow().structured();
            check(signature.arguments().size() == 1, "JDBC argument metadata: " + signature);
            check(routines.stream().noneMatch(row -> row.toLowerCase(Locale.ROOT).contains("abs\t")),
               "INFORMATION_SCHEMA.ROUTINES was misrepresented as built-in catalog");
            // Built-ins are supplied through JDBC metadata, not INFORMATION_SCHEMA.ROUTINES.
            check(!db.getMetaData().getStringFunctions().isBlank(), "MySQL JDBC built-in function names unavailable");
         } finally {
            sql.execute("DROP FUNCTION IF EXISTS sg_catalog_test");
         }
      }
   }

   private static void starrocks(String url, String user, String password) throws Exception {
      try (var db = DriverManager.getConnection(url, user, password)) {
         var rows = nativeRows(db, "starrocks", "ab");
         checkRow(rows, "abs", "SCALAR_FUNCTION", "double", "double");
         check(rows.size() <= 4096, "StarRocks native result limit ignored");
      }
   }

   public static void main(String[] args) throws Exception {
      sqlite();
      var snapshot = new DatabaseCapabilities.Snapshot("starrocks", "3.5.8", "", List.of(), List.of(), false);
      var info = snapshot.arguments(new SqlCompletionContext.FunctionCall("get_json_string", 1));
      check(info != null && info.summary().contains("get_json_string(") && info.summary().contains("Argument 2")
         && info.summary().contains("2 overloads"), "Parameter summary must show the verified signature, active argument and overloads");
      if (!System.getenv().getOrDefault("POSTGRES_URL", "").isBlank()) postgres(System.getenv("POSTGRES_URL"));
      if (!System.getenv().getOrDefault("MYSQL_URL", "").isBlank())
         mysql(System.getenv("MYSQL_URL"), System.getenv().getOrDefault("MYSQL_USER", "root"), System.getenv().getOrDefault("MYSQL_PASSWORD", ""));
      if (!System.getenv().getOrDefault("STARROCKS_URL", "").isBlank())
         starrocks(System.getenv("STARROCKS_URL"), System.getenv().getOrDefault("STARROCKS_USER", "root"), System.getenv().getOrDefault("STARROCKS_PASSWORD", ""));
      System.out.println("Native database function catalog checks passed for available JDBC servers");
   }
}
