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
      System.out.println("HabitRetentionTest passed");
   }

   private static double at(List<EvalMetrics.Row> rows, int state) {
      return EvalMetrics.R1.of(rows.stream().filter(row -> row.state() == state).toList());
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
