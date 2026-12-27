package dev.sqlghost;

import java.io.PrintWriter;
import java.util.List;
import java.util.Objects;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentExtension3;
import org.eclipse.jface.text.BadPartitioningException;
import org.jkiss.dbeaver.model.sql.parser.SQLParserPartitions;
import org.eclipse.jface.text.ITextViewerExtension5;
import org.eclipse.jface.text.TextViewer;
import org.eclipse.jface.text.contentassist.ContentAssistEvent;
import org.eclipse.jface.text.contentassist.ICompletionListener;
import org.eclipse.jface.text.contentassist.ICompletionProposal;
import org.eclipse.jface.text.source.ContentAssistantFacade;
import org.eclipse.jface.text.source.SourceViewer;
import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.util.IPropertyChangeListener;
import org.eclipse.ui.handlers.IHandlerActivation;
import org.eclipse.ui.handlers.IHandlerService;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CaretListener;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.custom.VerifyKeyListener;
import org.eclipse.swt.events.PaintEvent;
import org.eclipse.swt.events.PaintListener;
import org.eclipse.swt.events.VerifyEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Listener;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;
import org.jkiss.dbeaver.ui.editors.sql.addins.SQLEditorAddIn;
import org.jkiss.dbeaver.ui.editors.sql.suggestion.SQLSuggestionTextPainter;

public final class GhostTextAddIn implements SQLEditorAddIn {
   private static final int METADATA_DELAY_MS = 150;
   private static final int LIST_LIMIT = 96;
   private SQLEditor editor;
   private TextViewer viewer;
   private IHandlerService handlers;
   private IHandlerActivation showCommand;
   private IHandlerActivation clearCommand;
   private final IPropertyChangeListener preferencesChanged = event -> {
      if (GhostPreferences.MODE.equals(event.getProperty()) || GhostPreferences.KEYWORD_CASE.equals(event.getProperty())
            || CompletionProvider.KEY.equals(event.getProperty())) {
         clear();
         syncProvider();
         scheduleRefresh();
      }
   };
   /** #89: Ghost completion runs in this editor only while it is the chosen provider and native auto-activation is off here. */
   private boolean providerActive;
   /** #93: the connection-override note was shown for the current state of this editor. */
   private boolean overrideAnnounced;
   private org.eclipse.jface.action.IAction nativeAssistAction, ghostAssistAction;
   /** #89: native completion sessions that started while Ghost was the active provider (must stay 0; read by tests). */
   static final java.util.concurrent.atomic.AtomicInteger NATIVE_SESSIONS_WHILE_GHOST = new java.util.concurrent.atomic.AtomicInteger();
   private final org.jkiss.dbeaver.model.preferences.DBPPreferenceListener nativePreferenceChanged = event -> {
      if (CompletionProvider.AUTO_ACTIVATION.equals(event.getProperty()) && this.display != null && !this.display.isDisposed())
         this.display.asyncExec(this::syncProvider);
   };
   private final String feedbackId = java.util.UUID.randomUUID().toString();
   private final java.util.concurrent.ThreadPoolExecutor predictor = new java.util.concurrent.ThreadPoolExecutor(
      1, 1, 0L, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(1), task -> {
      Thread thread = new Thread(task, "SQL Ghost prediction");
      thread.setDaemon(true);
      return thread;
   });
   private java.util.concurrent.Future<?> prediction;
   private long predictionGeneration;
   private PredictionEngine.Previous previousPrediction;
   private StyledText widget;
   private Display display;
   private SQLSuggestionTextPainter inlinePainter;
   private GhostTextAddIn.Preview preview;
   /** The rest of a suggestion after Right Arrow accepted its first token. */
   private GhostTextAddIn.Preview acceptedRemainder;
   private long revision;
   /** #172: the computation typing may continue, the caret it fully answers, and whether its views are on screen. */
   private CompletionSession session;
   private GhostTextAddIn.Context answered;
   private boolean rebased;
   private long diagnosticId, diagnosticStart, paintedDiagnosticId;
   private long latencyId, resolvedAt;
   private long partitionRetryRevision = -1;
   private PostgresPartitions postgresPartitions;
   private ContentAssistantFacade nativeAssistant;
   private boolean nativeAssistActive;
   private final ICompletionListener nativeCompletion = new ICompletionListener() {
      @Override public void assistSessionStarted(ContentAssistEvent event) {
         nativeAssistActive = true;
         if (providerActive) NATIVE_SESSIONS_WHILE_GHOST.incrementAndGet();
         if (automaticPicker || continuationContext != null) clear();
      }
      @Override public void assistSessionEnded(ContentAssistEvent event) { nativeAssistActive = false; }
      @Override public void selectionChanged(ICompletionProposal proposal, boolean smartToggle) {}
   };
   private long automaticPickerRevision = -1L;
   private GhostTextAddIn.Context dismissed;
   private Runnable loadMetadata;
   private boolean enabled;
   private boolean refreshScheduled;
   private SuggestionPicker picker;
   private GhostTextAddIn.Context pickerContext;
   private GhostTextAddIn.Context continuationContext;
   private boolean automaticPicker;
   /** #148: where the automatic list closed because only the name already typed was left; typing on may reopen it. */
   private GhostTextAddIn.Context spentList;
   /** The open automatic list holds learned literal values rather than columns. */
   private boolean valuePicker;
   private ParameterInfoPopup parameterInfo;
   private SqlCompletionContext.FunctionCall parameterCall, parameterDismissed;
   /**
    * Every change of the shown text. Not the widget's Modify event: StyledText sends that only for its own typing, while
    * DBeaver's auto-closed brackets and quotes (linked mode), Undo and other document edits change the text silently.
    */
   private final org.eclipse.jface.text.ITextListener onModify = change -> {
      var event = change.getDocumentEvent();
      if (event == null) return; // a redraw or presentation update, not an edit
      long entered = System.nanoTime();
      CompletionSession.EDIT_NS.set(entered);
      Context previousPicker = automaticPicker ? pickerContext : continuationContext;
      this.revision++;
      this.dismissed = null;
      String added = event.getText() == null ? "" : event.getText();
      var view = continued(event.getOffset(), event.getLength(), added);
      // #172: typing the ghost is not ignoring it.
      if (preview != null && CompletionSession.ignores(preview.choice(), added, view)
            && GhostPreferences.STORE.getBoolean(GhostPreferences.RECORD))
         HistoryCapture.FEEDBACK.interaction(preview.context().connection(), FeedbackCollector.UxEvent.IGNORED);
      answered = null;
      if (view != null) { apply(view, previousPicker); CompletionSession.EDIT_COST_NS.set(System.nanoTime() - entered); }
      else {
         session = null;
         rebased = false;
         if (automaticPicker && picker != null && previousPicker != null) {
            cancelPrediction();
            cancelMetadata(); clearPreview();
            picker.suspend();
         } else this.clear();
      }
      this.continuationContext = previousPicker;
      this.automaticPickerRevision = this.revision;
      this.scheduleRefresh();
   };

   private CompletionSession.Stamp stamp(String connection) {
      var execution = editor.getExecutionContext();
      return CompletionSession.Stamp.of(connection, execution == null || !execution.isConnected() ? -1 : execution.getContextId());
   }

   /** #186: an open list computed before a statement was recorded is recomputed, not left to drop the user's Return as stale. */
   void knowledgeChanged() {
      display.asyncExec(() -> {
         if (enabled && picker != null && pickerContext != null && !unchangedScope(pickerContext)) {
            answered = null;
            scheduleRefresh();
         }
      });
   }

   private boolean unchangedScope(Context context) {
      return session == null || session.stamp.equals(stamp(context.connection()));
   }

   /** The session's view after an edit ending at its caret, or null when the edit is anything else. */
   private CompletionSession.View continued(int offset, int removed, String inserted) {
      if (session == null || snippetSession || !providerActive || nativeAssistActive
            || widget.getSelectionCount() != 0 || widget.getBlockSelection()) return null;
      int start = session.caret.offset() - removed;
      if (start < 0 || start > widget.getCharCount()) return null;
      if (viewer instanceof ITextViewerExtension5 view) start = view.widgetOffset2ModelOffset(start);
      return start == offset ? session.edit(removed, inserted, revision, stamp(session.caret.connection())) : null;
   }

   /** Replaces both surfaces with what the session knows for the new caret; nothing still valid is cleared meanwhile. */
   private void apply(CompletionSession.View view, Context previousPicker) {
      cancelPrediction();
      cancelMetadata();
      session = view.session();
      var context = view.caret();
      var inline = CompletionCase.display(view.inline(), context.prefix(), keywordCase(), true);
      boolean remainder = preview != null && preview == acceptedRemainder;
      if (inline == null) clearPreview();
      else if (inline.suffix().indexOf('\n') < 0) {
         releaseMultilineSpace();
         preview = new Preview(context, inline, false);
         widget.redraw();
      } else if (reservedLine >= 0) {
         preview = new Preview(context, inline, false);
         widget.redraw();
      } else {
         clearPreview();
         show(context, inline, 0); // a restored multiline ghost needs its room again
      }
      if (remainder) acceptedRemainder = preview;
      boolean covered = view.covered();
      var rows = view.rows();
      if (spentList != null && (rows == null || !SurfaceSelector.continuesList(spentList, context, valuePicker))) spentList = null;
      // #148: rows that would change nothing are not offered; the session keeps them for Backspace.
      var live = rows != null && (picker != null && automaticPicker || spentList != null) ? actionable(context, rows) : rows;
      boolean spent = rows != null && live.isEmpty() && SurfaceSelector.spent(rows, live);
      if (picker != null && automaticPicker) {
         if (rows != null && SurfaceSelector.continuesList(previousPicker, context, valuePicker)) {
            if (spent) {
               closePicker();
               spentList = context;
            } else if (!SurfaceSelector.closesAutomaticList(true, false, live)) {
               pickerContext = context;
               picker.narrow(CompletionCase.rows(live, context.prefix(), keywordCase()));
            } else {
               covered = false;
               picker.suspend();
            }
         } else {
            covered = false;
            picker.suspend();
         }
      } else if (picker != null) {
         closePicker();
         covered = false;
      } else if (spentList != null) {
         // The list closed because the typed name was all it had left: more typing or Backspace may give it rows again.
         if (spent) spentList = context;
         else if (covered && !SurfaceSelector.closesAutomaticList(true, false, live)) {
            pickerContext = context;
            automaticPicker = true;
            showPicker(context, live, false);
         } else covered = false;
      } else if (rows != null && !rows.isEmpty()) covered = false;
      rebased = true;
      if (covered) answered = context;
   }

   private final CaretListener onCaret = event -> {
      // Backspace moves the caret before the edit is reported (#172): with a session to keep, look once both are done.
      if (session == null) caretMoved();
      else display.asyncExec(() -> {
         if (enabled && widget != null && !widget.isDisposed()) caretMoved();
      });
   };

   private void caretMoved() {
      if (this.preview != null && this.preview.context().offset() != this.widget.getCaretOffset()
         || this.pickerContext != null && this.pickerContext.offset() != this.widget.getCaretOffset()
            && !(automaticPicker && continuationContext != null && automaticPickerRevision == revision)) {
         this.clear();
      }
      if (dismissed != null && dismissed.offset() != widget.getCaretOffset()) dismissed = null;
      this.scheduleRefresh();
   }
   private final org.eclipse.swt.events.VerifyListener beforeTextChange = event -> {
      // Typing the first line of a multiline ghost keeps its reserved room.
      if (this.reservedLine >= 0 && !(preview != null && event.start == event.end && event.start == preview.context().offset()
            && !event.text.isEmpty() && event.text.indexOf('\n') < 0 && preview.choice().suffix().startsWith(event.text))) clearPreview();
   };
   private final org.eclipse.jface.text.IViewportListener viewportChanged = top -> {
      if (preview != null && preview.choice().suffix().indexOf('\n') >= 0) clearPreview();
   };
   private final PaintListener painter = this::paint;
   private final VerifyKeyListener onKey = this::keyPressed;
   private final Listener onFocusIn = var1 -> {
      this.scheduleRefresh();
   };
   private final Listener onFocusOut = var1 -> {
      hideParameterInfo();
      if (this.pickerContext == null) {
         this.clear();
      } else if (automaticPicker) {
         display.asyncExec(() -> {
            if (!enabled || widget == null || widget.isDisposed() || picker == null || !automaticPicker) return;
            var focus = display.getFocusControl();
            if (focus == null || focus != widget && focus.getShell() != picker.getShell()) clear();
         });
      }
   };
   private final Runnable metadataTimer = () -> {
      Runnable var1 = this.loadMetadata;
      this.loadMetadata = null;
      if (var1 != null) {
         var1.run();
      }
   };
   private final Runnable metadataReady = metadataCallback(this);

