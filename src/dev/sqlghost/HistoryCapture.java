package dev.sqlghost;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Platform;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.qm.QMExecutionHandler;
import org.jkiss.dbeaver.model.qm.QMUtils;
import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;

public final class HistoryCapture implements BundleActivator {
   static final SqlHistory HISTORY = new SqlHistory();
   static final HistoryIndex INDEX = new HistoryIndex();
   static final PredictionEngine ENGINE = new PredictionEngine(INDEX);
   static final SchemaGraph GRAPH = new SchemaGraph();
   static final FeedbackCollector FEEDBACK = new FeedbackCollector(INDEX, GRAPH);
   static final KnowledgeEngine KNOWLEDGE = new KnowledgeEngine(HISTORY, INDEX, GRAPH, FEEDBACK);
   static final SemanticAliases SEMANTICS = new SemanticAliases();
   static final MetadataSuggestions METADATA = new MetadataSuggestions();
   static final ColumnInspector INSPECTOR = new ColumnInspector();
   static final TempRelations TEMP = new TempRelations();
   /** #85 (ADR-001): the persistent metadata index; null outside OSGi. Off for every datasource until opted in. */
   static volatile MetadataIndex METADATA_INDEX;
   private static volatile HistoryCapture active;
   private final java.util.Set<GhostTextAddIn> editors =
      java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
   private HistoryFile historyFile;
   private ScheduledExecutorService writer;
   private ILog log;
   private long savedRevision;
   private boolean saveFailed;
   private final QMExecutionHandler handler = (QMExecutionHandler)Proxy.newProxyInstance(
      QMExecutionHandler.class.getClassLoader(),
      new Class[]{QMExecutionHandler.class},
      (proxy, method, args) -> switch (method.getName()) {
         case "toString", "getHandlerName" -> "SQL Ghost Text";
         case "equals" -> proxy == args[0];
         case "hashCode" -> System.identityHashCode(proxy);
         case "handleContextClose" -> {
            var context = (org.jkiss.dbeaver.model.exec.DBCExecutionContext) args[0];
            var source = context.getDataSource();
            if (source != null) {
               String connection = source.getContainer().getId();
               METADATA.contextClosed(connection, context.getContextId());
               DatabaseCapabilities.contextClosed(connection, context.getContextId());
               GRAPH.invalidate(connection);
            }
            CompletionSession.knowledgeChanged();
            INSPECTOR.release(context);
            TEMP.reset(context);
            Principals.reset(context);
            yield null;
         }
         case "handleContextOpen" -> {
            var source = ((org.jkiss.dbeaver.model.exec.DBCExecutionContext) args[0]).getDataSource();
            if (source != null && source.getContainer() != null) METADATA.preload(source.getContainer().getId());
            if (source != null && source.getContainer() != null) METADATA.warmListing(source.getContainer().getId(), (org.jkiss.dbeaver.model.exec.DBCExecutionContext) args[0]);
            CompletionSession.knowledgeChanged();
            TEMP.reset(args[0]);
            Principals.reset(args[0]);
            yield null;
         }
         case "handleStatementExecuteEnd" -> {
            if (args[2] == null) {
               remember((DBCStatement) args[0]);
               temporary((DBCStatement) args[0]);
            } else {
               var session = ((DBCStatement) args[0]).getSession();
               if (session != null) {
                  Principals.failed(session.getExecutionContext());
                  TEMP.failed(session.getExecutionContext());
               }
            }
            yield null;
         }
         case "handleTransactionCommit" -> {
            Principals.committed(args[0]);
            CompletionSession.knowledgeChanged();
            TEMP.committed(args[0]);
            catalogSettled(args[0]);
            yield null;
         }
         case "handleTransactionRollback" -> {
            Principals.rolledBack(args[0], args[1] != null);
            CompletionSession.knowledgeChanged();
            TEMP.rolledBack(args[0]);
            catalogSettled(args[0]);
            yield null;
         }
         case "handleTransactionAutocommit" -> {
            // Switching autocommit on commits the open transaction (JDBC setAutoCommit).
            if (Boolean.TRUE.equals(args[1])) {
               Principals.committed(args[0]);
               CompletionSession.knowledgeChanged();
               TEMP.committed(args[0]);
               catalogSettled(args[0]);
            }
            yield null;
         }
         default -> null;
      }
   );

   /**
    * #72: true when the plug-in JAR sits in DBeaver's OSGi cache (configuration/org.eclipse.osgi/...), where P2 puts it when
    * the install target has no bundle-pool index. Starting DBeaver with -clean deletes that cache, so the plug-in vanishes.
    */
   static boolean runsFromOsgiCache(String bundleLocation) {
      return bundleLocation != null && bundleLocation.replace('\\', '/').matches("(?s).*/org\\.eclipse\\.osgi/\\d+/data/.*");
   }

