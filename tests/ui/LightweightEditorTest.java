package dev.sqlghost;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.TextViewerUndoManager;
import org.eclipse.jface.text.IDocumentExtension3;
import org.eclipse.jface.text.rules.FastPartitioner;
import org.eclipse.jface.text.rules.IPredicateRule;
import org.eclipse.jface.text.rules.MultiLineRule;
import org.eclipse.jface.text.rules.EndOfLineRule;
import org.eclipse.jface.text.rules.RuleBasedPartitionScanner;
import org.eclipse.jface.text.rules.Token;
import org.jkiss.dbeaver.model.sql.parser.SQLParserPartitions;
import org.eclipse.jface.text.contentassist.CompletionProposal;
import org.eclipse.jface.text.contentassist.ContentAssistant;
import org.eclipse.jface.text.contentassist.ContextInformation;
import org.eclipse.jface.text.contentassist.ContextInformationValidator;
import org.eclipse.jface.text.contentassist.ICompletionProposal;
import org.eclipse.jface.text.contentassist.ContentAssistEvent;
import org.eclipse.jface.text.contentassist.ICompletionListener;
import org.eclipse.jface.text.contentassist.IContentAssistProcessor;
import org.eclipse.jface.text.contentassist.IContextInformation;
import org.eclipse.jface.text.contentassist.IContextInformationValidator;
import org.eclipse.jface.text.source.SourceViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.custom.ST;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;

/** SWT/JFace fixture: production prediction and key policy, with a minimal editor adapter. */
public final class LightweightEditorTest {
   private final Display display = new Display();
   private final Shell shell = new Shell(display);
   private final SourceViewer viewer = new SourceViewer(shell, null, SWT.MULTI | SWT.V_SCROLL | SWT.H_SCROLL);
   private final Document document = new Document();
   private final StyledText text = viewer.getTextWidget();
   private final TextViewerUndoManager undo = new TextViewerUndoManager(100);
   private final ContentAssistant assistant = new ContentAssistant();
   private final java.util.concurrent.ExecutorService worker = Executors.newSingleThreadExecutor();
   private final SqlHistory history = new SqlHistory();
   private final HistoryIndex index = new HistoryIndex();
   private final PredictionEngine engine = new PredictionEngine(index);
   private List<String> metadata = List.of("Album", "Artist");
   private boolean metadataReady = true;
   private String dialect = "sqlite", preview = "";
   private long revision;
   private int previewCaret = -1;
   private int accepted;
   private boolean nativeCompletion;
   private volatile java.util.concurrent.CountDownLatch started, release;

   private LightweightEditorTest() {
      shell.setSize(800, 500);
      viewer.getControl().setBounds(0, 0, 780, 450);
      viewer.setDocument(document);
      var scanner = new RuleBasedPartitionScanner();
      scanner.setPredicateRules(new IPredicateRule[]{
         new MultiLineRule("'", "'", new Token(SQLParserPartitions.CONTENT_TYPE_SQL_STRING)),
         new MultiLineRule("\"", "\"", new Token(SQLParserPartitions.CONTENT_TYPE_SQL_QUOTED)),
         new MultiLineRule("/*", "*/", new Token(SQLParserPartitions.CONTENT_TYPE_SQL_MULTILINE_COMMENT)),
         new EndOfLineRule("--", new Token(SQLParserPartitions.CONTENT_TYPE_SQL_COMMENT))});
      var partitioner = new FastPartitioner(scanner, SQLParserPartitions.SQL_CONTENT_TYPES);
      ((IDocumentExtension3)document).setDocumentPartitioner(SQLParserPartitions.SQL_PARTITIONING, partitioner);
      partitioner.connect(document);
      viewer.setUndoManager(undo);
      undo.connect(viewer);
      text.addModifyListener(e -> display.asyncExec(() -> { if (!text.isDisposed()) schedule(); }));
      text.addCaretListener(e -> {
         if (text.getCaretOffset() != previewCaret) { preview = ""; text.redraw(); schedule(); }
      });
      text.addPaintListener(e -> {
         if (!preview.isEmpty() && text.getCaretOffset() == previewCaret) {
            var point = text.getLocationAtOffset(previewCaret);
            e.gc.setForeground(display.getSystemColor(SWT.COLOR_DARK_GRAY));
            e.gc.drawText(preview, point.x, point.y, true);
         }
      });
      text.addVerifyKeyListener(e -> {
         var action = GhostKeyAcceptance.action(e.keyCode == 0 ? e.character : e.keyCode,
            e.stateMask & SWT.MODIFIER_MASK, text.getEditable(), false, !preview.isEmpty(),
            text.getCaretOffset() == previewCaret, nativeCompletion);
         if (action == GhostKeyAcceptance.Action.DISMISS || action == GhostKeyAcceptance.Action.DISMISS_STALE) {
            preview = ""; text.redraw(); if (action == GhostKeyAcceptance.Action.DISMISS) e.doit = false;
         } else if (action == GhostKeyAcceptance.Action.ACCEPT_ALL || action == GhostKeyAcceptance.Action.ACCEPT_NEXT_TOKEN) {
            String insert = action == GhostKeyAcceptance.Action.ACCEPT_ALL ? preview
               : GhostKeyAcceptance.nextTokenFragment(text.getText().substring(0, text.getCaretOffset()), preview);
            int caret = text.getCaretOffset();
            preview = ""; text.insert(insert); text.setSelection(caret + insert.length()); accepted++; e.doit = false;
         }
      });
      assistant.setContentAssistProcessor(new IContentAssistProcessor() {
         public ICompletionProposal[] computeCompletionProposals(ITextViewer ignored, int offset) {
            String suffix = predict(snapshot(offset), offset - Math.max(0, offset - SqlCompletionContext.WINDOW));
            return suffix.isEmpty() ? new ICompletionProposal[0]
               : new ICompletionProposal[]{new CompletionProposal(suffix, offset, 0, suffix.length(), null,
                  suffix, null, "SQL Ghost Text completion")};
         }
         public IContextInformation[] computeContextInformation(ITextViewer ignored, int offset) {
            String sql = snapshot(offset);
            var call = SqlCompletionContext.functionCall(sql, sql.length());
            if (call == null || !call.name().equals("mock_fn")) return null;
            var function = new DatabaseCapabilities.Descriptor("fixture", "mock_fn", "", DatabaseCapabilities.Kind.SCALAR_FUNCTION,
               "text, integer", "text", DatabaseCapabilities.Source.NATIVE, DatabaseCapabilities.Verification.VERIFIED, "");
            String details = new DatabaseCapabilities.FunctionInfo(List.of(function), call.argumentIndex()).details();
            return new IContextInformation[]{new ContextInformation(function.signature(), details)};
         }
         public char[] getCompletionProposalAutoActivationCharacters() { return null; }
         public char[] getContextInformationAutoActivationCharacters() { return null; }
         public String getErrorMessage() { return null; }
         public IContextInformationValidator getContextInformationValidator() { return new ContextInformationValidator(this); }
      }, IDocument.DEFAULT_CONTENT_TYPE);
      assistant.enableAutoInsert(false);
      assistant.addCompletionListener(new ICompletionListener() {
         public void assistSessionStarted(ContentAssistEvent event) { nativeCompletion = true; }
         public void assistSessionEnded(ContentAssistEvent event) { nativeCompletion = false; }
         public void selectionChanged(ICompletionProposal proposal, boolean smartToggle) {}
      });
      assistant.install(viewer);
      shell.open(); text.setFocus();
   }

