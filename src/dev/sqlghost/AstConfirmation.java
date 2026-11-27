package dev.sqlghost;

import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;

/** Calls the installed dialect parser without an execution context or JDBC metadata. */
final class AstConfirmation {
   private AstConfirmation() {}

   static boolean recognizesQuery(String text, SQLDialect dialect, DBPPreferenceStore preferences, long deadline) {
      return recognize(text, dialect, preferences, deadline, false);
   }

   static boolean completeQuery(String text, SQLDialect dialect, DBPPreferenceStore preferences) {
      return recognize(text, dialect, preferences, Long.MAX_VALUE, true);
   }

   private static boolean recognize(String text, SQLDialect dialect, DBPPreferenceStore preferences, long deadline, boolean complete) {
      if (System.nanoTime() >= deadline || Thread.currentThread().isInterrupted()) return false;
      try {
         var monitor = new VoidProgressMonitor() {
            @Override public boolean isCanceled() {
               return Thread.currentThread().isInterrupted() || System.nanoTime() >= deadline;
            }
         };
         var syntax = new SQLSyntaxManager(preferences);
         if (preferences != null) syntax.init(dialect, preferences);
         var recognition = new SQLQueryRecognitionContext(monitor, null, false, false, syntax, dialect);
         var recognized = SQLQueryModelRecognizer.recognizeQuery(recognition, text);
         if (monitor.isCanceled() || recognized == null || recognized.getQueryModel() == null) return false;
         return !complete || recognition.getProblems().stream().noneMatch(problem ->
            problem.getSeverity() == org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionProblemInfo.Severity.ERROR);
      } catch (RuntimeException | LinkageError unavailable) {
         return false;
      }
   }
}
