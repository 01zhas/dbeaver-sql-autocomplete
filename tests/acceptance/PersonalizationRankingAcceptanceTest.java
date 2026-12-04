package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * #6: Top-1 and keystrokes of the production ranking (through {@link PredictionPipeline}) against a simple
 * prefix / frequency / recency baseline, on identical synthetic event streams with competing alternatives and changed
 * habits. Online: before each simulated execution both systems are probed for the column the user is about to pick,
 * then the execution is learned. Results are bucketed by the number of earlier events; every probe counts once.
 * Synthetic habits show ranking mechanics, not real users. Asserts only invariants (no invented columns, isolation).
 */
final class PersonalizationRankingAcceptanceTest {
   private static final List<String> TRACK = List.of("TrackId", "Name", "AlbumId", "Composer", "GenreId", "Milliseconds", "UnitPrice");
   private static final List<String> ARTIST = List.of("ArtistId", "Name", "Country");
   private static final Map<String, List<String>> METADATA = new LinkedHashMap<>();
   static {
      METADATA.put("main.Track", TRACK);
      METADATA.put("main.Artist", ARTIST);
   }
   private static final int EVENTS = 100, SEEDS = 5;
   private static final int[][] BUCKETS = {{0, 0}, {1, 1}, {2, 4}, {5, 9}, {10, 49}, {50, 99}};

   /** One intended choice: the statement prefix up to the column, the column and the columns valid there. */
   private record Intent(String prefix, String column, List<String> columns, String suffix) {
      String sql() { return prefix + column + suffix; }
   }

   private record Scenario(String name, IntFunction<java.util.function.Function<Random, Intent>> habitAt) {}

   private static Intent track(String column) {
      return new Intent("SELECT * FROM Track t WHERE t.", column, TRACK, " IS NOT NULL");
   }

   private static java.util.function.Function<Random, Intent> weighted(Object... columnsAndWeights) {
      return random -> {
         double draw = random.nextDouble(), total = 0;
         for (int i = 0; i < columnsAndWeights.length; i += 2) {
            total += (double) columnsAndWeights[i + 1];
            if (draw < total) return track((String) columnsAndWeights[i]);
         }
         return track((String) columnsAndWeights[columnsAndWeights.length - 2]);
      };
   }

   static List<Scenario> scenarios() {
      return List.of(
         new Scenario("stable habit", event -> weighted("Milliseconds", 1.0)),
         new Scenario("competing 70/30", event -> weighted("Milliseconds", 0.7, "Composer", 0.3)),
         new Scenario("three-way 50/30/20", event -> weighted("Name", 0.5, "Composer", 0.3, "UnitPrice", 0.2)),
         new Scenario("changed habit at 50", event -> weighted(event < 50 ? "Milliseconds" : "Composer", 1.0)),
         // One alias for two relations: each relation keeps its own column.
         new Scenario("alias reuse", event -> random -> random.nextBoolean()
            ? new Intent("SELECT * FROM Track x WHERE x.", "Composer", TRACK, " IS NOT NULL")
            : new Intent("SELECT * FROM Artist x WHERE x.", "Country", ARTIST, " IS NOT NULL")));
   }

   /** The prefix / frequency / recency baseline: per statement prefix, the most chosen column, then the latest, then by name. */
   private static final class Baseline {
      private final Map<String, Map<String, long[]>> counts = new HashMap<>();
      private long clock;

      String offer(Intent intent, String typed) {
         var row = counts.getOrDefault(intent.prefix(), Map.of());
         return intent.columns().stream().filter(column -> column.regionMatches(true, 0, typed, 0, typed.length()))
            .min(java.util.Comparator.<String>comparingLong(column -> -row.getOrDefault(column, new long[2])[0])
               .thenComparingLong(column -> -row.getOrDefault(column, new long[2])[1])
               .thenComparing(String::compareToIgnoreCase))
            .orElse(null);
      }

      void learn(Intent intent) {
         var cell = counts.computeIfAbsent(intent.prefix(), ignored -> new HashMap<>()).computeIfAbsent(intent.column(), ignored -> new long[2]);
         cell[0]++;
         cell[1] = ++clock;
      }
   }

   /** Per bucket: probes, Top-1 correct, wrong offers (at the empty prefix), typed and saved keystrokes. */
   private static final class Tally {
      final long[][] cells = new long[BUCKETS.length][5];

      void add(int event, boolean correct, boolean wrong, int length, int cost) {
         for (int b = 0; b < BUCKETS.length; b++) if (event >= BUCKETS[b][0] && event <= BUCKETS[b][1]) {
            var cell = cells[b];
            cell[0]++; if (correct) cell[1]++; if (wrong) cell[2]++; cell[3] += length; cell[4] += length - cost;
         }
      }
   }