   private String snapshot(int offset) {
      try { int start = Math.max(0, offset - SqlCompletionContext.WINDOW); return document.get(start, offset - start); }
      catch (org.eclipse.jface.text.BadLocationException e) { throw new AssertionError(e); }
   }

   private void schedule() {
      long current = ++revision;
      int caret = text.getCaretOffset();
      String sql = snapshot(caret), selectedDialect = dialect;
      int lineStart = sql.length();
      while (lineStart > 0 && !SqlCompletionContext.isLineBreak(sql.charAt(lineStart - 1))) lineStart--;
      boolean eligible = EditorPredictionEligibility.mayPredict(sql.substring(lineStart), sql, sql.length());
      boolean endsLine;
      try { endsLine = caret == document.getLength() || "\n\r".indexOf(document.getChar(caret)) >= 0; }
      catch (org.eclipse.jface.text.BadLocationException e) { throw new AssertionError(e); }
      List<String> names = List.copyOf(metadata);
      boolean completeMetadata = metadataReady;
      worker.submit(() -> {
         String suffix;
         try {
            var block = release;
            if (block != null) { started.countDown(); block.await(); }
            suffix = endsLine && eligible ? predict(sql, sql.length(), selectedDialect, names, completeMetadata) : "";
         }
         catch (Throwable error) { error.printStackTrace(); return; }
         if (!display.isDisposed()) {
            try {
               display.asyncExec(() -> {
                  if (!text.isDisposed() && current == revision && text.getCaretOffset() == caret) {
                     preview = suffix; previewCaret = caret; text.redraw();
                  }
               });
            } catch (org.eclipse.swt.SWTException closed) {
               if (!display.isDisposed()) throw closed;
            }
         }
      });
   }

   private String predict(String sql, int cursor) { return predict(sql, cursor, dialect, metadata, metadataReady); }
   private String predict(String sql, int cursor, String selectedDialect, List<String> names, boolean completeMetadata) {
      var statement = SqlCompletionContext.activeStatement(sql, cursor);
      if (statement == null) return "";
      String active = sql.substring(statement.start(), cursor);
      var analysis = SqlCompletionContext.analyzeStatement(active, active.length(), false);
      if (analysis == null) return "";
      int lineStart = Math.max(active.lastIndexOf('\n'), active.lastIndexOf('\r')) + 1;
      var opening = SqlSyntax.openingChoices(analysis.syntax(), active.substring(lineStart), false, List.of(), Map.of());
      if (opening != null) return opening.isEmpty() ? "" : opening.getFirst().suffix();
      var aliases = CompletionChoices.predicateAliases(analysis);
      if (aliases.size() == 1 && EditorPredictionEligibility.endsWithWhere(active, active.length()))
         return aliases.getFirst().suffix();
      var context = PredictionEngine.context("fixture", selectedDialect, "main", active, active.length(), "editor");
      if (context == null) return "";
      if (analysis.syntax() != null && SqlSyntax.dialectTemplatePrefix(analysis.syntax().prefix())) {
         var template = SqlSyntax.dialectTemplate(context);
         if (template != null) return template.suffix();
      }
      var result = engine.predict(context, state -> engine.distribution(state,
         PredictionEngine.candidates(state, names, List.of(), List.of(), completeMetadata, true), Map.of(), System.currentTimeMillis()), Long.MAX_VALUE);
      return result.insertionText();
   }

