package dev.sqlghost;

import java.util.Random;

/**
 * The learned-history index must stay small: 800 long, varied statements (about 60 words each, almost no repeats, the
 * worst case for a count index) were 590 MB before the compact rows and the hashed statement prefixes (#247), 97 MB after,
 * and 51 MB once a statement was kept in one scope only.
 * The limit is generous so a collector's mood does not fail it, and far below the old size.
 */
public final class HistoryMemoryTest {
   private static long used() throws InterruptedException {
      for (int i = 0; i < 5; i++) { System.gc(); Thread.sleep(80); }
      var runtime = Runtime.getRuntime();
      return runtime.totalMemory() - runtime.freeMemory();
   }

   public static void main(String[] args) throws Exception {
      var random = new Random(1);
      long before = used();
      var index = new HistoryIndex();
      long now = System.currentTimeMillis();
      for (int i = 0; i < 800; i++) {
         var sql = new StringBuilder("SELECT ");
         for (int k = 0, cols = 3 + random.nextInt(12); k < cols; k++)
            sql.append(k > 0 ? ", " : "").append('t').append(random.nextInt(40)).append(".col_").append(random.nextInt(400));
         sql.append(" FROM db").append(random.nextInt(4)).append(".tbl_").append(random.nextInt(2000)).append(" t0");
         for (int j = 1, joins = random.nextInt(4); j <= joins; j++)
            sql.append(" JOIN db").append(random.nextInt(4)).append(".tbl_").append(random.nextInt(2000)).append(" t").append(j)
               .append(" ON t0.id = t").append(j).append(".id");
         sql.append(" WHERE t0.col_").append(random.nextInt(400)).append(" > ").append(random.nextInt(1000))
            .append(" AND t0.col_").append(random.nextInt(400)).append(" = 'v").append(random.nextInt(500)).append('\'');
         index.observe(new PredictionHistoryFile.Entry("c", "sqlite", "o" + i, sql.toString(), now - i * 1000L,
            HistoryIndex.ObservationType.EXECUTION, "default_catalog", "db" + random.nextInt(4)), false);
      }
      double megabytes = (used() - before) / 1048576.0;
      System.out.printf(java.util.Locale.ROOT, "800 varied statements keep %.0f MB of index (%s)%n", megabytes, index.stats());
      if (megabytes > 100) throw new AssertionError("The history index grew to " + megabytes + " MB for 800 statements");
      System.out.println("HistoryMemoryTest passed");
   }
}
