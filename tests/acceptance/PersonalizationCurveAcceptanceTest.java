package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Learning curves at 0, 1, 2, 5, 10, 50 and 100 observations for each learning signal, through production ingestion
 * and {@link PredictionPipeline} (literal values through {@link LiteralValues#suggestions}). Reports correct offers,
 * wrong offers and useful characters per point; asserts that no point leaks into another connection, offers a
 * historical literal through Ghost Text, keeps growing the index for repeated identical statements, or loses
 * history over a restart. Synthetic repetition: this shows mechanics, not real-user personalization quality.
 */
final class PersonalizationCurveAcceptanceTest {
   static final int[] POINTS = {0, 1, 2, 5, 10, 50, 100};
   private static final Map<String, List<String>> METADATA = new LinkedHashMap<>();
   static {
      METADATA.put("main.Album", List.of("AlbumId", "Title", "ArtistId"));
      METADATA.put("main.Artist", List.of("ArtistId", "Name"));
      METADATA.put("main.Track", List.of("TrackId", "Name", "AlbumId", "GenreId", "Milliseconds", "UnitPrice"));
      METADATA.put("main.Customer", List.of("CustomerId", "FirstName", "LastName", "Country"));
      METADATA.put("main.Invoice", List.of("InvoiceId", "CustomerId", "InvoiceDate", "Total"));
   }

   private record Probe(String marked, String expected) {}
   /** {@code training(n)} lists the observations for n; {@code values} switches to literal-value suggestions. */
   private record Signal(String name, java.util.function.IntFunction<List<GoldenScenarioAcceptanceTest.Event>> training,
         List<Probe> probes, boolean values) {}

   private static GoldenScenarioAcceptanceTest.Event exec(String sql) {
      return new GoldenScenarioAcceptanceTest.Event(HistoryIndex.ObservationType.EXECUTION, 1, "a", null, "main", sql);
   }

   private static GoldenScenarioAcceptanceTest.Event accept(String sql) {
      return new GoldenScenarioAcceptanceTest.Event(HistoryIndex.ObservationType.ACCEPTANCE, 1, "a", null, "main", sql);
   }

   private static List<GoldenScenarioAcceptanceTest.Event> repeat(int n, java.util.function.IntFunction<GoldenScenarioAcceptanceTest.Event> event) {
      var result = new ArrayList<GoldenScenarioAcceptanceTest.Event>();
      for (int i = 0; i < n; i++) result.add(event.apply(i));
      return result;
   }

   static List<Signal> signals() {
      String album = "SELECT * FROM Album al WHERE al.Title = 'x'";
      var albumProbes = List.of(new Probe("SELECT * FROM Al|", "bum al"), new Probe("SELECT * FROM Album al|", " WHERE al.Title"),
         new Probe("SELECT * FROM Album al WHERE al.T|", "itle"));
      String join = "SELECT * FROM Invoice i JOIN Customer c ON c.CustomerId = i.CustomerId";
      String other = "SELECT * FROM Album al ORDER BY al.Title";
      return List.of(
         new Signal("executions", n -> repeat(n, i -> exec(album)), albumProbes, false),
         new Signal("acceptances", n -> repeat(n, i -> accept(album)), albumProbes, false),
         new Signal("alias usage", n -> repeat(n, i -> exec("SELECT * FROM Customer cu WHERE cu.Country = 'n'")),
            List.of(new Probe("SELECT * FROM Customer|", " cu"), new Probe("SELECT * FROM Customer cu|", " WHERE cu.Country")), false),
         new Signal("templates", n -> repeat(n, i -> exec("SELECT * FROM Track t" + i + " WHERE t" + i + ".Milliseconds > " + i)),
            List.of(new Probe("SELECT * FROM Track z WHERE z.|", "Milliseconds")), false),
         new Signal("join patterns", n -> repeat(n, i -> exec(join)),
            List.of(new Probe("SELECT * FROM Invoice i JOIN Customer c|", " ON c.CustomerId = i.CustomerId"),
               new Probe("SELECT * FROM Invoice i JOIN Customer c ON |", "c.CustomerId = i.CustomerId")), false),
         new Signal("functions", n -> repeat(n, i -> exec("SELECT COUNT(DISTINCT t.AlbumId) FROM Track t")),
            List.of(new Probe("SELECT COUNT(DISTINCT t.AlbumId) FROM Tr|", "ack t")), false),
         new Signal("formatting", n -> repeat(n, i -> exec("SELECT *\nFROM Album al\nWHERE al.Title = 'x'")),
            List.of(new Probe("SELECT *\nFROM Album al|", " WHERE al.Title")), false),
         new Signal("literal values", n -> repeat(n, i -> exec("SELECT * FROM Customer c WHERE c.Country = 'Norway'")),
            List.of(new Probe("SELECT * FROM Customer c WHERE c.Country = '|", "Norway'")), true),
         // #6: one alias for different relations must keep each relation's own continuation.
         new Signal("alias reuse", n -> repeat(2 * n, i -> exec(i % 2 == 0 ? "SELECT * FROM Album x WHERE x.Title = 'a'"
               : "SELECT * FROM Artist x WHERE x.Name = 'b'")),
            List.of(new Probe("SELECT * FROM Album x WHERE x.|", "Title"), new Probe("SELECT * FROM Artist x WHERE x.|", "Name")), false),
         new Signal("conflicting", n -> repeat(2 * n, i -> exec(i % 2 == 0 ? album : other)),
            // CT-044 (revised, #64): alternating forms compete, so exact history stops there; the report shows what remains.
            List.of(new Probe("SELECT * FROM Album al|", " ORDER BY")), false),
         new Signal("changing habit", n -> {
            var events = new ArrayList<>(repeat(n, i -> exec(album)));
            events.addAll(repeat(n, i -> exec(other)));
            return events;
         }, List.of(new Probe("SELECT * FROM Album al|", " ORDER BY")), false));
   }

   private static String predict(GoldenScenarioAcceptanceTest.State state, String connection, Probe probe, boolean values) {
      return predict(state, connection, "sqlite", "main", probe, values);
   }

   private static String predict(GoldenScenarioAcceptanceTest.State state, String connection, String dialect, String schema, Probe probe,
         boolean values) {
      var scenario = GoldenScenarioAcceptanceTest.scenario("curve", dialect, connection, schema, probe.marked(), true, METADATA, List.of());
      if (!values) {
         String result = state.predict(scenario);
         return result.substring(result.indexOf('\0') + 1);
      }
      var suggestions = LiteralValues.suggestions(state.index, connection, dialect, null, schema, scenario.document(),
         scenario.caret(), System.currentTimeMillis());
      return suggestions.isEmpty() ? "" : suggestions.getFirst().insertion();
   }

   private static boolean correct(String insertion, String expected) {
      String normalized = insertion.replaceAll("\\s+", " "), wanted = expected.replaceAll("\\s+", " ");
      return expected.isEmpty() ? insertion.isEmpty() : !insertion.isEmpty() && (normalized.startsWith(wanted) || wanted.startsWith(normalized));
   }

   private static GoldenScenarioAcceptanceTest.State EMPTY;

   @Test
   void learningCurvesImproveWithoutLeakageOrUnboundedGrowth() throws Exception {
      try (var empty = new GoldenScenarioAcceptanceTest.State(null)) {
         EMPTY = empty;
         curves();
      }
   }

   private int resetWitnesses;

   private void curves() throws Exception {
      var report = new StringBuilder("Personalization learning curves (correct/probes, wrong offers, useful characters)\n");
      report.append(String.format(Locale.ROOT, "%-16s", "signal"));
      for (int point : POINTS) report.append(String.format(Locale.ROOT, "%16s", "n=" + point));
      report.append('\n');
      for (var signal : signals()) {
         report.append(String.format(Locale.ROOT, "%-16s", signal.name()));
         int previousStatements = -1;
         for (int n : POINTS) {
            int right = 0, wrong = 0, chars = 0;
            Path directory = Files.createTempDirectory("sqlghost-curve");
            try {
               try (var state = new GoldenScenarioAcceptanceTest.State(directory)) {
                  state.feedback.learnValues = signal.values();
                  for (var event : signal.training().apply(n)) state.ingest(event, "sqlite");
                  state.settle();
                  for (var probe : signal.probes()) {
                     String insertion = predict(state, "a", probe, signal.values());
                     if (correct(insertion, probe.expected())) { right++; chars += insertion.length(); }
                     else if (!insertion.isEmpty()) wrong++;
                     assertEquals(predict(state, "b", probe, signal.values()), predict(EMPTY, "b", probe, signal.values()),
                        signal.name() + " n=" + n + " leaked into another connection");
                     // #6: the same connection with another schema or dialect behaves as with no history.
                     assertEquals(predict(EMPTY, "a", "sqlite", "archive", probe, signal.values()),
                        predict(state, "a", "sqlite", "archive", probe, signal.values()), signal.name() + " n=" + n + " leaked into another schema");
                     assertEquals(predict(EMPTY, "a", "postgresql", "main", probe, signal.values()),
                        predict(state, "a", "postgresql", "main", probe, signal.values()), signal.name() + " n=" + n + " leaked into another dialect");
                     if (!signal.values()) assertFalse(insertion.contains("'x'") || insertion.contains("'n'") || insertion.contains("Norway"),
                        "Ghost Text copied a historical literal: " + insertion);
                  }
                  if (n == POINTS[POINTS.length - 1]) try (var shared = new GoldenScenarioAcceptanceTest.State(null)) {
                     // #6: a scoped reset forgets one connection only; the other keeps what it learned.
                     shared.feedback.learnValues = signal.values();
                     for (String connection : List.of("a", "b"))
                        for (var event : signal.training().apply(n))
                           shared.ingest(new GoldenScenarioAcceptanceTest.Event(event.type(), event.times(), connection, event.catalog(),
                              event.schema(), event.sql()), "sqlite");
                     shared.settle();
                     var learned = new java.util.ArrayList<String>();
                     for (var probe : signal.probes()) learned.add(predict(shared, "b", probe, signal.values()));
                     for (int i = 0; i < learned.size(); i++)
                        if (!learned.get(i).equals(predict(EMPTY, "b", signal.probes().get(i), signal.values()))) { resetWitnesses++; break; }
                     assertTrue(shared.feedback.clear("a"), "reset accepted");
                     shared.sqlHistory.clear("a");
                     shared.settle();
                     for (int i = 0; i < signal.probes().size(); i++) {
                        var probe = signal.probes().get(i);
                        assertEquals(predict(EMPTY, "a", probe, signal.values()), predict(shared, "a", probe, signal.values()),
                           signal.name() + " survived a reset of its connection");
                        assertEquals(learned.get(i), predict(shared, "b", probe, signal.values()),
                           signal.name() + " was lost by resetting another connection");
                     }
                  }
                  var stats = state.index.stats();
                  if (signal.name().equals("executions")) {
                     // Repeating one statement must not grow the exact-statement index.
                     assertTrue(stats.exactStatements() <= 1, "exact statements grew to " + stats.exactStatements());
                     if (previousStatements >= 0) assertTrue(stats.exactStatements() <= Math.max(1, previousStatements));
                     previousStatements = stats.exactStatements();
                  }
               }
               if (n == POINTS[POINTS.length - 1] && !signal.values()) try (var restarted = new GoldenScenarioAcceptanceTest.State(directory)) {
                  restarted.settle();
                  for (var probe : signal.probes()) {
                     try (var fresh = new GoldenScenarioAcceptanceTest.State(null)) {
                        for (var event : signal.training().apply(n)) fresh.ingest(event, "sqlite");
                        fresh.settle();
                        assertEquals(predict(fresh, "a", probe, false), predict(restarted, "a", probe, false),
                           signal.name() + " changed after restart");
                     }
                  }
               }
            } finally {
               try (var files = Files.walk(directory)) {
                  for (var file : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
               }
            }
            report.append(String.format(Locale.ROOT, "%16s", right + "/" + signal.probes().size() + " w" + wrong + " c" + chars));
         }
         report.append('\n');
      }
      // The reset check is meaningful only where the kept connection really learned something.
      assertTrue(resetWitnesses >= 5, "signals with learning to keep after a reset: " + resetWitnesses);
      report.append("scoped reset: connection a forgotten, connection b kept for ").append(resetWitnesses).append(" signals with learning\n");
      System.out.print(report);
      Path output = Path.of(System.getProperty("personalization.report", "test-results/personalization-report.txt"));
      Files.createDirectories(output.toAbsolutePath().getParent());
      Files.writeString(output, report);
   }
}
