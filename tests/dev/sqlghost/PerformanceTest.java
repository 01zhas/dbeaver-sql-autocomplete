package dev.sqlghost;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Arrays;
import java.util.List;

/** Measures local parsing plus bounded JDBC metadata lookup on a synthetic large schema. */
public class PerformanceTest {
   private static final int WARMUPS = 20;
   private static final int SAMPLES = 200;

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }

   private static String format(long nanos) { return String.format(java.util.Locale.ROOT, "%.2f", nanos / 1_000_000.0); }

   private static long[] percentiles(long[] values) {
      Arrays.sort(values);
      return new long[] {values[values.length / 2], values[(int)Math.ceil(values.length * .95) - 1], values[(int)Math.ceil(values.length * .99) - 1]};
   }

   private static long columnLookup(Connection db, String document) throws Exception {
      int cursor = document.length();
      int start = Math.max(0, cursor - SqlCompletionContext.WINDOW);
      String window = document.substring(start, cursor);
      long began = System.nanoTime();
      var analysis = SqlCompletionContext.analyze(window, window.length(), false);
      check(analysis != null && analysis.target() != null, "Qualified-column context was not detected");
      List<String> names = JdbcNames.read(db.getMetaData(), db.getCatalog(), "main", analysis.target(), "");
      check(names.size() == 30, "Expected 30 columns, got " + names.size());
      return System.nanoTime() - began;
   }

   private static void measure(String name, Sample operation) throws Exception {
      for (int i = 0; i < WARMUPS; i++) operation.run();
      long[] times = new long[SAMPLES];
      for (int i = 0; i < times.length; i++) times[i] = operation.run();
      long[] p = percentiles(times);
      System.out.printf(java.util.Locale.ROOT, "%s: p50=%s ms p95=%s ms p99=%s ms (n=%d)%n",
         name, format(p[0]), format(p[1]), format(p[2]), times.length);
   }

   @FunctionalInterface private interface Sample { long run() throws Exception; }

   public static void main(String[] args) throws Exception {
      try (Connection db = DriverManager.getConnection("jdbc:sqlite::memory:"); Statement sql = db.createStatement()) {
         for (int table = 0; table < 200; table++) {
            StringBuilder create = new StringBuilder("CREATE TABLE perf_table_").append(table).append(" (");
            for (int column = 0; column < 30; column++) {
               if (column > 0) create.append(',');
               create.append("column_").append(column).append(" VARCHAR(32)");
            }
            sql.execute(create.append(')').toString());
         }
         String query = "SELECT * FROM perf_table_100 p WHERE p.";
         String document = "/*" + "x".repeat(100_000 - query.length() - 4) + "*/" + query;
         check(document.length() >= 100_000, "Document must be at least 100 KB");
         measure("100 KB SQL, 200 tables × 30 columns", () -> columnLookup(db, document));
      }
   }
}
