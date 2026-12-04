package dev.sqlghost;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * #33: frozen trace set for automatic list routing with zero history. Each opportunity is a typed event in automatic
 * mode at which a context-relevant list should open; each negative position must not open one. Measures routing
 * coverage by clause in the production eligibility predicates; parity with DataGrip and first-paint latency need
 * installed IDEs and are not measured here. The frozen coverage below guards against regressions.
 */
public class AutomaticTraceSetTest {
   private record Trace(String clause, String marked) {}

   static final List<Trace> OPPORTUNITIES = List.of(
      // Projection: empty slot after SELECT or a comma, first letter, several sources.
      new Trace("select", "SELECT | FROM Album al"), new Trace("select", "SELECT DISTINCT | FROM Album"),
      new Trace("select", "SELECT AlbumId, | FROM Album al"), new Trace("select", "SELECT AlbumId,| FROM Album al"),
      new Trace("select", "SELECT T| FROM Album al"), new Trace("select", "SELECT Ti| FROM Album al"),
      new Trace("select", "SELECT AlbumId, T| FROM Album"), new Trace("select", "SELECT |\nFROM Album al"),
      new Trace("select", "SELECT | FROM Album al, Artist ar"), new Trace("select", "SELECT A| FROM Album al JOIN Artist ar ON ar.ArtistId = al.ArtistId"),
      new Trace("select", "SELECT al.Title, | FROM Album al JOIN Artist ar ON 1 = 1"),
      new Trace("select", "WITH r AS (SELECT AlbumId FROM Album) SELECT | FROM r"),
      new Trace("select", "SELECT x.k FROM (SELECT | FROM Album) x"),
      // Relations: empty slot after FROM/JOIN, first letters, schema-qualified.
      new Trace("from", "SELECT * FROM |"), new Trace("from", "SELECT * FROM A|"), new Trace("from", "SELECT * FROM Al|"),
      new Trace("from", "SELECT * FROM main.Al|"), new Trace("from", "SELECT * FROM Album al JOIN |"),
      new Trace("from", "SELECT * FROM Album al LEFT JOIN |"), new Trace("from", "SELECT * FROM Album al JOIN A|"),
      new Trace("from", "SELECT *\nFROM A|"),
      // Qualifier dot.
      new Trace("dot", "SELECT al. FROM Album al".replace("al. ", "al.| ")), new Trace("dot", "SELECT * FROM Album al WHERE al.|"),
      new Trace("dot", "SELECT * FROM Album al\nWHERE al.|"), new Trace("dot", "SELECT * FROM Album al ORDER BY al.|"),
      new Trace("dot", "SELECT * FROM Album al JOIN Artist ar ON ar.|"), new Trace("dot", "SELECT * FROM Album al GROUP BY al.|"),
      new Trace("dot", "SELECT * FROM Album al WHERE al.Ti|"),
      // Other column clauses: first identifier letter.
      new Trace("clause", "SELECT * FROM Album al WHERE T|"), new Trace("clause", "SELECT * FROM Album al\nORDER BY T|"),
      new Trace("clause", "SELECT * FROM Album al GROUP BY T|"), new Trace("clause", "SELECT * FROM Album al WHERE AlbumId > 1 AND T|"),
      new Trace("clause", "SELECT * FROM Album al WHERE (T|"), new Trace("clause", "SELECT * FROM Album al ORDER BY AlbumId, T|"),
      new Trace("clause", "SELECT * FROM Album al WHERE AlbumId = A|"), new Trace("clause", "SELECT * FROM Album WHERE T|"),
      new Trace("clause", "SELECT * FROM Album ORDER BY A|"), new Trace("clause", "SELECT * FROM Album al WHERE al.AlbumId = 1 OR T|"),
      new Trace("clause", "SELECT * FROM Album al GROUP BY AlbumId, T|"), new Trace("clause", "SELECT * FROM Album al WHERE NOT T|"));

   static final List<String> NEGATIVES = List.of("SEL|", "SELECT * F|", "SELECT * FROM Album al W|", "SELECT * FROM Album al WHERE al.Title L|",
      "SELECT * FROM Album al WHERE al.Title = 'x' A|", "SELECT * FROM Album al ORDER BY al.Title D|", "SELECT * FROM Album al G|",
      "SELECT T|", "SELECT |", "SELECT AlbumId, |", "SELECT * FROM Album al WHERE al.Title = 'J|", "SELECT * FROM Album al WHERE al.Title = 1|",
      "SELECT * FROM Album al -- T|", "SELECT /* | */ 1 FROM Album", "SELECT 'a, |' FROM Album", "INSERT INTO |",
      "SELECT * FROM Album al WHERE al.Title = |", "SELECT AlbumId FROM Album al |", "SELECT * FROM Album, |", "SELECT AlbumId | FROM Album",
      "SELECT * FROM Album al WHERE x.|");

   /** Any automatic routing predicate of the editor, for a typed event at the caret with warm metadata and no history. */
   static boolean opens(String marked) {
      int caret = marked.indexOf('|');
      String sql = marked.replace("|", "");
      String left = sql.substring(0, caret);
      String line = left.substring(Math.max(left.lastIndexOf('\n'), left.lastIndexOf('\r')) + 1);
      var analysis = SqlCompletionContext.analyzeStatement(sql, caret, true);
      var sources = SqlCompletionContext.columnSources(sql, caret);
      return EditorPredictionEligibility.automaticColumnPicker(false, false, true, analysis, line, false)
         || EditorPredictionEligibility.automaticNameList(false, false, true, analysis, left)
         || EditorPredictionEligibility.automaticSourceList(false, false, true, sources, left)
         || EditorPredictionEligibility.automaticEmptySlot(false, false, true, analysis, sources, left, SqlCompletionContext.projectionStart(sql, caret));
   }

   /** Frozen at the first measurement (40 opportunities): regressions fail, improvements update the number. */
   static final int FROZEN_COVERED = 40;

   public static void main(String[] args) {
      var byClause = new LinkedHashMap<String, int[]>();
      var missed = new ArrayList<String>();
      for (var trace : OPPORTUNITIES) {
         boolean open = opens(trace.marked());
         var cell = byClause.computeIfAbsent(trace.clause(), ignored -> new int[2]);
         cell[1]++;
         if (open) cell[0]++; else missed.add(trace.marked());
      }
      var unsolicited = NEGATIVES.stream().filter(AutomaticTraceSetTest::opens).toList();
      int covered = OPPORTUNITIES.size() - missed.size();
      var report = new StringBuilder();
      for (Map.Entry<String, int[]> entry : byClause.entrySet())
         report.append(String.format(java.util.Locale.ROOT, " %s %d/%d", entry.getKey(), entry.getValue()[0], entry.getValue()[1]));
      System.out.printf(java.util.Locale.ROOT, "Automatic trace set: routing coverage %d/%d (%.3f);%s; unsolicited %d/%d; missed %s%n",
         covered, OPPORTUNITIES.size(), (double) covered / OPPORTUNITIES.size(), report, unsolicited.size(), NEGATIVES.size(), missed);
      if (OPPORTUNITIES.size() < 40 || NEGATIVES.size() < 20) throw new AssertionError("trace set below 40 opportunities / 20 negatives");
      if (!unsolicited.isEmpty()) throw new AssertionError("unsolicited automatic lists: " + unsolicited);
      if (covered < FROZEN_COVERED) throw new AssertionError("routing coverage regressed: " + covered + " < " + FROZEN_COVERED + ", missed " + missed);
   }
}
