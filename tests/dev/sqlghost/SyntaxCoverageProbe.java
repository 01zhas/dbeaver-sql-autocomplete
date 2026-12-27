package dev.sqlghost;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Syntax coverage measurement: at {@code |} in each statement prefix, does the keyword list (Ctrl+Space) and the ghost
 * template offer a word the grammar allows there? {@code PROBE="<dialect> <version> <cases.tsv> <out.md>" ./test.sh fast SyntaxCoverageProbe} (version may be a single dash).
 * Case lines: {@code group<TAB>prefix with |<TAB>expected words separated by /}.
 */
public final class SyntaxCoverageProbe {
   public static void main(String[] none) throws Exception {
      String[] args = System.getenv("PROBE").split(" ");
      String dialect = args.length > 0 ? args[0] : "starrocks", version = args.length > 1 && !args[1].equals("-") ? args[1] : "";
      var lines = Files.readAllLines(Path.of(args[2]));
      var out = new ArrayList<String>();
      out.add("| Group | Position | Expected | Offered (first 8) | Verdict |");
      out.add("|---|---|---|---|---|");
      int found = 0, total = 0;
      long slowest = 0;
      for (String line : lines) {
         if (line.isBlank() || line.startsWith("#")) continue;
         var cells = line.split("\t", -1);
         String marked = cells[1];
         int cursor = marked.indexOf('|');
         String sql = marked.replace("|", "");
         long start = System.nanoTime();
         var analysis = SqlCompletionContext.analyzeStatement(sql, cursor, true, dialect);
         var offered = new ArrayList<String>();
         if (analysis != null && analysis.syntax() != null) {
            String before = sql.substring(0, cursor);
            for (var row : SqlSyntax.choices(analysis.syntax(), List.of(), true, before, dialect, List.of(), List.of(), version)) {
               offered.add((analysis.syntax().prefix() + row.suffix()).strip().toLowerCase(Locale.ROOT));
            }
         }
         var engine = PredictionEngine.context("probe", dialect, "public", sql, cursor, "editor");
         var ghost = SqlSyntax.dialectTemplate(engine);
         if (ghost != null) {
            String prefix = engine.partialToken();
            offered.add(0, (prefix + ghost.suffix()).strip().toLowerCase(Locale.ROOT));
         }
         slowest = Math.max(slowest, System.nanoTime() - start);
         boolean ok = false;
         for (String word : cells[2].toLowerCase(Locale.ROOT).split("/"))
            ok |= offered.stream().anyMatch(row -> row.equals(word) || row.startsWith(word + " ") || row.startsWith(word + "("));
         boolean info = cells[2].isBlank();
         if (!info) total++;
         if (ok && !info) found++;
         out.add("| " + cells[0] + " | `" + marked.replace("|", "▮") + "` | " + cells[2] + " | "
            + String.join(", ", offered.stream().distinct().limit(8).toList()) + " | " + (info ? "info" : ok ? "yes" : "**missing**") + " |");
      }
      out.add(0, "Covered " + found + " of " + total + " positions; slowest probe " + slowest / 1_000_000 + " ms.\n");
      Files.write(Path.of(args[3]), out);
      System.out.println("Covered " + found + " of " + total + ", slowest " + slowest / 1_000_000 + " ms");
   }
}
