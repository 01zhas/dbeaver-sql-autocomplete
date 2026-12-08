package dev.sqlghost;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import dev.sqlghost.Recommendation.*;

/** #152: one order for both surfaces, whatever the provider order; unsafe edits never win; ghost text may abstain. */
public final class SharedRankerTest {
   private static final String SQL = "select * from orders where a";

   public static void main(String[] args) {
      var context = context(SQL, SQL.length(), "a");
      var column = candidate("mount", 0, Type.COLUMN, Verification.VERIFIED, Freshness.CURRENT,
         new Signals(1, 1, 0, 0, 0, 0, 0, 5));
      var weak = candidate("ge > 10 and b = 2", 0, Type.SEQUENCE, Verification.SYNTACTIC, Freshness.SAVED,
         new Signals(1, 1, 1, 1, 1, 1, .2, 60));
      var strong = candidate("mount > 10", 0, Type.SEQUENCE, Verification.SYNTACTIC, Freshness.SAVED,
         new Signals(1, 1, .8, .8, .8, .8, .95, 10));

      // Provider order does not matter.
      var forward = rank(context, column, weak, strong);
      var backward = rank(context, strong, weak, column);
      check(forward.ranked().equals(backward.ranked()), "order changed the ranking: " + forward + " / " + backward);

      // Competition both ways: verified identifier beats a weak pattern, a confident pattern beats the identifier.
      check(rank(context, weak, column).ranked().getFirst().equals(column), "weak pattern won");
      check(rank(context, column, strong).ranked().getFirst().equals(strong), "confident pattern lost");
      check(SurfaceSelector.inline(forward, context).orElseThrow().equals(strong), "ghost");
      check(SurfaceSelector.dropdown(forward, context, 2).equals(forward.ranked().subList(0, 2)), "list order");
      // Length alone earns nothing past the cap.
      check(SharedRanker.score(shaped(8)) == SharedRanker.score(shaped(500)), "length rewarded");

      // Unsafe learned edits are dropped even with perfect evidence.
      var perfect = new Signals(1, 1, 1, 1, 1, 1, 1, 40);
      for (var unsafe : List.of(
            candidate("ge = 1; drop table orders", 0, Type.SEQUENCE, Verification.VERIFIED, Freshness.CURRENT, perfect),
            candidate("ge = NUMBER", 0, Type.SEQUENCE, Verification.VERIFIED, Freshness.CURRENT, perfect),
            candidate("select 1", 12, Type.SEQUENCE, Verification.VERIFIED, Freshness.CURRENT, perfect)))
         check(rank(context, unsafe, column).ranked().equals(List.of(column)), "unsafe edit kept: " + unsafe.insertion());
      var middle = context("select * from orders where a order by id", SQL.length(), "a");
      var repeats = candidate("ge > 1 order by age", 0, Type.SEQUENCE, Verification.VERIFIED, Freshness.CURRENT, perfect);
      check(rank(middle, repeats, column).ranked().equals(List.of(column)), "repeated clause kept");

      // Abstention: two close rivals, unproven evidence, a replacing edit, a saved name, an old revision.
      var rival = candidate("ddress", 0, Type.COLUMN, Verification.VERIFIED, Freshness.CURRENT, new Signals(1, 1, 0, 0, 0, 0, 0, 6));
      var tie = rank(context, column, rival);
      check(SurfaceSelector.inline(tie, context).isEmpty(), "ghost on a tie");
      check(SurfaceSelector.dropdown(tie, context, 8).size() == 2, "list keeps both");
      check(SurfaceSelector.inline(rank(context, column), context).isPresent(), "sole verified name");
      var unproven = candidate("ge", 0, Type.SEQUENCE, Verification.UNKNOWN, Freshness.SAVED, new Signals(1, 1, 1, 1, 1, 1, .3, 2));
      check(SurfaceSelector.inline(rank(context, unproven), context).isEmpty(), "ghost on unknown evidence");
      var replacing = candidate("o.amount", 1, Type.COLUMN, Verification.VERIFIED, Freshness.CURRENT, perfect);
      var saved = candidate("rchive", 0, Type.TABLE, Verification.VERIFIED, Freshness.SAVED, perfect);
      var listOnly = rank(context, replacing, saved);
      check(SurfaceSelector.inline(listOnly, context).isEmpty() && SurfaceSelector.dropdown(listOnly, context, 8).size() == 2,
         "list-only rows: " + listOnly);
      var later = new Context(2, 1, "c", "postgresql", null, "public", SQL, SQL.length(), "a", null, Familiarity.NONE, false, 0);
      check(SurfaceSelector.inline(forward, later).isEmpty() && SurfaceSelector.dropdown(forward, later, 8).isEmpty(), "stale shown");
      var pending = SharedRanker.rank(context, Map.of("metadata", new Batch(List.of(), true)));
      check(pending.pendingProviders().equals(Set.of("metadata")), "pending");
      // #152 G: before any execution a PostgreSQL or StarRocks keyword follows the dialect prior; other dialects have none.
      var as = candidate("AS", 0, Type.KEYWORD, Verification.SYNTACTIC, Freshness.CURRENT, new Signals(0, .5, 0, 0, 0, 0, 0, 2));
      var by = candidate("BY", 0, Type.KEYWORD, Verification.SYNTACTIC, Freshness.CURRENT, new Signals(0, .5, 0, 0, 0, 0, 0, 2));
      String grouped = "select a from t group ";
      for (String dialect : List.of("postgresql", "starrocks", "mysql", "sqlite")) {
         var first = rank(new Context(1, 1, "c", dialect, null, "public", grouped, grouped.length(), "", null, Familiarity.NONE,
            false, 0), as, by).ranked().getFirst();
         check(first.equals(dialect.equals("mysql") || dialect.equals("sqlite") ? as : by), dialect + " first " + first.insertion());
      }
      // A pack holds keywords, function names, punctuation and the two placeholders: never a corpus name or literal.
      for (String dialect : List.of("postgresql", "starrocks"))
         for (String word : DialectPrior.of(dialect).words())
            check(word.equals("i") || word.matches("[A-Z0-9_]+\\(?|[^\\p{L}\\p{N}]{1,2}"), "pack word " + word);
      System.out.println("SharedRankerTest passed");
   }

   private static Recommendation shaped(int utility) {
      return candidate("x", 0, Type.SEQUENCE, Verification.SYNTACTIC, Freshness.CURRENT, new Signals(1, 1, 0, 0, 0, 0, 0, utility));
   }

   private static Context context(String sql, int cursor, String prefix) {
      return new Context(1, 1, "c", "postgresql", null, "public", sql, cursor, prefix, null, Familiarity.NONE, false, 0);
   }

   private static Recommendation candidate(String insertion, int replaced, Type type, Verification verification, Freshness freshness,
         Signals signals) {
      return new Recommendation(Recommendation.identity(type, "", replaced, insertion), insertion, replaced, type, "",
         Set.of(Source.METADATA), verification, freshness, signals, null);
   }

   /** Each candidate from its own provider, in the order given. */
   private static Snapshot rank(Context context, Recommendation... candidates) {
      var batches = new LinkedHashMap<String, Batch>();
      for (var candidate : candidates) batches.put("p" + batches.size(), new Batch(List.of(candidate), false));
      return SharedRanker.rank(context, batches);
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