   /** Whether this installation lives in the OSGi cache (see {@link #runsFromOsgiCache}); false when unknown. */
   static volatile boolean cacheInstall;

   public void start(BundleContext var1) {
      active = this;
      this.log = Platform.getLog(var1.getBundle());
      cacheInstall = runsFromOsgiCache(var1.getBundle().getLocation());
      if (cacheInstall) this.log.warn("SQL Ghost Text is installed in DBeaver's OSGi cache; starting DBeaver with -clean removes it (#72). Reinstall it from the portable ZIP.");

      Principals.homes = new PreferenceHomes();
      try {
         var state = Platform.getStateLocation(var1.getBundle()).toFile().toPath();
         // Cheap: no thread, file or request until a datasource is opted in and used.
         METADATA_INDEX = new MetadataIndex(new MetadataIndexControl(GhostPreferences.STORE, state.resolve("metadata-index")),
            MetadataBudget.production(), System::currentTimeMillis);
         METADATA_INDEX.livePagesChanged = connection -> METADATA.clear(connection, true); // in-memory pages only: the saved lists stay as hints
         METADATA.store = new LookupStore(state.resolve("lookups"), this.log::warn);
         DatabaseCapabilities.store = METADATA.store;
         this.historyFile = new HistoryFile(state.resolve("learned-sql.tsv"));
         FEEDBACK.learnValues = GhostPreferences.STORE.getBoolean(GhostPreferences.LEARN_VALUES);
         PredictionEngine.multiline = () -> PredictionEngine.MULTILINE_SPIKE || GhostPreferences.STORE.getBoolean(GhostPreferences.MULTILINE);
         ENGINE.replayValues = () -> FEEDBACK.learnValues && GhostPreferences.STORE.getBoolean(GhostPreferences.REPLAY_VALUES);
         FEEDBACK.open(state.resolve("prediction-history.tsv"), error -> this.log.warn("Could not access SQL Ghost prediction history", error));
         HISTORY.restore(this.historyFile.read());
         this.savedRevision = HISTORY.revision();
      } catch (IllegalStateException | IOException var3) {
         this.log.warn("Could not read SQL Ghost Text history", var3);
      }

      QMUtils.registerHandler(this.handler);
      if (this.historyFile != null) {
         this.writer = Executors.newSingleThreadScheduledExecutor(var0 -> {
            Thread var1x = new Thread(var0, "SQL Ghost Text history");
            var1x.setDaemon(true);
            return var1x;
         });
         this.writer.scheduleWithFixedDelay(this::saveHistory, 5L, 5L, TimeUnit.SECONDS);
         // Eclipse log listeners may do synchronous file I/O. Keep it off the typing path.
         LatencyLog.sink = MetadataSuggestions.trace = line -> {
            try { writer.execute(() -> log.info(line)); }
            catch (java.util.concurrent.RejectedExecutionException closing) { /* bundle stopped */ }
         };
      }
   }

