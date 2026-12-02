package dev.sqlghost;

import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.rules.EndOfLineRule;
import org.eclipse.jface.text.rules.FastPartitioner;
import org.eclipse.jface.text.rules.IPredicateRule;
import org.eclipse.jface.text.rules.MultiLineRule;
import org.eclipse.jface.text.rules.RuleBasedPartitionScanner;
import org.eclipse.jface.text.rules.Token;

/** Tests the production dollar rule with JFace's real incremental partitioner. */
public class PostgresPartitionsTest {
   private static final class Scanner extends RuleBasedPartitionScanner {
      Scanner() {
         var quoted = new Token("quoted");
         var comment = new Token("comment");
         setPredicateRules(new IPredicateRule[]{
            new PostgresPartitionScanner.DollarRule(() -> {
               try {
                  if (fOffset <= 1) return false;
                  char c = fDocument.getChar(fOffset - 2);
                  return Character.isLetterOrDigit(c) || c == '_' || c == '$';
               } catch (Exception e) { throw new AssertionError(e); }
            }),
            new MultiLineRule("'", "'", quoted),
            new MultiLineRule("\"", "\"", quoted),
            new MultiLineRule("/*", "*/", comment),
            new EndOfLineRule("--", comment)
         });
      }
      @Override public void setPartialRange(IDocument doc, int offset, int length, String type, int start) {
         if (PostgresPartitionScanner.DOLLAR.equals(type) && start >= 0 && start < offset) {
            length += offset - start; offset = start; type = null; start = -1;
         }
         super.setPartialRange(doc, offset, length, type, start);
      }
   }
   private static void check(String sql, boolean expected) throws Exception {
      var document = new Document(sql);
      var partitioner = new FastPartitioner(new Scanner(), new String[]{PostgresPartitionScanner.DOLLAR, "quoted", "comment"});
      document.setDocumentPartitioner(partitioner);
      partitioner.connect(document);
      verify(partitioner, document.getLength() - 2, expected, sql);
      document.replace(0, 0, "-- prefix\n");
      verify(partitioner, document.getLength() - 2, expected, "edit before tag: " + sql);
      document.replace(0, 10, "");
      verify(partitioner, document.getLength() - 2, expected, "undo: " + sql);
      partitioner.disconnect();
   }
   private static void verify(FastPartitioner partitioner, int offset, boolean expected, String sql) {
      boolean actual = PostgresPartitionScanner.DOLLAR.equals(partitioner.getPartition(offset).getType());
      if (actual != expected) throw new AssertionError("Dollar state: " + sql + " expected " + expected);
   }
   public static void main(String[] args) throws Exception {
      check("SELECT $$" + "x".repeat(5000) + "\n\nSEL", true);
      check("SELECT $Tag$" + "x".repeat(5000) + "$tag$\n\nSEL", true);
      check("SELECT $Tag$ $tag$ '$$' /* $$ */ -- $$\n\nSEL", true);
      check("SELECT $tag$" + "x".repeat(5000) + "$tag$\n\nSEL", false);
      check("SELECT $$$$\n\nSEL", false);
      check("SELECT '$tag$'\n\nSEL", false);
      check("SELECT \"$tag$\"\n\nSEL", false);
      check("SELECT 1 -- $tag$\n\nSEL", false);
      check("SELECT 1 /* $tag$ */\n\nSEL", false);
      check("SELECT thing$tag$\n\nSEL", false);
      check("SELECT $1$\n\nSEL", false);
      for (int size : new int[]{100_000, 1_000_000}) {
         check("SELECT $tag$" + "x".repeat(size) + "\n\nSEL", true);
         check(("SELECT 1;\n".repeat(size / 10)) + "\nSEL", false);
      }
      var document = new Document("SELECT $tag$" + "x".repeat(5000) + "\n\nSEL");
      var partitioner = new FastPartitioner(new Scanner(), new String[]{PostgresPartitionScanner.DOLLAR, "quoted", "comment"});
      document.setDocumentPartitioner(partitioner);
      partitioner.connect(document);
      verify(partitioner, document.getLength() - 2, true, "unclosed tag");
      int end = document.getLength() - 5;
      document.replace(end, 0, "$tag$");
      verify(partitioner, document.getLength() - 2, false, "close tag");
      document.replace(end, 5, "");
      verify(partitioner, document.getLength() - 2, true, "undo close tag");
      document.replace(end, 0, "$tag$");
      verify(partitioner, document.getLength() - 2, false, "redo close tag");
      partitioner.disconnect();
      System.out.println("PostgreSQL dollar partition cases passed");
   }
}
