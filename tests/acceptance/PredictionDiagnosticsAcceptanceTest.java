package dev.sqlghost;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class PredictionDiagnosticsAcceptanceTest {
   @Test void captureIsOptInBoundedAndClearedWhenDisabled() {
      PredictionDiagnostics.enabled(false);
      assertEquals(0, PredictionDiagnostics.nextId());
      PredictionDiagnostics.record(1, 1, PredictionDiagnostics.Outcome.START,
         PredictionDiagnostics.Source.NONE, 0, 0, System.nanoTime());
      assertTrue(PredictionDiagnostics.snapshot().isEmpty());
      try {
         PredictionDiagnostics.enabled(true);
         long started = System.nanoTime();
         for (int i = 0; i < 140; i++) {
            long id = PredictionDiagnostics.nextId();
            PredictionDiagnostics.record(id, i, PredictionDiagnostics.Outcome.SUCCESS,
               PredictionDiagnostics.Source.EXACT, -1, .9, started);
         }
         var traces = PredictionDiagnostics.snapshot();
         assertEquals(128, traces.size());
         assertEquals(12, traces.getFirst().revision());
         assertEquals(139, traces.getLast().revision());
         assertTrue(traces.getLast().elapsedNanos() >= 0);
      } finally { PredictionDiagnostics.enabled(false); }
      assertTrue(PredictionDiagnostics.snapshot().isEmpty());
   }
}
