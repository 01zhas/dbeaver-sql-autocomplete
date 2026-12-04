package dev.sqlghost;

public class MultilineGhostAcceptanceTest {
   public static void main(String[] args) {
      String left = "SELECT id";
      String suffix = "\n    FROM orders";
      String first = GhostKeyAcceptance.nextTokenFragment(left, suffix);
      if (!first.equals("\n    FROM")) throw new AssertionError(first);
      String second = GhostKeyAcceptance.nextTokenFragment(left + first, suffix.substring(first.length()));
      if (!(first + second).equals(suffix)) throw new AssertionError(second);
   }
}
