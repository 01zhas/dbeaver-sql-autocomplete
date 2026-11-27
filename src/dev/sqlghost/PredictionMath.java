package dev.sqlghost;

import java.util.Arrays;

import static dev.sqlghost.RankingConfig.*;

final class PredictionMath {
   private PredictionMath() {}

   static double decay(double value, long age, long halfLife) {
      return value * Math.pow(2, -Math.max(0, age) / (double) halfLife);
   }

   static double[] normalize(double[] values) {
      double total = Arrays.stream(values).sum();
      if (!(total > 0)) return null;
      return Arrays.stream(values).map(value -> value / total).toArray();
   }

   static double[] bayes(double[] prior, double[] counts) {
      double total = Arrays.stream(counts).sum();
      double[] probabilities = new double[prior.length];
      for (int i = 0; i < prior.length; i++)
         probabilities[i] = (counts[i] + BAYES_ALPHA * prior[i]) / (total + BAYES_ALPHA);
      return probabilities;
   }

   static double[] interpolate(double[] previous, double[] counts) {
      double total = Arrays.stream(counts).sum();
      if (total == 0) return previous;
      double lambda = total / (total + BACKOFF_K);
      double[] probabilities = new double[previous.length];
      for (int i = 0; i < previous.length; i++)
         probabilities[i] = lambda * counts[i] / total + (1 - lambda) * previous[i];
      return probabilities;
   }

   static double[] mix(double[][] distributions, double[] weights) {
      double[] result = null;
      for (int source = 0; source < distributions.length; source++) {
         if (distributions[source] == null) continue;
         if (result == null) result = new double[distributions[source].length];
         for (int i = 0; i < result.length; i++)
            result[i] += distributions[source][i] * weights[source];
      }
      return result == null ? null : normalize(result);
   }

   static double entropy(double[] probabilities) {
      if (probabilities.length < 2) return 0;
      double sum = 0;
      for (double p : probabilities) if (p > 0) sum -= p * Math.log(p);
      return sum / Math.log(probabilities.length);
   }

   static boolean confident(double[] ranked, boolean evidence, double threshold) {
      return ranked.length > 0 && evidence && ranked[0] >= threshold
         && ranked[0] - (ranked.length > 1 ? ranked[1] : 0) >= MIN_MARGIN
         && entropy(ranked) <= MAX_NORMALIZED_ENTROPY;
   }

   static double[] informative(double[] values) {
      if (values.length == 0) return null;
      for (double value : values) if (Double.compare(value, values[0]) != 0) return normalize(values);
      return null;
   }

   static double association(double together, double source, double targetProbability) {
      if (together <= 0 || targetProbability <= 0) return 0;
      double conditional = (together + BAYES_ALPHA * targetProbability) / (source + BAYES_ALPHA);
      double pmi = Math.max(0, Math.log(conditional / targetProbability));
      return pmi / (1 + pmi) * together / (together + BACKOFF_K);
   }
}
