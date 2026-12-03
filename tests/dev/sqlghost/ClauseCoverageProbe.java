package dev.sqlghost;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Small no-history comparison of the production prediction engine, not an installed-UI benchmark. */
public class ClauseCoverageProbe {
   private record Case(String sql, String expected) {}
   private static final List<Case> CASES = List.of(
      new Case("SELECT x FROM t WHER", "E"),
      new Case("SELECT x FROM t GROU", "P BY"),
      new Case("SELECT x FROM t ORDE", "R BY"),
      new Case("select x from t wher", "e"),
      new Case("SELECT x FROM t LIMI", "T"),
      new Case("select x from t limi", "t"),
      new Case("SELECT x FROM t WHERE x = 1 LIMI", "T"),
      new Case("select x from t where x = 'value' limi", "t"),
      new Case("SELECT x FROM t WHERE x IS NO", "T"),
      new Case("SELECT x FROM t WHERE x IS NU", "LL"),
      new Case("SELECT x FROM t WHERE x IS T", "RUE"),
      new Case("select x from t where x is f", "alse"),
      new Case("SELECT x FROM t WHERE x IS N", ""),
      new Case("SELECT x FROM t LIM", ""),
      new Case("DELETE FROM t LIMI", ""),
      new Case("SELECT x FROM t WHERE x = LIMI", ""),
      new Case("SELECT x FROM t WHERE x = 1 AND LIMI", ""),
      new Case("SELECT x FROM t LIMIT 1 ORDE", ""),
      new Case("SELECT x FROM t ORDER BY x GROU", ""),
      new Case("SELECT x FROM t JOIN u ON t.x = u.x WHER", ""),
      new Case("SELECT x WHER", "")
   );
   public static void main(String[] args) {
      var engine = new PredictionEngine(new HistoryIndex());
      int correct = 0, offered = 0, invalid = 0, chars = 0;
      for (Case item : CASES) {
         var context = PredictionEngine.context("probe", "sqlite", "main", item.sql(), item.sql().length(), "editor");
         var result = engine.predict(context, state -> engine.distribution(state,
            PredictionEngine.candidates(state, List.of(), List.of(), List.of()), Map.of(), 0), Long.MAX_VALUE);
         String actual = result.insertionText();
         if (!actual.isEmpty()) offered++;
         if (actual.equals(item.expected())) { correct++; chars += actual.length(); }
         else if (!actual.isEmpty()) invalid++;
      }
      System.out.printf(Locale.ROOT, "%s: correct=%d/%d, offered=%d/%d, incorrect=%d/%d, useful-chars=%d%n",
         args.length == 0 ? "candidate" : args[0], correct, CASES.size(), offered, CASES.size(), invalid, offered, chars);
   }
}