   private static String production(GoldenScenarioAcceptanceTest.State state, String connection, Intent intent, String typed) {
      String result = state.predict(GoldenScenarioAcceptanceTest.scenario("ranking", "sqlite", connection, "main",
         intent.prefix() + typed + "|", true, METADATA, List.of()));
      String insertion = result.substring(result.indexOf('\0') + 1);
      int end = 0;
      while (end < insertion.length() && Character.isJavaIdentifierPart(insertion.charAt(end))) end++;
      return end == 0 ? null : typed + insertion.substring(0, end);
   }

   /** Keystrokes to enter the column: typed characters plus one accepting key at the first prefix offering it. */
   private static int cost(java.util.function.Function<String, String> offer, String column) {
      for (int typed = 0; typed < column.length(); typed++)
         if (column.equals(offer.apply(column.substring(0, typed)))) return typed + 1;
      return column.length();
   }

   @Test
   void productionRankingAgainstFrequencyRecencyBaseline() throws Exception {
      var report = new StringBuilder("Personalization ranking (#6): production vs prefix/frequency/recency baseline\n");
      report.append(String.format(Locale.ROOT, "%d events x %d seeds per scenario; buckets by earlier events; cells: Top-1 correct/probes, "
         + "wrong offers, keystroke savings; compressed = real time (ms apart), timed = 45 min apart, 10 per day%n", EVENTS, SEEDS));
      for (boolean timed : List.of(false, true))
      for (var scenario : scenarios()) {
         var tallies = Map.of("production", new Tally(), "baseline", new Tally());
         for (int seed = 0; seed < SEEDS; seed++) {
            var random = new Random(6_000 + seed);
            var baseline = new Baseline();
            try (var state = new GoldenScenarioAcceptanceTest.State(null)) {
               // Timed (#64): about ten executions per working day, 45 minutes apart, then a night; compressed: real time.
               long[] simulated = {System.currentTimeMillis() - 30L * 86_400_000L};
               if (timed) state.feedback.clock = () -> simulated[0];
               for (int event = 0; event < EVENTS; event++) {
                  if (timed) simulated[0] += event % 10 == 9 ? 16L * 3_600_000L : 45L * 60_000L;
                  var intent = scenario.habitAt().apply(event).apply(random);
                  state.settle();
                  String offered = production(state, "a", intent, "");
                  if (offered != null) assertTrue(intent.columns().contains(offered), "invented column " + offered);
                  tallies.get("production").add(event, intent.column().equals(offered), offered != null && !intent.column().equals(offered),
                     intent.column().length(), cost(typed -> production(state, "a", intent, typed), intent.column()));
                  String guess = baseline.offer(intent, "");
                  tallies.get("baseline").add(event, intent.column().equals(guess), guess != null && !intent.column().equals(guess),
                     intent.column().length(), cost(typed -> baseline.offer(intent, typed), intent.column()));
                  state.ingest(new GoldenScenarioAcceptanceTest.Event(HistoryIndex.ObservationType.EXECUTION, 1, "a", null, "main",
                     intent.sql()), "sqlite");
                  baseline.learn(intent);
               }
               state.settle();
               try (var empty = new GoldenScenarioAcceptanceTest.State(null)) {
                  var probe = scenario.habitAt().apply(EVENTS).apply(new Random(seed));
                  assertEquals(production(empty, "b", probe, ""), production(state, "b", probe, ""), scenario.name() + " leaked into connection b");
               }
            }
         }
         for (String system : List.of("production", "baseline")) {
            report.append(String.format(Locale.ROOT, "%-10s %-22s %-10s", timed ? "timed" : "compressed", scenario.name(), system));
            long probes = 0, correct = 0, wrong = 0, length = 0, saved = 0;
            for (int b = 0; b < BUCKETS.length; b++) {
               var cell = tallies.get(system).cells[b];
               String label = BUCKETS[b][0] == BUCKETS[b][1] ? "n=" + BUCKETS[b][0] : "n=" + BUCKETS[b][0] + "-" + BUCKETS[b][1];
               report.append(String.format(Locale.ROOT, " | %s %d/%d w%d s%.2f", label, cell[1], cell[0], cell[2],
                  cell[3] == 0 ? 0 : (double) cell[4] / cell[3]));
               probes += cell[0]; correct += cell[1]; wrong += cell[2]; length += cell[3]; saved += cell[4];
            }
            report.append(String.format(Locale.ROOT, " | all Top-1 %.3f (%d/%d) wrong %.3f savings %.3f%n", (double) correct / probes, correct,
               probes, (double) wrong / probes, (double) saved / length));
         }
      }
      System.out.print(report);
      Path output = Path.of(System.getProperty("personalization.ranking.report", "test-results/personalization-ranking.txt"));
      Files.createDirectories(output.toAbsolutePath().getParent());
      Files.writeString(output, report);
   }
}
