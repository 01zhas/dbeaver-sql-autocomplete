package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.DocumentEvent;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentListener;
import org.eclipse.jface.text.ITypedRegion;
import org.eclipse.jface.text.rules.FastPartitioner;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.parser.SQLParserPartitions;
import org.jkiss.dbeaver.model.sql.parser.SQLRuleManager;

/** Keeps a private incrementally updated partitioned document off the UI thread. */
final class PostgresPartitions implements IDocumentListener, AutoCloseable {
   private static final org.jkiss.dbeaver.Log LOG = org.jkiss.dbeaver.Log.getLog(PostgresPartitions.class);
   private record Edit(int offset, int length, String text) {}
   private final IDocument source;
   private final SQLDialect dialect;
   private final DBPDataSource dataSource;
   private final SQLSyntaxManager syntax;
   private final Runnable ready;
   private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
      Thread thread = new Thread(task, "SQL Ghost PostgreSQL partitions");
      thread.setDaemon(true);
      return thread;
   });
   private final List<Edit> edits = new ArrayList<>();
   private String initial;
   private Document mirror;
   private FastPartitioner partitioner;
   private long version;
   private long resultVersion = -1;
   private int requested = -1, resultOffset = -1;
   private ITypedRegion result;
   private boolean busy, closed, overflow, failed;

   PostgresPartitions(IDocument source, SQLDialect dialect, DBPDataSource dataSource,
         SQLSyntaxManager syntax, Runnable ready) {
      this.source = source;
      this.dialect = dialect;
      this.dataSource = dataSource;
      this.syntax = syntax;
      this.ready = ready;
      this.initial = source.get();
      source.addDocumentListener(this);
   }

   synchronized boolean matches(IDocument document, SQLDialect activeDialect, DBPDataSource activeSource) {
      return source == document && dialect.getClass() == activeDialect.getClass()
         && dialect.getDialectId().equals(activeDialect.getDialectId())
         && dataSource == activeSource && !overflow && !failed;
   }

   synchronized ITypedRegion request(int offset) {
      if (closed || overflow || failed) return null;
      if (resultVersion == version && resultOffset == offset) return result;
      requested = offset;
      start();
      return null;
   }

   @Override public void documentAboutToBeChanged(DocumentEvent event) {}

   @Override public synchronized void documentChanged(DocumentEvent event) {
      version++;
      if (edits.size() >= 1024) {
         overflow = true;
         edits.clear();
      } else if (!overflow) {
         edits.add(new Edit(event.getOffset(), event.getLength(), event.getText() == null ? "" : event.getText()));
      }
   }

   private void start() {
      if (busy || requested < 0 || closed) return;
      busy = true;
      worker.execute(this::calculate);
   }

   private void calculate() {
      List<Edit> changes;
      int offset;
      long revision;
      synchronized (this) {
         changes = List.copyOf(edits);
         edits.clear();
         offset = requested;
         requested = -1;
         revision = version;
      }
      ITypedRegion region = null;
      boolean error = false;
      try {
         if (mirror == null) {
            mirror = new Document(initial);
            initial = null;
            var rules = new SQLRuleManager(syntax);
            rules.loadRules(dataSource, false);
            var scanner = new PostgresPartitionScanner(dataSource, dialect, rules);
            String[] types = java.util.Arrays.copyOf(SQLParserPartitions.SQL_CONTENT_TYPES,
               SQLParserPartitions.SQL_CONTENT_TYPES.length + 1);
            types[types.length - 1] = PostgresPartitionScanner.DOLLAR;
            partitioner = new FastPartitioner(scanner, types);
            mirror.setDocumentPartitioner(partitioner);
            partitioner.connect(mirror);
         }
         for (Edit edit : changes) mirror.replace(edit.offset(), edit.length(), edit.text());
         if (offset >= 0 && offset < mirror.getLength()) region = partitioner.getPartition(offset);
      } catch (Exception e) {
         error = true;
         LOG.warn("Could not compute PostgreSQL SQL partitions", e);
      }
      boolean notify = false;
      synchronized (this) {
         busy = false;
         if (!closed && !overflow && !error && revision == version) {
            result = region;
            resultOffset = offset;
            resultVersion = revision;
            notify = true;
         }
         if (error) failed = true;
         if (!closed && !failed && !overflow) start();
      }
      if (notify) ready.run();
   }

   @Override public synchronized void close() {
      closed = true;
      source.removeDocumentListener(this);
      edits.clear();
      worker.shutdownNow();
   }
}
