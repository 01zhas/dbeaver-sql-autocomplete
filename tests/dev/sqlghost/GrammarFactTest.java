package dev.sqlghost;

import java.util.List;

/** Cold start (empty history): grammar and built-in function facts of the analytical workload. */
public class GrammarFactTest {
   private static String predict(String dialect, String sql, List<String> columns) {
      var analysis = SqlCompletionContext.analyzeStatement(sql, sql.length(), false);
      var capabilities = new DatabaseCapabilities.Snapshot("", "", "", List.of(), List.of(), false);
      return PredictionPipeline.predict(new PredictionPipeline.Request("c", dialect, null, null, sql, sql.length(), true, "s",
         analysis, columns, true, null, List.of("INTERVAL", "INTERSECT"), capabilities,
         target -> new MetadataSuggestions.Result(List.of(), columns, null, true), SchemaGraph.asGraph(java.util.Map.of()),
         new PredictionEngine(new HistoryIndex()), null, System.nanoTime() + 5_000_000_000L, false, 0, 0, 0, 0))
         .result().insertionText();
   }

   private static void expect(String dialect, String sql, String expected) {
      String actual = predict(dialect, sql, List.of("payload_body", "s$update_date"));
      if (!actual.equals(expected)) throw new AssertionError(dialect + " [" + sql + "] expected '" + expected + "' got '" + actual + "'");
   }