   private static Runnable metadataCallback(GhostTextAddIn addIn) {
      var owner = new java.lang.ref.WeakReference<>(addIn);
      return () -> {
         var current = owner.get();
         if (current != null && !current.display.isDisposed()) {
            current.display.asyncExec(() -> {
               if (current.enabled && current.widget != null && !current.widget.isDisposed()) {
                  current.answered = null; // new data
                  current.scheduleRefresh();
               }
            });
         }
      };
   }

   public void init(SQLEditor var1) {
      this.editor = var1;
      this.display = var1.getSite().getShell().getDisplay();
      this.enabled = HistoryCapture.registerEditor(this);
      if (!this.enabled) {
         this.editor = null;
         return;
      }
      this.display.asyncExec(this::attach);
      this.display.asyncExec(() -> { if (this.enabled) WelcomeDialog.showOnce(var1.getSite().getShell()); });
   }

   public PrintWriter getServerOutputConsumer() {
      return null;
   }

   private void attach() {
      if (this.enabled) {
         var datasource = editor.getDataSourceContainer();
         if (datasource != null) HistoryCapture.METADATA.preload(datasource.getId());
         this.viewer = this.editor.getTextViewer();
         if (this.viewer != null) {
            this.widget = this.viewer.getTextWidget();
            if (this.widget != null && !this.widget.isDisposed()) {
               this.inlinePainter = this.editor.getSuggestionTextPainter();
               this.viewer.addTextListener(this.onModify);
               this.widget.addCaretListener(this.onCaret);
               this.widget.addPaintListener(this.painter);
               this.widget.addVerifyListener(beforeTextChange);
               this.viewer.addViewportListener(viewportChanged);
               this.widget.addListener(15, this.onFocusIn);
               this.widget.addListener(16, this.onFocusOut);
               this.viewer.prependVerifyKeyListener(this.onKey);
               if (viewer instanceof SourceViewer sourceViewer) {
                  nativeAssistant = sourceViewer.getContentAssistantFacade();
                  if (nativeAssistant != null) nativeAssistant.addCompletionListener(nativeCompletion);
               }
               handlers = editor.getSite().getService(IHandlerService.class);
               showCommand = bind("dev.sqlghost.show", this::requestPicker);
               clearCommand = bind("dev.sqlghost.clear", this::clearConnectionHistory);
               GhostPreferences.STORE.addPropertyChangeListener(preferencesChanged);
               CompletionProvider.apply();
               var nativeStore = CompletionProvider.dbeaver();
               if (nativeStore != null) nativeStore.addPropertyChangeListener(nativePreferenceChanged);
               syncProvider();
            }
         }
      }
   }

   void stopWithBundle() {
      try {
         display.execute(() -> cleanup(editor));
      } catch (java.util.concurrent.RejectedExecutionException displayClosed) {
         predictor.shutdownNow();
      }
   }

   public void cleanup(SQLEditor var1) {
      if (!this.enabled) return;
      this.enabled = false;
      HistoryCapture.unregisterEditor(this);
      HistoryCapture.FEEDBACK.finish(feedbackId);
      HistoryCapture.SEMANTICS.release(var1);
      if (nativeAssistant != null) nativeAssistant.removeCompletionListener(nativeCompletion);
      nativeAssistant = null;
      nativeAssistActive = false;
      cancelPrediction();
      predictor.shutdownNow();
      if (postgresPartitions != null) postgresPartitions.close();
      postgresPartitions = null;
      this.cancelMetadata();
      GhostPreferences.STORE.removePropertyChangeListener(preferencesChanged);
      var nativeStore = CompletionProvider.dbeaver();
      if (nativeStore != null) nativeStore.removePropertyChangeListener(nativePreferenceChanged);
      routeContentAssist(false);
      providerActive = false;
      if (handlers != null) {
         handlers.deactivateHandler(showCommand);
         handlers.deactivateHandler(clearCommand);
         handlers = null;
         showCommand = null;
         clearCommand = null;
      }
      this.closePicker();
      if (this.widget != null && !this.widget.isDisposed()) {
         this.clear();
         this.viewer.removeTextListener(this.onModify);
         this.widget.removeCaretListener(this.onCaret);
         this.widget.removePaintListener(this.painter);
         this.widget.removeVerifyListener(beforeTextChange);
         this.viewer.removeViewportListener(viewportChanged);
         this.widget.removeListener(15, this.onFocusIn);
         this.widget.removeListener(16, this.onFocusOut);
      }
      if (this.viewer != null) this.viewer.removeVerifyKeyListener(this.onKey);
      if (parameterInfo != null) parameterInfo.dispose();
      parameterInfo = null;
      parameterCall = parameterDismissed = null;
      this.preview = null;
      this.dismissed = null;
      this.previousPrediction = null;
      this.widget = null;
      this.viewer = null;
      this.inlinePainter = null;
      this.editor = null;
   }

   private void scheduleRefresh() {
      if (!this.refreshScheduled) {
         this.refreshScheduled = true;
         long posted = System.nanoTime();
         this.display.asyncExec(() -> {
            this.refreshScheduled = false;
            long wait = System.nanoTime() - posted;
            if (LatencyLog.slow(wait)) LatencyLog.event("ui-dispatch", 0, null, wait, "task=refresh");
            if (this.enabled && this.widget != null && !this.widget.isDisposed()) {
               long started = System.nanoTime();
               this.refresh();
               // Told apart in the log: a long "ui-dispatch" wait is the UI thread busy with something else (DBeaver itself);
               // a long "ui-run" is this plug-in's own work on the UI thread.
               long ran = System.nanoTime() - started;
               if (LatencyLog.slow(ran)) LatencyLog.event("ui-run", 0, null, ran, "task=refresh");
            }
         });
      }
   }

   private IHandlerActivation bind(String id, Runnable action) {
      return handlers.activateHandler(id, new AbstractHandler() {
         public Object execute(ExecutionEvent event) {
            action.run();
            return null;
         }
      });
   }

   private void clearConnectionHistory() {
      var connection = editor.getDataSourceContainer();
      if (connection != null && MessageDialog.openConfirm(widget.getShell(), "SQL Ghost Text",
            "Clear learned history for " + connection.getName() + "?")) {
         if (HistoryCapture.clearHistory(connection.getId())) clear();
         else MessageDialog.openInformation(widget.getShell(), "SQL Ghost Text", "History is busy. Try again shortly.");
      }
   }

   /**
    * #89: recomputes whether Ghost completion may run in this editor and routes the content-assist command (Ctrl+Space)
    * accordingly. Returns the new state.
    */
   boolean syncProvider() {
      if (!enabled || editor == null || widget == null || widget.isDisposed()) return false;
      boolean chosen = CompletionProvider.ghostChosen();
      // #92: DBeaver may reinitialize its defaults after start; put the in-memory suppression back.
      if (chosen && org.eclipse.core.runtime.Platform.isRunning() && !CompletionProvider.nativeSuppressed(CompletionProvider.dbeaver()))
         CompletionProvider.apply();
      boolean active = chosen && CompletionProvider.nativeSuppressed(activeStore());
      if (active != providerActive) {
         providerActive = active;
         routeContentAssist(active);
         if (!active) clear();
      }
      // #93: the chosen provider is Ghost, but this connection's own settings turn native auto-activation on.
      boolean overridden = chosen && !active && CompletionProvider.nativeSuppressed(CompletionProvider.dbeaver());
      if (overridden && !overrideAnnounced) status(CompletionProvider.OVERRIDE_MESSAGE);
      overrideAnnounced = overridden;
      return active;
   }

   private org.jkiss.dbeaver.model.preferences.DBPPreferenceStore activeStore() {
      try {
         return org.eclipse.core.runtime.Platform.isRunning() ? editor.getActivePreferenceStore() : null;
      } catch (RuntimeException unavailable) {
         return CompletionProvider.dbeaver();
      }
   }

   /** Puts the Ghost list behind the editor's content-assist action (Ctrl+Space), or gives the native action back. */
   private void routeContentAssist(boolean ghost) {
      if (editor == null) return;
      String id = org.eclipse.ui.texteditor.ITextEditorActionConstants.CONTENT_ASSIST;
      if (ghost && ghostAssistAction == null) {
         nativeAssistAction = editor.getAction(id);
         ghostAssistAction = new org.eclipse.jface.action.Action("Show SQL Ghost Text Suggestions") {
            @Override public void run() { requestPicker(); }
         };
         ghostAssistAction.setActionDefinitionId(org.eclipse.ui.texteditor.ITextEditorActionDefinitionIds.CONTENT_ASSIST_PROPOSALS);
         editor.setAction(id, ghostAssistAction);
      } else if (!ghost && ghostAssistAction != null) {
         editor.setAction(id, nativeAssistAction);
         ghostAssistAction = null;
         nativeAssistAction = null;
      }
   }

   /** #28: true while a snippet's linked fields are being edited; Ghost Text stays out of the way (Tab belongs to the fields). */
   private boolean snippetSession;

