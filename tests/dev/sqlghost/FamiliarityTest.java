package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.eclipse.jface.text.Document;

public class FamiliarityTest {
   public static void main(String[] args) {
      var names = new ArrayList<String>();
      for (int i = 0; i < 120; i++) names.add("QX_WVU_%03d".formatted(i));
      var document = new Document("select * from APPGWX.qx_wvu_060 r;\n-- QX_WVU_MISSING\nfrom APPGWX.QX_W");
      var familiar = Familiarity.of(document, document.getLength(), Set.of());

      var plain = CompletionChoices.familiarSuffixes(names, "QX_W", null, 96, Familiarity.NONE);
      check(plain.indexOf("VU_060") == 60, plain);
      var ranked = CompletionChoices.familiarSuffixes(names, "QX_W", null, 8, familiar);
      check(ranked.getFirst().equals("VU_060") && ranked.size() == 8, ranked);
      // Document text never adds a name, and the learned continuation stays ahead.
      check(!ranked.contains("VU_MISSING"), ranked);
      check(CompletionChoices.familiarSuffixes(names, "QX_W", "VU_001", 8, familiar).subList(0, 2).equals(List.of("VU_001", "VU_060")), "exact");

      var history = new SqlHistory();
      history.remember("one", "SELECT payload_body FROM APPGWX.QX_WVU_100");
      var executed = new Familiarity(familiar.document(), history.usedWords("one"));
      check(CompletionChoices.familiarSuffixes(names, "QX_W", null, 2, executed).equals(List.of("VU_060", "VU_100")), "document, then executed");
      check(history.usedWords("other").isEmpty(), "connection scope");
      history.clear("one");
      check(history.usedWords("one").isEmpty(), "cleared history");
      history.remember("one", "SELECT remembered_name");
      check(!history.usedWords("one").isEmpty(), "read once");
      for (int i = 0; i < SqlHistory.MAX_ENTRIES; i++) history.remember("two", "SELECT col_" + i);
      history.clear("one");
      check(history.usedWords("one").isEmpty(), "cleared after its rows were displaced");

      var used = new Familiarity(Set.of("x_pay_total"), Set.of());
      var matches = List.of("x_pay", "x_pay_total");
      check(CompletionChoices.columnFragments(matches, "pay", null, null, 8, used).getFirst().suffix().equals("x_pay_total"), "column fragments");
      check(CompletionChoices.relationFragments(matches, "pay", null, 8, used).getFirst().suffix().equals("x_pay_total"), "relation fragments");
      check(used.rank("\"X_PAY_TOTAL\"") == 0 && used.rank("x_pay") == 2, "quoted spelling");

      // Bounded: a name far above the caret is not read.
      var large = new Document("qx_far " + " ".repeat(Familiarity.BEFORE) + "qx_near ");
      var bounded = Familiarity.of(large, large.getLength(), Set.of());
      check(bounded.rank("qx_near") == 0 && bounded.rank("qx_far") == 2, bounded);
      var full = new Document("select some_column_name from some_table_name;\n".repeat(20_000));
      long start = System.nanoTime();
      for (int i = 0; i < 100; i++) Familiarity.of(full, full.getLength(), Set.of());
      System.out.println("Familiarity ranking passed; 64 KiB scan avg ms " + (System.nanoTime() - start) / 100 / 1e6);
   }

   private static void check(boolean ok, Object detail) {
      if (!ok) throw new AssertionError(detail);
   }
}