   private static <T> T stub(Class<T> type, java.util.function.BiFunction<String, Object[], Object> call) {
      return type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
         (proxy, method, args) -> call.apply(method.getName(), args)));
   }

   /** get_json_string( parameters on StarRocks reached through the MySQL driver (reported as MySQL 5.1.0). */
   private static void mysqlProtocolSignatures() throws Exception {
      var jdbc = stub(java.sql.Connection.class, (method, args) -> {
         if (!method.equals("prepareStatement") || !args[0].equals("SHOW FULL BUILTIN FUNCTIONS"))
            throw new AssertionError("unexpected " + method);
         int[] row = {0};
         var result = stub(java.sql.ResultSet.class, (name, column) -> switch (name) {
            case "next" -> row[0]++ == 0;
            case "getString" -> List.of("get_json_string(VARCHAR,VARCHAR)", "VARCHAR", "Scalar").get((int) column[0] - 1);
            default -> null;
         });
         return stub(java.sql.PreparedStatement.class, (name, ignored) -> name.equals("executeQuery") ? result : null);
      });
      var rows = new java.util.ArrayList<String>();
      DatabaseCapabilities.nativeFunctions(jdbc, "mysql", "5.1.0", null, null, "ge", rows);
      var info = new DatabaseCapabilities.Snapshot("mysql", "5.1.0", "ge", rows, List.of(), true)
         .arguments(new SqlCompletionContext.FunctionCall("get_json_string", 0));
      if (info == null || !info.summary().contains("get_json_string(VARCHAR,VARCHAR)")) throw new AssertionError("no signature: " + rows);
   }

   /** StarRocks cannot filter its function list: one dump serves every two-letter bucket of a context. */
   private static void oneDumpForEveryBucket() throws Exception {
      int[] statements = {0};
      var jdbc = stub(java.sql.Connection.class, (method, args) -> {
         statements[0]++;
         var data = List.of(List.of("min_by(INT,INT)", "INT", "Aggregate"), List.of("minutes_diff(DATETIME,DATETIME)", "BIGINT", "Scalar"),
            List.of("sum(INT)", "BIGINT", "Aggregate"));
         int[] row = {0};
         var result = stub(java.sql.ResultSet.class, (name, column) -> switch (name) {
            case "next" -> row[0]++ < data.size();
            case "getString" -> data.get(row[0] - 1).get((int) column[0] - 1);
            default -> null;
         });
         return stub(java.sql.PreparedStatement.class, (name, ignored) -> name.equals("executeQuery") ? result : null);
      });
      var mi = new java.util.ArrayList<String>();
      var su = new java.util.ArrayList<String>();
      boolean first = DatabaseCapabilities.nativeFunctions(jdbc, "starrocks", "3.3", 7, null, null, "mi", mi);
      DatabaseCapabilities.nativeFunctions(jdbc, "starrocks", "3.3", 7, null, null, "su", su);
      if (statements[0] != 1) throw new AssertionError("one request for both buckets, got " + statements[0]);
      if (!first || mi.size() != 2 || su.size() != 1) throw new AssertionError("buckets: " + mi + " " + su);
      DatabaseCapabilities.invalidate("jdbc-test");
      DatabaseCapabilities.nativeFunctions(jdbc, "starrocks", "3.3", 7, null, null, "su", su);
      if (statements[0] != 2) throw new AssertionError("a catalog change asks again, got " + statements[0]);
   }

   public static void main(String[] args) throws Exception {
      mysqlProtocolSignatures();
      oneDumpForEveryBucket();
      String where = "SELECT r.* FROM a.t r\nWHERE r.s$update_date > ";
      for (String dialect : List.of("starrocks", "mysql")) {
         expect(dialect, where + "cur", "date()");
         expect(dialect, where + "CUR", "DATE()");
         expect(dialect, where + "curdate() - INTER", "VAL");
         expect(dialect, where + "curdate() - INTERVAL 3 D", "AY");
         expect(dialect, "SELECT get_json_string(r.payload_body, '$.traceId') as traceId , r.* FR", "OM");
         expect(dialect, where + "curdate() AND lower(r.payload_body) LIK", "E");
      }
      // Other dialects get no foreign syntax.
      for (String dialect : List.of("postgresql", "sqlite")) {
         expect(dialect, where + "cur", "");
         expect(dialect, where + "x - INTERVAL 3 D", "");
      }
      expect("sqlite", where + "x - INTER", "");
      // Positions where the words would be invalid SQL.
      expect("starrocks", "SELECT a AS fr", "");
      expect("starrocks", "SELECT a * fr", "");
      expect("starrocks", "SELECT extract(day fr", "");
      expect("starrocks", "SELECT a FROM t WHERE a = b lik", "");
      expect("starrocks", "SELECT a FROM t WHERE a IN (1) lik", "");
      // #160: clause keywords and select aliases before any history.
      for (String dialect : List.of("starrocks", "postgresql")) {
         expect(dialect, "SELECT a FROM s.t o\nJOI", "N");
         expect(dialect, "SELECT a FROM s.t o JOIN s.u c O", "N");
         expect(dialect, "SELECT a FROM s.t o WHERE o.x > 1\nGRO", "UP");
         expect(dialect, "SELECT a FROM s.t o GROUP BY a\nORD", "ER");
         expect(dialect, "SELECT a FROM s.t ORDER BY a de", "sc");
         expect(dialect, "SELECT sum(x) AS total FROM s.t ORDER BY tot", "al");
         expect(dialect, "SELECT a FROM jo", "");
         expect(dialect, "SELECT a FROM t WHERE ord", "");
         expect(dialect, "SELECT a FROM t AS gro", "");
         expect(dialect, "SELECT a FROM t o", "");
         expect(dialect, "SELECT x AS ab, y AS ac FROM t ORDER BY a", "");
      }
      // #163: a CTE output column after the CTE's alias, before and after the alias is declared.
      String cte = "WITH paid AS (SELECT e.dept_id, AVG(e.x) AS avg_pay FROM s.t e GROUP BY e.dept_id)\n";
      expect("starrocks", cte + "SELECT d.name, p.avg", "_pay");
      expect("starrocks", cte + "SELECT p.dept_id FROM paid p WHERE p.avg", "_pay");
      expect("starrocks", cte + "SELECT d.name FROM s.d d WHERE d.avg", "");
      // A real column with that prefix wins over the built-in.
      if (predict("starrocks", where + "cur", List.of("currency", "curve")).startsWith("date"))
         throw new AssertionError("column hidden");
      System.out.println("GrammarFactTest passed");
   }
}
