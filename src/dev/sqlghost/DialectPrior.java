package dev.sqlghost;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * How often a keyword or function name follows the two words before it in a dialect's public tests and documentation
 * (#152 workstream G). Built offline by tests/eval/dialect_prior.py; notices in packaging/licenses. It only orders
 * candidates that other providers made.
 */
final class DialectPrior {
   /** Weight of the next shorter context, in observations. */
   private static final double SMOOTHING = 20, UNSEEN = 1e-4;
   private final Map<String, Map<String, Integer>> rows = new HashMap<>();

   private static final class Packs {
      static final DialectPrior POSTGRESQL = load("postgresql"), STARROCKS = load("starrocks");
   }

   private DialectPrior() {}

   /** Null for a dialect without a pack. */
   static DialectPrior of(String dialect) {
      String id = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      return id.contains("starrocks") ? Packs.STARROCKS : id.contains("postgres") ? Packs.POSTGRESQL : null;
   }

   private static DialectPrior load(String name) {
      var result = new DialectPrior();
      try (var in = new BufferedReader(new InputStreamReader(
            DialectPrior.class.getResourceAsStream("knowledge/prior-" + name + ".tsv"), StandardCharsets.UTF_8))) {
         for (String line; (line = in.readLine()) != null;) {
            var part = line.split("\t", -1);
            result.rows.computeIfAbsent(part[0], k -> new HashMap<>()).put(part[1], Integer.parseInt(part[2]));
         }
      } catch (IOException e) {
         throw new UncheckedIOException(e);
      }
      return result;
   }

   /** The contexts of the caret after {@code left}, shortest first: none, one word, two words. */
   String[] contexts(String left) {
      var tokens = HistoryIndex.tokenize(left).stream().map(HistoryIndex.Lexeme::token).toList();
      int n = tokens.size();
      String last = n == 0 ? "^" : normal(tokens, n - 1);
      String before = n == 0 ? "" : n == 1 ? "^ " : normal(tokens, n - 2) + " ";
      return new String[] {"", last, before + last};
   }

   private String normal(List<String> tokens, int at) {
      var known = rows.get("");
      String word = tokens.get(at).toUpperCase(Locale.ROOT);
      if (at + 1 < tokens.size() && tokens.get(at + 1).equals("(") && known.containsKey(word + "(")) return word + "(";
      if (word.equals("NUMBER") || word.equals("STRING")) return "?";
      if (known.containsKey(word)) return word;
      char first = word.charAt(0);
      return Character.isLetter(first) || first == '_' || first == '"' || first == '`' ? "i" : word;
   }

   /** P(word | contexts), each order smoothed towards the shorter one. {@code word}: upper case, functions end in "(". */
   double probability(String[] contexts, String word) {
      double p = UNSEEN;
      for (String context : contexts) {
         var row = rows.get(context);
         if (row != null) p = (row.getOrDefault(word, 0) + SMOOTHING * p) / (row.get("*") + SMOOTHING);
      }
      return p;
   }

   /** Every word the pack stores, for the privacy check. */
   Set<String> words() {
      var result = new HashSet<String>();
      rows.forEach((context, row) -> {
         if (!context.isEmpty()) result.addAll(List.of(context.split(" ")));
         row.keySet().forEach(word -> { if (!word.equals("*")) result.add(word); });
      });
      result.remove("^");
      result.remove("?");
      return result;
   }
}