   /**
    * #61: the first prediction in a fresh JVM pays class loading and JIT warm-up, which under CPU load exceeded the 5 s
    * UI wait. Run it on the worker before any asserted wait, report its time, and fail loudly (not silently) after 60 s,
    * so the asserted waits below measure editor behavior, not JVM start-up. Installed cold latency is #27's measurement.
    */
   private void warmUp() throws Exception {
      long started = System.nanoTime();
      var first = worker.submit(() -> {
         String opening = predict("SEL", 3);
         predict("SELECT * FROM Al", 16);
         predict("SELECT a. FROM Album a", 9);
         return opening;
      });
      String opening;
      try { opening = first.get(60, TimeUnit.SECONDS); }
      catch (java.util.concurrent.TimeoutException e) { throw new AssertionError("Cold prediction warm-up exceeded 60 s"); }
      if (!opening.equals("ECT")) throw new AssertionError("Warm-up prediction for SEL: '" + opening + "'");
      System.out.printf(java.util.Locale.ROOT, "LIGHTWEIGHT EDITOR: cold prediction warm-up %.0f ms (not asserted; 60 s hard limit)%n",
         (System.nanoTime() - started) / 1e6);
   }

   /** Control and non-ASCII characters made visible, so foreign input in a failure message is not hidden (#61). */
   private static String escaped(String value) {
      var result = new StringBuilder();
      value.codePoints().forEach(c -> result.append(c >= 0x20 && c < 0x7f ? Character.toString(c) : String.format("\\u%04x", c)));
      return result.toString();
   }

