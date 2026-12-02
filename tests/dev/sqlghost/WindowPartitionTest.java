package dev.sqlghost;

import org.eclipse.jface.text.TypedRegion;
import org.jkiss.dbeaver.model.sql.parser.SQLParserPartitions;

public class WindowPartitionTest {
   public static void main(String[] args) {
      String[] protectedTypes = { SQLParserPartitions.CONTENT_TYPE_SQL_STRING, SQLParserPartitions.CONTENT_TYPE_SQL_QUOTED,
         SQLParserPartitions.CONTENT_TYPE_SQL_COMMENT, SQLParserPartitions.CONTENT_TYPE_SQL_MULTILINE_COMMENT };
      for (String type : protectedTypes) {
         String inside = "abc\n\nSEL";
         var crossing = new TypedRegion(2, 100, type);
         if (WindowPartition.protect(inside, inside.length(), 10, crossing) != null)
            throw new AssertionError("Must abstain while caret is in a cropped " + type);
         String after = "abc\n\ndef'\n\nSEL";
         var ended = new TypedRegion(2, 17, type); // Ends after the apostrophe in this window.
         var safe = WindowPartition.protect(after, after.length(), 10, ended);
         if (safe == null || safe.safeAfter() != 9 || !safe.text().substring(0, 9).equals("x".repeat(9)))
            throw new AssertionError("Incorrect protected prefix for " + type + ": " + safe);
         var bounds = SqlCompletionContext.activeStatement(safe.text(), after.length());
         if (bounds.start() != 11 || bounds.start() < safe.safeAfter()) throw new AssertionError("Actual blank boundary missing: " + bounds);
         if (!after.equals("abc\n\ndef'\n\nSEL")) throw new AssertionError("Source changed");
      }
      if (WindowPartition.protect("SEL", 3, 20, new TypedRegion(0, 50, "unknown-dialect-token")) != null)
         throw new AssertionError("Unknown partition type must fail safely");
      if (WindowPartition.protect("SEL", 3, 20, new TypedRegion(0, 50,
            org.eclipse.jface.text.IDocument.DEFAULT_CONTENT_TYPE)) == null)
         throw new AssertionError("Known default partition should remain eligible");
      System.out.println("Cropped SQL partition safety passed");
   }
}
