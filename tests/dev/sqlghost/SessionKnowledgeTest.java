package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** #152, #158: a later statement must not drop what an earlier one of the same session taught. */
public class SessionKnowledgeTest {
   public static void main(String[] args) throws Exception {
      Path directory = Files.createTempDirectory("sqlghost-session");
      var index = new HistoryIndex();
      var graph = new SchemaGraph();
      var feedback = new FeedbackCollector(index, graph);
      feedback.open(directory.resolve("prediction-history.tsv"), error -> { throw new AssertionError(error); });
      var knowledge = new KnowledgeEngine(new SqlHistory(), index, graph, feedback);
      try {
         knowledge.executed("a", "SELECT first_col FROM t", null, "c", "s");
         knowledge.executed("a", "UPDATE u SET second_col = other_col", null, "c", "s");
         var scope = new KnowledgeEngine.Scope("a", org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect.INSTANCE.getDialectId(), "c", "s");
         check(!knowledge.statements(scope, List.of("SELECT"), "", Long.MAX_VALUE).isEmpty(), "first statement forgotten");
         check(!knowledge.statements(scope, List.of("UPDATE"), "", Long.MAX_VALUE).isEmpty(), "second statement missing");
         var words = knowledge.familiarity(scope, null, 0).executed();
         check(words.contains("first_col") && words.contains("second_col"), "session words " + words);
         System.out.println("Session knowledge passed");
      } finally {
         feedback.close();
         check(feedback.awaitClosed(30, java.util.concurrent.TimeUnit.SECONDS), "feedback did not stop");
         try (var files = Files.list(directory)) {
            for (Path path : files.toList()) Files.delete(path);
         }
         Files.delete(directory);
      }
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
