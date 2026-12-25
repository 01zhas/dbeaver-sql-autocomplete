package dev.sqlghost;

import java.util.List;
import java.util.Map;
import java.util.Set;
import dev.sqlghost.Recommendation.*;

/** #152: each source of dropdown rows exports typed, scoped candidates and picks no winner. */
public final class IdentifierProviderTest {
   public static void main(String[] args) {
      var familiar = new Familiarity(Set.of("order_total"), Set.of("order_date"));
      var column = at("select order_| from shop.orders", familiar, false);
      var names = IdentifierProvider.names(List.of("order_date", "order_total", "order_id", "net_order_"), List.of(), List.of(),
         IdentifierProvider.Arguments.NONE, true).provide(column);
      check(names.pending(), "pending");
      var total = one(names.candidates(), "total");
      check(total.type() == Type.COLUMN && total.replaced() == 0 && total.scope().equals(".shop.orders"), "column " + total);
      check(total.sources().equals(Set.of(Source.METADATA)) && total.verification() == Verification.VERIFIED
         && total.freshness() == Freshness.CURRENT, "evidence " + total);
      check(total.signals().documentUse() == 1 && one(names.candidates(), "date").signals().executionHistory() == 1
         && total.signals().editUtility() == 5, "signals " + total.signals());
      var fragment = one(names.candidates(), "net_order_");
      check(fragment.replaced() == 6 && fragment.signals().lexicalMatch() < total.signals().lexicalMatch(), "fragment " + fragment);

      // Columns saved by an earlier session are offered, marked saved, until the live list comes; live names are not repeated.
      var savedColumns = IdentifierProvider.names(List.of("order_id"), List.of(), List.of("order_id", "order_note", "other"),
         IdentifierProvider.Arguments.NONE, true).provide(column).candidates();
      var note = one(savedColumns, "note");
      check(note.type() == Type.COLUMN && note.freshness() == Freshness.SAVED && note.verification() == Verification.UNKNOWN
         && note.sources().equals(Set.of(Source.SAVED_METADATA)), "saved column " + note);
      check(savedColumns.size() == 2, "saved column filters " + savedColumns); // live id, saved note; other does not match, id is not repeated

      var table = at("select * from ord|", familiar, false);
      var tables = IdentifierProvider.names(List.of("orders"), List.of("big_orders"), List.of("orders", "orders_old"),
         IdentifierProvider.Arguments.NONE, false).provide(table).candidates();
      check(one(tables, "ers").type() == Type.TABLE && one(tables, "big_orders").replaced() == 3, "tables " + tables);
      var saved = one(tables, "orders_old");
      check(saved.freshness() == Freshness.SAVED && saved.verification() == Verification.UNKNOWN
         && saved.sources().equals(Set.of(Source.SAVED_METADATA)) && tables.size() == 3, "saved " + tables);
      var schema = one(IdentifierProvider.schemas(List.of("ordering"), false).provide(table).candidates(), "ordering.");
      check(schema.type() == Type.SCHEMA && schema.replaced() == 3, "schema " + schema);

      var where = at("select * from orders o where |", familiar, true);
      var alias = one(IdentifierProvider.aliases(List.of("o"), null, List.of()).provide(where).candidates(), "o.");
      check(alias.type() == Type.ALIAS && alias.sources().equals(Set.of(Source.DOCUMENT)), "alias " + alias);
      var join = IdentifierProvider.joins(List.of("F:a.id = b.a_id\tfk_a", "S:a.name = b.name"), null, false)
         .provide(where).candidates();
      check(join.size() == 2 && one(join, "a.id = b.a_id").sources().equals(Set.of(Source.FOREIGN_KEY))
         && one(join, "a.name = b.name").verification() == Verification.UNKNOWN, "joins " + join);

      var start = at("sel|", familiar, false);
      var keyword = one(IdentifierProvider.syntax(List.of(), List.of(), Map.of("SELECT", 3)).provide(start).candidates(), "ect");
      check(keyword.type() == Type.KEYWORD && keyword.signals().executionHistory() == 1
         && keyword.verification() == Verification.SYNTACTIC, "keyword " + keyword);
      check(IdentifierProvider.snippets().provide(at("select ca| from t", familiar, false)).candidates().isEmpty(), "snippet auto");
      var snippets = IdentifierProvider.snippets().provide(at("select ca| from t", familiar, true)).candidates();
      check(!snippets.isEmpty() && snippets.stream().allMatch(row -> row.type() == Type.SNIPPET && row.replaced() == 2),
         "snippet explicit " + snippets);
      // #195: templates that wrap SUM carry no preference of their own, so the plain function ranks first.
      var sums = IdentifierProvider.snippets().provide(at("select su| from t", familiar, true)).candidates();
      check(!sums.isEmpty() && sums.stream().allMatch(row -> row.signals().modelConfidence() == 0), "SUM templates " + sums);
      // #123: "cas" fits CASE and CAST; CASE stays the first of them after ranking.
      var caret = at("select cas| from t", familiar, true);
      var ranked = SharedRanker.rank(caret, Map.of("snippets", IdentifierProvider.snippets().provide(caret))).ranked();
      check(ranked.getFirst().insertion().startsWith("CASE ") || ranked.getFirst().insertion().startsWith("case "),
         "CASE before CAST " + ranked.stream().map(Recommendation::insertion).toList());
      cold(familiar);
      System.out.println("IdentifierProviderTest passed");
   }

