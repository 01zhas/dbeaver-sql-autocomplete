package dev.sqlghost;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

final class PredictionProbe {
   private PredictionProbe() {}

   static PredictionEngine.SQLContext context(String sql, int cursor, String connection) {
      var statement = SqlCompletionContext.activeStatement(sql, cursor);
      return PredictionEngine.context(connection, "postgresql", "public", sql.substring(statement.start(), statement.end()),
         cursor - statement.start(), "editor");
   }

   static String predict(HistoryIndex history, PredictionEngine.SQLContext context, List<String> verifiedNames, long now) {
      if (context == null) return "";
      var engine = new PredictionEngine(history);
      Function<PredictionEngine.SQLContext, List<PredictionEngine.Ranked>> rank = current -> {
         var target = current.parser().target();
         var initialTarget = context.parser().target();
         List<String> names = target != null && initialTarget != null
            && java.util.Objects.equals(target.relation(), initialTarget.relation()) ? verifiedNames : List.of();
         return engine.distribution(current, PredictionEngine.candidates(current, names, List.of(), List.of(), true), Map.of(), now);
      };
      var exact = engine.latestExact(context, rank, Long.MAX_VALUE);
      return exact == PredictionEngine.Result.EMPTY ? engine.predict(context, rank, Long.MAX_VALUE).insertionText() : exact.insertionText();
   }
}
