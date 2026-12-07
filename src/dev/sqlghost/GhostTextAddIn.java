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
   private SQLEditor editor;
   private TextViewer viewer;
   private IHandlerService handlers;
   private IHandlerActivation showCommand;
   private IHandlerActivation clearCommand;
   private final IPropertyChangeListener preferencesChanged = event -> {
      if (GhostPreferences.MODE.equals(event.getProperty()) || CompletionProvider.KEY.equals(event.getProperty())) {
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
   private GhostTextAddIn.ChoicesAt choices;
   private int selected;
   private long revision;
   private long diagnosticId, diagnosticStart, paintedDiagnosticId;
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
   /** The open automatic list holds learned literal values rather than columns. */
   private boolean valuePicker;
   private ParameterInfoPopup parameterInfo;
   private SqlCompletionContext.FunctionCall parameterCall, parameterDismissed;
   /**
    * Every change of the shown text. Not the widget's Modify event: StyledText sends that only for its own typing, while
    * DBeaver's auto-closed brackets and quotes (linked mode), Undo and other document edits change the text silently.
    */
   private final org.eclipse.jface.text.ITextListener onModify = change -> {
      if (change.getDocumentEvent() == null) return; // a redraw or presentation update, not an edit
      Context previousPicker = automaticPicker ? pickerContext : continuationContext;
      if (preview != null && GhostPreferences.STORE.getBoolean(GhostPreferences.RECORD))
         HistoryCapture.FEEDBACK.interaction(preview.context().connection(), FeedbackCollector.UxEvent.IGNORED);
      this.revision++;
      this.dismissed = null;
      if (automaticPicker && picker != null && previousPicker != null) {
         cancelPrediction();
         choices = null; selected = 0;
         cancelMetadata(); clearPreview();
         picker.suspend();
      } else this.clear();
      this.continuationContext = previousPicker;
      this.automaticPickerRevision = this.revision;
      this.scheduleRefresh();
   };
   private final CaretListener onCaret = var1 -> {
      if (this.preview != null && this.preview.context().offset() != this.widget.getCaretOffset()
         || this.pickerContext != null && this.pickerContext.offset() != this.widget.getCaretOffset()
            && !(automaticPicker && continuationContext != null && automaticPickerRevision == revision)) {
         this.clear();
      }
      if (dismissed != null && dismissed.offset() != widget.getCaretOffset()) dismissed = null;
      this.scheduleRefresh();
   };
   private final org.eclipse.swt.events.VerifyListener beforeTextChange = event -> {
      if (this.reservedLine >= 0) clearPreview();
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
      this.choices = null;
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
         this.display.asyncExec(() -> {
            this.refreshScheduled = false;
            if (this.enabled && this.widget != null && !this.widget.isDisposed()) {
               this.refresh();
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
            if (automaticPicker && automaticPickerRevision == var1.revision() && continuesPicker(continuationContext, var1))
               this.pickerContext = var1;
            else this.closePicker();
         }

         cancelPrediction();
         diagnosticId = PredictionDiagnostics.nextId();
         diagnosticStart = System.nanoTime();
         trace(PredictionDiagnostics.Outcome.START, 0);
         boolean var2 = var1.equals(this.pickerContext);
         int var3 = this.viewer instanceof ITextViewerExtension5 var4 ? var4.widgetOffset2ModelOffset(var1.offset()) : var1.offset();
         EditorSnapshot snapshot = editorSnapshot(var3);
         if (var2 && !automaticPicker) {
            EditorStatement statement = snapshot == null ? null : snapshot.resolve();
            refreshResolved(var1, true, var3, statement, statement == null ? null
               : SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), true), Long.MAX_VALUE, null);
         } else if (snapshot != null && (var2 || EditorPredictionEligibility.mayPredict(var1.prefix(), snapshot.sql(), snapshot.cursor()))) {
            long generation = predictionGeneration;
            long traceId = diagnosticId, traceStart = diagnosticStart;
            var ui = display;
            var syntax = editor.getSyntaxContext();
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(RankingConfig.TIME_BUDGET_MS);
            prediction = predictor.submit(() -> {
               var statement = snapshot.resolve();
               var analysis = statement == null ? null
                  : SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), var2);
               var semantic = var2 || statement == null || System.nanoTime() >= deadline ? null
                  : SemanticAliases.inspect(syntax, snapshot.dialect(), var3, var3 - statement.cursor(), statement.sql());
               if (Thread.currentThread().isInterrupted() || ui.isDisposed()) {
                  PredictionDiagnostics.record(traceId, var1.revision(), PredictionDiagnostics.Outcome.CANCELLED,
                     PredictionDiagnostics.Source.NONE, 0, 0, traceStart);
                  return;
               }
               ui.asyncExec(() -> {
                  if (currentPrediction(var1, generation)) {
                     // A list already open for this keystroke is refreshed here and predicts nothing by itself.
                     boolean openList = var2 && automaticPicker;
                     refreshResolved(var1, var2, var3, statement, analysis, deadline, semantic);
                     if (openList && statement != null) predictBesideList(var1, var3, statement, deadline, semantic);
                  } else PredictionDiagnostics.record(traceId, var1.revision(), PredictionDiagnostics.Outcome.STALE_CONTEXT,
                     PredictionDiagnostics.Source.NONE, 0, 0, traceStart);
               });
            });
         } else {
            hideParameterInfo();
            if (var2 && automaticPicker) closePicker();
            trace(snapshot == null ? PredictionDiagnostics.Outcome.INVALID_CONTEXT : PredictionDiagnostics.Outcome.BLANK_LINE, 0);
            present(var1, var3, List.of(), false, false);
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

   private boolean continuesPicker(Context before, Context after) {
      return before != null && after != null && Objects.equals(before.connection(), after.connection())
         && Objects.equals(before.dialect(), after.dialect()) && Objects.equals(before.catalog(), after.catalog())
         && Objects.equals(before.schema(), after.schema())
         && before.offset() - before.prefix().length() == after.offset() - after.prefix().length()
         && (valuePicker ? after.prefix().startsWith(before.prefix())
            : CompletionChoices.continuesQualifiedPrefix(before.prefix(), after.prefix()));
   }

   private void refreshResolved(Context var1, boolean var2, int var3, EditorStatement statement,
         SqlCompletionContext.Analysis var20, long deadline, SemanticAliases.Scope semantic) {
         updateParameterInfo(var1, statement);
         if (keepsRemainder(acceptedRemainder == null ? null : acceptedRemainder.context(), var1, var2)) {
            present(var1, var3, List.of(acceptedRemainder.choice()), false, false);
            return;
         }
         if (offerValues(var1, var2, var3, statement)) return;
         SqlSyntax.Site site = var20 == null ? null : var20.syntax();
         var opening = PredictionPipeline.opening(var20, var1.prefix(), var2, editor.getSQLDialect().getCompletionStatementKeywords(),
            HistoryCapture.HISTORY.statementStarts(var1.connection()));
         if (opening != null) {
            automaticPickerRevision = -1L;
            continuationContext = null;
            cancelMetadata();
            present(var1, var3, var2 ? opening : validatedRule(statement, opening), var2, false);
            return;
         }
         boolean continuingPicker = var20 != null && (var20.target() != null && (!var20.target().tableSearch() || automaticPicker)
               || var20.target() == null && automaticPicker && statement != null
                  && SqlCompletionContext.columnSources(statement.sql(), statement.cursor()) != null)
            && continuesPicker(continuationContext, var1);
         // 3.1.1 (#69): captured before the reset below; every automatic rule must see the typed revision, not only the dot rule.
         boolean typedThisRevision = this.automaticPickerRevision == var1.revision();
         boolean offerColumnPicker = EditorPredictionEligibility.automaticColumnPicker(var2, nativeAssistActive,
            typedThisRevision, var20, var1.prefix(), continuingPicker);

         if (var2 || !continuingPicker) {
            this.automaticPickerRevision = -1L;
            this.continuationContext = null;
         }
         // 3.1.1: identifier lists also open with SQL to the right, unless the caret is inside a name.
         String nextChar = var1.offset() < widget.getCharCount() ? widget.getText(var1.offset(), var1.offset()) : "";
         boolean identifierBoundary = var1.endsLine() || !EditorPredictionEligibility.continuesName(nextChar);
         // The column list must not depend on learned history: replay would otherwise win and hide it.
         if (offerColumnPicker && identifierBoundary && statement != null) {
            openAutomaticColumnPicker(var1, var3, statement);
            predictBesideList(var1, var3, statement, deadline, semantic);
            return;
         }
         var predicateAliases = CompletionChoices.predicateAliases(var20);
         if (semantic != null && var20 != null && !predicateAliases.isEmpty()) {
            predicateAliases = CompletionChoices.predicateAliases(new SqlCompletionContext.Analysis(var20.target(), var20.syntax(),
               var20.visibleAliases().stream().filter(alias -> semantic.aliases().stream().anyMatch(alias::equalsIgnoreCase)).toList()));
         }
         if (!var2 && statement != null && !predicateAliases.isEmpty() && var20.visibleAliases().size() == 1
               && (site.prefix().equalsIgnoreCase("WHERE") || site.prefix().isEmpty()
                  && EditorPredictionEligibility.endsWithWhere(statement.sql(), statement.cursor()))) {
            present(var1, var3, validatedRule(statement, predicateAliases), false, false);
            return;
         }
         List<SqlHistory.Suggestion> var21 = !var2 || var20 == null || var20.syntax() == null && var20.target() == null
               || !predicateAliases.isEmpty() || !var1.endsLine() ? List.of()
            : HistoryCapture.HISTORY.recentContinuations(var1.connection(), statement.historyPrefix());
         SqlCompletionContext.Target var6 = var20 == null ? null : var20.target();
         String var7 = var21.isEmpty() ? null : SqlHistory.firstToken(var21.getFirst().suffix());
         MetadataSuggestions.Result var8 = var6 == null
            ? null
            : HistoryCapture.METADATA.find(var1.connection(), this.editor.getExecutionContext(), var6, var7, this.metadataReady);
         // #54: in the list only, tables and views found by a fragment of their name.
         MetadataSuggestions.Result fragmentResult = var2 && var6 != null && var6.tableSearch()
            ? HistoryCapture.METADATA.fragments(var1.connection(), this.editor.getExecutionContext(), var6, this.metadataReady) : null;
         // 3.1.1 (#68): schemas in an unqualified relation slot.
         MetadataSuggestions.Result schemaResult = var2 && var6 != null && var6.tableSearch() && var6.schema() == null
            ? HistoryCapture.METADATA.schemas(var1.connection(), this.editor.getExecutionContext(), var6, var1.dialect(), this.metadataReady,
               EditorPredictionEligibility.schemaDiscovery(this.automaticPicker, var6.prefix())) : null;
         AliasSuggestions.Site automaticAliasSite = !var2 && statement != null
            ? AliasSuggestions.detect(statement.sql(), statement.cursor()) : null;
         List<String> automaticLearnedAliases = automaticAliasSite == null ? List.of()
            : HistoryCapture.HISTORY.learnedAliases(var1.connection(), automaticAliasSite, var1.dialect(),
               HistoryCapture.activeCatalog(editor.getExecutionContext()), var1.schema());
         var aliasRelation = automaticAliasSite == null ? null : automaticAliasSite.object();
         var defaults = this.editor.getExecutionContext() == null || this.editor.getExecutionContext().getContextDefaults() == null
            ? null : this.editor.getExecutionContext().getContextDefaults().getCachedDefault();
         String activeCatalog = defaults == null || defaults.catalogName() == null ? "" : defaults.catalogName();
         boolean catalogMatches = aliasRelation != null && (aliasRelation.catalog() == null
            || (aliasRelation.catalog().quoted() ? aliasRelation.catalog().key().equals(activeCatalog)
               : aliasRelation.catalog().key().equalsIgnoreCase(activeCatalog)));
         String tablePrefix = aliasRelation == null ? "" : aliasRelation.table().quoted()
            ? "\"" + aliasRelation.table().text().replace("\"", "\"\"") + "\"" : aliasRelation.table().text();
         var tableTarget = aliasRelation == null ? null
            : new SqlCompletionContext.Target(null, aliasRelation.schema(), tablePrefix, null);
         MetadataSuggestions.Result aliasMetadata = !automaticLearnedAliases.isEmpty() && catalogMatches
            ? HistoryCapture.METADATA.find(var1.connection(), this.editor.getExecutionContext(), tableTarget, null, this.metadataReady)
            : null;
         JoinSuggestions.Query joinSite = statement == null || !var2 && (nativeAssistActive || !var1.endsLine())
            ? new JoinSuggestions.Query(List.of(), null) : JoinSuggestions.query(statement.sql().substring(0, statement.cursor()));
         MetadataSuggestions.Result joinResult = joinSite.sites().isEmpty() ? null
            : HistoryCapture.METADATA.findJoin(var1.connection(), this.editor.getExecutionContext(), joinSite.sites(), this.metadataReady);
         // #33: an unqualified column with two or more visible relations lists each relation's columns.
         SqlCompletionContext.Sources columnSources = var2 && var6 == null && statement != null
            ? SqlCompletionContext.listSources(statement.sql(), statement.cursor()) : null;
         List<MetadataSuggestions.Result> sourceMetadata = columnSources == null ? List.of() : columnSources.sources().stream()
            .map(source -> HistoryCapture.METADATA.find(var1.connection(), this.editor.getExecutionContext(),
               new SqlCompletionContext.Target(source.relation(), null, columnSources.prefix().replace("\"", ""), source.localColumns()), null, this.metadataReady))
            .toList();
         boolean sourcesLoading = sourceMetadata.stream().anyMatch(result -> result.loadIfNeeded() != null);
         boolean joinLoading = joinResult != null && joinResult.loadIfNeeded() != null;
         boolean aliasLoading = aliasMetadata != null && aliasMetadata.loadIfNeeded() != null;
         boolean fragmentLoading = fragmentResult != null && fragmentResult.loadIfNeeded() != null;
         boolean schemaLoading = schemaResult != null && schemaResult.loadIfNeeded() != null;
         boolean var9 = var8 != null && var8.loadIfNeeded() != null || joinLoading || aliasLoading || sourcesLoading || fragmentLoading || schemaLoading;
         if (var9) {
            this.loadMetadata = () -> {
               if (var1.equals(this.currentContext())) {
                  if (var8 != null && var8.loadIfNeeded() != null) var8.loadIfNeeded().run();
                  if (joinLoading) joinResult.loadIfNeeded().run();
                  if (aliasLoading) aliasMetadata.loadIfNeeded().run();
                  for (var result : sourceMetadata) if (result.loadIfNeeded() != null) result.loadIfNeeded().run();
                  if (fragmentLoading) fragmentResult.loadIfNeeded().run();
                  if (schemaLoading) schemaResult.loadIfNeeded().run();
               }
            };
            this.display.timerExec(150, this.metadataTimer);
         }

         if (!var2 && aliasMetadata != null) {
            var aliases = AliasSuggestions.learned(automaticAliasSite, automaticLearnedAliases,
               semantic == null ? List.of() : semantic.aliases(), aliasMetadata.names(), aliasMetadata.complete());
            if (!aliases.isEmpty()) {
               String alias = aliases.getFirst();
               String suffix = alias.substring(automaticAliasSite.prefix().length());
               var valid = validatedRule(statement, List.of(new CompletionChoices.Choice(suffix, alias + "  ·  Alias", null, false)));
               if (!valid.isEmpty()) {
                  present(var1, var3, valid, false, false);
                  return;
               }
            }
         }
         if (!var2 && statement != null && site != null && SqlSyntax.dialectTemplatePrefix(site.prefix()) && System.nanoTime() < deadline) {
            var context = PredictionEngine.context(var1.connection(), var1.dialect(), var1.schema(),
               statement.sql(), statement.cursor(), "");
            var template = SqlSyntax.dialectTemplate(context);
            if (template != null && PredictionEngine.fitsRight(context, template.suffix())) {
               present(var1, var3, List.of(template), false, false);
               return;
            }
         }
         if (!var2 && identifierBoundary && statement != null && var20 != null) {
            boolean offerNameList = offerColumnPicker || EditorPredictionEligibility.automaticNameList(false, nativeAssistActive,
               typedThisRevision,
               SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), true),
               statement.sql().substring(0, statement.cursor()))
               || EditorPredictionEligibility.automaticSourceList(false, nativeAssistActive, typedThisRevision,
                  SqlCompletionContext.columnSources(statement.sql(), statement.cursor()), statement.sql().substring(0, statement.cursor()))
               || EditorPredictionEligibility.automaticEmptySlot(false, nativeAssistActive, typedThisRevision,
                  SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), true),
                  SqlCompletionContext.columnSources(statement.sql(), statement.cursor()), statement.sql().substring(0, statement.cursor()),
                  SqlCompletionContext.projectionStart(statement.sql(), statement.cursor()));
            String foreignKey = joinResult == null || joinLoading ? null : JoinSuggestions.inlinePredicate(joinResult.names(), joinSite.leftExpression());
            var foreignKeyGhost = foreignKey == null ? List.<CompletionChoices.Choice>of()
               : validatedRule(statement, List.of(new CompletionChoices.Choice(foreignKey, foreignKey + "  ·  Foreign key", null, false)));
            // 3.1.1 (#69): an eligible identifier list opens before history replay is consulted; replay must not hide it.
            // The list chooses identifiers; Ghost Text continues the SQL elsewhere (and again after acceptance).
            if (offerNameList) {
               openAutomaticColumnPicker(var1, var3, statement);
               // #120: the list does not hide a valid inline continuation; both are shown and each may be accepted.
               if (var1.endsLine() && !nativeAssistActive) {
                  predict(var1, var3, statement, var20, var8 == null ? List.of() : var8.names(), var8 != null && var8.complete(), deadline,
                     semantic, false, foreignKeyGhost);
               }
               return;
            }
            if (var1.endsLine()) {
               predict(var1, var3, statement, var20, var8 == null ? List.of() : var8.names(), var8 != null && var8.complete(), deadline, semantic,
                  false, foreignKeyGhost);
               return;
            }
         }
         if (!var2 && !var1.endsLine()) trace(PredictionDiagnostics.Outcome.UI_SUPPRESSED, 0);
         if (offerColumnPicker) {
            pickerContext = var1;
            automaticPicker = true;
            var2 = true;
         }
         if (!var2) {
            present(var1, var3, List.of(), false, false);
            return;
         }

         String var10 = var6 == null ? "" : var6.prefix();
         String var11 = var6 != null && var6.tableSearch() ? "Table" : "Column";
         List<SqlHistory.Suggestion> var12 = var6 != null && var6.tableSearch() ? List.of() : var21;
         SqlSyntax.Site var13 = var20 == null ? null : var20.syntax();
         String syntaxContext = statement == null ? var1.prefix() : statement.sql().substring(0, statement.cursor());
         List var15 = SqlSyntax.choices(var13, List.of(), var2, syntaxContext, this.editor.getSQLDialect().getDialectId(),
            var13 != null && var13.slot() == SqlSyntax.Slot.START ? this.editor.getSQLDialect().getCompletionStatementKeywords() : List.of(),
            var13 != null && var13.slot() == SqlSyntax.Slot.EXPRESSION && !var13.prefix().isEmpty()
               ? this.editor.getSQLDialect().getMatchedKeywords(var13.prefix()) : List.of());
         // #28: snippets, in an explicitly opened list only.
         if (var2 && !automaticPicker && var13 != null) {
            int lineEnd = widget.getOffsetAtLine(widget.getLineAtOffset(var1.offset())) + widget.getLine(widget.getLineAtOffset(var1.offset())).length();
            var withSnippets = new java.util.ArrayList<Object>(var15);
            withSnippets.addAll(SqlSnippets.choices(var13, this.editor.getSQLDialect().getDialectId(),
               widget.getTextRange(var1.offset(), Math.max(0, lineEnd - var1.offset())), "lower".equals(SqlHistory.keywordStyle(syntaxContext)), syntaxContext));
            var15 = withSnippets;
         }
         int var16 = var2 ? 96 : 8;
         // Names this document or successful history already used rank first among equal matches.
         Familiarity familiar = Familiarity.of(viewer.getDocument(), var3, HistoryCapture.HISTORY.usedWords(var1.connection()));
         List var17 = var8 == null ? List.of() : (var2 && !var8.names().isEmpty() ? CompletionChoices.familiarSuffixes(var8.names(), var10, var7, var16, familiar) : var8.suffixes());
         List var18 = CompletionChoices.withSyntax(CompletionChoices.combine(var17, var10, var11, var12, var16), var15, var16);
         if (var6 != null && var6.relation() != null && var6.localColumns() == null) {
            List<CompletionChoices.Choice> annotated = new java.util.ArrayList<>();
            for (Object item : var18) {
               CompletionChoices.Choice choice = (CompletionChoices.Choice) item;
               if (choice.identifier()) {
                  String name = var10 + choice.suffix();
                  if (name.startsWith("\"") && name.endsWith("\"")) name = name.substring(1, name.length() - 1).replace("\"\"", "\"");
                  choice = new CompletionChoices.Choice(choice.suffix(), choice.label(), choice.learned(), true,
                     new ColumnInspector.Ref(var6.relation(), name), 0, null, var20.columnAlias());
               }
               annotated.add(choice);
            }
            var18 = annotated;
         } else if (var6 != null && var6.tableSearch()) {
            // Table candidates carry their relation so F2 can show verified table metadata.
            List<CompletionChoices.Choice> annotated = new java.util.ArrayList<>();
            for (Object item : var18) {
               CompletionChoices.Choice choice = (CompletionChoices.Choice) item;
               if (choice.identifier() && choice.column() == null) {
                  String name = var10 + choice.suffix();
                  boolean quoted = name.startsWith("\"") && name.endsWith("\"") && name.length() > 1;
                  if (quoted) name = name.substring(1, name.length() - 1).replace("\"\"", "\"");
                  if (!name.isEmpty() && name.indexOf('.') < 0) choice = new CompletionChoices.Choice(choice.suffix(), choice.label(), choice.learned(), true,
                     new ColumnInspector.Ref(new SqlCompletionContext.Relation(null, var6.schema(), new SqlCompletionContext.Name(name, quoted)), null));
               }
               annotated.add(choice);
            }
            var18 = annotated;
         }
         // #73: names that need quoting are found by the unquoted fragment and inserted quoted.
         if (var2 && var8 != null && var6 != null && !var8.names().isEmpty() && var6.localColumns() == null) {
            boolean tables = var6.tableSearch();
            var18 = CompletionChoices.withSyntax(var18, CompletionChoices.quotedNames(var8.names(), var10, tables ? "Table" : "Column",
               name -> tables ? new ColumnInspector.Ref(new SqlCompletionContext.Relation(null, var6.schema(), new SqlCompletionContext.Name(name, true)), null)
                  : var6.relation() == null ? null : new ColumnInspector.Ref(var6.relation(), name),
               var20 == null ? null : var20.columnAlias(), var16), var16);
         }
         if (fragmentResult != null && !fragmentResult.names().isEmpty())
            var18 = CompletionChoices.withSyntax(var18, CompletionChoices.relationFragments(fragmentResult.names(), var10, var6.schema(), var16, familiar), var16);
         // #86 (ADR-001): saved table names of an opted-in connection, after the live rows, in explicit and automatic lists
         // (the saved names are what a slow server cannot yet give; each is checked live before it is inserted).
         if (var2 && var6 != null && var6.tableSearch()) {
            List<String> saved = HistoryCapture.METADATA.saved(var1.connection(), this.editor.getExecutionContext(), var6, this.metadataReady);
            if (!saved.isEmpty()) {
               var live = new java.util.ArrayList<String>(var8 == null ? List.of() : var8.names());
               if (fragmentResult != null) live.addAll(fragmentResult.names());
               var18 = CompletionChoices.withSyntax(var18, CompletionChoices.savedNames(saved, live, var10, var6.schema(), 8), var16);
            }
         }
         if (schemaResult != null && !schemaResult.names().isEmpty())
            var18 = CompletionChoices.withSyntax(var18, CompletionChoices.schemas(schemaResult.names(), var10, var16), var16);
         if (var8 != null && var6 != null && !var8.names().isEmpty()) {
            // 3.1.1 (#35, #69): column fragments of the resolved relation, and the exact identifier first.
            if (!var6.tableSearch() && var6.relation() != null)
               var18 = CompletionChoices.withSyntax(var18, CompletionChoices.columnFragments(var8.names(), var10, var6.relation(),
                  var20.columnAlias(), var16, familiar), var16);
            var18 = CompletionChoices.exactFirst(var18, var8.names(), var10, var6.tableSearch() ? "Table" : "Column",
               name -> var6.tableSearch()
                  ? new ColumnInspector.Ref(new SqlCompletionContext.Relation(null, var6.schema(), new SqlCompletionContext.Name(name, false)), null)
                  : var6.relation() == null ? null : new ColumnInspector.Ref(var6.relation(), name), var16);
         }
         if (columnSources != null)
            var18 = CompletionChoices.withSyntax(CompletionChoices.sourceColumns(columnSources,
               sourceMetadata.stream().map(MetadataSuggestions.Result::names).toList(), var16, familiar), var18, var16);
         if (statement != null && var6 != null && !var6.tableSearch())
            var18 = CompletionChoices.withSyntax(CompletionChoices.outputAliases(
               SqlCompletionContext.outputAliases(statement.sql(), statement.cursor(), var1.dialect()), var10), var18, var16);
         if (statement != null && var10.isEmpty())
            var18 = CompletionChoices.withSyntax(CompletionChoices.groupingExpressions(
               SqlCompletionContext.ungroupedExpressions(statement.sql(), statement.cursor())), var18, var16);
         CompletionChoices.Choice likeTemplate = SqlSyntax.likeTemplate(var13, var1.prefix());
         if (likeTemplate != null) var18 = CompletionChoices.withSyntax(List.of(likeTemplate), var18, var16);
         if (statement != null && var13 != null && var13.prefix().length() >= 2) {
            var context = PredictionEngine.context(var1.connection(), var1.dialect(), var1.schema(), statement.sql(), statement.cursor(), "");
            var capabilities = DatabaseCapabilities.snapshot(var1.connection(), this.editor.getExecutionContext(), var1.dialect(),
               List.copyOf(this.editor.getSQLDialect().getFunctions()), var13.prefix(), this.metadataReady);
            var18 = CompletionChoices.afterColumns(var18, capabilities.popup(context, deadline), var16);
            var template = SqlSyntax.dialectTemplate(context);
            if (template != null) var18 = CompletionChoices.withSyntax(List.of(template), var18, var16);
         }
         if (statement != null && System.nanoTime() < deadline) {
            var call = SqlCompletionContext.functionCall(statement.sql(), statement.cursor());
            if (call != null) {
               var execution = editor.getExecutionContext();
               var capabilities = DatabaseCapabilities.snapshot(var1.connection(), execution, var1.dialect(),
                  List.of(), call.name(), metadataReady);
               var signature = capabilities.arguments(call);
               if (signature != null) {
                  var arguments = new java.util.ArrayList<CompletionChoices.Choice>();
                  arguments.add(new CompletionChoices.Choice("", signature.summary(), null, false, null, 0, signature));
                  int pending = 0;
                  var context = PredictionEngine.context(var1.connection(), var1.dialect(), var1.schema(),
                     statement.sql(), statement.cursor(), "");
                  for (Object item : var18) {
                     if (System.nanoTime() >= deadline) break;
                     var choice = (CompletionChoices.Choice) item;
                     if (choice.column() == null || choice.column().table() || choice.learned() != null
                           || !PredictionEngine.validInsertion(context, choice.suffix())) continue;
                     var info = HistoryCapture.INSPECTOR.cachedInfo(execution, choice.column());
                     if (info == null) {
                        if (pending++ < 8) HistoryCapture.INSPECTOR.inspect(execution, choice.column(),
                           loaded -> { if (!loaded.typeName().isBlank()) metadataReady.run(); });
                     } else if (signature.compatibility(info.typeName()) == DatabaseCapabilities.Compatibility.COMPATIBLE) {
                        arguments.add(new CompletionChoices.Choice(choice.suffix(), choice.label() + "  ·  Compatible argument",
                           null, true, choice.column(), 0, signature, choice.columnAlias()));
                     }
                  }
                  var18 = CompletionChoices.withSyntax(arguments, var18, var16);
               }
            }
         }
         if (!predicateAliases.isEmpty()) var18 = CompletionChoices.withSyntax(predicateAliases, var18, var16);
         AliasSuggestions.Site aliasSite = statement == null ? null : AliasSuggestions.detect(statement.sql(), statement.cursor());
         if (aliasSite != null) {
            var editorAliases = HistoryCapture.SEMANTICS.find(new SemanticAliases.Request(this.editor, var1.revision(), var3), this.metadataReady);
            if (editorAliases.loadIfNeeded() != null) editorAliases.loadIfNeeded().run();
            if (!editorAliases.names().isEmpty()) {
               java.util.Set<String> used = new java.util.HashSet<>(aliasSite.used());
               for (String name : editorAliases.names()) used.add(name.toLowerCase(java.util.Locale.ROOT));
               aliasSite = new AliasSuggestions.Site(aliasSite.relation(), aliasSite.table(), aliasSite.prefix(),
                  java.util.Set.copyOf(used), aliasSite.object(), aliasSite.tableStart(), aliasSite.tableEnd());
            }
            List<String> learnedAliases = HistoryCapture.HISTORY.learnedAliases(var1.connection(), aliasSite, var1.dialect(),
               HistoryCapture.activeCatalog(editor.getExecutionContext()), var1.schema());
            AliasSuggestions.Site currentAliasSite = aliasSite;
            List<CompletionChoices.Choice> aliasChoices = AliasSuggestions.suggest(currentAliasSite, learnedAliases).stream()
               .map(alias -> new CompletionChoices.Choice(alias.substring(currentAliasSite.prefix().length()), alias + "  ·  Alias", null, false))
               .toList();
            var18 = CompletionChoices.withSyntax(aliasChoices, var18, var16);
         }
         if (joinResult != null && !joinResult.names().isEmpty()) {
            List<CompletionChoices.Choice> joins = joinResult.names().stream()
               .map(condition -> {
                  boolean key = condition.startsWith("F:");
                  String[] parts = condition.substring(2).split("\t", -1);
                  String text = JoinSuggestions.rightSide(parts[0], joinSite.leftExpression());
                  String note = key && parts.length >= 5 ? JoinSuggestions.multiplicationNote(JoinSuggestions.Cardinality.valueOf(parts[2]),
                     parts[3], parts[4], statement.sql()) : "";
                  String indexed = key && parts.length >= 6 ? parts[5] : "";
                  boolean virtual = key && parts.length >= 7 && parts[6].equals("virtual");
                  String label = key ? (virtual ? "  ·  Virtual foreign key" : "  ·  Foreign key") + (parts.length > 1 ? " " + parts[1] : "") + (note.isEmpty() ? "" : "  ·  " + note)
                        + (indexed.isEmpty() ? "" : "  ·  " + indexed)
                     : "  ·  Similar columns (check)";
                  return text == null ? null : new CompletionChoices.Choice(text, text + label, null, false);
               }).filter(java.util.Objects::nonNull).toList();
            var18 = CompletionChoices.withSyntax(joins, var18, var16);
         }
         var known = new java.util.ArrayList<String>(var8 == null ? List.of() : var8.names());
         if (columnSources != null) sourceMetadata.forEach(source -> known.addAll(source.names()));
         present(var1, var3, CompletionChoices.consistentCase(var18, var10.isEmpty() && columnSources != null ? columnSources.prefix() : var10,
            known, var1.dialect()), var2, var9);
   }

   private List<CompletionChoices.Choice> validatedRule(EditorStatement statement, List<CompletionChoices.Choice> choices) {
      return statement == null ? List.of() : PredictionPipeline.rule(statement.sql(), statement.cursor(), choices);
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

   private void predict(Context editorContext, int modelOffset, EditorStatement statement,
         SqlCompletionContext.Analysis analysis, List<String> verifiedNames, boolean completeMetadata, long deadline, SemanticAliases.Scope semantic,
         boolean offerColumnPicker, List<CompletionChoices.Choice> foreignKeyGhost) {
      if (System.nanoTime() >= deadline) {
         trace(PredictionDiagnostics.Outcome.DEADLINE_EXCEEDED, 0);
         if (offerColumnPicker) openAutomaticColumnPicker(editorContext, modelOffset, statement);
         else present(editorContext, modelOffset, foreignKeyGhost, false, false);
         return;
      }
      long generation = predictionGeneration;
      long traceId = diagnosticId, traceStart = diagnosticStart;
      String dialect = editorContext.dialect();
      String schema = editorContext.schema();
      String catalog = editorContext.catalog();
      String statementId = (modelOffset - statement.cursor()) + ":" + catalog + "\0" + schema;
      List<String> keywords = analysis.syntax() == null || analysis.syntax().prefix().isBlank() ? List.of()
         : List.copyOf(editor.getSQLDialect().getMatchedKeywords(analysis.syntax().prefix()));
      var capabilities = DatabaseCapabilities.snapshot(editorContext.connection(), editor.getExecutionContext(), dialect,
         List.of(), analysis.syntax() == null ? "" : analysis.syntax().prefix(), metadataReady);
      var scopeSnapshot = MetadataSuggestions.scope(editorContext.connection(), editor.getExecutionContext());
      var previous = previousPrediction;
      var names = List.copyOf(verifiedNames);
      var graph = HistoryCapture.GRAPH.snapshotGraph(editorContext.connection());
      var ui = display;
      prediction = predictor.submit(() -> {
         var response = PredictionPipeline.predict(new PredictionPipeline.Request(editorContext.connection(), dialect, catalog, schema,
            statement.sql(), statement.cursor(), statement.completeStart(), statementId, analysis, names, completeMetadata, semantic,
            keywords, capabilities, current -> HistoryCapture.METADATA.cached(scopeSnapshot, current), graph, HistoryCapture.ENGINE,
            previous, deadline, offerColumnPicker, System.currentTimeMillis(), traceId, editorContext.revision(), traceStart));
         var context = response.context();
         var result = response.result();
         var missing = response.missing();
         if (Thread.currentThread().isInterrupted() || ui.isDisposed()) return;
         ui.asyncExec(() -> {
            if (!currentPrediction(editorContext, generation)) {
               PredictionDiagnostics.record(traceId, editorContext.revision(), PredictionDiagnostics.Outcome.STALE_CONTEXT,
                  PredictionDiagnostics.Source.NONE, 0, 0, traceStart);
               return;
            }
            Runnable replayMetadataReady = () -> {
               if (!ui.isDisposed()) ui.asyncExec(() -> {
                  if (currentPrediction(editorContext, generation)) scheduleRefresh();
               });
            };
            boolean loadingReplayMetadata = false;
            for (var need : missing) {
               var metadata = HistoryCapture.METADATA.find(editorContext.connection(), editor.getExecutionContext(),
                  need, null, replayMetadataReady);
               if (metadata.loadIfNeeded() != null) {
                  loadingReplayMetadata = true;
                  metadata.loadIfNeeded().run();
               }
            }
            if (result.insertionText().isEmpty()) {
               previousPrediction = null;
               if (offerColumnPicker && !loadingReplayMetadata) {
                  openAutomaticColumnPicker(editorContext, modelOffset, statement);
               } else {
                  if (offerColumnPicker) automaticPickerRevision = editorContext.revision();
                  // History did not continue here: a single verified foreign key may (#18).
                  present(editorContext, modelOffset, offerColumnPicker ? List.of() : foreignKeyGhost, false, false);
               }
            } else {
               continuationContext = null;
               automaticPickerRevision = -1L;
               previousPrediction = new PredictionEngine.Previous(context, result);
               present(editorContext, modelOffset, List.of(new CompletionChoices.Choice(
                  result.insertionText(), result.insertionText(), null, false)), false, false);
            }
         });
      });
   }

   /** Learned literal values: one candidate as Ghost Text, several in the compact list; false when the caret is not at a value. */
   private boolean offerValues(Context context, boolean explicit, int modelOffset, EditorStatement statement) {
      if (statement == null || nativeAssistActive || explicit && automaticPicker && !valuePicker) return false;
      var values = HistoryCapture.FEEDBACK.learnValues ? LiteralValues.suggestions(HistoryCapture.INDEX, context.connection(),
         context.dialect(), context.catalog(), context.schema(), statement.sql(), statement.cursor(), System.currentTimeMillis())
         : List.<LiteralValues.Suggestion>of();
      var choices = new java.util.ArrayList<CompletionChoices.Choice>();
      for (var value : values) choices.add(new CompletionChoices.Choice(value.insertion(), value.value() + "  ·  Value", null, false));
      for (var temporal : temporalChoices(context, statement))
         if (choices.stream().noneMatch(choice -> choice.suffix().equalsIgnoreCase(temporal.suffix()))) choices.add(temporal);
      if (choices.isEmpty()) {
         if (!valuePicker) return false;
         closePicker();
         present(context, modelOffset, List.of(), false, false);
         return true;
      }
      if (choices.size() == 1 && values.size() == 1 && !explicit && context.endsLine()) {
         present(context, modelOffset, choices, false, false);
         return true;
      }
      automaticPickerRevision = -1L;
      continuationContext = null;
      cancelMetadata();
      pickerContext = context;
      automaticPicker = !explicit || automaticPicker;
      valuePicker = true;
      present(context, modelOffset, choices, true, false);
      return true;
   }

   /**
    * Current date or instant and an editable literal for a comparison against a temporal column (#30), from the
    * column's declared JDBC type only; the type is read once through cached metadata, never by querying data.
    */
   private List<CompletionChoices.Choice> temporalChoices(Context context, EditorStatement statement) {
      var column = LiteralValues.comparedColumn(statement.sql(), statement.cursor());
      String typed = column == null ? null : LiteralValues.typedValue(statement.sql(), statement.cursor());
      if (typed == null || editor == null) return List.of();
      var execution = editor.getExecutionContext();
      var info = HistoryCapture.INSPECTOR.cachedInfo(execution, column);
      if (info == null) {
         HistoryCapture.INSPECTOR.inspect(execution, column, loaded -> {
            if (TemporalExpressions.kind(loaded.type(), loaded.typeName()) != null) metadataReady.run();
         });
         return List.of();
      }
      return TemporalExpressions.suggestions(context.dialect(), TemporalExpressions.kind(info.type(), info.typeName()), typed,
            statement.sql().substring(statement.cursor()), java.time.LocalDate.now(),
            LiteralValues.comparison(statement.sql(), statement.cursor())).stream()
         .map(offer -> new CompletionChoices.Choice(offer.insertion(),
            offer.expression().text() + "  ·  " + offer.expression().detail(), null, false))
         .toList();
   }

   /** #120: a list that stays open while a name is typed keeps the inline continuation too. */
   private void predictBesideList(Context context, int modelOffset, EditorStatement statement, long deadline,
         SemanticAliases.Scope semantic) {
      var analysis = SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), false);
      if (!context.endsLine() || nativeAssistActive || analysis == null) return;
      var names = analysis.target() == null ? null : HistoryCapture.METADATA.find(context.connection(),
         editor.getExecutionContext(), analysis.target(), null, metadataReady);
      predict(context, modelOffset, statement, analysis, names == null ? List.of() : names.names(),
         names != null && names.complete(), deadline, semantic, false, List.of());
   }

   private void openAutomaticColumnPicker(Context context, int modelOffset, EditorStatement statement) {
      if (nativeAssistActive) {
         present(context, modelOffset, List.of(), false, false);
         return;
      }
      pickerContext = context;
      automaticPicker = true;
      refreshResolved(context, true, modelOffset, statement,
         SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), true), Long.MAX_VALUE, null);
   }

   private void present(Context context, int modelOffset, List<CompletionChoices.Choice> candidates, boolean pickerOpen, boolean loading) {
      if (pickerOpen) {
         // #120: the list and the inline continuation are shown together; an inline one that is still current is not hidden by the list.
         CompletionChoices.Choice inline = CompletionChoices.inlineBesideList(candidates, context.offset() > 0
            && EditorPredictionEligibility.continuesName(widget.getText(context.offset() - 1, context.offset() - 1)));
         // A predicted continuation already drawn here outranks a name completion, whichever of the two arrives first.
         boolean current = preview != null && preview.context().equals(context);
         if (inline != null && !(current && inline.identifier() && !preview.choice().identifier())) show(context, inline, modelOffset);
         else if (!current) clearPreview();
         // 3.1.1: an automatic list opens only with a selectable identifier; it never shows empty or keyword-only.
         if (automaticPicker && !loading && candidates.stream().noneMatch(CompletionChoices.Choice::identifier)) {
            closePicker();
            return;
         }
         showPicker(context, candidates, loading);
         return;
      }
      // #146: an inline result that arrives after the list of this caret is drawn beside it; an empty one removes nothing.
      if (picker != null && context.equals(pickerContext)) {
         if (!candidates.isEmpty()) show(context, candidates.getFirst(), modelOffset);
         return;
      }
      CompletionChoices.Choice previous =
         choices != null && choices.context().equals(context) && selected > 0 && selected < choices.choices().size()
            ? choices.choices().get(selected) : null;
      choices = candidates.isEmpty() ? null : new ChoicesAt(context, modelOffset, candidates);
      selected = Math.max(0, CompletionChoices.selectionIndex(candidates, previous));
      if (choices == null) clearPreview();
      else showChoice();
      trace(candidates.isEmpty() ? PredictionDiagnostics.Outcome.NO_CANDIDATE
         : preview == null ? PredictionDiagnostics.Outcome.UI_SUPPRESSED
         : PredictionDiagnostics.Outcome.DELIVERED, candidates.size());
   }

   private void showChoice() {
      CompletionChoices.Choice var1 = this.choices.choices().get(this.selected);
      this.show(this.choices.context(), var1, this.choices.modelOffset());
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

   private record EditorSnapshot(String sql, int cursor, boolean completeStart, int safeAfter,
         org.jkiss.dbeaver.model.sql.SQLDialect dialect,
         org.jkiss.dbeaver.model.preferences.DBPPreferenceStore preferences) {
      EditorStatement resolve() {
         var statement = PredictionPipeline.statement(sql, cursor, completeStart, safeAfter, dialect);
         return statement == null ? null : new EditorStatement(statement.sql(), statement.cursor(), statement.completeStart());
      }
   }

   private record EditorStatement(String sql, int cursor, boolean completeStart) {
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
         boolean endsLine = next.isEmpty() || next.equals("\n") || next.equals("\r");
         DBPDataSourceContainer connection = this.editor.getDataSourceContainer();
         return new GhostTextAddIn.Context(connection == null ? null : connection.getId(), var1,
            prefix, endsLine, this.revision, editor.getSQLDialect().getDialectId(),
            HistoryCapture.activeCatalog(editor.getExecutionContext()),
            HistoryCapture.activeSchema(editor.getExecutionContext()));
      } else {
         return null;
      }
   }

   private void show(GhostTextAddIn.Context context, CompletionChoices.Choice choice, int modelOffset) {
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
      if (widget.getLocationAtOffset(offset).y - before >= pixels && fitsMultilinePreview(context, suffix)) return true;
      releaseMultilineSpace();
      return false;
   }

   private void releaseMultilineSpace() {
      int line = reservedLine;
      reservedLine = -1;
      if (line >= 0 && !widget.isDisposed() && line < widget.getLineCount()
            && widget.getLineVerticalIndent(line) == originalIndent + reservedPixels) {
         widget.setLineVerticalIndent(line, originalIndent);
      }
   }

   private boolean fitsMultilinePreview(Context context, String suffix) {
      if (widget.getWordWrap()) return false;
      long rows = 1 + suffix.chars().filter(ch -> ch == '\n').count();
      long bottom = widget.getLocationAtOffset(context.offset()).y + rows * widget.getLineHeight(context.offset());
      int nextLine = widget.getLineAtOffset(context.offset()) + 1;
      return bottom <= widget.getClientArea().height && (nextLine == widget.getLineCount()
         || reservedLine == nextLine && bottom <= widget.getLocationAtOffset(widget.getOffsetAtLine(nextLine)).y);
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
                  && picker.selectedChoice() != null && alreadyTyped(picker.selectedChoice())) {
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
      var action = GhostKeyAcceptance.action(key, modifiers, writable, popupFocused, visible,
         shown != null && shown.context().equals(context), nativeAssistActive, pendingPicker);
      switch (action) {
         case DISMISS_STALE -> clearPreview();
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

   private boolean alreadyTyped(CompletionChoices.Choice choice) {
      int caret = widget.getCaretOffset(), replace = choice.replace();
      return choice.identifier() && replace <= caret
         && choice.suffix().equals(replace == 0 ? "" : widget.getText(caret - replace, caret - 1));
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
            this.pickerContext = this.currentContext();
            if (this.pickerContext != null) {
               this.refresh();
            }
         }
      });
   }

   private void showPicker(GhostTextAddIn.Context var1, List<CompletionChoices.Choice> var2, boolean var3) {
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
                  if (selectedContext != null && selectedContext.equals(this.currentContext(true))) {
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
      }

      this.pickerContext = null;
      this.automaticPicker = false;
      this.valuePicker = false;
   }

   /** The verified columns of the relations visible at the caret, from cached metadata only (empty while it is cold). */
   private List<String> scopeColumns(Context context) {
      int modelOffset = viewer instanceof ITextViewerExtension5 view ? view.widgetOffset2ModelOffset(context.offset()) : context.offset();
      EditorStatement statement = editorStatement(modelOffset);
      if (statement == null) return List.of();
      var sources = SqlCompletionContext.scopeSources(statement.sql(), statement.cursor());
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
         for (var field : expansion.fields()) {
            var proposals = SqlSnippets.fieldColumns(field.name(), columns).stream()
               .map(column -> (org.eclipse.jface.text.contentassist.ICompletionProposal) new org.eclipse.jface.text.contentassist.CompletionProposal(
                  column, base + field.start(), field.length(), column.length()))
               .toArray(org.eclipse.jface.text.contentassist.ICompletionProposal[]::new);
            var group = new org.eclipse.jface.text.link.LinkedPositionGroup();
            group.addPosition(new org.eclipse.jface.text.link.ProposalPosition(document, base + field.start(), field.length(), 0, proposals));
            model.addGroup(group);
         }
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
      boolean quoted = replaced.startsWith("\"") && suffix.endsWith("\"");
      if (replace > 0 && (partial || replace > context.prefix().length()
            || !(quoted ? replaced.substring(1) : replaced).chars()
               .allMatch(c -> Character.isLetterOrDigit(c) || c == '_' || c == '$'))) return false;
      int right = quoted && context.offset() < widget.getCharCount() && widget.getTextRange(context.offset(), 1).equals("\"") ? 1 : 0;
      String inserted = partial ? GhostKeyAcceptance.nextTokenFragment(context.prefix(), suffix) : suffix;
      if (inserted.isEmpty()) return false;
      boolean completed = inserted.length() == suffix.length();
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
               String remaining = suffix.substring(added);
               show(after, new CompletionChoices.Choice(remaining, choice.label(), choice.learned(), choice.identifier(),
                  choice.column(), choice.cursorBack(), choice.function(), choice.columnAlias()), end);
               if (preview != null && preview.context().equals(after)) acceptedRemainder = preview;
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
         if (choice.learned() != null) HistoryCapture.HISTORY.accept(context.connection(), choice.learned());
         else if (choice.identifier()) HistoryCapture.HISTORY.acceptIdentifier(context.connection(), context.prefix() + inserted);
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
      cancelPrediction();
      this.closePicker();
      this.continuationContext = null;
      this.automaticPickerRevision = -1L;
      this.choices = null;
      this.selected = 0;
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

   private record ChoicesAt(GhostTextAddIn.Context context, int modelOffset, List<CompletionChoices.Choice> choices) {
   }

   /**
    * After a partial acceptance the rest of the suggestion was verified for exactly this context, so a refresh
    * keeps it instead of letting a shorter rule (for example the alias after WHERE) replace it.
    */
   static boolean keepsRemainder(Context remainder, Context current, boolean explicit) {
      return !explicit && remainder != null && remainder.equals(current);
   }

   record Context(String connection, int offset, String prefix, boolean endsLine, long revision, String dialect, String catalog, String schema) {
   }

   private record Preview(GhostTextAddIn.Context context, CompletionChoices.Choice choice, boolean nativePaint) {
   }
}
