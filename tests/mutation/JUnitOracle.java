package dev.sqlghost;

import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request;

/** Runs JUnit/jqwik test classes as a mutation oracle: exits with an AssertionError when any test fails. */
public final class JUnitOracle {
   public static void main(String[] args) throws Exception {
      var builder = request();
      for (String name : args) builder.selectors(selectClass(Class.forName("dev.sqlghost." + name)));
      var listener = new SummaryGeneratingListener();
      LauncherFactory.create().execute(builder.build(), listener);
      var summary = listener.getSummary();
      if (summary.getTestsFoundCount() == 0) throw new IllegalStateException("No tests found in " + String.join(", ", args));
      if (summary.getTotalFailureCount() > 0) {
         var first = summary.getFailures().getFirst();
         throw new AssertionError(summary.getTotalFailureCount() + " failing: " + first.getTestIdentifier().getDisplayName()
            + ": " + first.getException().getMessage());
      }
      System.out.println("JUnit oracle passed: " + summary.getTestsSucceededCount() + " tests");
   }
}
