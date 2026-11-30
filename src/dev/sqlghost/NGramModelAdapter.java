package dev.sqlghost;

/**
 * SLP-Core count-based model adapter. Its integral Counter and fixed-lambda JMModel
 * cannot represent the decayed SQL observations or support-based interpolation.
 */
final class NGramModelAdapter {
   private NGramModelAdapter() {}

   static double[] predict(double[] prior, HistoryIndex.Evidence evidence) {
      var contexts = evidence.ngrams();
      double[] distribution = contexts.isEmpty() ? prior
         : PredictionMath.bayes(prior, contexts.getFirst().weighted());
      for (int order = 1; order < contexts.size(); order++)
         distribution = PredictionMath.interpolate(distribution, contexts.get(order).weighted());
      return PredictionMath.normalize(PredictionMath.interpolate(distribution, evidence.template().weighted()));
   }
}
