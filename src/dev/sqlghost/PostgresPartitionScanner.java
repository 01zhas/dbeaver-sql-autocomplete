package dev.sqlghost;

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.rules.ICharacterScanner;
import org.eclipse.jface.text.rules.IPredicateRule;
import org.eclipse.jface.text.rules.IToken;
import org.eclipse.jface.text.rules.Token;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLPartitionScanner;
import org.jkiss.dbeaver.model.sql.parser.SQLRuleManager;

/** DBeaver's dialect rules plus recognition of unfinished PostgreSQL dollar strings. */
final class PostgresPartitionScanner extends SQLPartitionScanner {
   static final String DOLLAR = "dev.sqlghost.postgres.dollar";

   PostgresPartitionScanner(DBPDataSource source, SQLDialect dialect, SQLRuleManager rules) {
      super(source, dialect, rules);
      IPredicateRule[] extended = new IPredicateRule[fRules.length + 1];
      extended[0] = new DollarRule(() -> {
         if (fOffset <= 1) return false;
         try {
            char previous = fDocument.getChar(fOffset - 2);
            return identifierPart(previous) || previous == '$';
         } catch (BadLocationException e) {
            return true;
         }
      });
      for (int i = 0; i < fRules.length; i++) extended[i + 1] = (IPredicateRule) fRules[i];
      setPredicateRules(extended);
   }

   @Override
   public void setPartialRange(IDocument document, int offset, int length, String contentType, int partitionOffset) {
      // The delimiter belongs to the partition, so an edit must restart at its opening tag.
      if (DOLLAR.equals(contentType) && partitionOffset >= 0 && partitionOffset < offset) {
         length += offset - partitionOffset;
         offset = partitionOffset;
         contentType = null;
         partitionOffset = -1;
      }
      super.setPartialRange(document, offset, length, contentType, partitionOffset);
   }

   static final class DollarRule implements IPredicateRule {
      private final IToken token = new Token(DOLLAR);
      private final java.util.function.BooleanSupplier identifierBefore;

      DollarRule(java.util.function.BooleanSupplier identifierBefore) {
         this.identifierBefore = identifierBefore;
      }

      @Override public IToken getSuccessToken() { return token; }
      @Override public IToken evaluate(ICharacterScanner scanner) { return evaluate(scanner, false); }

      @Override public IToken evaluate(ICharacterScanner scanner, boolean resume) {
         int read = 0;
         int c = scanner.read();
         if (c != ICharacterScanner.EOF) read++; else scanner.unread();
         if (c != '$') return rewind(scanner, read);
         if (identifierBefore.getAsBoolean()) return rewind(scanner, read);
         StringBuilder tag = new StringBuilder("$");
         c = scanner.read();
         if (c != ICharacterScanner.EOF) read++; else scanner.unread();
         if (c != '$') {
            if (!identifierStart(c)) return rewind(scanner, read);
            do {
               tag.append((char)c);
               c = scanner.read();
               if (c != ICharacterScanner.EOF) read++; else scanner.unread();
            } while (identifierPart(c));
            if (c != '$') return rewind(scanner, read);
         }
         tag.append('$');
         int matched = 0;
         while ((c = scanner.read()) != ICharacterScanner.EOF) {
            if (c == tag.charAt(matched)) {
               if (++matched == tag.length()) return token;
            } else {
               matched = c == '$' ? 1 : 0;
            }
         }
         scanner.unread();
         return token;
      }

      private IToken rewind(ICharacterScanner scanner, int count) {
         while (count-- > 0) scanner.unread();
         return Token.UNDEFINED;
      }
   }

   private static boolean identifierStart(int c) {
      return c == '_' || c >= 128 || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
   }

   private static boolean identifierPart(int c) {
      return identifierStart(c) || c >= '0' && c <= '9';
   }
}
