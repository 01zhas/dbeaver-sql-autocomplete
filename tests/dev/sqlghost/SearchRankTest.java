package dev.sqlghost;

/** #35: picker filter by name, identifier fragments and cached descriptions. */
public class SearchRankTest {
   public static void main(String[] args) {
      check(CompletionChoices.searchRank("customer_id", "customer_id", "") == 0, "exact");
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
