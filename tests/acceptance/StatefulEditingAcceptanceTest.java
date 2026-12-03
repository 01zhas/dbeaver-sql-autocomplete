package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Seeded sequences of editor and learning actions against one persistent production state (SqlHistory,
 * HistoryIndex, FeedbackCollector, PredictionPipeline): type, partial tokens, caret moves, backspace, paste,
 * accept all, accept next token, reject, execute, undo/redo, switch connection or schema, reopen editor and
 * restart with persisted history. Checks document integrity, determinism, invented identifiers, isolation,
 * rejection without learning and restart equality after every action. UI timing, focus and asynchronous
 * cancellation in a real editor are outside this test (lightweight and installed editor).
 */
final class StatefulEditingAcceptanceTest {
   static final int SEQUENCES = 160;
   private static final Map<String, List<String>> METADATA = new LinkedHashMap<>();
   static {
      METADATA.put("main.Album", List.of("AlbumId", "Title", "ArtistId"));
      METADATA.put("main.Artist", List.of("ArtistId", "Name"));
      METADATA.put("main.Track", List.of("TrackId", "Name", "AlbumId", "GenreId", "Milliseconds", "UnitPrice"));
      METADATA.put("main.Customer", List.of("CustomerId", "FirstName", "LastName", "Country"));
      METADATA.put("main.Invoice", List.of("InvoiceId", "CustomerId", "InvoiceDate", "Total"));
      METADATA.put("main.InvoiceLine", List.of("InvoiceLineId", "InvoiceId", "TrackId", "UnitPrice", "Quantity"));
      METADATA.put("archive.Album", List.of("AlbumId", "Legacy"));
   }
   private static final List<String> SCRIPTS = List.of(
      "SELECT * FROM Album al WHERE al.Title = 'x'",
      "SELECT * FROM Album al JOIN Artist ar ON ar.ArtistId = al.ArtistId",
      "SELECT t.AlbumId, COUNT(*) FROM Track t GROUP BY t.AlbumId",
      "SELECT * FROM Customer c WHERE c.Country = 'Norway'",
      "SELECT * FROM Invoice i JOIN InvoiceLine il ON il.InvoiceId = i.InvoiceId",
      "SELECT *\nFROM Track t\nWHERE t.Milliseconds > 1000",
      "SELECT * FROM Album al WHERE al.Legacy = 1");
   enum Action { TYPE, PARTIAL, ACCEPT_ALL, ACCEPT_TOKEN, REJECT, EXECUTE, BACKSPACE, MOVE, PASTE, UNDO, REDO, SWITCH, NEW_BLOCK, REOPEN, RESTART }

   private record Snapshot(String document, int caret) {}

   private static final class Run {
      final Random random;
      final Path directory;
      GoldenScenarioAcceptanceTest.State state;
      String document = "";
      int caret;
      String connection = "a", schema = "main";
      int editor;
      final ArrayDeque<Snapshot> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
      final List<GoldenScenarioAcceptanceTest.Event> observed = new ArrayList<>();
      final Map<String, Integer> eventsPerScope = new LinkedHashMap<>();
      String script = SCRIPTS.getFirst();
      int typed;
      final List<String> log = new ArrayList<>();
      static int offers, accepted, restartsWithOffer;

      Run(long seed) throws Exception {
         random = new Random(seed);
         directory = Files.createTempDirectory("sqlghost-stateful");
         state = new GoldenScenarioAcceptanceTest.State(directory);
      }

      GoldenScenarioAcceptanceTest.Scenario scenario() {
         return GoldenScenarioAcceptanceTest.scenario("seq", "sqlite", connection, schema,
            document.substring(0, caret) + "|" + document.substring(caret), true, METADATA, List.copyOf(observed));
      }

      String predict() {
         String result = state.predict(scenario());
         return result.substring(result.indexOf('\0') + 1);
      }

      void edit(String newDocument, int newCaret) {
         undo.push(new Snapshot(document, caret));
         redo.clear();
         document = newDocument;
         caret = newCaret;
      }

      String statementAtCaret() {
         var bounds = SqlCompletionContext.activeStatement(document, caret);
         return bounds == null ? "" : document.substring(bounds.start(), Math.min(bounds.end(), document.length())).strip();
      }

      String editorId() { return "seq-editor-" + editor; }

      String scope() { return connection + "/" + schema; }
   }

