package dev.sqlghost;

import java.util.List;
import java.util.Map;

/** #158: a statement executed twice (the template rule) transfers to another table, only inside its scope and only with verified columns. */
public class ShapeTransferTest {
   private static final String EXECUTED = "SELECT o.kind, count(*) FROM s1.alpha o WHERE o.kind = 0 GROUP BY o.kind ORDER BY o.born";
   private static final Map<String, List<String>> TABLES = Map.of("alpha", List.of("kind", "born"), "beta", List.of("sort", "born"));

   public static void main(String[] args) {
      var index = new HistoryIndex();
      index.observe(new PredictionHistoryFile.Entry("db", "d", "1", EXECUTED, System.currentTimeMillis(),
         HistoryIndex.ObservationType.EXECUTION, "c", "s1"), true);
      var engine = new PredictionEngine(index);
      String typed = "SELECT b.sort, count(*) FROM s1.beta b ";
      check(ghost(engine, "db", "d", "s1", typed).isEmpty(), "transferred after one execution");
      index.observe(new PredictionHistoryFile.Entry("db", "d", "2", EXECUTED, System.currentTimeMillis(),
         HistoryIndex.ObservationType.EXECUTION, "c", "s1"), true);
      check(ghost(engine, "db", "d", "s1", typed).equals("WHERE b.sort ="), "other table: " + ghost(engine, "db", "d", "s1", typed));
      String grouped = typed + "WHERE b.sort = 1 GROUP BY ";
      // The typed column binds its role; the unbound one is offered because this table really has it.
      check(ghost(engine, "db", "d", "s1", grouped).equals("b.sort ORDER BY b.born"), "bound roles: " + ghost(engine, "db", "d", "s1", grouped));
      // alpha's column "kind" does not exist in beta and must never be offered.
      for (int at = typed.length(); at <= grouped.length(); at++)
         check(!ghost(engine, "db", "d", "s1", grouped.substring(0, at)).contains("kind"), "unverified column at " + at);
      check(ghost(engine, "other", "d", "s1", typed).isEmpty(), "crossed connection");
      check(ghost(engine, "db", "e", "s1", typed).isEmpty(), "crossed dialect");
      check(ghost(engine, "db", "d", "s2", typed).isEmpty(), "crossed default schema");
      check(ghost(engine, "db", "d", "s1", typed.replace("s1.beta", "s2.beta")).isEmpty(), "crossed written schema");
      check(ghost(engine, "db", "d", "s1", typed.replace("count", "max")).isEmpty(), "other structure");
      System.out.println("Shape transfer passed");
   }

   private static String ghost(PredictionEngine engine, String connection, String dialect, String schema, String typed) {
      var context = PredictionEngine.scopedContext(connection, dialect, "c", schema, typed, typed.length(), "0");
      if (context == null) return "";
      return engine.predictTemplate(context, (state, expected) -> {
         var target = state.parser().target();
         List<String> names = target == null ? List.of() : target.tableSearch() ? List.copyOf(TABLES.keySet())
            : TABLES.getOrDefault(target.relation().table().key(), List.of());
         return PredictionEngine.candidates(state, names, List.of(), List.of(), target != null);
      }, System.nanoTime() + 5_000_000_000L, "c", schema).insertionText();
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