   private void waitFor(java.util.function.BooleanSupplier condition) {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
         while (display.readAndDispatch()) { }
         try { Thread.sleep(5); } catch (InterruptedException e) { throw new AssertionError(e); }
      }
      if (!condition.getAsBoolean()) {
         int length = text.getCharCount();
         throw new AssertionError("Timed out: length=" + length + " tail="
            + escaped(text.getTextRange(Math.max(0, length - 120), Math.min(length, 120)))
            + " caret=" + text.getCaretOffset() + " preview=" + escaped(preview) + " focus=" + text.isFocusControl());
      }
   }

   private boolean key(int key) {
      Event event = new Event(); event.type = ST.VerifyKey; event.keyCode = key; event.character = (char)key; event.doit = true;
      text.notifyListeners(ST.VerifyKey, event);
      return event.doit;
   }

   /**
    * #70: true when the editor kept focus across opening the automatic picker; false when the desktop deactivated the whole
    * process meanwhile (no focus control and no active shell), which removes the precondition without implicating the picker.
    * Throws when focus moved to any control or the picker became the active shell.
    */
   static boolean pickerFocusKept(String step, Object before, Object after, Object activeShell, Object popupShell, List<?> popupControls) {
      if (activeShell != null && activeShell == popupShell) throw new AssertionError("Automatic picker must not activate its shell");
      if (after == before) return true;
      if (after == null && activeShell == null && before != null) return false;
      throw new AssertionError(step + " must not take editor focus: before=" + before + " after=" + after
         + (after != null && popupControls.contains(after) ? " (a picker control)" : ""));
   }

   private static void assertPickerColumnFillsViewport(org.eclipse.swt.widgets.Table list) {
      int width = list.getClientArea().width;
      if (list.getColumnCount() != 1 || width <= 0 || list.getColumn(0).getWidth() != width)
         throw new AssertionError("Suggestion cell must fill the table viewport after layout and resize: " + width);
   }

   static void pickerFocusSelfCheck() {
      Object editor = "editor", popupShell = "popup", appShell = "app", filter = "filter";
      if (!pickerFocusKept("check", editor, editor, appShell, popupShell, List.of(filter))) throw new AssertionError("kept focus must pass");
      if (pickerFocusKept("check", editor, null, null, popupShell, List.of(filter))) throw new AssertionError("desktop deactivation must report a lost precondition");
      for (Object[] bad : new Object[][] {{filter, appShell}, {filter, null}, {null, appShell}, {editor, popupShell}}) {
         try { pickerFocusKept("check", editor, bad[0], bad[1], popupShell, List.of(filter)); }
         catch (AssertionError expected) { continue; }
         throw new AssertionError("picker focus or activation must fail: after=" + bad[0] + " active=" + bad[1]);
      }
      // Refresh after an earlier deactivation: still unfocused passes, focus on a picker control fails.
      if (!pickerFocusKept("check", null, null, null, popupShell, List.of(filter))) throw new AssertionError("still deactivated must pass");
      try { pickerFocusKept("check", null, filter, null, popupShell, List.of(filter)); }
      catch (AssertionError expected) { return; }
      throw new AssertionError("focus moving to the picker after a deactivation must fail");
   }

   private static void collectControls(org.eclipse.swt.widgets.Composite root, List<org.eclipse.swt.widgets.Control> controls) {
      for (var control : root.getChildren()) {
         controls.add(control);
         if (control instanceof org.eclipse.swt.widgets.Composite child) collectControls(child, controls);
      }
   }

   private static org.eclipse.swt.widgets.Table role(List<org.eclipse.swt.widgets.Control> controls, String role) {
      return controls.stream().filter(c -> role.equals(c.getData("sqlghost.role")))
         .map(c -> (org.eclipse.swt.widgets.Table)c).findFirst().orElseThrow();
   }

   private void compactPicker() {
      var selected = new java.util.concurrent.atomic.AtomicReference<CompletionChoices.Choice>();
      var activePopup = new java.util.concurrent.atomic.AtomicReference<SuggestionPicker>();
      var acceptedBeforeClose = new java.util.concurrent.atomic.AtomicBoolean();
      var first = new CompletionChoices.Choice("Title", "Title", null, false);
      var second = new CompletionChoices.Choice("Name", "Name", null, false);
      var popup = new SuggestionPicker(shell, text.toDisplay(20, 20), text.toDisplay(20, 4), List.of(first, second), false, null,
         choice -> { selected.set(choice); acceptedBeforeClose.set(!activePopup.get().getShell().isDisposed()); }, () -> {});
      activePopup.set(popup);
      try {
         // #21: a CLI-launched test process is not the active macOS application; activate it before checking focus.
         // When the OS refuses activation (macOS background process), the editor-focus check is impossible here;
         // still require that the picker neither activates nor focuses itself, and leave the live check to MANUAL-ACCEPTANCE.
         shell.forceActive(); text.forceFocus();
         long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
         while (display.getFocusControl() != text && System.nanoTime() < deadline) {
            while (display.readAndDispatch()) { }
            try { Thread.sleep(5); } catch (InterruptedException e) { throw new AssertionError(e); }
         }
         // Let a pending activation finish, or macOS makes the newest window key once it completes.
         long settle = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(300);
         while (System.nanoTime() < settle) {
            while (display.readAndDispatch()) { }
            try { Thread.sleep(5); } catch (InterruptedException e) { throw new AssertionError(e); }
         }
         var focusBefore = display.getFocusControl();
         boolean editorFocused = focusBefore == text;
         if (!editorFocused && focusBefore != null) throw new AssertionError("Fixture focus is on an unexpected control: " + focusBefore);
         if (popup.ready()) throw new AssertionError("#186: a picker that is not open yet must not be ready for keys");
         popup.open();
         while (display.readAndDispatch()) { }
         if (!popup.ready()) throw new AssertionError("#186: an open automatic picker must be ready");
         var focusAfter = display.getFocusControl();
         var popupControls = new java.util.ArrayList<org.eclipse.swt.widgets.Control>();
         collectControls(popup.getShell(), popupControls);
         boolean deactivated = !pickerFocusKept("Automatic picker", focusBefore, focusAfter, display.getActiveShell(), popup.getShell(), popupControls);
         if (!editorFocused || deactivated)
            System.out.println("LIGHTWEIGHT EDITOR: " + (deactivated ? "process deactivated by the desktop during the check (#70)" : "process not activatable")
               + "; editor-focus precondition unavailable, picker non-activation verified");
         var controls = new java.util.ArrayList<org.eclipse.swt.widgets.Control>();
         collectControls(popup.getShell(), controls);
         var filters = controls.stream().filter(c -> c instanceof org.eclipse.swt.widgets.Text).toList();
         if (filters.size() != 1 || filters.getFirst().getVisible()) throw new AssertionError("Automatic picker must hide its filter");
         var list = role(controls, "suggestions");
         if (((org.eclipse.swt.layout.GridData)list.getLayoutData()).heightHint != list.getItemHeight() * 2)
            throw new AssertionError("Automatic picker height must follow its two rows");
         int width = ((org.eclipse.swt.layout.GridData)list.getLayoutData()).widthHint;
         if (width < SuggestionPicker.MIN_WIDTH || width > SuggestionPicker.MAX_WIDTH)
            throw new AssertionError("Automatic picker width out of bounds: " + width);
         assertPickerColumnFillsViewport(list);
         var originalShell = popup.getShell();
         var shellSize = originalShell.getSize();
         originalShell.setSize(shellSize.x + 60, shellSize.y);
         while (display.readAndDispatch()) { }
         assertPickerColumnFillsViewport(list);
         if (!popup.moveSelection(1)) throw new AssertionError("Select second candidate");
         org.eclipse.swt.events.ModifyListener pendingRefresh = event -> popup.suspend();
         text.addModifyListener(pendingRefresh);
         for (char typed : "Na".toCharArray()) {
            int offset = text.getCaretOffset(); text.insert(String.valueOf(typed)); text.setSelection(offset + 1);
         }
         text.removeModifyListener(pendingRefresh);
         if (!document.get().equals("Na") || popup.getShell() != originalShell)
            throw new AssertionError("Rapid typing must preserve the popup and SQL input");
         if (!popup.moveSelection(1) || list.getSelectionIndex() != 1)
            throw new AssertionError("Navigation must not change a stale selection while updating");
         if (!popup.acceptSelection() || selected.get() != null || popup.getShell().isDisposed())
            throw new AssertionError("A pending refresh must not accept stale suggestions");
         popup.update(List.of(new CompletionChoices.Choice("itle", "Title", null, false),
            new CompletionChoices.Choice("ame", "Name", null, false)), false);
         if (popup.getShell() != originalShell || list.getSelectionIndex() != 1)
            throw new AssertionError("Refreshing must preserve the popup and selected candidate");
         // #70 (Codex on #108): after a desktop deactivation the editor stays unfocused; still no picker control may take focus.
         if (!pickerFocusKept("Refresh", deactivated ? null : focusBefore, display.getFocusControl(), display.getActiveShell(), popup.getShell(), popupControls)) {
            System.out.println("LIGHTWEIGHT EDITOR: process deactivated by the desktop during refresh (#70); editor-focus precondition unavailable");
         }
         display.asyncExec(() -> {
            if (PredictionEngine.current(1, 2, "old", "new", null)) popup.update(List.of(first), false);
         });
         while (display.readAndDispatch()) { }
         if (list.getItemCount() != 2 || list.getSelectionIndex() != 1)
            throw new AssertionError("An older result must not replace the current selection");
         var matches = JdbcNames.suffixes(List.of("Title", "Name"), "Ti", null, 8);
         popup.update(CompletionChoices.combine(matches, "Ti", "Column", List.of(), 8), false);
         if (list.getItemCount() != 1 || !list.getItem(0).getText().startsWith("Title"))
            throw new AssertionError("Picker must show only matching columns");
         popup.update(List.of(first, second), false);
         var details = role(controls, "details");
         if (details.isVisible()) throw new AssertionError("Details must start closed");
         popup.toggleDetails();
         if (!details.isVisible()) throw new AssertionError("F2 details must open");
         if (!popup.moveSelection(1) || !popup.acceptSelection() || selected.get() != second || !acceptedBeforeClose.get())
            throw new AssertionError("Picker navigation or acceptance failed");
      } finally { if (popup.getShell() != null && !popup.getShell().isDisposed()) popup.close(); }
      var manual = new SuggestionPicker(shell, text.toDisplay(20, 20), text.toDisplay(20, 4), List.of(first), true, null, ignored -> {}, () -> {});
      try {
         manual.open();
         var controls = new java.util.ArrayList<org.eclipse.swt.widgets.Control>();
         collectControls(manual.getShell(), controls);
         if (controls.stream().filter(c -> c instanceof org.eclipse.swt.widgets.Text).noneMatch(c -> c.getVisible()))
            throw new AssertionError("Manual picker must retain its search field");
         var list = role(controls, "suggestions");
         manual.update(java.util.stream.IntStream.range(0, 15).mapToObj(i ->
            new CompletionChoices.Choice("column_" + i, "column_" + i + "  ·  timestamp with time zone", null, true)).toList(), false);
         while (display.readAndDispatch()) { }
         if (list.getItemCount() != 15 || list.getVerticalBar() == null)
            throw new AssertionError("Long completion list must stay scrollable");
         assertPickerColumnFillsViewport(list);
      } finally { if (manual.getShell() != null && !manual.getShell().isDisposed()) manual.close(); }
      var function = new DatabaseCapabilities.Descriptor("fixture", "mock_fn", "", DatabaseCapabilities.Kind.SCALAR_FUNCTION,
         "text, integer", "text", DatabaseCapabilities.Source.NATIVE, DatabaseCapabilities.Verification.VERIFIED, "");
      var info = new DatabaseCapabilities.FunctionInfo(List.of(function), 1);
      var argument = new CompletionChoices.Choice("", info.summary(), null, false, null, 0, info);
      var parameters = new SuggestionPicker(shell, text.toDisplay(20, 20), text.toDisplay(20, 4), List.of(argument), true,
         null, ignored -> {}, () -> {});
      try {
         parameters.open();
         var controls = new java.util.ArrayList<org.eclipse.swt.widgets.Control>();
         collectControls(parameters.getShell(), controls);
         var row = role(controls, "suggestions").getItem(0).getText();
         if (!row.contains("mock_fn(text, integer)") || !row.contains("Argument 2") || !row.contains("→ text"))
            throw new AssertionError("Parameter row must show signature, active argument and return type: " + row);
         parameters.toggleDetails();
         var detailTable = role(controls, "details");
         if (java.util.Arrays.stream(detailTable.getItems()).noneMatch(item -> item.getText(0).equals("Signature")))
            throw new AssertionError("Function documentation must show the verified signature");
      } finally { if (parameters.getShell() != null && !parameters.getShell().isDisposed()) parameters.close(); }
      var bounds = shell.getMonitor().getClientArea();
      var bottom = new org.eclipse.swt.graphics.Point(bounds.x + 20, bounds.y + bounds.height - 5);
      var top = new org.eclipse.swt.graphics.Point(bottom.x, bottom.y - 20);
      var edge = new SuggestionPicker(shell, bottom, top, List.of(first), false, null, ignored -> {}, () -> {});
      var location = edge.getInitialLocation(new org.eclipse.swt.graphics.Point(100, 100));
      if (location.y != top.y - 100) throw new AssertionError("Picker should open above the cursor near the monitor bottom");
      text.setText(""); text.setSelection(0);
   }

   private void selfTest() throws Exception {
      compactPicker();
      text.setFocus();
      for (char c : "SEL".toCharArray()) { int offset = text.getCaretOffset(); text.insert(String.valueOf(c)); text.setSelection(offset + 1); }
      while (display.readAndDispatch()) { }
      // #61: the one recorded timeout had four characters here; report input from outside the test as such.
      if (!document.get().equals("SEL"))
         throw new AssertionError("Unexpected editor content before the first preview (input from outside the test?): '"
            + escaped(document.get()) + "' focus=" + text.isFocusControl());
      waitFor(() -> preview.equals("ECT"));
      nativeCompletion = true;
      if (!key(SWT.ESC) || !document.get().equals("SEL") || !preview.isEmpty())
         throw new AssertionError("Native completion must receive Escape without inserting ghost text");
      schedule(); waitFor(() -> preview.equals("ECT"));
      if (!key(SWT.TAB) || !document.get().equals("SEL") || !preview.isEmpty())
         throw new AssertionError("Native completion must receive Tab without inserting ghost text");
      nativeCompletion = false; schedule(); waitFor(() -> preview.equals("ECT"));
      key(SWT.TAB); waitFor(() -> document.get().equals("SELECT"));
      if (accepted != 1) throw new AssertionError("Tab was not handled");
      waitFor(() -> preview.equals(" * FROM "));
      key(SWT.ARROW_RIGHT); waitFor(() -> document.get().equals("SELECT *"));
      waitFor(() -> preview.equals(" FROM ")); key(SWT.TAB);
      waitFor(() -> document.get().equals("SELECT * FROM "));
      text.setText("sel"); text.setSelection(3); waitFor(() -> preview.equals("ect"));
      key(SWT.ESC); if (!preview.isEmpty()) throw new AssertionError("Escape did not dismiss");
      text.setText("SELECT * FROM Album a\n\nSEL"); text.setSelection(text.getCharCount()); schedule();
      waitFor(() -> preview.equals("ECT"));
      text.setText("SELECT * FROM Album a\nWHERE a."); text.setSelection(text.getCharCount());
      var analysis = SqlCompletionContext.analyze(document.get(), document.getLength(), false);
      if (analysis == null || !analysis.atQualifiedColumnStart()) throw new AssertionError("Multiline alias context");
      text.setText("SELECT * FROM Album a WHERE\u2028\u00a0"); text.setSelection(text.getCharCount()); schedule();
      waitFor(() -> preview.equals("a."));
      text.setText("SELECT * FROM Al"); text.setSelection(text.getCharCount()); schedule();
      waitFor(() -> preview.equals("bum"));
      text.setText("SELECT x FROM t WHERE x IS N"); text.setSelection(text.getCharCount()); schedule();
      waitFor(() -> previewCaret == text.getCaretOffset() && preview.isEmpty());
      text.setText("SELECT x FROM t WHERE x IS No"); text.setSelection(text.getCharCount()); schedule();
      waitFor(() -> preview.equals("T"));
      text.setText("select x from t limi"); text.setSelection(text.getCharCount()); schedule();
      waitFor(() -> preview.equals("t"));
      key(SWT.TAB); waitFor(() -> document.get().endsWith(" limit"));
      text.setText("select x from t where x = 1 limi"); text.setSelection(text.getCharCount()); schedule();
      waitFor(() -> preview.equals("t"));
      key(SWT.TAB); waitFor(() -> document.get().endsWith("1 limit"));
      metadataReady = false;
      text.setText("SELECT * FROM Album a WHERE a.flag IS TR"); text.setSelection(text.getCharCount()); schedule();
      waitFor(() -> preview.equals("UE"));
      key(SWT.TAB);
      waitFor(() -> document.get().endsWith("IS TRUE"));
      text.setText("select * from Album a where a.flag is f"); text.setSelection(text.getCharCount()); schedule();
      waitFor(() -> preview.equals("alse"));
      key(SWT.TAB);
      waitFor(() -> document.get().endsWith("is false"));
      metadataReady = true;
      text.setText("SEL other"); text.setSelection(3); schedule();
      waitFor(() -> previewCaret == 3 && preview.isEmpty());
      if (!document.get().equals("SEL other")) throw new AssertionError("Middle-of-line SQL changed");
      for (int statements : new int[]{5_000, 50_000}) {
         text.setText("SELECT * FROM Album a;\n\n".repeat(statements) + "SEL"); text.setSelection(text.getCharCount()); schedule();
         waitFor(() -> preview.equals("ECT"));
         if (document.getLength() < statements * 20) throw new AssertionError("Long document truncated");
      }
      started = new java.util.concurrent.CountDownLatch(1); release = new java.util.concurrent.CountDownLatch(1);
      text.setText("SEL"); text.setSelection(3); schedule();
      waitFor(() -> started.getCount() == 0);
      text.setText("sel"); text.setSelection(3); schedule();
      var unblock = release; release = null; unblock.countDown();
      waitFor(() -> preview.equals("ect"));
      undo.reset(); text.setText(""); undo.reset();
      var clipboard = new Clipboard(display);
      try { clipboard.setContents(new Object[]{"SEL"}, new Transfer[]{TextTransfer.getInstance()}); text.paste(); }
      finally { clipboard.dispose(); }
      text.setSelection(3);
      if (!undo.undoable()) throw new AssertionError("Paste-style edit not undoable");
      undo.undo(); if (!document.get().isEmpty()) throw new AssertionError("Undo did not restore document");
      undo.redo(); if (!document.get().equals("SEL")) throw new AssertionError("Redo did not restore edit");
      text.setText("SEL"); text.setSelection(3); schedule(); waitFor(() -> preview.equals("ECT"));
      String result = assistant.showPossibleCompletions();
      if (result != null) throw new AssertionError("ContentAssistant: " + result);
      waitFor(() -> nativeCompletion);
      int priorAcceptances = accepted;
      key(SWT.TAB);
      if (!document.get().equals("SEL") && !document.get().equals("SELECT"))
         throw new AssertionError("Tab corrupted SQL: " + document.get());
      if (document.get().equals("SELECT")) {
         if (accepted != priorAcceptances) throw new AssertionError("Ghost intercepted native completion");
      } else {
         key(SWT.CR);
         waitFor(() -> document.get().equals("SELECT"));
      }
      if (accepted != priorAcceptances) throw new AssertionError("Ghost intercepted native completion");
      text.setText("SELECT mock_fn(lower('x'), "); text.setSelection(text.getCharCount());
      var info = assistant.getContentAssistProcessor(IDocument.DEFAULT_CONTENT_TYPE)
         .computeContextInformation(viewer, text.getCaretOffset());
      if (info == null || !info[0].getInformationDisplayString().contains("Current argument: 2")
            || !info[0].getInformationDisplayString().contains("Result: text"))
         throw new AssertionError("Nested function argument information");
      String contextError = assistant.showContextInformation();
      if (contextError != null) throw new AssertionError("JFace parameter information: " + contextError);
      dialect = "mysql"; text.setText("SELECT x FROM t WHERE x IS DI"); text.setSelection(text.getCharCount()); schedule();
      waitFor(() -> previewCaret == text.getCaretOffset() && preview.isEmpty());
      dialect = "postgresql"; text.setText("SEL"); text.setSelection(3); schedule(); waitFor(() -> preview.equals("ECT"));
      text.setText("select x from t where x is not di"); text.setSelection(text.getCharCount()); schedule();
      waitFor(() -> preview.equals("stinct from "));
      key(SWT.TAB); waitFor(() -> document.get().endsWith("is not distinct from "));
      history.remember("fixture", "SELECT * FROM Album a");
      index.observe("fixture", dialect, "event-1", "SELECT * FROM Album a", System.currentTimeMillis(), HistoryIndex.ObservationType.EXECUTION);
      if (index.stats().observations() != 1) throw new AssertionError("History event not recorded");
      System.out.println("LIGHTWEIGHT EDITOR: editing, async stale guard, keys, metadata, 1 MB, JFace popup, function fixture and dialect switch passed");
   }

   private void completionCaseAndUndo() throws Exception {
      var document = new Document("sel");
      var viewer = new org.eclipse.jface.text.TextViewer(shell, SWT.MULTI);
      viewer.setDocument(document);
      var undo = new TextViewerUndoManager(5);
      viewer.setUndoManager(undo);
      undo.connect(viewer);
      var control = viewer.getTextWidget();
      var addIn = new GhostTextAddIn();
      var widgetField = GhostTextAddIn.class.getDeclaredField("widget");
      widgetField.setAccessible(true);
      widgetField.set(addIn, control);
      var viewerField = GhostTextAddIn.class.getDeclaredField("viewer");
      viewerField.setAccessible(true);
      viewerField.set(addIn, viewer);
      var insert = GhostTextAddIn.class.getDeclaredMethod("insert", GhostTextAddIn.Context.class, CompletionChoices.Choice.class, boolean.class);
      insert.setAccessible(true);
      var store = GhostPreferences.STORE;
      try {
         store.setValue(GhostPreferences.RECORD, false);
         store.setValue(GhostPreferences.KEYWORD_CASE, "upper");
         control.setSelection(3);
         var context = new GhostTextAddIn.Context(null, 3, "sel", true, 0, "sqlite", null, null);
         var proposal = new CompletionChoices.Choice("ect * from ", "select * from  ·  SQL template", null, false);
         if (!(boolean) insert.invoke(addIn, context, proposal, false) || !document.get().equals("SELECT * FROM "))
            throw new AssertionError("Explicit case must include the already typed keyword: " + document.get());
         undo.undo();
         if (!document.get().equals("sel")) throw new AssertionError("Undo must restore the typed casing and remove the continuation");
      } finally {
         store.setToDefault(GhostPreferences.RECORD);
         store.setToDefault(GhostPreferences.KEYWORD_CASE);
         undo.disconnect();
         control.dispose();
      }
   }

   private void multilineReservation() throws Exception {
      String sql = "SELECT id\nSELECT 42";
      var document = new Document(sql);
      var viewer = new org.eclipse.jface.text.TextViewer(shell, SWT.MULTI);
      viewer.setDocument(document);
      var control = viewer.getTextWidget();
      control.setBounds(0, 0, 600, 300);
      int next = control.getOffsetAtLine(1);
      int before = control.getLocationAtOffset(next).y;
      var addIn = new GhostTextAddIn();
      var widgetField = GhostTextAddIn.class.getDeclaredField("widget");
      widgetField.setAccessible(true);
      widgetField.set(addIn, control);
      var viewerField = GhostTextAddIn.class.getDeclaredField("viewer");
      viewerField.setAccessible(true);
      viewerField.set(addIn, viewer);
      var reserve = GhostTextAddIn.class.getDeclaredMethod("reserveMultilinePreview", GhostTextAddIn.Context.class, String.class);
      reserve.setAccessible(true);
      var releaseSpace = GhostTextAddIn.class.getDeclaredMethod("releaseMultilineSpace");
      releaseSpace.setAccessible(true);
      var context = new GhostTextAddIn.Context(null, next - 1, "SELECT id", true, 0, "sqlite", null, null);
      try {
         if (!(boolean) reserve.invoke(addIn, context, "\n  FROM orders")) throw new AssertionError("No reserved space");
         if (control.getLocationAtOffset(next).y - before < control.getLineHeight(0)) throw new AssertionError("SQL could overlap");
      } finally {
         releaseSpace.invoke(addIn);
      }
      if (!sql.equals(control.getText()) || before != control.getLocationAtOffset(next).y)
         throw new AssertionError("Cancellation did not restore layout and SQL");
      // #189: the document edit reaches StyledText before the add-in, which moves or drops the reserved room with the
      // text. Every native command, a host-owned indent of the same size on other lines and a long document.
      int host = control.getLineHeight(0);
      for (String command : new String[] {"delete-line", "delete-selection", "paste", "join-lines", "delete-reserved-line", "undo"}) {
         document.set("SELECT id\nSELECT 42\nSELECT 43\nSELECT 44\nSELECT 45");
         // Host-owned layout on other lines, one with exactly the size of the reservation.
         control.setLineVerticalIndent(3, host);
         control.setLineVerticalIndent(4, 5);
         int second = control.getOffsetAtLine(1);
         var again = new GhostTextAddIn.Context(null, second - 1, "SELECT id", true, 0, "sqlite", null, null);
         if (!(boolean) reserve.invoke(addIn, again, "\n  FROM orders")) throw new AssertionError(command + ": no reserved space");
         switch (command) {
            case "delete-line" -> document.replace(0, second, "");
            case "delete-selection" -> document.replace(4, 12, "");
            case "paste" -> document.replace(second - 1, 0, "\nx\ny\nz");
            case "join-lines" -> document.replace(second - 1, 1, "");
            case "delete-reserved-line" -> document.replace(second, document.getLineLength(1), "");
            default -> { document.replace(0, second, ""); document.replace(0, 0, "SELECT id\n"); }
         }
         releaseSpace.invoke(addIn);
         int rows = control.getLineCount();
         // The host's two indents move with their lines (one has exactly the reservation's size): a third means a
         // phantom line, fewer a host attribute removed.
         int hostLines = 0;
         for (int line = 0; line < rows; line++) {
            int indent = control.getLineVerticalIndent(line);
            if (indent == host || indent == 5) hostLines++;
            else if (indent != 0) throw new AssertionError(command + ": unknown indent on line " + line + " (" + indent + ")");
         }
         if (hostLines != 2) throw new AssertionError(command + ": " + hostLines + " indented lines, expected the host's 2");
      }
      for (int size : new int[] {10_000, 30_000, 100_000}) {
         document.set("SELECT id\n" + "SELECT 1\n".repeat(size));
         for (int line = 3; line < size; line += 1_000) control.setLineVerticalIndent(line, host);
         int second = control.getOffsetAtLine(1);
         var big = new GhostTextAddIn.Context(null, second - 1, "SELECT id", true, 0, "sqlite", null, null);
         if (!(boolean) reserve.invoke(addIn, big, "\n  FROM orders")) throw new AssertionError(size + ": no reserved space");
         document.replace(0, second, "");
         long analyses = CompletionSession.ANALYSES.get() + CompletionSession.GENERATIONS.get() + CompletionSession.INCREMENTAL.get();
         long start = System.nanoTime();
         releaseSpace.invoke(addIn);
         long micros = (System.nanoTime() - start) / 1_000;
         if (analyses != CompletionSession.ANALYSES.get() + CompletionSession.GENERATIONS.get() + CompletionSession.INCREMENTAL.get())
            throw new AssertionError("Releasing the room ran the ranker");
         System.out.println("LIGHTWEIGHT EDITOR: release after Delete Line in " + size + " lines took " + micros + " us");
         if (control.getLineVerticalIndent(0) != 0 || control.getLineVerticalIndent(1) != 0) throw new AssertionError(size + ": phantom room left");
         if (micros > 20_000) throw new AssertionError(size + ": release took " + micros + " us");
      }
      document.set(sql);
      control.addLineStyleListener(event -> {});
      if ((boolean) reserve.invoke(addIn, context, "\n  FROM orders")) throw new AssertionError("Host-managed layout must fall back");
      control.dispose();
      System.out.println("LIGHTWEIGHT EDITOR: native multiline spacing and restoration passed");
   }


   public static void main(String[] args) throws Exception {
      pickerFocusSelfCheck();
      var editor = new LightweightEditorTest();
      try { editor.warmUp(); editor.completionCaseAndUndo(); editor.multilineReservation(); if (args.length == 0) editor.selfTest(); }
      finally { editor.assistant.uninstall(); editor.undo.disconnect(); editor.worker.shutdownNow(); editor.shell.dispose(); editor.display.dispose(); }
   }
}
