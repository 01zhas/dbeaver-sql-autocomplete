package dev.sqlghost;

import org.eclipse.jface.text.ITypedRegion;
import org.eclipse.jface.text.IDocument;
import org.jkiss.dbeaver.model.sql.parser.SQLParserPartitions;

/** Applies DBeaver's incrementally maintained SQL partitions to a cropped editor window. */
final class WindowPartition {
   record Protected(String text, int safeAfter) {}

   static Protected protect(String window, int cursor, int windowStart, ITypedRegion region) {
      if (region == null || !recognizedType(region.getType())) return null;
      if (region.getOffset() >= windowStart || !protectedType(region.getType())) return new Protected(window, 0);
      long end = (long) region.getOffset() + region.getLength();
      int clippedEnd = (int) Math.min(window.length(), Math.max(0L, end - windowStart));
      // The token started outside the snapshot; its internal blank lines must not be interpreted.
      if (cursor <= clippedEnd) return null;
      char[] chars = window.toCharArray();
      java.util.Arrays.fill(chars, 0, clippedEnd, 'x');
      return new Protected(new String(chars), clippedEnd);
   }

   static boolean recognizedType(String type) {
      return IDocument.DEFAULT_CONTENT_TYPE.equals(type) || protectedType(type);
   }

   private static boolean protectedType(String type) {
      return SQLParserPartitions.CONTENT_TYPE_SQL_STRING.equals(type)
         || PostgresPartitionScanner.DOLLAR.equals(type)
         || SQLParserPartitions.CONTENT_TYPE_SQL_QUOTED.equals(type)
         || SQLParserPartitions.CONTENT_TYPE_SQL_COMMENT.equals(type)
         || SQLParserPartitions.CONTENT_TYPE_SQL_MULTILINE_COMMENT.equals(type);
   }

   private WindowPartition() {}
}