   /** #156: what grammar and the statement itself settle with no history. */
   private static void cold(Familiarity familiar) {
      offers("select hive from apiary.frames where hive = 1 |", "group by", familiar);
      offers("select hive, count(*) from apiary.frames group by hive |", "order by", familiar);
      offers("select hive |", "from", familiar);
      offers("select count(|", "*", familiar);
      offers("select rank() |", "over (", familiar);
      offers("select rank() over (|", "partition by", familiar);
      offers("select rank() over (partition by hive |", "order by", familiar);
      offers("select 1 from apiary.frames fr order by fr|", ".", familiar);
      offers("select 1 from apiary.frames fr join apiary.hives hv on 1 = 1 group by |", "hv.", familiar);
      offers("with ripe as (select 1 from apiary.frames) select 1 from ri|", "pe", familiar);
      offers("select max(w) as heaviest from apiary.frames fr join apiary.hives hv on 1 = 1 order by hea|", "viest", familiar);
      check(rows("with ripe as (select 1 from ri|", familiar).stream().noneMatch(row -> row.insertion().equals("pe")), "own CTE");
      check(rows("select hive from apiary.frames where |", familiar).stream().noneMatch(row -> row.insertion().equals("group by")),
         "no clause where an operand is due");
   }

   private static List<Recommendation> rows(String marked, Familiarity familiar) {
      var context = at(marked, familiar, true);
      var result = new java.util.ArrayList<Recommendation>();
      result.addAll(IdentifierProvider.names(List.of(), List.of(), List.of(), IdentifierProvider.Arguments.NONE, false)
         .provide(context).candidates());
      result.addAll(IdentifierProvider.aliases(context.analysis().visibleAliases(), null, List.of()).provide(context).candidates());
      result.addAll(IdentifierProvider.syntax(List.of(), List.of(), Map.of()).provide(context).candidates());
      return result;
   }

   private static void offers(String marked, String insertion, Familiarity familiar) {
      var rows = rows(marked, familiar);
      check(rows.stream().anyMatch(row -> row.insertion().equalsIgnoreCase(insertion)),
         marked + " lacks " + insertion + ": " + rows.stream().map(Recommendation::insertion).toList());
   }

   private static Context at(String marked, Familiarity familiar, boolean explicit) {
      int cursor = marked.indexOf('|');
      String sql = marked.replace("|", "");
      var analysis = SqlCompletionContext.analyzeStatement(sql, cursor, true);
      int start = cursor;
      while (start > 0 && Character.isJavaIdentifierPart(sql.charAt(start - 1))) start--;
      return new Context(1, 1, "c", "postgresql", "", "public", sql, cursor, sql.substring(start, cursor), analysis, familiar,
         explicit, Long.MAX_VALUE);
   }

   private static Recommendation one(List<Recommendation> rows, String insertion) {
      var found = rows.stream().filter(row -> row.insertion().equals(insertion)).toList();
      check(found.size() == 1, "expected one " + insertion + " in " + rows.stream().map(Recommendation::insertion).toList());
      return found.getFirst();
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