   private void refresh() {
      if (snippetSession) return;
      if (!syncProvider()) return;
      GhostTextAddIn.Context var1 = this.currentContext();
      String mode = GhostPreferences.STORE.getString(GhostPreferences.MODE);
      if (var1 != null && !var1.equals(this.dismissed) && !mode.equals("off")
            && (mode.equals("auto") || var1.equals(pickerContext))) {
         if (this.pickerContext != null && !this.pickerContext.equals(var1)) {
            if (automaticPicker && automaticPickerRevision == var1.revision()
                  && SurfaceSelector.continuesList(continuationContext, var1, valuePicker))
               this.pickerContext = var1;
            else this.closePicker();
         }

         // #172: this caret was answered from the session; nothing is analyzed, generated or fetched again.
         if (var1.equals(answered) && unchangedScope(var1)) {
            CompletionSession.REUSED.incrementAndGet();
            return;
         }
         answered = null;

         cancelPrediction();
         latencyId = LatencyLog.next();
         diagnosticId = PredictionDiagnostics.nextId();
         diagnosticStart = System.nanoTime();
         trace(PredictionDiagnostics.Outcome.START, 0);
         boolean var2 = var1.equals(this.pickerContext);
         int var3 = this.viewer instanceof ITextViewerExtension5 var4 ? var4.widgetOffset2ModelOffset(var1.offset()) : var1.offset();
         EditorSnapshot snapshot = editorSnapshot(var3);
         if (var2 && !automaticPicker) {
            EditorStatement statement = snapshot == null ? null : snapshot.resolve();
            CompletionSession.ANALYSES.incrementAndGet();
            refreshResolved(new RequestContext(var1, var3, statement, statement == null ? null
               : SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), true, syntaxDialectId()), null, true, Long.MAX_VALUE));
         } else if (snapshot != null && (var2 || EditorPredictionEligibility.mayPredict(var1.prefix(), snapshot.sql(), snapshot.cursor()))) {
            long generation = predictionGeneration;
            long traceId = diagnosticId, traceStart = diagnosticStart;
            var ui = display;
            var syntax = editor.getSyntaxContext();
            String syntaxDialect = syntaxDialectId();
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(RankingConfig.TIME_BUDGET_MS);
            prediction = predictor.submit(() -> {
               var statement = snapshot.resolve();
               CompletionSession.ANALYSES.incrementAndGet();
               var analysis = statement == null ? null
                  : SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), var2, syntaxDialect);
               var semantic = var2 || statement == null || System.nanoTime() >= deadline ? null
                  : SemanticAliases.inspect(syntax, snapshot.dialect(), var3, var3 - statement.cursor(), statement.sql());
               if (Thread.currentThread().isInterrupted() || ui.isDisposed()) {
                  PredictionDiagnostics.record(traceId, var1.revision(), PredictionDiagnostics.Outcome.CANCELLED,
                     PredictionDiagnostics.Source.NONE, 0, 0, traceStart);
                  return;
               }
               ui.asyncExec(() -> {
                  if (currentPrediction(var1, generation)) {
                     refreshResolved(new RequestContext(var1, var3, statement, analysis, semantic, var2, deadline));
                  } else PredictionDiagnostics.record(traceId, var1.revision(), PredictionDiagnostics.Outcome.STALE_CONTEXT,
                     PredictionDiagnostics.Source.NONE, 0, 0, traceStart);
               });
            });
         } else {
            hideParameterInfo();
            if (var2 && automaticPicker) closePicker();
            trace(snapshot == null ? PredictionDiagnostics.Outcome.INVALID_CONTEXT : PredictionDiagnostics.Outcome.BLANK_LINE, 0);
            render(var1, var3, null, null, false);
         }
      } else {
         hideParameterInfo();
         this.clear();
      }
   }

   /** Standalone signature help for the call around the caret, independent of the completion list. */
   private void updateParameterInfo(Context context, EditorStatement statement) {
      var call = statement == null ? null : SqlCompletionContext.functionCall(statement.sql(), statement.cursor());
      if (!java.util.Objects.equals(call, parameterDismissed)) parameterDismissed = null;
      DatabaseCapabilities.FunctionInfo signature = null;
      if (call != null && parameterDismissed == null && widget != null && !widget.isDisposed()) {
         signature = DatabaseCapabilities.snapshot(context.connection(), editor.getExecutionContext(), context.dialect(),
            List.of(), call.name(), metadataReady).arguments(call);
      }
      if (signature == null) { hideParameterInfo(); return; }
      int caret = Math.min(context.offset(), widget.getCharCount());
      int start = Math.max(0, caret - (statement.cursor() - SqlCompletionContext.functionCallStart(statement.sql(), statement.cursor())));
      Point line = widget.getLocationAtOffset(caret), name = widget.getLocationAtOffset(start);
      Point anchor = widget.toDisplay(name.y == line.y ? name.x : line.x, line.y);
      if (parameterInfo == null) parameterInfo = new ParameterInfoPopup(widget.getShell());
      parameterCall = call;
      parameterInfo.show(signature, anchor, widget.getLineHeight(caret));
   }

   private void hideParameterInfo() {
      parameterCall = null;
      if (parameterInfo != null) parameterInfo.hide();
   }

   /**
    * Captures what this caret offers from memory and hands it to the orchestrator; both surfaces render its one
    * snapshot. {@link RecommendationOrchestrator#route} decides what is shown; the editor applies it to its widgets.
    */
   private void refreshResolved(RequestContext request) {
      resolvedAt = System.nanoTime();
      LatencyLog.within(latencyId, () -> resolveSurfaces(request));
   }

   private void resolveSurfaces(RequestContext request) {
      var context = request.caret();
      var statement = request.statement();
      updateParameterInfo(context, statement);
      var knowledge = HistoryCapture.KNOWLEDGE;
      var in = new RecommendationOrchestrator.Inputs();
      var published = knowledge.published();
      in.knowledgePending = !published.isDone();
      if (in.knowledgePending) published.whenComplete((done, failed) -> metadataReady.run());

      String nextChar = context.offset() < widget.getCharCount() ? widget.getText(context.offset(), context.offset()) : "";
      var route = RecommendationOrchestrator.route(request, new SurfaceSelector.ListState(automaticPicker, valuePicker,
         continuationContext, automaticPickerRevision == context.revision(), nativeAssistActive, nextChar),
         new RecommendationOrchestrator.OwnedSources() {
            public RecommendationOrchestrator.Remainder remainder() {
               return acceptedRemainder == null ? null
                  : new RecommendationOrchestrator.Remainder(acceptedRemainder.context(), acceptedRemainder.choice());
            }

            public List<LiteralValues.Suggestion> learnedValues() {
               return knowledge.feedback().learnValues ? LiteralValues.suggestions(knowledge.index(), context.connection(),
                  context.dialect(), context.catalog(), context.schema(), statement.sql(), statement.cursor(),
                  System.currentTimeMillis()) : List.of();
            }

            public List<CompletionChoices.Choice> temporal() {
               return temporalChoices(context, statement);
            }

            public List<CompletionChoices.Choice> opening() {
               var opening = PredictionPipeline.opening(request.analysis(), context.prefix(), request.requested(),
                  editor.getSQLDialect().getCompletionStatementKeywords(), knowledge.statementStarts(request.lineScope()),
                  context.dialect());
               if (opening != null && statement != null && context.endsLine() && PredictionPipeline.selectOpening(request.analysis()))
                  opening = PredictionPipeline.withHabits(opening, request.analysis(), request.requested(),
                     current(context, knowledge.recentContinuations(request.lineScope(), statement.historyPrefix())));
               return withSnippets(opening, request);
            }
         });
      in.owned = route.owned();
      in.ownedType = route.ownedType();
      if (route.resetContinuation()) {
         automaticPickerRevision = -1L;
         continuationContext = null;
      }
      switch (route.path()) {
         case REMAINDER -> publish(request, in, false, false);
         case VALUES -> {
            if (route.list()) {
               cancelMetadata();
               pickerContext = context;
               automaticPicker = !request.requested() || automaticPicker;
               valuePicker = true;
            }
            publish(request, in, route.list(), false);
         }
         case CLOSE_VALUES -> {
            closePicker();
            render(context, request.modelOffset(), null, null, false);
         }
         case OPENING -> {
            cancelMetadata();
            publish(request, in, route.list(), false);
         }
         case NO_STATEMENT -> render(context, request.modelOffset(), null, route.list() ? List.of() : null, false);
         case SUPPRESSED -> {
            trace(PredictionDiagnostics.Outcome.UI_SUPPRESSED, 0);
            render(context, request.modelOffset(), null, null, false);
         }
         case NAMES -> {
            if (route.opens()) {
               pickerContext = context;
               automaticPicker = true;
               // Keys pressed before the list is drawn are treated as pressed against a pending list.
               continuationContext = context;
               automaticPickerRevision = context.revision();
            }
            var resolved = request.withAnalysis(route.analysis());
            gather(in, resolved, route.list());
            publish(resolved, in, route.list(), true);
         }
      }
   }

   /** Learned lines without those whose table or column the metadata in memory proves to be gone. */
   private List<SqlHistory.Suggestion> current(Context context, List<SqlHistory.Suggestion> learned) {
      if (learned.isEmpty()) return learned;
      var session = editor.getExecutionContext();
      var scope = MetadataSuggestions.scope(context.connection(), session);
      // DBeaver reads lower_case_table_names of the server into its MySQL dialect.
      boolean exactTables = context.dialect() != null && context.dialect().toLowerCase(java.util.Locale.ROOT).matches(".*(mysql|mariadb).*")
         && !editor.getSQLDialect().useCaseInsensitiveNameLookup();
      return learned.stream().filter(line -> !SqlCompletionContext.namesGone(line.line(), context.dialect(), exactTables,
         target -> HistoryCapture.METADATA.cached(scope, session, target))).toList();
   }

   private static KnowledgeEngine.Scope lineScope(Context context) {
      return new KnowledgeEngine.Scope(context.connection(), context.dialect(), context.catalog(), context.schema());
   }

   /** #123: a requested list at a statement or select-list opening also holds the templates that fit there. */
   private List<CompletionChoices.Choice> withSnippets(List<CompletionChoices.Choice> opening, RequestContext request) {
      var statement = request.statement();
      var analysis = request.analysis();
      if (opening == null || !request.requested() || automaticPicker || statement == null || analysis == null) return opening;
      var context = request.caret();
      String version = DatabaseCapabilities.snapshot(context.connection(), editor.getExecutionContext(), context.dialect(),
         List.of(), "", metadataReady).version();
      var rows = new java.util.ArrayList<>(opening);
      for (var row : SqlSnippets.at(analysis.syntax(), context.dialect(), version, statement.sql(), statement.cursor()))
         if (rows.stream().noneMatch(existing -> existing.suffix().equals(row.suffix()))) rows.add(row);
      return rows;
   }

   /** Reads metadata, history and dialect facts already in memory into {@code in} and schedules the missing loads. */
   private void gather(RecommendationOrchestrator.Inputs in, RequestContext request, boolean list) {
      var context = request.caret();
      var statement = request.statement();
      var analysis = request.analysis();
      var semantic = request.semantic();
      int modelOffset = request.modelOffset();
      var knowledge = HistoryCapture.KNOWLEDGE;
      var execution = editor.getExecutionContext();
      var dialect = editor.getSQLDialect();
      var scope = new KnowledgeEngine.Scope(context.connection(), context.dialect(),
         HistoryCapture.activeCatalog(execution), context.schema());
      var site = analysis.syntax();
      var target = analysis.target();
      var predicateAliases = CompletionChoices.predicateAliases(analysis);
      var visible = analysis.visibleAliases();
      if (semantic != null && !predicateAliases.isEmpty()) {
         visible = visible.stream().filter(alias -> semantic.aliases().stream().anyMatch(alias::equalsIgnoreCase)).toList();
         predicateAliases = CompletionChoices.predicateAliases(new SqlCompletionContext.Analysis(target, site, visible));
      }
      in.visibleAliases = list ? visible : List.of();
      // A single visible alias right after WHERE is offered inline.
      if (!predicateAliases.isEmpty() && analysis.visibleAliases().size() == 1 && site != null && (site.prefix().equalsIgnoreCase("WHERE")
            || site.prefix().isEmpty() && EditorPredictionEligibility.endsWithWhere(statement.sql(), statement.cursor())))
         in.aliasRule = PredictionPipeline.rule(statement.sql(), statement.cursor(), predicateAliases);
      // Learned line continuations: only at the end of a line.
      List<SqlHistory.Suggestion> continuations = !list || !context.endsLine() || site == null && target == null
            || !predicateAliases.isEmpty() ? List.of()
         : current(context, knowledge.recentContinuations(scope, statement.historyPrefix()));
      if (target == null || !target.tableSearch()) in.continuations = continuations;
      String learnedToken = continuations.isEmpty() ? null : SqlHistory.firstToken(continuations.getFirst().suffix());

      var names = target == null ? null
         : HistoryCapture.METADATA.find(context.connection(), execution, target, learnedToken, metadataReady);
      // #54: in the list only, tables and views found by a fragment of their name.
      var fragments = list && target != null && target.tableSearch()
         ? HistoryCapture.METADATA.fragments(context.connection(), execution, target, metadataReady) : null;
      // 3.1.1 (#68): schemas in an unqualified relation slot.
      var schemas = list && target != null && target.tableSearch() && target.schema() == null
         ? HistoryCapture.METADATA.schemas(context.connection(), execution, target, context.dialect(), metadataReady,
            EditorPredictionEligibility.schemaDiscovery(automaticPicker, target.prefix())) : null;
      var joinSite = !list && nativeAssistActive ? new JoinSuggestions.Query(List.of(), null)
         : JoinSuggestions.query(statement.sql().substring(0, statement.cursor()));
      var joins = joinSite.sites().isEmpty() ? null
         : HistoryCapture.METADATA.findJoin(context.connection(), execution, joinSite.sites(), metadataReady);
      // #33: an unqualified column with two or more visible relations lists each relation's columns.
      var written = list && target == null ? SqlCompletionContext.listSources(statement.sql(), statement.cursor(), context.dialect()) : null;
      // #152: no relation written yet; offer the columns of recently queried ones, in the list only.
      var columnSources = written != null || !list || target != null ? written : SqlCompletionContext.undeclaredSources(
         statement.sql(), statement.cursor(), knowledge.statements(scope, java.util.List.of("SELECT"), "", request.deadline()));
      List<MetadataSuggestions.Result> sourceMetadata = columnSources == null ? List.of() : columnSources.sources().stream()
         .map(source -> HistoryCapture.METADATA.find(context.connection(), execution, new SqlCompletionContext.Target(source.relation(),
            null, SqlCompletionContext.unquoted(columnSources.prefix()), source.localColumns()), null, metadataReady))
         .toList();

      var aliasSite = AliasSuggestions.detect(statement.sql(), statement.cursor());
      MetadataSuggestions.Result aliasMetadata = null;
      if (aliasSite != null && list) {
         var editorAliases = HistoryCapture.SEMANTICS.find(new SemanticAliases.Request(editor, context.revision(), modelOffset),
            metadataReady);
         if (editorAliases.loadIfNeeded() != null) editorAliases.loadIfNeeded().run();
         if (!editorAliases.names().isEmpty()) {
            var used = new java.util.HashSet<>(aliasSite.used());
            for (String name : editorAliases.names()) used.add(name.toLowerCase(java.util.Locale.ROOT));
            aliasSite = new AliasSuggestions.Site(aliasSite.relation(), aliasSite.table(), aliasSite.prefix(),
               java.util.Set.copyOf(used), aliasSite.object(), aliasSite.tableStart(), aliasSite.tableEnd());
         }
         in.declaration = aliasSite;
         in.learnedAliases = knowledge.aliases(scope, aliasSite);
      } else if (aliasSite != null) {
         // Without a list only a learned alias of a verified table is offered.
         var learned = knowledge.aliases(scope, aliasSite);
         var relation = aliasSite.object();
         var defaults = execution == null || execution.getContextDefaults() == null ? null
            : execution.getContextDefaults().getCachedDefault();
         String activeCatalog = defaults == null || defaults.catalogName() == null ? "" : defaults.catalogName();
         if (!learned.isEmpty() && relation != null && (relation.catalog() == null || (relation.catalog().quoted()
               ? relation.catalog().key().equals(activeCatalog) : relation.catalog().key().equalsIgnoreCase(activeCatalog)))) {
            String table = relation.table().quoted() ? "\"" + relation.table().text().replace("\"", "\"\"") + "\""
               : relation.table().text();
            aliasMetadata = HistoryCapture.METADATA.find(context.connection(), execution,
               new SqlCompletionContext.Target(null, relation.schema(), table, null), null, metadataReady);
            var aliases = AliasSuggestions.learned(aliasSite, learned, semantic == null ? List.of() : semantic.aliases(),
               aliasMetadata.names(), aliasMetadata.complete());
            if (!aliases.isEmpty()) {
               String alias = aliases.getFirst();
               in.aliasRule = PredictionPipeline.rule(statement.sql(), statement.cursor(), List.of(new CompletionChoices.Choice(
                  alias.substring(aliasSite.prefix().length()), alias + "  ·  Alias", null, false)));
            }
         }
      }

      var loads = new java.util.ArrayList<Runnable>();
      // On an idle lane the first submission starts immediately. Don't let a fragment scan
      // occupy it before the caret lookup. Schema/fragment discovery is queued behind that lookup.
      if (names != null && names.loadIfNeeded() != null) loads.add(names.loadIfNeeded());
      for (var result : java.util.Arrays.asList(fragments, schemas, joins, aliasMetadata))
         if (result != null && result.loadIfNeeded() != null) loads.add(result.loadIfNeeded());
      for (var result : sourceMetadata) if (result.loadIfNeeded() != null) loads.add(result.loadIfNeeded());
      // Last in the queue, behind the caret lookup: the columns of the relations already written are read in the background, so that "alias." finds them ready.
      for (var relation : SqlCompletionContext.writtenRelations(statement.sql().substring(0, statement.cursor()), 4)) {
            var columns = HistoryCapture.METADATA.find(context.connection(), execution,
               new SqlCompletionContext.Target(relation, null, "", null), null, metadataReady);
         if (columns.loadIfNeeded() != null) loads.add(columns.loadIfNeeded());
      }
      if (!loads.isEmpty()) {
         // Explicit completion already expresses intent. Debounce only automatic requests.
         int delay = request.requested() && !automaticPicker ? 0 : METADATA_DELAY_MS;
         long scheduled = System.nanoTime(), id = latencyId;
         loadMetadata = () -> {
            if (!context.equals(currentContext())) return;
            long wait = System.nanoTime() - scheduled;
            if (LatencyLog.slow(wait))
               LatencyLog.event("timer", id, context.connection(), wait, "delayMs=" + delay
                  + " overrunMs=" + Math.max(0, LatencyLog.ms(wait) - delay) + " loads=" + loads.size());
            LatencyLog.within(id, () -> loads.forEach(Runnable::run));
         };
         display.timerExec(delay, metadataTimer);
      }

      if (names != null) {
         // Columns saved by an earlier session stand in for the live list until it arrives; the answer replaces them.
         in.names = names.names().isEmpty() && target != null && !target.tableSearch() && target.relation() != null
            && names.loadIfNeeded() != null ? names.saved() : names.names();
         in.namesComplete = names.complete();
         in.namesPending = names.loadIfNeeded() != null;
      }
      in.partial = fragments != null && !fragments.complete() || schemas != null && !schemas.complete()
         || sourceMetadata.stream().anyMatch(result -> !result.complete())
         || target != null && target.localColumns() == null && (names == null || !names.complete())
         || !joinSite.sites().isEmpty();
      if (fragments != null) {
         in.fragments = fragments.names();
         in.fragmentsPending = fragments.loadIfNeeded() != null;
      }
      if (schemas != null) {
         in.schemas = schemas.names();
         in.schemasPending = schemas.loadIfNeeded() != null;
      }
      // #86 (ADR-001): saved table names of an opted-in connection; each is checked live before it is inserted.
      if (list && target != null && target.tableSearch()) {
         in.saved = HistoryCapture.METADATA.saved(context.connection(), execution, target, metadataReady);
         if (names != null && !names.saved().isEmpty())
            in.saved = java.util.stream.Stream.concat(names.saved().stream(), in.saved.stream()).distinct().toList();
      }
      in.sources = columnSources;
      in.sourceNames = sourceMetadata.stream().map(MetadataSuggestions.Result::names).toList();
      in.sourcesPending = sourceMetadata.stream().anyMatch(result -> result.loadIfNeeded() != null);
      if (joins != null) {
         in.joins = joins.names();
         in.joinsPending = joins.loadIfNeeded() != null;
         in.leftExpression = joinSite.leftExpression();
         // #18: only a single foreign key is offered inline.
         String foreignKey = in.joinsPending ? null : JoinSuggestions.inlinePredicate(joins.names(), joinSite.leftExpression());
         if (foreignKey != null) in.joinRule = PredictionPipeline.rule(statement.sql(), statement.cursor(),
            List.of(new CompletionChoices.Choice(foreignKey, foreignKey + "  ·  Foreign key", null, false)));
      }
      if (site != null && site.slot() == SqlSyntax.Slot.START)
         in.statementKeywords = List.copyOf(dialect.getCompletionStatementKeywords());
      if (site != null && site.slot() == SqlSyntax.Slot.EXPRESSION && !site.prefix().isEmpty())
         in.dialectMatches = List.copyOf(dialect.getMatchedKeywords(site.prefix()));
      in.statementStarts = knowledge.statementStarts(scope);
      if (site != null && SqlSyntax.dialectTemplatePrefix(site.prefix())) {
         var template = SqlSyntax.dialectTemplate(PredictionEngine.context(context.connection(), context.dialect(), context.schema(),
            statement.sql(), statement.cursor(), ""));
         if (template != null) in.templateRule = List.of(template);
      }
      in.capabilities = DatabaseCapabilities.snapshot(context.connection(), execution, context.dialect(),
         list && site != null && site.prefix().length() >= 2 ? List.copyOf(dialect.getFunctions()) : List.of(),
         site == null ? "" : site.prefix(), metadataReady);
      in.arguments = arguments(context, statement, target, columnSources, in);
      in.snippets = list && !automaticPicker;
   }

   /** The signature of the call around the caret, with the column types already cached; missing ones are loaded. */
   private IdentifierProvider.Arguments arguments(Context context, EditorStatement statement, SqlCompletionContext.Target target,
         SqlCompletionContext.Sources sources, RecommendationOrchestrator.Inputs in) {
      var call = SqlCompletionContext.functionCall(statement.sql(), statement.cursor());
      if (call == null) return IdentifierProvider.Arguments.NONE;
      var execution = editor.getExecutionContext();
      var signature = DatabaseCapabilities.snapshot(context.connection(), execution, context.dialect(), List.of(), call.name(),
         metadataReady).arguments(call);
      if (signature == null) return IdentifierProvider.Arguments.NONE;
      var refs = new java.util.ArrayList<ColumnInspector.Ref>();
      if (target != null && target.relation() != null && target.localColumns() == null && target.parts() == null)
         for (String name : in.names) refs.add(new ColumnInspector.Ref(target.relation(), name));
      if (sources != null)
         for (int i = 0; i < in.sourceNames.size(); i++)
            for (String name : in.sourceNames.get(i)) refs.add(new ColumnInspector.Ref(sources.sources().get(i).relation(), name));
      var types = new java.util.HashMap<ColumnInspector.Ref, String>();
      int pending = 0;
      for (var ref : refs) {
         var info = HistoryCapture.INSPECTOR.cachedInfo(execution, ref);
         if (info != null) types.put(ref, info.typeName());
         else if (pending++ < 8) HistoryCapture.INSPECTOR.inspect(execution, ref,
            loaded -> { if (!loaded.typeName().isBlank()) metadataReady.run(); });
      }
      return new IdentifierProvider.Arguments(signature, types::get);
   }

   /** Runs the orchestrator off the UI thread and renders its snapshot if this revision is still current. */
   private void publish(RequestContext captured, RecommendationOrchestrator.Inputs in, boolean list, boolean predict) {
      var context = captured.caret();
      var statement = captured.statement();
      var analysis = captured.analysis();
      var semantic = captured.semantic();
      int modelOffset = captured.modelOffset();
      long deadline = captured.deadline();
      long generation = predictionGeneration;
      long traceId = diagnosticId, traceStart = diagnosticStart;
      var familiar = list && in.owned == null
         ? HistoryCapture.KNOWLEDGE.familiarity(captured.lineScope(), viewer.getDocument(), modelOffset) : Familiarity.NONE;
      var scope = MetadataSuggestions.scope(context.connection(), editor.getExecutionContext());
      var graph = HistoryCapture.KNOWLEDGE.relations(captured.lineScope());
      String sql = statement == null ? "" : statement.sql();
      int cursor = statement == null ? 0 : statement.cursor();
      // Learned and statistical continuations: only at the end of a line.
      var inline = predict && context.endsLine() && statement != null
         ? SqlCompletionContext.analyzeStatement(sql, cursor, false, context.dialect()) : null;
      List<String> keywords = inline == null || inline.syntax() == null || inline.syntax().prefix().isBlank() ? List.of()
         : List.copyOf(editor.getSQLDialect().getMatchedKeywords(inline.syntax().prefix()));
      var previous = previousPrediction;
      // Inline predictions name only functions the server reported, not the dialect's word list the list also shows.
      var reported = inline == null ? null : DatabaseCapabilities.snapshot(context.connection(), editor.getExecutionContext(),
         context.dialect(), List.of(), inline.syntax() == null ? "" : inline.syntax().prefix(), metadataReady);
      String prefix = partial(sql, cursor, analysis, in.sources);
      String typed = context.offset() > 0 ? widget.getText(context.offset() - 1, context.offset() - 1) : "";
      var ui = display;
      // #170: the worker reads the principal of this editor's session as it is now, not whatever another editor selected last.
      var inPrincipal = Principals.use(editor.getExecutionContext());
      var stamp = stamp(context.connection());
      CompletionSession.GENERATIONS.incrementAndGet();
      long id = latencyId, resolved = resolvedAt, submitted = System.nanoTime();
      prediction = predictor.submit(inPrincipal.apply(() -> {
         long ranking = System.nanoTime();
         // A list is complete; replay and the model always work within the time budget.
         long limit = deadline == Long.MAX_VALUE
            ? System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(RankingConfig.TIME_BUDGET_MS) : deadline;
         String function = "";
         if (inline != null) {
            in.sequence = new SequenceProvider(new PredictionPipeline.Request(context.connection(), context.dialect(),
               context.catalog(), context.schema(), sql, cursor, statement.completeStart(),
               (modelOffset - cursor) + ":" + context.catalog() + "\0" + context.schema(), inline, List.copyOf(in.names),
               in.namesComplete, semantic, keywords, reported, current -> HistoryCapture.METADATA.cached(scope, current),
               graph, HistoryCapture.ENGINE, previous, limit, false, System.currentTimeMillis(), traceId, context.revision(),
               traceStart));
            var engine = PredictionEngine.context(context.connection(), context.dialect(), context.schema(), sql, cursor, "");
            if (engine != null) function = reported.best(engine, limit);
         }
         var request = captured.ranking(prefix, familiar, list, list ? Long.MAX_VALUE : limit);
         var rules = new RecommendationOrchestrator.Rules(list, list ? LIST_LIMIT : 0, context.endsLine(),
            EditorPredictionEligibility.continuesName(typed), function);
         var offer = new RecommendationOrchestrator(RecommendationOrchestrator.providers(in)).offer(request, rules);
         if (Thread.currentThread().isInterrupted() || ui.isDisposed()) return;
         long posted = System.nanoTime();
         ui.asyncExec(() -> {
            long rendering = System.nanoTime();
            if (!currentPrediction(context, generation)) {
               PredictionDiagnostics.record(traceId, context.revision(), PredictionDiagnostics.Outcome.STALE_CONTEXT,
                  PredictionDiagnostics.Source.NONE, 0, 0, traceStart);
               return;
            }
            if (in.sequence != null) loadReplayMetadata(context, generation, in.sequence.missing());
            var top = offer.inline();
            var result = top == null || in.sequence == null ? null : in.sequence.result(top.insertion());
            var engine = result == null ? null
               : PredictionEngine.context(context.connection(), context.dialect(), context.schema(), sql, cursor, "");
            previousPrediction = engine == null ? null : new PredictionEngine.Previous(engine, result);
            var rows = list ? CompletionCase.rows(SurfaceSelector.listRows(in.arguments.signature(), offer.rows(), prefix),
               context.prefix(), keywordCase()) : null;
            boolean loading = in.namesPending || in.fragmentsPending || in.schemasPending || in.joinsPending || in.sourcesPending;
            var ghost = top == null ? null : RecommendationOrchestrator.choice(top);
            // #172: a ghost carried over by typing is replaced by a better one, never by nothing or by less of itself.
            if (preview != null && preview.context().equals(context) && (rebased || loading) && unchangedScope(context)
                  && (ghost == null || preview.choice().suffix().startsWith(ghost.suffix()))) ghost = preview.choice();
            // While lookups are pending, a narrowed list does not lose rows it already shows.
            var kept = loading && rebased && picker != null && rows != null && context.equals(pickerContext) ? picker.shown() : null;
            if (kept != null && kept.stream().map(CompletionChoices.Choice::label).toList()
                  .containsAll(rows.stream().map(CompletionChoices.Choice::label).toList())) rows = kept;
            var live = rows != null && automaticPicker ? actionable(context, rows) : rows;
            boolean spent = rows != null && SurfaceSelector.spent(rows, live);
            // #148: a list left with the name already typed closes now, also while lookups are pending.
            render(context, modelOffset, ghost, live, loading && !spent);
            long end = System.nanoTime();
            if (LatencyLog.slow(end - traceStart))
               LatencyLog.event("editor", id, context.connection(), end - traceStart,
                  "analysisMs=" + LatencyLog.ms(resolved - traceStart) + " gatherMs=" + LatencyLog.ms(submitted - resolved)
                  + " workerWaitMs=" + LatencyLog.ms(ranking - submitted) + " rankMs=" + LatencyLog.ms(posted - ranking)
                  + " uiWaitMs=" + LatencyLog.ms(rendering - posted) + " renderMs=" + LatencyLog.ms(end - rendering)
                  + " pending=" + loading + " rows=" + (live == null ? 0 : live.size()));
            if (spent) spentList = context;
            rebased = false;
            // Only opening keywords and verified names can be known to be complete.
            boolean complete = !loading && !in.knowledgePending
               // Functions are never loaded where no word of the grammar can stand, so they are not awaited there.
               && offer.snapshot().pendingProviders().stream().allMatch(name -> name.equals("functions")
                  && (analysis == null || analysis.syntax() == null))
               && offer.snapshot().ranked().size() < LIST_LIMIT
               && offer.snapshot().ranked().stream().noneMatch(c -> c.sources().contains(Recommendation.Source.SAVED_METADATA))
               && (predict ? prefix.length() >= 2 && !in.partial && (in.sequence == null || in.sequence.missing().isEmpty())
                     && in.arguments.signature() == null
                  : in.owned != null && in.ownedType == Recommendation.Type.KEYWORD);
            session = CompletionSession.start(context, stamp, preview == null ? null : preview.choice(),
               new CompletionSession.Computed(request, offer.snapshot().ranked(), offer.inlineEdits(), rules,
                  in.arguments.signature(), complete, !predict && in.owned != null), session);
         });
      }));
   }

   /** The partial token before the caret, as the providers' replacing rows count it. */
   private static String partial(String sql, int cursor, SqlCompletionContext.Analysis analysis, SqlCompletionContext.Sources sources) {
      String prefix = analysis != null && analysis.target() != null ? analysis.target().prefix()
         : sources != null ? sources.prefix() : analysis != null && analysis.syntax() != null ? analysis.syntax().prefix() : "";
      return sql.substring(0, cursor).endsWith(prefix) ? prefix : "";
   }

   private void loadReplayMetadata(Context context, long generation, java.util.Set<SqlCompletionContext.Target> missing) {
      var ui = display;
      Runnable ready = () -> {
         if (!ui.isDisposed()) ui.asyncExec(() -> {
            if (currentPrediction(context, generation)) scheduleRefresh();
         });
      };
      for (var need : missing) {
         var metadata = HistoryCapture.METADATA.find(context.connection(), editor.getExecutionContext(), need, null, ready);
         if (metadata.loadIfNeeded() != null) metadata.loadIfNeeded().run();
      }
   }

   /**
    * Current date or instant and an editable literal for a comparison against a temporal column (#30), from the
    * column's declared JDBC type only; the type is read once through cached metadata, never by querying data.
    */
   private List<CompletionChoices.Choice> temporalChoices(Context context, EditorStatement statement) {
      String wrapped = LiteralValues.wrappedDateValue(statement.sql(), statement.cursor());
      if (wrapped != null)
         return TemporalExpressions.suggestions(context.dialect(), TemporalExpressions.Kind.DATE, wrapped,
               statement.sql().substring(statement.cursor()), java.time.LocalDate.now()).stream()
            .map(offer -> new CompletionChoices.Choice(offer.insertion(),
               offer.expression().text() + "  ·  " + offer.expression().detail(), null, false, null, 0, null, TemporalExpressions.MARK))
            .toList();
      var column = LiteralValues.comparedColumn(statement.sql(), statement.cursor());
      String typed = column == null ? null : LiteralValues.typedValue(statement.sql(), statement.cursor());
      if (typed == null || editor == null) return List.of();
      var execution = editor.getExecutionContext();
      var info = HistoryCapture.INSPECTOR.cachedInfo(execution, column);
      if (info == null) {
         HistoryCapture.INSPECTOR.inspect(execution, column, loaded -> {
            if (TemporalExpressions.kind(loaded.type(), loaded.typeName()) != null || description(loaded.text()) != null) metadataReady.run();
         });
         return List.of();
      }
      var kind = TemporalExpressions.kind(info.type(), info.typeName());
      String right = statement.sql().substring(statement.cursor());
      var offers = kind != null ? TemporalExpressions.suggestions(context.dialect(), kind, typed, right, java.time.LocalDate.now(),
            LiteralValues.comparison(statement.sql(), statement.cursor()))
         : TemporalExpressions.described(info.type(), description(info.text()), typed, right, java.time.LocalDate.now());
      return offers.stream()
         .map(offer -> new CompletionChoices.Choice(offer.insertion(),
            offer.expression().text() + "  ·  " + offer.expression().detail(), null, false, null, 0, null, TemporalExpressions.MARK))
         .toList();
   }

   /** The column description line of {@link ColumnInspector.Info#text()}, or null. */
   private static String description(String text) {
      if (text == null) return null;
      int at = text.indexOf("Description: ");
      if (at < 0) return null;
      int end = text.indexOf('\n', at);
      return text.substring(at + 13, end < 0 ? text.length() : end);
   }

   private void cancelPrediction() {
      predictionGeneration++;
      if (prediction != null) prediction.cancel(true);
      if (prediction instanceof Runnable task) predictor.remove(task);
      prediction = null;
   }

   private boolean currentPrediction(Context context, long generation) {
      return enabled && widget != null && !widget.isDisposed() && generation == predictionGeneration
         && PredictionEngine.current(generation, predictionGeneration, context, currentContext(), dismissed);
   }

   /**
    * Draws one snapshot on both surfaces: {@code inline} (null for none) and {@code rows} (null without a list). The
    * picker keeps the row the user selected across updates.
    */
   private void render(Context context, int modelOffset, CompletionChoices.Choice inline, List<CompletionChoices.Choice> rows,
         boolean loading) {
      if (inline != null) show(context, inline, modelOffset);
      else clearPreview();
      if (rows != null) {
         if (SurfaceSelector.closesAutomaticList(automaticPicker, loading, rows)) {
            closePicker();
            return;
         }
         showPicker(context, rows, loading);
         return;
      }
      trace(inline == null ? PredictionDiagnostics.Outcome.NO_CANDIDATE
         : preview == null ? PredictionDiagnostics.Outcome.UI_SUPPRESSED
         : PredictionDiagnostics.Outcome.DELIVERED, inline == null ? 0 : 1);
   }

   private EditorStatement editorStatement(int modelOffset) {
      EditorSnapshot snapshot = editorSnapshot(modelOffset);
      return snapshot == null ? null : snapshot.resolve();
   }

   private EditorSnapshot editorSnapshot(int modelOffset) {
      IDocument document = viewer.getDocument();
      if (document == null || modelOffset < 0 || modelOffset > document.getLength()) return null;
      int start = Math.max(0, modelOffset - SqlCompletionContext.WINDOW);
      int end = Math.min(document.getLength(), modelOffset + SqlCompletionContext.WINDOW);
      try {
         String window = document.get(start, end - start);
         int safeAfter = 0;
         if (start > 0) {
            if (!(document instanceof IDocumentExtension3 partitioned)
                  || partitioned.getDocumentPartitioner(SQLParserPartitions.SQL_PARTITIONING) == null) {
               retryPartition();
               return null;
            }
            var dialect = editor.getSQLDialect();
            boolean postgres = dialect.getDialectId().toLowerCase(java.util.Locale.ROOT).contains("postgres");
            if (postgresPartitions != null && (!postgres
                  || !postgresPartitions.matches(document, dialect, editor.getDataSource()))) {
               postgresPartitions.close();
               postgresPartitions = null;
            }
            org.eclipse.jface.text.ITypedRegion region;
            if (postgres) {
               if (postgresPartitions == null) {
                  postgresPartitions = new PostgresPartitions(document, dialect, editor.getDataSource(),
                     editor.getSyntaxManager(), () -> display.asyncExec(() -> {
                        if (enabled && widget != null && !widget.isDisposed()) scheduleRefresh();
                     }));
               }
               region = postgresPartitions.request(start);
               if (region == null) return null;
            } else {
               region = partitioned.getPartition(SQLParserPartitions.SQL_PARTITIONING, start, false);
            }
            if (region == null || !WindowPartition.recognizedType(region.getType())) {
               retryPartition();
               return null;
            }
            var protectedWindow = WindowPartition.protect(window, modelOffset - start, start, region);
            if (protectedWindow == null) return null;
            window = protectedWindow.text();
            safeAfter = protectedWindow.safeAfter();
         }
         return new EditorSnapshot(window, modelOffset - start, start == 0, safeAfter,
            editor.getSQLDialect(), editor.getSyntaxManager().getPreferenceStore());
      } catch (BadLocationException | BadPartitioningException e) {
         retryPartition();
         return null;
      }
   }

   private void retryPartition() {
      if (partitionRetryRevision == revision) return;
      long requested = revision;
      partitionRetryRevision = requested;
      display.timerExec(150, () -> {
         if (enabled && widget != null && !widget.isDisposed() && revision == requested) scheduleRefresh();
      });
   }

   /** The dialect id syntax is decided by: StarRocks behind the MySQL driver reads as StarRocks once the server said so. */
   private String syntaxDialectId() {
      DBPDataSourceContainer container = editor.getDataSourceContainer();
      return ServerFlavor.dialectId(container == null ? null : container.getId(), editor.getExecutionContext(),
         editor.getSQLDialect().getDialectId());
   }

   private record EditorSnapshot(String sql, int cursor, boolean completeStart, int safeAfter,
         org.jkiss.dbeaver.model.sql.SQLDialect dialect,
         org.jkiss.dbeaver.model.preferences.DBPPreferenceStore preferences) {
      EditorStatement resolve() {
         var statement = PredictionPipeline.statement(sql, cursor, completeStart, safeAfter, dialect);
         return statement == null ? null : new EditorStatement(statement.sql(), statement.cursor(), statement.completeStart());
      }
   }

   record EditorStatement(String sql, int cursor, boolean completeStart) {
      String historyPrefix() {
         return SqlCompletionContext.historyPrefix(sql.substring(0, cursor), completeStart);
      }
   }

   private GhostTextAddIn.Context currentContext() {
      return currentContext(false);
   }

   private GhostTextAddIn.Context currentContext(boolean acceptingFromPicker) {
      if (EditorPredictionEligibility.singleCaret(this.widget.isFocusControl() || this.picker != null
            || acceptingFromPicker && this.editor.getSite().getPage().getActiveEditor() == this.editor,
         this.widget.getEditable(), this.widget.getBlockSelection(), this.widget.getSelectionRanges().length,
         this.widget.getSelectionCount())) {
         int var1 = this.widget.getCaretOffset();
         int var2 = this.widget.getLineAtOffset(var1);
         int var3 = this.widget.getOffsetAtLine(var2);
         if (!this.widget.getClientArea().contains(this.widget.getLocationAtOffset(var1))) {
            return null;
         }
         int length = this.widget.getCharCount();
         String next = var1 < length ? this.widget.getTextRange(var1, 1) : "";
         if (!next.isEmpty() && Character.isJavaIdentifierPart(next.charAt(0))) {
            return null;
         }
         int prefixStart = Math.max(var3, var1 - SqlHistory.MAX_LINE_LENGTH);
         String prefix = this.widget.getTextRange(prefixStart, var1 - prefixStart);
         // Closing brackets the editor inserted itself are no text of the user: ghost text still counts as at the end of the line.
         boolean endsLine = next.isEmpty() || next.equals("\n") || next.equals("\r") || closersOnly(restOfLine(var2, var1));
         DBPDataSourceContainer connection = this.editor.getDataSourceContainer();
         return new GhostTextAddIn.Context(connection == null ? null : connection.getId(), var1,
            prefix, endsLine, this.revision, syntaxDialectId(),
            HistoryCapture.activeCatalog(editor.getExecutionContext()),
            HistoryCapture.activeSchema(editor.getExecutionContext()));
      } else {
         return null;
      }
   }

   private static String keywordCase() {
      return GhostPreferences.STORE.getString(GhostPreferences.KEYWORD_CASE);
   }

   private void show(GhostTextAddIn.Context context, CompletionChoices.Choice choice, int modelOffset) {
      choice = CompletionCase.display(choice, context.prefix(), keywordCase(), true);
      if (!context.endsLine()) {
         clearPreview();
         return;
      }
      int firstBreak = choice.suffix().indexOf('\n');
      if (firstBreak >= 0 && preview != null && preview.context().equals(context)
            && preview.choice().equals(choice) && fitsMultilinePreview(context, choice.suffix())) return;
      if (firstBreak >= 0) clearPreview();
      if (firstBreak >= 0 && !reserveMultilinePreview(context, choice.suffix())) {
         if (firstBreak == 0) {
            clearPreview();
            return;
         }
         choice = new CompletionChoices.Choice(choice.suffix().substring(0, firstBreak), choice.label(),
            null, false, null, 0, null, null);
      }
      GhostTextAddIn.Preview next = new GhostTextAddIn.Preview(context, choice, false);
      if (!next.equals(preview)) {
         if (firstBreak < 0) clearPreview();
         preview = next;
         // Painting last: the editor's bracket highlight, drawn at the closing bracket the ghost text covers, must not paint over it.
         if (firstBreak < 0 && !restOfLine(widget.getLineAtOffset(context.offset()), context.offset()).isEmpty()) {
            widget.removePaintListener(painter);
            widget.addPaintListener(painter);
         }
         widget.redraw();
      }
   }

   private int reservedLine = -1;
   private int originalIndent;
   private int reservedPixels;

   private boolean reserveMultilinePreview(Context context, String suffix) {
      if (widget.getWordWrap()) return false;
      int nextLine = widget.getLineAtOffset(context.offset()) + 1;
      if (nextLine == widget.getLineCount()) return fitsMultilinePreview(context, suffix);
      if (widget.isListening(org.eclipse.swt.custom.ST.LineGetStyle)) return false;
      int offset = widget.getOffsetAtLine(nextLine);
      int before = widget.getLocationAtOffset(offset).y;
      int indent = widget.getLineVerticalIndent(nextLine);
      int pixels = (int) suffix.chars().filter(ch -> ch == '\n').count()
         * widget.getLineHeight(context.offset());
      widget.setLineVerticalIndent(nextLine, indent + pixels);
      reservedLine = nextLine;
      originalIndent = indent;
      reservedPixels = pixels;
      trackReservation(offset);
      if (widget.getLocationAtOffset(offset).y - before >= pixels && fitsMultilinePreview(context, suffix)) return true;
      releaseMultilineSpace();
      return false;
   }

   /** Start of the reserved line, kept by the document through every edit; the add-in's only ownership record. */
   private org.eclipse.jface.text.Position reservedAt;
   private IDocument reservedIn;

   private void trackReservation(int widgetOffset) {
      try {
         int model = viewer instanceof ITextViewerExtension5 view ? view.widgetOffset2ModelOffset(widgetOffset) : widgetOffset;
         var document = viewer.getDocument();
         if (document == null || model < 0) return;
         reservedAt = new org.eclipse.jface.text.Position(model, 0);
         document.addPosition(reservedAt);
         reservedIn = document;
      } catch (BadLocationException e) {
         reservedAt = null;
      }
   }

   private void releaseMultilineSpace() {
      int line = reservedLine;
      var at = reservedAt;
      var document = reservedIn;
      reservedLine = -1;
      reservedAt = null;
      reservedIn = null;
      if (at != null && document != null) document.removePosition(at);
      if (line < 0 || widget.isDisposed()) return;
      // #189: a document edit (Delete Line, Cut, Undo, a paste) reaches StyledText before this add-in, which has
      // already moved or dropped the line attributes. The document moved the tracked position with the text: only
      // the line it now starts carries our room, and only if it still holds exactly what this add-in set.
      // A deleted position means the edit removed the reserved line together with its attribute.
      if (at != null) {
         if (at.isDeleted()) return;
         int offset = viewer instanceof ITextViewerExtension5 view ? view.modelOffset2WidgetOffset(at.getOffset()) : at.getOffset();
         if (offset < 0 || offset > widget.getCharCount()) return;
         line = widget.getLineAtOffset(offset);
      }
      if (line < widget.getLineCount() && widget.getLineVerticalIndent(line) == originalIndent + reservedPixels)
         widget.setLineVerticalIndent(line, originalIndent);
   }

   private boolean fitsMultilinePreview(Context context, String suffix) {
      if (widget.getWordWrap()) return false;
      long rows = 1 + suffix.chars().filter(ch -> ch == '\n').count();
      long bottom = widget.getLocationAtOffset(context.offset()).y + rows * widget.getLineHeight(context.offset());
      int nextLine = widget.getLineAtOffset(context.offset()) + 1;
      return bottom <= widget.getClientArea().height && (nextLine == widget.getLineCount()
         || reservedLine == nextLine && bottom <= widget.getLocationAtOffset(widget.getOffsetAtLine(nextLine)).y);
   }

   /** The text of {@code line} right of {@code offset}. */
   private String restOfLine(int line, int offset) {
      String text = widget.getLine(line);
      int column = offset - widget.getOffsetAtLine(line);
      return column >= 0 && column <= text.length() ? text.substring(column) : "";
   }

   /** Only closing brackets, semicolons and blanks, with at least one bracket: what auto-closing leaves after the caret. */
   static boolean closersOnly(String rest) {
      return rest.matches("[ \\t]*\\)[ \\t);]*");
   }

   private void paint(PaintEvent var1) {
      if (this.preview != null && !this.preview.nativePaint() && Objects.equals(this.preview.context(), this.currentContext())) {
         Point var2 = this.widget.getLocationAtOffset(this.preview.context().offset());
         Color var3 = var1.gc.getForeground();
         int var4 = var1.gc.getAlpha();
         var1.gc.setForeground(this.widget.getForeground());
         var1.gc.setAlpha(115);
         String suffix = this.preview.choice().suffix();
         if (suffix.indexOf('\n') < 0) {
            String tail = restOfLine(widget.getLineAtOffset(preview.context().offset()), preview.context().offset());
            if (!tail.isEmpty()) {
               // Closing brackets stay visible: blank them, draw the ghost, then draw them again after it.
               int shift = var1.gc.textExtent(suffix, org.eclipse.swt.SWT.DRAW_TRANSPARENT).x;
               var1.gc.setAlpha(255);
               var1.gc.setBackground(widget.getBackground());
               var1.gc.fillRectangle(var2.x, var2.y, shift + var1.gc.textExtent(tail).x, widget.getLineHeight(preview.context().offset()));
               var1.gc.setAlpha(115);
               var1.gc.drawText(suffix, var2.x, var2.y, true);
               var1.gc.setAlpha(255);
               var1.gc.drawText(tail, var2.x + shift, var2.y, true);
               var1.gc.setAlpha(115);
            } else
            var1.gc.drawText(suffix, var2.x, var2.y, true);
         } else if (fitsMultilinePreview(preview.context(), suffix)) {
            int y = var2.y;
            int lineHeight = widget.getLineHeight(preview.context().offset());
            int x = var2.x;
            for (String line : suffix.split("\n", -1)) {
               var1.gc.drawText(line, x, y, true);
               x = widget.getLeftMargin() - widget.getHorizontalPixel();
               y += lineHeight;
            }
         }
         if (paintedDiagnosticId != diagnosticId) {
            paintedDiagnosticId = diagnosticId;
            trace(PredictionDiagnostics.Outcome.PAINTED, 1);
         }
         var1.gc.setAlpha(var4);
         var1.gc.setForeground(var3);
      }
   }

   private void trace(PredictionDiagnostics.Outcome outcome, int count) {
      PredictionDiagnostics.record(diagnosticId, revision, outcome, PredictionDiagnostics.Source.NONE, count, 0, diagnosticStart);
   }

   private void keyPressed(VerifyEvent event) {
      if (!event.doit || widget == null || widget.isDisposed() || snippetSession) return;
      if (pendingSaved != null) { // #86: typing, Escape or any other key cancels a pending saved-name check
         pendingSaved = null;
         status("");
      }
      if (event.character == ';' || ";".equals(event.text)) trackManualCompletion();
      if (!providerActive) return;

      int key = event.character == '\t' ? SWT.TAB : event.keyCode;
      int modifiers = event.stateMask & SWT.MODIFIER_MASK;
      var focus = picker == null ? null : display.getFocusControl();
      boolean popupFocused = focus != null && focus.getShell() == picker.getShell();
      boolean writable = viewer.isEditable() && widget.getEditable() && !widget.getBlockSelection()
         && widget.getSelectionRanges().length == 2 && widget.getSelectionCount() == 0;
      boolean inlineBesideList = preview != null && preview.context().equals(currentContext()) && modifiers == 0 && key == SWT.TAB;
      if (writable && !popupFocused && automaticPicker && picker != null) {
         if (modifiers == SWT.SHIFT && key == SWT.TAB && picker.loadSamples()) {
            event.doit = false;
            return;
         }
         if (modifiers == 0) {
            if (key == SWT.F2) {
               picker.toggleDetails();
               event.doit = false;
               return;
            }
            if (key == SWT.ESC) {
               dismissed = currentContext();
               clear();
               event.doit = false;
               return;
            }
            if (key == SWT.ARROW_DOWN || key == SWT.ARROW_UP) {
               if (picker.moveSelection(key == SWT.ARROW_DOWN ? 1 : -1)) {
                  event.doit = false;
                  return;
               }
            } else if ((key == SWT.CR || key == SWT.KEYPAD_CR || key == SWT.TAB && !inlineBesideList)
                  && picker.selectedChoice() != null && noOp(picker.selectedChoice())) {
               closePicker(); // #148: accepting would change nothing, so the key stays the editor's
            } else if ((key == SWT.CR || key == SWT.KEYPAD_CR || key == SWT.TAB && !inlineBesideList) && picker.acceptSelection()) {
               event.doit = false;
               return;
            }
         }
      }

      int overloadStep = writable && !popupFocused && picker == null && parameterInfo != null
         ? ParameterInfoPopup.keyboardStep(key, modifiers, parameterInfo.overloads(), nativeAssistActive) : 0;
      if (overloadStep != 0) {
         parameterInfo.step(overloadStep);
         event.doit = false;
         return;
      }

      Preview shown = preview;
      boolean pendingPicker = picker == null && continuationContext != null && automaticPickerRevision == revision;
      Context context = writable && !popupFocused && modifiers == 0 && (shown != null || pendingPicker) ? currentContext() : null;
      boolean visible = shown != null && (shown.choice().suffix().indexOf('\n') < 0 || fitsMultilinePreview(shown.context(), shown.choice().suffix()))
         && (!shown.nativePaint() || inlinePainter != null && inlinePainter.hasContentToShow());
      // #172: a ghost computed before a role, knowledge or connection change is never accepted.
      var action = GhostKeyAcceptance.action(key, modifiers, writable, popupFocused, visible,
         shown != null && shown.context().equals(context) && unchangedScope(context), nativeAssistActive, pendingPicker);
      switch (action) {
         case DISMISS_STALE -> {
            clearPreview();
            answered = null;
            scheduleRefresh();
         }
         case DISMISS -> {
            dismissed = context;
            if (context != null && GhostPreferences.STORE.getBoolean(GhostPreferences.RECORD)) {
               HistoryCapture.FEEDBACK.interaction(context.connection(), FeedbackCollector.UxEvent.DISMISSED);
            }
            clear();
            event.doit = false;
         }
         case ACCEPT_ALL, ACCEPT_NEXT_TOKEN -> {
            if (insert(context, shown.choice(), action == GhostKeyAcceptance.Action.ACCEPT_NEXT_TOKEN)) event.doit = false;
         }
         case PASS_THROUGH -> {
            if (key == SWT.ESC && modifiers == 0 && parameterInfo != null && parameterInfo.visible()) {
               parameterDismissed = parameterCall;
               hideParameterInfo();
               event.doit = false;
            }
         }
      }
   }

   /** #148: accepting the row would change neither text nor caret. */
   private boolean noOp(CompletionChoices.Choice choice) {
      var context = currentContext();
      return context != null && CompletionChoices.noOp(choice, context.prefix(), nextChar(context), context.dialect());
   }

   private List<CompletionChoices.Choice> actionable(Context context, List<CompletionChoices.Choice> rows) {
      return SurfaceSelector.actionable(rows, context.prefix(), nextChar(context), context.dialect());
   }

   private String nextChar(Context context) {
      return context.offset() < widget.getCharCount() ? widget.getTextRange(context.offset(), 1) : "";
   }

   private void trackManualCompletion() {
      if (!GhostPreferences.STORE.getBoolean(GhostPreferences.RECORD)) return;
      Context before = currentContext();
      if (before == null || before.connection() == null) return;
      int offset = viewer instanceof ITextViewerExtension5 view ? view.widgetOffset2ModelOffset(before.offset()) : before.offset();
      display.asyncExec(() -> {
         if (!enabled || revision != before.revision() + 1 || viewer == null) return;
         try {
            if (viewer.getDocument().getChar(offset) != ';') return;
         } catch (BadLocationException ignored) { return; }
         EditorSnapshot snapshot = editorSnapshot(offset);
         if (snapshot == null) return;
         HistoryCapture.FEEDBACK.manuallyDelimited(feedbackId, before.connection(), snapshot.dialect(), snapshot.preferences(),
            HistoryCapture.activeCatalog(editor.getExecutionContext()), before.schema(), snapshot.sql(), snapshot.cursor());
      });
   }

   private void requestPicker() {
      if (!syncProvider() || "off".equals(GhostPreferences.STORE.getString(GhostPreferences.MODE))) return;
      this.display.asyncExec(() -> {
         if (this.enabled && this.widget != null && !this.widget.isDisposed()) {
            if (this.picker != null) {
               if (!this.automaticPicker) {
                  this.picker.focusFilter();
                  return;
               }
               this.closePicker();
            }

            this.widget.setFocus();
            this.dismissed = null;
            this.answered = null; // #148: an explicit request is not answered by what the closed list knew
            this.pickerContext = this.currentContext();
            if (this.pickerContext != null) {
               this.refresh();
            }
         }
      });
   }

   private void showPicker(GhostTextAddIn.Context var1, List<CompletionChoices.Choice> var2, boolean var3) {
      var2 = CompletionCase.rows(var2, var1.prefix(), keywordCase());
      if (this.picker == null) {
         int var4 = var1.offset();
         Point var5 = this.widget.getLocationAtOffset(var4);
         Point var6 = this.widget.toDisplay(var5.x, var5.y + this.widget.getLineHeight(var4));
         Point above = this.widget.toDisplay(var5.x, var5.y);
         this.picker = new SuggestionPicker(this.widget.getShell(), var6, above, var2, !this.automaticPicker, this.editor.getExecutionContext(), var2x -> {
            Context selectedContext = this.pickerContext;
            this.display.asyncExec(() -> {
               if (this.enabled && this.widget != null && !this.widget.isDisposed()) {
                  this.widget.setFocus();
                  if (selectedContext != null && selectedContext.equals(this.currentContext(true)) && unchangedScope(selectedContext)) {
                     this.insert(selectedContext, var2x, false);
                  }
               }
            });
         }, () -> {
            this.picker = null;
            this.pickerContext = null;
            this.automaticPicker = false;
         });
         this.picker.update(var2, var3);
         if (this.automaticPicker) {
            // DBeaver's linked mode (auto-closed quotes) prepends its own key listener later and would take Enter/Tab.
            this.viewer.removeVerifyKeyListener(this.onKey);
            this.viewer.prependVerifyKeyListener(this.onKey);
         }

         try {
            this.picker.open();
         } catch (RuntimeException var8) {
            this.closePicker();
            throw var8;
         }
      } else {
         this.picker.update(var2, var3);
      }
   }

   private void closePicker() {
      if (this.picker != null) {
         this.picker.close();
         CompletionSession.CLOSE_NS.set(System.nanoTime());
         CompletionSession.CLOSE_WALL_MS.set(System.currentTimeMillis());
      }

      this.pickerContext = null;
      this.automaticPicker = false;
      this.valuePicker = false;
      this.spentList = null;
   }

   /** The verified columns of the relations visible at the caret, from cached metadata only (empty while it is cold). */
   private List<String> scopeColumns(Context context) {
      int modelOffset = viewer instanceof ITextViewerExtension5 view ? view.widgetOffset2ModelOffset(context.offset()) : context.offset();
      EditorStatement statement = editorStatement(modelOffset);
      if (statement == null) return List.of();
      var sources = SqlCompletionContext.scopeSources(statement.sql(), statement.cursor(), context.dialect());
      if (sources == null) return List.of();
      var scope = MetadataSuggestions.scope(context.connection(), editor.getExecutionContext());
      if (scope == null) return List.of();
      var columns = new java.util.ArrayList<String>();
      boolean several = sources.sources().size() > 1;
      for (var source : sources.sources()) {
         var cached = HistoryCapture.METADATA.cached(scope, new SqlCompletionContext.Target(source.relation(), null, "", source.localColumns()));
         for (String name : cached.names()) columns.add(several ? source.qualifier() + "." + name : name);
      }
      return columns;
   }

   /** #28: inserts the snippet's skeleton and starts linked editing over its fields; one Undo reverts the whole session. */
   private boolean expandSnippet(Context context, CompletionChoices.Choice choice) {
      if (!viewer.isEditable() || !widget.getEditable()) return false;
      int replace = choice.replace();
      if (replace > context.prefix().length()) return false;
      var expansion = SqlSnippets.expand(choice.suffix());
      List<String> columns = scopeColumns(context);
      int start = context.offset() - replace;
      clear();
      var undo = viewer.getUndoManager();
      if (undo != null) undo.beginCompoundChange();
      String original = viewer.getDocument().get();
      boolean linked = false;
      try {
         widget.replaceTextRange(start, replace, expansion.text());
         widget.setSelection(start + expansion.text().length());
         int base = viewer instanceof ITextViewerExtension5 view ? view.widgetOffset2ModelOffset(start) : start;
         var document = viewer.getDocument();
         var model = new org.eclipse.jface.text.link.LinkedModeModel();
         // A repeated placeholder is one linked group: typed once, mirrored, and Tab stops at it once.
         var groups = new java.util.LinkedHashMap<String, org.eclipse.jface.text.link.LinkedPositionGroup>();
         for (var field : expansion.fields()) {
            var proposals = SqlSnippets.fieldColumns(field.name(), columns).stream()
               .map(column -> (org.eclipse.jface.text.contentassist.ICompletionProposal) new org.eclipse.jface.text.contentassist.CompletionProposal(
                  column, base + field.start(), field.length(), column.length()))
               .toArray(org.eclipse.jface.text.contentassist.ICompletionProposal[]::new);
            var group = groups.computeIfAbsent(field.name(), ignored -> new org.eclipse.jface.text.link.LinkedPositionGroup());
            int sequence = group.getPositions().length == 0 ? groups.size() - 1 : org.eclipse.jface.text.link.LinkedPositionGroup.NO_STOP;
            group.addPosition(new org.eclipse.jface.text.link.ProposalPosition(document, base + field.start(), field.length(), sequence,
               proposals));
         }
         for (var group : groups.values()) model.addGroup(group);
         if (!expansion.fields().isEmpty()) {
            model.forceInstall();
            model.addLinkingListener(new org.eclipse.jface.text.link.ILinkedModeListener() {
               @Override public void left(org.eclipse.jface.text.link.LinkedModeModel left, int flags) {
                  snippetSession = false;
                  var manager = viewer == null ? null : viewer.getUndoManager();
                  if (manager != null) manager.endCompoundChange();
                  if (widget == null || widget.isDisposed()) return;
                  // Not after an outside edit: that edit must stay a separate Undo step.
                  if ((flags & org.eclipse.jface.text.link.ILinkedModeListener.EXTERNAL_MODIFICATION) == 0)
                     widget.getDisplay().asyncExec(() -> singleUndoStep(document, original));
                  scheduleRefresh();
               }
               @Override public void suspend(org.eclipse.jface.text.link.LinkedModeModel suspended) { }
               @Override public void resume(org.eclipse.jface.text.link.LinkedModeModel resumed, int flags) { }
            });
            var ui = new org.eclipse.jface.text.link.LinkedModeUI(model, viewer);
            ui.setExitPosition(viewer, base + expansion.text().length(), 0, Integer.MAX_VALUE);
            snippetSession = true;
            ui.enter();
            linked = true;
         }
      } catch (Exception | LinkageError failed) {
         snippetSession = false; // the skeleton stays as plain text; editing continues normally
      } finally {
         if (!linked && undo != null) undo.endCompoundChange();
      }
      return true;
   }

   /**
    * #142: linked editing ends the undo manager's compound change when it moves between fields (compound changes do not
    * nest), leaving one Undo step per field. After the session: undo back to the text before the snippet, then apply the
    * result as a single edit.
    */
   private void singleUndoStep(org.eclipse.jface.text.IDocument document, String original) {
      var undo = viewer == null || widget == null || widget.isDisposed() || viewer.getDocument() != document ? null : viewer.getUndoManager();
      if (undo == null) return;
      String result = document.get();
      if (result.equals(original)) return;
      var selection = widget.getSelectionRange();
      int steps = 0;
      widget.setRedraw(false);
      try {
         while (steps < 200 && undo.undoable() && !document.get().equals(original)) { undo.undo(); steps++; }
         if (!document.get().equals(original)) {
            while (steps-- > 0 && undo.redoable()) undo.redo(); // history too short: keep the steps as they were
            return;
         }
         int max = Math.min(original.length(), result.length()), head = 0, tail = 0;
         while (head < max && original.charAt(head) == result.charAt(head)) head++;
         while (tail < max - head && original.charAt(original.length() - 1 - tail) == result.charAt(result.length() - 1 - tail)) tail++;
         undo.beginCompoundChange();
         try {
            document.replace(head, original.length() - head - tail, result.substring(head, result.length() - tail));
         } catch (org.eclipse.jface.text.BadLocationException impossible) {
            undo.redo();
         } finally {
            undo.endCompoundChange();
         }
      } finally {
         widget.setSelectionRange(selection.x, selection.y);
         widget.setRedraw(true);
         widget.showSelection();
      }
   }

   private boolean insert(Context context, CompletionChoices.Choice choice, boolean partial) {
      if (SqlSnippets.is(choice)) return !partial && expandSnippet(context, choice);
      if (CompletionChoices.saved(choice)) {
         if (partial || choice.column() == null || choice.column().relation() == null) return false;
         confirmSaved(context, choice);
         return true;
      }
      String suffix = choice.suffix();
      int replace = choice.replace();
      // A replacing choice (#33) is accepted whole, over the identifier typed right before the caret; a quoted one also
      // over its opening quote and an auto-closed quote right of the caret.
      String replaced = replace > 0 && replace <= context.prefix().length() ? context.prefix().substring(context.prefix().length() - replace) : "";
      char quote = SqlCompletionContext.openQuote(replaced);
      boolean quoted = quote != 0 && suffix.endsWith(String.valueOf(SqlCompletionContext.closing(quote)));
      if (replace > 0 && (partial || replace > context.prefix().length()
            || !(quoted ? replaced.substring(1) : replaced).chars()
               .allMatch(c -> Character.isLetterOrDigit(c) || c == '_' || c == '$'))) return false;
      // A name that closes its quote replaces the closing quote the editor added.
      String next = context.offset() < widget.getCharCount() ? widget.getTextRange(context.offset(), 1) : "";
      int right = !partial && suffix.endsWith(next) && CompletionChoices.closesOpenQuote(context.prefix(), next, context.dialect()) ? 1 : 0;
      String fragment = partial ? GhostKeyAcceptance.nextTokenFragment(context.prefix(), suffix) : suffix;
      if (fragment.isEmpty()) return false;
      boolean completed = fragment.length() == suffix.length();
      var edit = CompletionCase.insertion(choice, context.prefix(), fragment, keywordCase());
      String inserted = edit.text();
      replace = edit.replace();
      int offset = context.offset() - replace;
      int before = widget.getCharCount();
      clear();
      var undo = viewer.getUndoManager();
      if (undo != null) undo.beginCompoundChange();
      try {
         widget.replaceTextRange(offset, replace + right, inserted);
         int added = widget.getCharCount() - before + replace + right;
         if (added <= 0) return false;
         int end = offset + added;
         int cursorBack = completed ? Math.min(choice.cursorBack(), added) : 0;
         widget.setSelection(end - cursorBack);
         widget.showSelection();
         if (!completed && added == inserted.length() && widget.getTextRange(offset, added).equals(inserted)) {
            Context after = currentContext();
            if (after != null && after.revision() == context.revision() + 1 && after.offset() == end
                  && Objects.equals(after.connection(), context.connection()) && after.dialect().equals(context.dialect())
                  && Objects.equals(after.catalog(), context.catalog()) && Objects.equals(after.schema(), context.schema())) {
               String remaining = suffix.substring(fragment.length());
               show(after, new CompletionChoices.Choice(remaining, choice.label(), choice.learned(), choice.identifier(),
                  choice.column(), choice.cursorBack(), choice.function(), choice.columnAlias()), end);
               if (preview != null && preview.context().equals(after)) {
                  acceptedRemainder = preview;
                  session = CompletionSession.start(after, stamp(after.connection()), preview.choice(),
                     CompletionSession.Computed.GHOST_ONLY, null);
               }
            }
            scheduleRefresh();
         }
      } finally {
         if (undo != null) undo.endCompoundChange();
      }

      if (!GhostPreferences.STORE.getBoolean(GhostPreferences.RECORD)) return true;
      int caret = widget.getCaretOffset();
      int modelOffset = viewer instanceof ITextViewerExtension5 view ? view.widgetOffset2ModelOffset(caret) : caret;
      EditorStatement confirmed = editorStatement(modelOffset);
      if (confirmed != null && confirmed.historyPrefix() != null) {
         HistoryCapture.FEEDBACK.confirmed(feedbackId, context.connection(), editor.getSQLDialect().getDialectId(),
            HistoryCapture.activeCatalog(editor.getExecutionContext()), HistoryCapture.activeSchema(editor.getExecutionContext()),
            confirmed.historyPrefix(),
            partial ? HistoryIndex.ObservationType.PARTIAL_ACCEPTANCE : HistoryIndex.ObservationType.ACCEPTANCE);
      }
      if (completed && context.connection() != null) {
         indexAccepted(context.connection(), choice);
         if (choice.learned() != null) HistoryCapture.HISTORY.accept(lineScope(context).lines(), choice.learned());
         else if (choice.identifier()) HistoryCapture.HISTORY.acceptIdentifier(lineScope(context).lines(), context.prefix() + inserted);
         else if (confirmed != null && choice.cursorBack() == 0 && confirmed.cursor() >= inserted.length()) {
            int start = confirmed.cursor() - inserted.length();
            if (confirmed.sql().substring(start, confirmed.cursor()).equals(inserted)) {
               String beforeAlias = confirmed.sql().substring(0, start);
               var site = AliasSuggestions.detect(beforeAlias, beforeAlias.length());
               if (site != null && choice.label().equals(site.prefix() + inserted + "  ·  Alias"))
                  HistoryCapture.HISTORY.acceptAlias(context.connection(), site, site.prefix() + inserted, context.dialect(),
                     HistoryCapture.activeCatalog(editor.getExecutionContext()), context.schema());
            }
         }
      }
      return true;
   }

   private void cancelMetadata() {
      this.loadMetadata = null;
      if (this.display != null && !this.display.isDisposed()) {
         this.display.timerExec(-1, this.metadataTimer);
      }
   }

   private void clear() {
      session = null;
      answered = null;
      rebased = false;
      cancelPrediction();
      this.closePicker();
      this.continuationContext = null;
      this.automaticPickerRevision = -1L;
      this.cancelMetadata();
      this.clearPreview();
   }

   private void clearPreview() {
      if (this.preview != null) {
         boolean var1 = this.preview.nativePaint();
         this.preview = null;
         releaseMultilineSpace();
         if (var1) {
            this.inlinePainter.removeHint();
         } else {
            this.widget.redraw();
         }
      }
   }

   /** #86: the saved-name check in flight; any key, a context change or a newer check cancels it. */
   private Object pendingSaved;

   /**
    * #86 (ADR-001): a saved name is checked live (exists, and the current user holds a privilege on it) before
    * anything is inserted. Only when it exists and the editor context is unchanged is it inserted, as a live table.
    */
   private void confirmSaved(Context context, CompletionChoices.Choice choice) {
      var relation = choice.column().relation();
      var execution = editor.getExecutionContext();
      String catalog = HistoryCapture.activeCatalog(execution);
      String schema = relation.schema() != null ? relation.schema().key() : HistoryCapture.activeSchema(execution);
      String name = relation.table().key();
      Object token = new Object();
      pendingSaved = token;
      status("Checking saved name " + name + "… (SQL Ghost Text)");
      MetadataSuggestions.confirm(context.connection(), execution, schema, name).whenComplete((state, error) -> display.asyncExec(() -> {
         if (pendingSaved != token || !enabled || widget == null || widget.isDisposed()) return;
         pendingSaved = null;
         if (state != MetadataSuggestions.Confirmation.EXISTS) {
            status(state == MetadataSuggestions.Confirmation.MISSING
               ? "Not inserted: " + name + " no longer exists or is not accessible (SQL Ghost Text saved name)"
               : "Not inserted: " + name + " could not be checked (SQL Ghost Text saved name)");
            return;
         }
         status("");
         if (!context.equals(currentContext(true))) return;
         insert(context, new CompletionChoices.Choice(choice.suffix(), name + "  ·  Table", null, true, choice.column(), 0, null, null,
            choice.replace()), false);
      }));
   }

   private void status(String message) {
      try {
         editor.getEditorSite().getActionBars().getStatusLineManager().setMessage(message.isEmpty() ? null : message);
      } catch (RuntimeException unavailable) {
         // No status line (embedded editor): the outcome is still safe, only not announced.
      }
   }

   /**
    * #85 (ADR-001): an accepted relation completion is a verified use for the persistent index. The index admits it only
    * if a live lookup in the same verified identity returned it; off unless the datasource is opted in. No I/O here.
    */
   private void indexAccepted(String datasource, CompletionChoices.Choice choice) {
      MetadataIndex index = HistoryCapture.METADATA_INDEX;
      var ref = choice.column();
      if (index == null || ref == null || !ref.table() || ref.relation() == null || ref.relation().table() == null
            || !index.enabled(datasource)) return;
      var relation = ref.relation();
      var context = editor.getExecutionContext();
      String catalog = relation.catalog() != null ? relation.catalog().key() : HistoryCapture.activeCatalog(context);
      String schema = relation.schema() != null ? relation.schema().key() : HistoryCapture.activeSchema(context);
      try {
         index.used(datasource, new MetadataStore.Name(catalog, schema, null, MetadataStore.Kind.TABLE, relation.table().key()),
            MetadataAdmission.Event.ACCEPTED, revision).thenRun(() -> HistoryCapture.METADATA.clearSaved(datasource));
      } catch (RuntimeException ignored) {
         // Optional: completion has already been inserted.
      }
   }

   record Context(String connection, int offset, String prefix, boolean endsLine, long revision, String dialect, String catalog, String schema) {
   }

   private record Preview(GhostTextAddIn.Context context, CompletionChoices.Choice choice, boolean nativePaint) {
   }
}
