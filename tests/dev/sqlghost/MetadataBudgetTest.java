package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** #85 (ADR-001): the metadata request budget under a simulated clock, including a 5 s server and a typing user. */
public class MetadataBudgetTest {
   private static final List<String> failures = new ArrayList<>();

   private static void check(boolean condition, String message) {
      if (!condition) failures.add(message);
   }

   public static void main(String[] args) throws Exception {
      AtomicLong now = new AtomicLong(1_000_000);
      var budget = new MetadataBudget(now::get, backoff -> backoff);
      check(budget.acquire("a", true, false) == null && budget.lastDenial() == MetadataBudget.Denial.INACTIVE,
         "an inactive datasource got a request");

      for (int i = 0; i < MetadataBudget.AUTOMATIC_PER_MINUTE; i++) {
         var permit = budget.acquire("a", true, true);
         check(permit != null, "automatic request " + (i + 1) + " denied: " + budget.lastDenial());
         if (permit != null) budget.finish(permit, true);
         now.addAndGet(1_000);
      }
      check(budget.acquire("a", true, true) == null && budget.lastDenial() == MetadataBudget.Denial.RATE, "13th automatic request in a minute");
      var manual = budget.acquire("a", false, true);
      check(manual != null, "manual retry must have its own allowance");
      budget.finish(manual, true);
      budget.finish(budget.acquire("a", false, true), true);
      check(budget.acquire("a", false, true) == null && budget.lastDenial() == MetadataBudget.Denial.RATE, "third manual retry in a minute");
      now.addAndGet(MetadataBudget.MINUTE);
      var later = budget.acquire("a", true, true);
      check(later != null, "the rolling window did not free up");
      check(budget.acquire("a", false, true) == null && budget.lastDenial() == MetadataBudget.Denial.IN_FLIGHT, "two requests in flight on one datasource");
      var b = budget.acquire("b", true, true);
      var c = budget.acquire("c", true, true);
      check(b != null && c != null, "other datasources must proceed");
      check(budget.acquire("d", true, true) == null && budget.lastDenial() == MetadataBudget.Denial.GLOBAL_IN_FLIGHT, "four requests in flight");
      budget.finish(b, true);
      budget.finish(c, true);
      budget.finish(later, true);
      budget.finish(later, true); // twice: must not free a second slot

      // Backoff after failures: 10 s, doubling, capped at 300 s; manual retries still allowed; success resets.
      long[] expected = {10_000, 20_000, 40_000, 80_000, 160_000, 300_000, 300_000};
      for (long wait : expected) {
         now.addAndGet(MetadataBudget.MINUTE);
         var permit = budget.acquire("e", true, true);
         check(permit != null, "request after backoff denied: " + budget.lastDenial());
         budget.finish(permit, false);
         now.addAndGet(wait - 1);
         check(budget.acquire("e", true, true) == null && budget.lastDenial() == MetadataBudget.Denial.BACKOFF, "backoff shorter than " + wait);
         now.addAndGet(1);
      }
      var retry = budget.acquire("e", false, true);
      check(retry != null, "a manual retry must not wait for the backoff");
      budget.finish(retry, true);
      now.addAndGet(1);
      var reset = budget.acquire("e", true, true);
      check(reset != null, "a success did not reset the backoff");
      budget.finish(reset, true);

      // Payload: per name, per request and per minute.
      now.addAndGet(MetadataBudget.MINUTE);
      var big = budget.acquire("f", true, true);
      check(!budget.account(big, "x".repeat(MetadataBudget.MAX_NAME_BYTES + 1)), "an over-long name was accepted");
      int accepted = 0;
      while (budget.account(big, "y".repeat(400))) accepted++;
      check(accepted == MetadataBudget.MAX_REQUEST_BYTES / 400, "request payload cap: " + accepted);
      budget.finish(big, true);
      check(!budget.account(big, "z"), "a finished permit accepted names");
      for (int i = 0; i < 10; i++) {
         now.addAndGet(1_000);
         var permit = budget.acquire("f", true, true);
         if (permit == null) break;
         while (budget.account(permit, "y".repeat(400))) { }
         budget.finish(permit, true);
      }
      check(budget.acquire("f", true, true) == null && budget.lastDenial() == MetadataBudget.Denial.PAYLOAD, "minute payload cap not enforced");

      slowServer();
      bounds();
      if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
      System.out.println("Metadata request budget passed");
   }

   /** A user typing every 300 ms for 20 minutes against a server that times out after 5 s. */
   private static void slowServer() {
      AtomicLong now = new AtomicLong(0);
      var budget = new MetadataBudget(now::get, backoff -> backoff);
      List<Long> sent = new ArrayList<>();
      AtomicInteger maxInFlight = new AtomicInteger();
      MetadataBudget.Permit running = null;
      long runningUntil = 0;
      for (long t = 0; t < 20 * MetadataBudget.MINUTE; t += 300) {
         now.set(t);
         if (running != null && t >= runningUntil) {
            budget.finish(running, false);
            running = null;
         }
         var permit = budget.acquire("slow", true, true);
         if (permit != null) {
            check(running == null, "second request while one is in flight");
            sent.add(t);
            running = permit;
            runningUntil = t + 5_000;
            maxInFlight.set(1);
         }
      }
      int worst = 0;
      for (int i = 0; i < sent.size(); i++) {
         int j = i;
         while (j < sent.size() && sent.get(j) - sent.get(i) < MetadataBudget.MINUTE) j++;
         worst = Math.max(worst, j - i);
      }
      check(worst <= MetadataBudget.AUTOMATIC_PER_MINUTE, "requests in a rolling minute: " + worst);
      check(sent.size() <= 20 * 6, "failing server was not backed off: " + sent.size() + " requests in 20 minutes");
      System.out.println("  slow server: " + sent.size() + " requests in 20 minutes, at most " + worst + " per rolling minute, 1 in flight");
   }

   private static void bounds() throws Exception {
      List<String> calls = new ArrayList<>();
      var statement = (java.sql.Statement) java.lang.reflect.Proxy.newProxyInstance(MetadataBudgetTest.class.getClassLoader(),
         new Class<?>[] {java.sql.Statement.class}, (proxy, method, arguments) -> {
            calls.add(method.getName() + "=" + arguments[0]);
            return null;
         });
      MetadataBudget.bound(statement);
      check(calls.contains("setQueryTimeout=2") && calls.contains("setMaxRows=97"), "statement bounds: " + calls);
   }
}
