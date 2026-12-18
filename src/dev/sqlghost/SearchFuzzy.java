package dev.sqlghost;

/**
 * Case-insensitive subsequence matcher with a score: higher is better, -1 means no match. Rewards a prefix, word and
 * camelCase starts and consecutive characters; mildly penalises gaps and long texts. Allocation-free on the hot path.
 */
public final class SearchFuzzy {
   private SearchFuzzy() {}

   public static int score(String query, String text) {
      int n = query.length(), m = text.length();
      if (n == 0) return 0;
      if (n > m) return -1;
      // Greedy forward scan finds whether it matches; then prefer an exact substring, which is almost always what is meant.
      int sub = indexOfIgnoreCase(text, query);
      if (sub >= 0) {
         int s = 1000 + n * 10 - Math.min(m, 200);
         if (sub == 0) s += 400;
         else if (isBoundary(text, sub)) s += 250;
         if (m == n) s += 200;
         return s;
      }
      int score = 0, qi = 0, prev = -2;
      for (int i = 0; i < m && qi < n; i++) {
         char c = text.charAt(i);
         if (Character.toLowerCase(c) != Character.toLowerCase(query.charAt(qi))) continue;
         int bonus = 10;
         if (i == 0) bonus += 40;
         else if (isBoundary(text, i)) bonus += 30;
         if (i == prev + 1) bonus += 25;
         else if (prev >= 0) bonus -= Math.min(i - prev - 1, 9);
         score += bonus;
         prev = i;
         qi++;
      }
      if (qi < n) return -1;
      return Math.max(1, score - Math.min(m, 100) / 4);
   }

   /** Exact (case-insensitive) substring only, for secondary text such as container paths: -1 or a score. */
   public static int substring(String query, String text) {
      int i = query.isEmpty() ? 0 : indexOfIgnoreCase(text, query);
      return i < 0 ? -1 : 100 + query.length() - Math.min(i, 50);
   }

   private static int indexOfIgnoreCase(String text, String q) {
      int n = q.length(), last = text.length() - n;
      for (int i = 0; i <= last; i++) if (text.regionMatches(true, i, q, 0, n)) return i;
      return -1;
   }

   private static boolean isBoundary(String t, int i) {
      if (i == 0) return true;
      char p = t.charAt(i - 1), c = t.charAt(i);
      return !Character.isLetterOrDigit(p) || (Character.isLowerCase(p) && Character.isUpperCase(c))
            || (Character.isLetter(p) != Character.isLetter(c));
   }
}
