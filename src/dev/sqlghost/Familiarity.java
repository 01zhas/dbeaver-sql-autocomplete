package dev.sqlghost;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;

/**
 * Names the analyst already works with: written near the caret in this document, or part of a successfully executed
 * statement or accepted name. Ranking evidence only: it reorders verified candidates and never adds one.
 */
record Familiarity(Set<String> document, Set<String> executed) {
   static final Familiarity NONE = new Familiarity(Set.of(), Set.of());
   /** Bounded scan around the caret, so the cost does not grow with the document. */
   static final int BEFORE = 64 * 1024, AFTER = 16 * 1024;
   private static final Pattern WORD = Pattern.compile("[\\p{L}_][\\p{L}\\p{M}\\p{N}_$]*");

   static Familiarity of(IDocument document, int cursor, Set<String> executed) {
      if (document == null) return new Familiarity(Set.of(), executed);
      int start = Math.max(0, Math.min(cursor, document.getLength()) - BEFORE);
      try {
         return new Familiarity(words(document.get(start, Math.min(document.getLength() - start, BEFORE + AFTER))), executed);
      } catch (BadLocationException changed) {
         return new Familiarity(Set.of(), executed);
      }
   }

   static Set<String> words(CharSequence text) {
      var words = new HashSet<String>();
      var matcher = WORD.matcher(text);
      while (matcher.find()) words.add(matcher.group().toLowerCase(Locale.ROOT));
      return words;
   }

   /** 0 written in this document, 1 executed or accepted before, 2 unfamiliar. */
   int rank(String name) {
      String key = name.replace("\"", "").toLowerCase(Locale.ROOT);
      return document.contains(key) ? 0 : executed.contains(key) ? 1 : 2;
   }
}
