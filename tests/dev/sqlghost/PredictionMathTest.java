package dev.sqlghost;

import java.util.Arrays;

public class PredictionMathTest {
   static void near(double actual, double expected) {
      if (Math.abs(actual - expected) > 1e-8) throw new AssertionError(actual + " != " + expected);
   }
   public static void main(String[] args) {
      near(PredictionMath.decay(8, 200, 100), 2);
      if (PredictionMath.normalize(new double[2]) != null) throw new AssertionError("Empty source");
      var prior = PredictionMath.normalize(new double[]{8, 1});
      near(Arrays.stream(prior).sum(), 1);
      var posterior = PredictionMath.bayes(prior, new double[]{0, 5});
      near(posterior[0], 4.0/9);
      var interpolated = PredictionMath.interpolate(posterior, new double[]{10, 0});
      near(interpolated[0], 13.0/18);
      near(PredictionMath.entropy(new double[]{.5,.5}), 1);
      if (PredictionMath.confident(new double[]{1}, false, .65)) throw new AssertionError("Missing evidence");
      if (PredictionMath.confident(new double[]{.70,.30}, true, .65)) throw new AssertionError("Ambiguous");
      if (!PredictionMath.confident(new double[]{.90,.10}, true, .80)) throw new AssertionError("Confident");
      near(PredictionMath.mix(new double[][]{{.8,.2}, null, {.5,.5}}, RankingConfig.SOURCE_WEIGHTS)[0], .7625);
      if (PredictionMath.informative(new double[]{1, 1}) != null) throw new AssertionError("Uniform source");
      near(PredictionMath.association(0, 3, .2), 0);
      double pmi = Math.log((10 + 5 * .2) / (12 + 5.0) / .2);
      near(PredictionMath.association(10, 12, .2), pmi / (1 + pmi) * .5);
      System.out.println("Prediction formulas passed");
   }
}
