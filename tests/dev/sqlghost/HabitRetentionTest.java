package dev.sqlghost;

import java.util.List;

/**
 * Habits are what the ranking lives on: the same dev corpus is replayed with the history learned in the scope it is asked
 * in (what a user who stays in one database gets) and with the history learned in another database (what a user who
 * switches databases gets: the connection's next-word counts as a weak fallback, owner decision 2026-12-25; statements,
 * lines and values stay scoped by #166). The numbers are printed so a change of the rule shows up here.
 */
public final class HabitRetentionTest {
   public static void main(String[] args) throws Exception {
      var dev = EvalHarness.load("dev");
      var own = EvalHarness.replay(dev, EvalHarness.Variant.PRODUCTION, 0, 1);
      double cold = at(own, 0), warm = at(own, 1);
      System.setProperty("sqlghost.historySchema", "elsewhere");
      List<EvalMetrics.Row> elsewhere;
      try {
         elsewhere = EvalHarness.replay(dev, EvalHarness.Variant.PRODUCTION, 0, 1);
      } finally {
         System.clearProperty("sqlghost.historySchema");
      }
      double other = at(elsewhere, 1);
      System.out.printf(java.util.Locale.ROOT, "r@1 without habits %.3f, habits of this database %.3f, habits of another database %.3f%n",
         cold, warm, other);
      check(warm - cold > .35, "habits no longer lift the first-rank hit rate: " + cold + " -> " + warm);
      check(other > cold + .03 && other < warm, "the fallback must help a little and never beat the own habits: " + other);
      check(Math.abs(at(elsewhere, 0) - cold) < .03, "a cold start must not depend on where the history was learned");

      // A working day: 60 other multi-line queries after each habit. Line history of 500 entries had forgotten them by then.
      var others = new java.util.ArrayList<String>();
      for (int i = 0; i < 60; i++) {
         var sql = new StringBuilder("SELECT");
         for (int k = 0; k < 8; k++) sql.append(k == 0 ? "\n  " : ",\n  ").append("t0.col_").append(i * 8 + k);
         others.add(sql.append("\nFROM db.tbl_").append(i).append(" t0\nJOIN db.dim_").append(i).append(" t1 ON t0.id = t1.id\nWHERE t0.col_")
            .append(i).append(" > 10").toString());
      }
      var fresh = own.stream().filter(row -> row.state() == 1 && !row.id().startsWith("probe")).toList();
      var evening = EvalHarness.replayAfter(dev, others, 1);
      double before = EvalMetrics.R5.of(fresh), after = EvalMetrics.R5.of(evening);
      System.out.printf(java.util.Locale.ROOT, "r@5 right after the query %.3f, after 60 other queries %.3f%n", before, after);
      check(before > .95, "a query run once is no longer found again: " + before);
      check(before - after < .02, "a day of other queries must not erase a habit: " + before + " -> " + after);
      System.out.println("HabitRetentionTest passed");
   }

   private static double at(List<EvalMetrics.Row> rows, int state) {
      return EvalMetrics.R1.of(rows.stream().filter(row -> row.state() == state).toList());
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