   public void stop(BundleContext var1) {
      try {
         QMUtils.unregisterHandler(this.handler);
      } finally {
         java.util.List<GhostTextAddIn> closing;
         synchronized (HistoryCapture.class) {
            active = null;
            closing = java.util.List.copyOf(editors);
            editors.clear();
         }
         closing.forEach(GhostTextAddIn::stopWithBundle);
         // #89: give DBeaver its own auto-activation value back at every stop, so an uninstall leaves it as it was;
         // the next start re-applies the Ghost choice.
         try { CompletionProvider.restoreNative(); } catch (RuntimeException | LinkageError ignored) { }
         FEEDBACK.close();
         try {
            // close() only queues the final save; wait (bounded) so the last observations reach the disk before exit.
            FEEDBACK.awaitClosed(5, java.util.concurrent.TimeUnit.SECONDS);
         } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
         }
         LatencyLog.sink = MetadataSuggestions.trace = null;
         DatabaseCapabilities.store = null;
         var store = METADATA.store;
         METADATA.close();
         if (store != null) store.close();
         MetadataIndex index = METADATA_INDEX;
         METADATA_INDEX = null;
         if (index != null) index.close();
         DatabaseCapabilities.close();
         SEMANTICS.close();
         INSPECTOR.close();
         if (this.writer != null) {
            this.writer.shutdown();
            this.saveHistory();
         }
      }
   }

   static synchronized boolean registerEditor(GhostTextAddIn editor) {
      return active != null && active.editors.add(editor);
   }

   static synchronized void unregisterEditor(GhostTextAddIn editor) {
      if (active != null) active.editors.remove(editor);
   }

   static boolean clearHistory(String connection) {
      if (!FEEDBACK.clear(connection)) return false;
      HISTORY.clear(connection);
      METADATA.clear(connection);
      CompletionSession.knowledgeChanged();
      HistoryCapture current = active;
      if (current != null && current.writer != null) current.writer.execute(current::saveHistory);
      return true;
   }

   private synchronized void saveHistory() {
      long var1 = HISTORY.revision();
      if (var1 != this.savedRevision) {
         try {
            this.historyFile.write(HISTORY.snapshot());
            this.savedRevision = var1;
            this.saveFailed = false;
         } catch (IOException var4) {
            if (!this.saveFailed) {
               this.log.warn("Could not save SQL Ghost Text history", var4);
               this.saveFailed = true;
            }
         }
      }
   }

   static String activeSchema(org.jkiss.dbeaver.model.exec.DBCExecutionContext context) {
      var defaults = MetadataSuggestions.cachedDefault(context);
      return defaults == null || defaults.schemaName() == null ? "" : defaults.schemaName();
   }

   /** The first seen login of each datasource, kept in the plug-in's preferences (a digest, never the name). */
   private static final class PreferenceHomes extends java.util.concurrent.ConcurrentHashMap<String, String> {
      @Override public String computeIfAbsent(String connection, java.util.function.Function<? super String, ? extends String> own) {
         String known = get(connection);
         if (known != null) return known;
         known = GhostPreferences.STORE.getString("principal." + connection);
         if (known.isEmpty()) {
            known = own.apply(connection);
            GhostPreferences.STORE.setValue("principal." + connection, known);
            try {
               GhostPreferences.STORE.save();
            } catch (IOException ignored) {
               // asked again after a restart
            }
         }
         put(connection, known);
         return known;
      }
   }

   /** Also selects the principal of {@code context}: editors ask for the catalog before they read or write knowledge. */
   static String activeCatalog(org.jkiss.dbeaver.model.exec.DBCExecutionContext context) {
      Principals.use(context);
      return catalogOf(context);
   }

   /** The catalog alone, for work off the editor's thread: it must not change the editors' principal (#170). */
   static String catalogOf(org.jkiss.dbeaver.model.exec.DBCExecutionContext context) {
      var defaults = MetadataSuggestions.cachedDefault(context);
      return defaults == null || defaults.catalogName() == null ? "" : defaults.catalogName();
   }

   /** Datasources with DDL or session changes since their last commit or rollback. */
   /** Connections with a change not yet committed or rolled back, and whether it kept the saved lists. */
   private static final java.util.Map<String, Boolean> UNSETTLED = new java.util.concurrent.ConcurrentHashMap<>();

   /**
    * #85: a successful DDL, GRANT/REVOKE or session change (SET ROLE, search_path, USE) makes the connection's cached
    * names and the metadata index identity stale: the next lookup is live and re-identifies. Applied again at commit or
    * rollback, once the change is visible to (or gone from) other sessions.
    */
   private static void catalogChanged(String connection) { catalogChanged(connection, false); }

   /**
    * @param keepSaved the saved table lists on disk stay: they come back as stale hints and the next lookup asks the server
    *    again. A table's DDL must not make a slow datasource list every schema from the start.
    */
   private static void catalogChanged(String connection, boolean keepSaved) {
      DatabaseCapabilities.invalidate(connection);
      METADATA.clear(connection, keepSaved);
      INSPECTOR.invalidate(connection);
      MetadataIndex index = METADATA_INDEX;
      if (index != null && index.enabled(connection)) index.invalidate(connection);
      UNSETTLED.merge(connection, keepSaved, Boolean::logicalAnd);
      CompletionSession.knowledgeChanged();
   }

   private static void catalogSettled(Object context) {
      if (!(context instanceof org.jkiss.dbeaver.model.exec.DBCExecutionContext execution) || execution.getDataSource() == null) return;
      String connection = execution.getDataSource().getContainer().getId();
      Boolean keepSaved = UNSETTLED.remove(connection);
      if (keepSaved != null) { catalogChanged(connection, keepSaved); METADATA.warmListing(connection, execution); }
      UNSETTLED.remove(connection);
   }

   private static void remember(DBCStatement var0) {
      DBCSession var1 = var0.getSession();
      DBCExecutionPurpose var2 = var1.getPurpose();
      if (var2 == DBCExecutionPurpose.USER || var2 == DBCExecutionPurpose.USER_SCRIPT) {
         DBPDataSourceContainer var3 = var1.getDataSource().getContainer();
         String sql = var0.getQueryString();
         SearchUsage.executed(var3.getId(), var3.getName(), sql); // Search Everywhere: tables the user works with
         var execution = var1.getExecutionContext();
         boolean changed = Principals.executed(execution, sql, () -> autoCommit(execution, false)); // unknown: a rollback may undo it
         boolean wipes = changed; // who the session is changed: what was saved for the other one is not shown
         CompletionSession.knowledgeChanged(); // #172: a user statement may change roles, names or history
         // #157: also set_config, a procedure or a block, and every statement of a batch, so cached names are re-read
         // and the session is identified again.
         boolean ended = false;
         for (String statement : sql == null ? java.util.List.<String>of() : Principals.statements(sql)) {
            String verb = firstWord(statement);
            changed |= invalidatesNames(verb, statement);
            wipes |= wipesSavedLists(verb, statement);
            ended |= verb.equals("COMMIT") || verb.equals("ROLLBACK") || verb.equals("END") || verb.equals("ABORT");
         }
         if (changed) { catalogChanged(var3.getId(), !wipes); METADATA.warmListing(var3.getId(), execution); }
         if (ended) catalogSettled(execution); // typed, so no transaction event follows
         if (!GhostPreferences.STORE.getBoolean(GhostPreferences.RECORD)) return;
         // Under the principal of the session that ran it, whatever another editor of the datasource asks for meanwhile.
         Principals.as(execution, () -> KNOWLEDGE.executed(var3.getId(), sql, var1.getDataSource().getSQLDialect(),
            catalogOf(execution), activeSchema(execution)));
         CompletionSession.knowledgeChanged(); // and again once it is readable
         synchronized (HistoryCapture.class) { if (active != null) java.util.List.copyOf(active.editors).forEach(GhostTextAddIn::knowledgeChanged); }
      }
   }

   /** USE and a plain SET change nothing the saved table lists depend on (the schema is part of their key). */
   static boolean keepsNames(String verb, String statement) {
      if (verb.equals("USE")) return true;
      if (!verb.equals("SET")) return false;
      var tokens = SqlCompletionContext.TOKEN.matcher(statement);
      int seen = 0;
      while (tokens.find()) {
         if (tokens.group("ignored") != null) continue;
         if (seen++ == 0) continue; // SET
         return !java.util.Set.of("ROLE", "SESSION", "LOCAL", "AUTHORIZATION", "SEARCH_PATH", "PASSWORD", "CATALOG").contains(tokens.group().toUpperCase(java.util.Locale.ROOT));
      }
      return false;
   }

   /** The statement makes the live cached names stale (they are asked for again). */
   static boolean invalidatesNames(String verb, String statement) {
      return verb.equals("CALL") || verb.equals("DO") || DatabaseCapabilities.changesCatalog(statement) && !keepsNames(verb, statement);
   }

   /** The statement also deletes the saved lists on disk: another principal or schema, or something unknown ran. */
   static boolean wipesSavedLists(String verb, String statement) {
      return invalidatesNames(verb, statement) && !keepsSavedLists(verb, statement);
   }

   /** DDL of one table or view changes one list, found again by the next lookup; the saved lists of every schema stay as hints. */
   static boolean keepsSavedLists(String verb, String statement) {
      if (!verb.equals("CREATE") && !verb.equals("ALTER") && !verb.equals("DROP")) return false;
      var tokens = SqlCompletionContext.TOKEN.matcher(statement);
      int seen = 0;
      while (tokens.find()) {
         if (tokens.group("ignored") != null) continue;
         if (seen++ == 0) continue; // the verb
         if (tokens.group().equalsIgnoreCase("OR") || tokens.group().equalsIgnoreCase("REPLACE")) continue;
         return java.util.Set.of("TABLE", "VIEW", "MATERIALIZED", "EXTERNAL", "TEMPORARY", "TEMP").contains(tokens.group().toUpperCase(java.util.Locale.ROOT));
      }
      return false;
   }

   static String firstWord(String statement) {
      var tokens = SqlCompletionContext.TOKEN.matcher(statement);
      while (tokens.find()) if (tokens.group("ignored") == null) return tokens.group().toUpperCase(java.util.Locale.ROOT);
      return "";
   }

   private static boolean autoCommit(org.jkiss.dbeaver.model.exec.DBCExecutionContext context, boolean unknown) {
      try {
         var transactions = org.jkiss.dbeaver.model.DBUtils.getTransactionManager(context);
         return transactions == null || transactions.isAutoCommit();
      } catch (Exception | LinkageError e) {
         return unknown;
      }
   }

   /** #38: a successful statement in the editor's own session may create or drop a temporary relation. */
   private static void temporary(DBCStatement statement) {
      try {
         var session = statement.getSession();
         var context = session == null ? null : session.getExecutionContext();
         if (context == null) return;
         // Unknown autocommit: treated as committed, so ON COMMIT DROP relations are not offered.
         TEMP.executed(context, statement.getQueryString(), () -> autoCommit(context, true), activeSchema(context).isEmpty() ? null : activeSchema(context));
      } catch (Exception | LinkageError e) {
         // Never disturb query execution; the relation is simply not offered.
      }
   }
}
