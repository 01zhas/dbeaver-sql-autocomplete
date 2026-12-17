package dev.sqlghost;

import java.util.List;

/** #35: picker filter by name, identifier fragments and cached descriptions. */
public class SearchRankTest {
   public static void main(String[] args) {
      check(CompletionChoices.searchRank("customer_id", "customer_id", "") == 0, "exact");
      // #54: fragment choices after the prefix ones: delimiter boundary, then contiguous; each replaces the fragment.
      var fragments = CompletionChoices.relationFragments(List.of("supplierinvoices", "fact_supplier_invoice_daily_snapshot",
         "invoice_events", "invoice", "billing", "invoice_archive_supplier"), "invoice", null, 96);
      check(fragments.stream().map(CompletionChoices.Choice::suffix).toList().equals(List.of("fact_supplier_invoice_daily_snapshot",
         "supplierinvoices")), "fragment order (prefix names excluded): " + fragments);
      check(fragments.stream().allMatch(choice -> choice.replace() == "invoice".length() && choice.column() != null && choice.column().table()),
         "fragments replace the typed fragment and carry table metadata");
      // #86: saved names not already shown live, as replacing rows labelled for checking; names needing quotes are quoted.
      var mysql = CompletionChoices.savedNames(List.of("Orders", "O`rders"), List.of(), "ord",
         new SqlCompletionContext.Name("sales", false), 8, "mysql");
      check(mysql.get(0).suffix().equals("`Orders`") && mysql.get(1).suffix().equals("`O``rders`")
         && mysql.get(0).column().relation().table().key().equals("Orders"), "saved MySQL spellings");
      var saved = CompletionChoices.savedNames(List.of("orders", "order_archive", "Order Notes", "Orders"), List.of("orders", "\"order_items\""),
         "ord", null, 8);
      check(saved.stream().map(CompletionChoices.Choice::suffix).toList().equals(List.of("order_archive", "\"Order Notes\"")),
         "saved rows: " + saved);
      check(saved.stream().allMatch(choice -> CompletionChoices.saved(choice) && choice.replace() == 3 && choice.column().table()),
         "saved rows replace the typed text, carry the relation and are marked");
      check(saved.get(1).column().relation().table().quoted() && saved.get(1).column().relation().table().key().equals("Order Notes"),
         "a quoted saved name keeps its case");
      check(CompletionChoices.savedNames(List.of("orders"), List.of(), "\"ord", null, 8).isEmpty(), "quoted typing abstains");
      check(!CompletionChoices.saved(new CompletionChoices.Choice("orders", "orders  ·  Table", null, true)), "a live row is not saved");
      check(CompletionChoices.searchRank("cust", "customer_id", "") == 1, "prefix");
      check(CompletionChoices.searchRank("cust id", "customer_id", "") == 2, "fragments");
      check(CompletionChoices.searchRank("id cust", "customer_id", "") == 2, "fragments in any order");
      check(CompletionChoices.searchRank("cust id", "CustomerId", "") == 2, "camelCase fragments");
      check(CompletionChoices.searchRank("line 2", "address_line2", "") == 2, "digit fragment");
      check(CompletionChoices.searchRank("omer", "customer_id", "") == 3, "inside the name");
      check(CompletionChoices.searchRank("время оплаты", "paid_at", "paid_at  ·  timestamp Column: main.payments.paid_at\nDescription: Время оплаты заказа") == 4,
         "description words");
      check(CompletionChoices.searchRank("время оплаты", "paid_at", "paid_at  ·  timestamp") == -1, "missing remarks: no description match");
      check(CompletionChoices.searchRank("paid", "paid_at", "") == 1, "missing remarks still match names");
      check(CompletionChoices.searchRank("время доставки", "paid_at", "Description: Время оплаты") == -1, "every word must match");
      check(CompletionChoices.searchRank("cust id", "amount", "") == -1, "no match");
      // An exact prefix ranks above a description-only match.
      check(CompletionChoices.searchRank("paid", "paid_at", "") < CompletionChoices.searchRank("paid", "amount", "Description: paid amount"),
         "prefix before description");
      check(CompletionChoices.searchRank("  ", "x", "") == 0, "blank query keeps everything");
      System.out.println("Picker search ranking passed");
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }
}