   @Test
   void editingAndLearningSequencesKeepDocumentAndLearningIntegrity() throws Exception {
      int actions = 0;
      var counts = new java.util.EnumMap<Action, Integer>(Action.class);
      for (int sequence = 0; sequence < SEQUENCES; sequence++) {
         var run = new Run(40_000L + sequence);
         try {
            run.script = SCRIPTS.get(run.random.nextInt(SCRIPTS.size()));
            for (int step = 0, length = 12 + run.random.nextInt(20); step < length; step++) {
               var action = pick(run.random);
               counts.merge(action, 1, Integer::sum);
               actions++;
               run.log.add(action.name());
               apply(run, action);
               check(run);
            }
         } catch (AssertionError | RuntimeException error) {
            throw new AssertionError("Sequence seed " + (40_000L + sequence) + " after " + run.log + "\ndocument: "
               + run.document.replace("\n", "\\n") + " caret " + run.caret, error);
         } finally {
            run.state.close();
            try (var files = Files.walk(run.directory)) {
               for (var file : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
         }
      }
      System.out.println("Stateful sequences: " + SEQUENCES + ", actions: " + actions + ", by action: " + counts
         + ", states with an offer: " + Run.offers + ", accepted offers: " + Run.accepted + ", restarts with an offer: " + Run.restartsWithOffer);
      assertTrue(Run.accepted >= 100 && Run.restartsWithOffer >= 10, "sequences must exercise real offers");
      for (var action : Action.values()) assertTrue(counts.getOrDefault(action, 0) > 0, "never exercised " + action);
   }

   private static Action pick(Random random) {
      int roll = random.nextInt(100);
      if (roll < 28) return Action.TYPE;
      if (roll < 36) return Action.PARTIAL;
      if (roll < 46) return Action.ACCEPT_ALL;
      if (roll < 54) return Action.ACCEPT_TOKEN;
      if (roll < 58) return Action.REJECT;
      if (roll < 67) return Action.EXECUTE;
      if (roll < 73) return Action.BACKSPACE;
      if (roll < 77) return Action.MOVE;
      if (roll < 80) return Action.PASTE;
      if (roll < 85) return Action.UNDO;
      if (roll < 88) return Action.REDO;
      if (roll < 91) return Action.SWITCH;
      if (roll < 95) return Action.NEW_BLOCK;
      if (roll < 98) return Action.REOPEN;
      return Action.RESTART;
   }

   private static void apply(Run run, Action action) throws Exception {
      switch (action) {
         case TYPE, PARTIAL -> {
            if (run.caret != run.document.length()) run.caret = run.document.length();
            if (run.typed >= run.script.length()) { newBlock(run); return; }
            int next = run.typed;
            while (next < run.script.length() && Character.isWhitespace(run.script.charAt(next))) next++;
            int end = next;
            while (end < run.script.length() && !Character.isWhitespace(run.script.charAt(end))) end++;
            if (action == Action.PARTIAL && end - next > 1) end = next + 1 + run.random.nextInt(end - next - 1);
            String text = run.script.substring(run.typed, end);
            run.edit(run.document + text, run.document.length() + text.length());
            run.typed = end;
         }
         case ACCEPT_ALL, ACCEPT_TOKEN -> {
            String insertion = run.predict();
            if (insertion.isEmpty()) return;
            Run.accepted++;
            String accepted = action == Action.ACCEPT_ALL ? insertion
               : GhostKeyAcceptance.nextTokenFragment(run.document.substring(0, run.caret), insertion);
            assertTrue(!accepted.isEmpty() && insertion.startsWith(accepted), "token is a prefix of the insertion");
            String before = run.document.substring(0, run.caret), after = run.document.substring(run.caret);
            run.edit(before + accepted + after, run.caret + accepted.length());
            assertEquals(before + accepted, run.document.substring(0, run.caret), "text left of the caret");
            assertEquals(after, run.document.substring(run.caret), "text right of the caret");
            // Production records the accepted statement prefix as a pending acceptance of this editor.
            var bounds = SqlCompletionContext.activeStatement(run.document, run.caret);
            String prefix = run.document.substring(bounds.start(), run.caret);
            var event = new GoldenScenarioAcceptanceTest.Event(action == Action.ACCEPT_ALL ? HistoryIndex.ObservationType.ACCEPTANCE
               : HistoryIndex.ObservationType.PARTIAL_ACCEPTANCE, 1, run.connection, null, run.schema, prefix);
            run.state.accept(run.editorId(), event, "sqlite");
            run.observed.add(event);
            run.eventsPerScope.merge(run.scope(), 1, Integer::sum);
            // Keep typing the script only if the document still follows it.
            if (!run.script.startsWith(run.document.substring(run.document.lastIndexOf("\n\n") + 1).strip())) run.typed = run.script.length();
            else run.typed = Math.min(run.script.length(), run.typed + accepted.length());
         }
         case REJECT -> {
            run.state.settle();
            String before = run.predict();
            run.state.feedback.interaction(run.connection, FeedbackCollector.UxEvent.DISMISSED);
            run.state.settle();
            assertEquals(before, run.predict(), "a rejected suggestion must not be learned");
         }
         case EXECUTE -> {
            String sql = run.statementAtCaret();
            if (sql.isEmpty()) return;
            var event = new GoldenScenarioAcceptanceTest.Event(HistoryIndex.ObservationType.EXECUTION, 1, run.connection, null, run.schema, sql);
            run.state.ingest(event, "sqlite");
            run.observed.add(event);
            run.eventsPerScope.merge(run.scope(), 1, Integer::sum);
         }
         case BACKSPACE -> {
            if (run.caret == 0) return;
            int count = Math.min(run.caret, 1 + run.random.nextInt(4));
            run.edit(run.document.substring(0, run.caret - count) + run.document.substring(run.caret), run.caret - count);
            run.typed = Math.min(run.typed, Math.max(0, run.typed - count));
         }
         case MOVE -> run.caret = run.random.nextInt(run.document.length() + 1);
         case PASTE -> {
            String pasted = SCRIPTS.get(run.random.nextInt(SCRIPTS.size())).replace("\n", run.random.nextBoolean() ? "\r\n" : "\n");
            String separator = run.document.isBlank() ? "" : "\n\n";
            run.edit(run.document + separator + pasted, run.document.length() + separator.length() + pasted.length());
            run.typed = run.script.length();
         }
         case UNDO -> {
            if (run.undo.isEmpty()) return;
            var expected = run.undo.peek();
            run.redo.push(new Snapshot(run.document, run.caret));
            var restored = run.undo.pop();
            run.document = restored.document();
            run.caret = restored.caret();
            assertEquals(expected.document(), run.document, "undo restores the whole document");
         }
         case REDO -> {
            if (run.redo.isEmpty()) return;
            run.undo.push(new Snapshot(run.document, run.caret));
            var restored = run.redo.pop();
            run.document = restored.document();
            run.caret = restored.caret();
         }
         case SWITCH -> {
            if (run.random.nextBoolean()) run.connection = run.connection.equals("a") ? "b" : "a";
            else run.schema = run.schema.equals("main") ? "archive" : "main";
         }
         case NEW_BLOCK -> newBlock(run);
         case REOPEN -> {
            run.state.finish(run.editorId());
            run.editor++;
         }
         case RESTART -> {
            run.state.finish(run.editorId());
            run.state.settle();
            String before = run.predict();
            run.state.close();
            run.state = new GoldenScenarioAcceptanceTest.State(run.directory);
            run.state.settle();
            run.editor++;
            assertEquals(before, run.predict(), "a restart must reload the same learning state");
            if (!before.isEmpty()) Run.restartsWithOffer++;
         }
      }
   }

   private static void newBlock(Run run) {
      run.script = SCRIPTS.get(run.random.nextInt(SCRIPTS.size()));
      run.typed = 0;
      String separator = run.document.isBlank() ? "" : run.random.nextBoolean() ? ";\n" : "\n\n";
      run.edit(run.document + separator, run.document.length() + separator.length());
   }

   private static void check(Run run) throws Exception {
      run.state.settle();
      var scenario = run.scenario();
      String first = run.predict(), second = run.predict();
      assertEquals(first, second, "deterministic prediction");
      if (!first.isEmpty()) Run.offers++;
      assertEquals(List.of(), GoldenScenarioAcceptanceTest.invented(scenario, first), "invented identifiers or literals: " + first);
      boolean lineEnd = run.caret == run.document.length() || run.document.charAt(run.caret) == '\n' || run.document.charAt(run.caret) == '\r';
      if (!lineEnd) assertEquals("", first, "no Ghost Text before text on the same line");
      if (run.eventsPerScope.getOrDefault(run.scope(), 0) == 0) {
         // Nothing was learned in this connection and schema: other scopes must not influence the prediction.
         try (var empty = new GoldenScenarioAcceptanceTest.State(null)) {
            assertEquals(GoldenScenarioAcceptanceTest.insertion(GoldenScenarioAcceptanceTest.scenario("seq", "sqlite", run.connection,
               run.schema, run.document.substring(0, run.caret) + "|" + run.document.substring(run.caret), true, METADATA, List.of())),
               first, "history of another connection or schema leaked into " + run.scope());
         }
      }
   }
}
