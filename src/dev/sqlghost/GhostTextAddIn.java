package dev.sqlghost;

import java.io.PrintWriter;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.ITextViewerExtension5;
import org.eclipse.jface.text.TextViewer;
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
import org.eclipse.swt.events.ModifyListener;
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
      if (GhostPreferences.MODE.equals(event.getProperty())) {
         clear();
         scheduleRefresh();
      }
   };
   private StyledText widget;
   private Display display;
   private SQLSuggestionTextPainter inlinePainter;
   private GhostTextAddIn.Preview preview;
   private GhostTextAddIn.ChoicesAt choices;
   private int selected;
   private long revision;
   private long automaticPickerRevision = -1L;
   private GhostTextAddIn.Context dismissed;
   private Runnable loadMetadata;
   private boolean enabled;
   private boolean refreshScheduled;
   private SuggestionPicker picker;
   private GhostTextAddIn.Context pickerContext;
   private boolean automaticPicker;
   private final ModifyListener onModify = var1 -> {
      this.revision++;
      this.dismissed = null;
      this.clear();
      this.automaticPickerRevision = this.revision;
      this.scheduleRefresh();
   };
   private final CaretListener onCaret = var1 -> {
      if (this.preview != null && this.preview.context().offset() != this.widget.getCaretOffset()
         || this.pickerContext != null && this.pickerContext.offset() != this.widget.getCaretOffset()) {
         this.clear();
      }
      this.dismissed = null;
      this.scheduleRefresh();
   };
   private final PaintListener painter = this::paint;
   private final VerifyKeyListener onKey = this::keyPressed;
   private final Listener onFocusIn = var1 -> {
      this.scheduleRefresh();
   };
   private final Listener onFocusOut = var1 -> {
      if (this.pickerContext == null) {
         this.clear();
      }
   };
   private final Runnable metadataTimer = () -> {
      Runnable var1 = this.loadMetadata;
      this.loadMetadata = null;
      if (var1 != null) {
         var1.run();
      }
   };
   private final Runnable metadataReady = () -> {
      if (!this.display.isDisposed()) {
         this.display.asyncExec(() -> {
            if (this.enabled && this.widget != null && !this.widget.isDisposed()) {
               this.scheduleRefresh();
            }
         });
      }
   };

   public void init(SQLEditor var1) {
      this.editor = var1;
      this.enabled = true;
      this.display = var1.getSite().getShell().getDisplay();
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
               this.widget.addModifyListener(this.onModify);
               this.widget.addCaretListener(this.onCaret);
               this.widget.addPaintListener(this.painter);
               this.widget.addListener(15, this.onFocusIn);
               this.widget.addListener(16, this.onFocusOut);
               this.viewer.prependVerifyKeyListener(this.onKey);
               handlers = editor.getSite().getService(IHandlerService.class);
               showCommand = bind("dev.sqlghost.show", this::requestPicker);
               clearCommand = bind("dev.sqlghost.clear", this::clearConnectionHistory);
               GhostPreferences.STORE.addPropertyChangeListener(preferencesChanged);
            }
         }
      }
   }

   public void cleanup(SQLEditor var1) {
      this.enabled = false;
      this.cancelMetadata();
      GhostPreferences.STORE.removePropertyChangeListener(preferencesChanged);
      if (handlers != null) {
         handlers.deactivateHandler(showCommand);
         handlers.deactivateHandler(clearCommand);
      }
      this.closePicker();
      if (this.widget != null && !this.widget.isDisposed()) {
         this.clear();
         this.widget.removeModifyListener(this.onModify);
         this.widget.removeCaretListener(this.onCaret);
         this.widget.removePaintListener(this.painter);
         this.widget.removeListener(15, this.onFocusIn);
         this.widget.removeListener(16, this.onFocusOut);
         this.viewer.removeVerifyKeyListener(this.onKey);
      }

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
         HistoryCapture.clearHistory(connection.getId());
         clear();
      }
   }

   private void refresh() {
      GhostTextAddIn.Context var1 = this.currentContext();
      String mode = GhostPreferences.STORE.getString(GhostPreferences.MODE);
      if (var1 != null && !var1.equals(this.dismissed) && !mode.equals("off")
            && (mode.equals("auto") || var1.equals(pickerContext))) {
         if (this.pickerContext != null && !this.pickerContext.equals(var1)) {
            this.closePicker();
         }

         boolean var2 = var1.equals(this.pickerContext);
         int var3 = this.viewer instanceof ITextViewerExtension5 var4 ? var4.widgetOffset2ModelOffset(var1.offset()) : var1.offset();
         SqlCompletionContext.Analysis var20 = this.sqlAnalysis(var3, var2);
         if (!var2 && this.automaticPickerRevision == var1.revision() && var1.prefix().endsWith(".") && var20 != null && var20.atQualifiedColumnStart()) {
            this.pickerContext = var1;
            this.automaticPicker = true;
            var2 = true;
         }

         this.automaticPickerRevision = -1L;
         boolean allowHistory = var20 == null || var20.syntax() == null
            || var20.syntax().slot() != SqlSyntax.Slot.START && var20.syntax().slot() != SqlSyntax.Slot.SELECT_LIST;
         List var21 = !allowHistory ? List.of() : var20 == null ? List.of()
            : HistoryCapture.HISTORY.suggestions(var1.connection(), var1.prefix(), false);
         SqlCompletionContext.Target var6 = var20 == null ? null : var20.target();
         String var7 = var21.isEmpty() ? null : SqlHistory.firstToken(((SqlHistory.Suggestion)var21.getFirst()).suffix());
         MetadataSuggestions.Result var8 = var6 == null
            ? null
            : HistoryCapture.METADATA.find(var1.connection(), this.editor.getExecutionContext(), var6, var7, this.metadataReady);
         JoinSuggestions.Query joinSite = joinSite(var3);
         MetadataSuggestions.Result joinResult = joinSite.sites().isEmpty() ? null
            : HistoryCapture.METADATA.findJoin(var1.connection(), this.editor.getExecutionContext(), joinSite.sites(), this.metadataReady);
         boolean joinLoading = joinResult != null && joinResult.loadIfNeeded() != null;
         boolean var9 = var8 != null && var8.loadIfNeeded() != null || joinLoading;
         if (var9) {
            this.loadMetadata = () -> {
               if (var1.equals(this.currentContext())) {
                  if (var8 != null && var8.loadIfNeeded() != null) var8.loadIfNeeded().run();
                  if (joinLoading) joinResult.loadIfNeeded().run();
               }
            };
            this.display.timerExec(150, this.metadataTimer);
         }

         String var10 = var6 == null ? "" : var6.prefix();
         String var11 = var6 != null && var6.tableSearch() ? "Table" : "Column";
         List var12 = var1.endsLine() ? var21 : List.of();
         SqlSyntax.Site var13 = var20 == null ? null : var20.syntax();
         Object var14 = var13 == null || var13.slot() != SqlSyntax.Slot.EXPRESSION || var13.prefix().isEmpty() || !var2 && var13.prefix().length() < 2
            ? List.of()
            : this.editor.getSQLDialect().getFunctions();
         List var15 = SqlSyntax.choices(var13, (Collection<String>)var14, var2, var1.prefix(), this.editor.getSQLDialect().getDialectId(),
            var13 != null && var13.slot() == SqlSyntax.Slot.START ? this.editor.getSQLDialect().getCompletionStatementKeywords() : List.of(),
            var13 != null && var13.slot() == SqlSyntax.Slot.EXPRESSION && !var13.prefix().isEmpty()
               ? this.editor.getSQLDialect().getMatchedKeywords(var13.prefix()) : List.of());
         int var16 = var2 ? 96 : 8;
         List var17 = var8 == null ? List.of() : (var2 && !var8.names().isEmpty() ? JdbcNames.suffixes(var8.names(), var10, var7, var16) : var8.suffixes());
         List var18 = CompletionChoices.withSyntax(CompletionChoices.combine(var17, var10, var11, var12, var16), var15, var16);
         if (var6 != null && var6.relation() != null && var6.localColumns() == null) {
            List<CompletionChoices.Choice> annotated = new java.util.ArrayList<>();
            for (Object item : var18) {
               CompletionChoices.Choice choice = (CompletionChoices.Choice) item;
               if (choice.identifier()) {
                  String name = var10 + choice.suffix();
                  if (name.startsWith("\"") && name.endsWith("\"")) name = name.substring(1, name.length() - 1).replace("\"\"", "\"");
                  choice = new CompletionChoices.Choice(choice.suffix(), choice.label(), choice.learned(), true,
                     new ColumnInspector.Ref(var6.relation(), name));
               }
               annotated.add(choice);
            }
            var18 = annotated;
         }
         if (!var2 && var13 != null && var13.slot() == SqlSyntax.Slot.START && !var15.isEmpty()) {
            var18 = CompletionChoices.withSyntax(var15, var18, var16);
         }
         CompletionChoices.Choice likeTemplate = SqlSyntax.likeTemplate(var13, var1.prefix());
         if (likeTemplate != null) var18 = CompletionChoices.withSyntax(List.of(likeTemplate), var18, var16);
         if (var20 != null && var13 != null && (var13.slot() == SqlSyntax.Slot.EXPRESSION
               || var13.slot() == SqlSyntax.Slot.CLAUSE && java.util.Set.of("WHERE", "ON", "HAVING").contains(var13.prefix().toUpperCase(java.util.Locale.ROOT)))) {
            boolean clauseWord = var13.slot() == SqlSyntax.Slot.CLAUSE;
            List<CompletionChoices.Choice> aliases = CompletionChoices.aliases(var20.visibleAliases(), clauseWord ? "" : var13.prefix(), clauseWord ? " " : "");
            var18 = CompletionChoices.withSyntax(aliases, var18, var16);
         }
         AliasSuggestions.Site aliasSite = aliasSite(var3);
         if (aliasSite != null) {
            var semantic = HistoryCapture.SEMANTICS.find(new SemanticAliases.Request(this.editor, var1.revision(), var3), this.metadataReady);
            if (semantic.loadIfNeeded() != null) semantic.loadIfNeeded().run();
            if (!semantic.names().isEmpty()) {
               java.util.Set<String> used = new java.util.HashSet<>(aliasSite.used());
               for (String name : semantic.names()) used.add(name.toLowerCase(java.util.Locale.ROOT));
               aliasSite = new AliasSuggestions.Site(aliasSite.relation(), aliasSite.table(), aliasSite.prefix(), java.util.Set.copyOf(used));
            }
            List<String> learnedAliases = HistoryCapture.HISTORY.learnedAliases(var1.connection(), aliasSite.relation());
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
                  String[] parts = condition.substring(2).split("\t", 2);
                  String text = JoinSuggestions.rightSide(parts[0], joinSite.leftExpression());
                  String label = key ? "  ·  Foreign key" + (parts.length > 1 ? " " + parts[1] : "") : "  ·  Similar columns (check)";
                  return text == null ? null : new CompletionChoices.Choice(text, text + label, null, false);
               }).filter(java.util.Objects::nonNull).toList();
            var18 = CompletionChoices.withSyntax(joins, var18, var16);
         }
         if (var2) {
            this.clearPreview();
            this.showPicker(var1, var18, var9);
         } else {
            CompletionChoices.Choice var19 = this.choices != null && this.choices.context().equals(var1) && this.selected > 0 && this.selected < this.choices.choices().size()
               ? this.choices.choices().get(this.selected)
               : null;
            this.choices = var18.isEmpty() ? null : new GhostTextAddIn.ChoicesAt(var1, var3, var18);
            this.selected = var19 == null ? 0 : Math.max(0, var18.indexOf(var19));
            if (this.choices == null) {
               this.clearPreview();
            } else {
               this.showChoice();
            }
         }
      } else {
         this.clear();
      }
   }

   private void showChoice() {
      CompletionChoices.Choice var1 = this.choices.choices().get(this.selected);
      this.show(this.choices.context(), var1, this.choices.modelOffset());
   }

   private AliasSuggestions.Site aliasSite(int modelOffset) {
      IDocument document = viewer.getDocument();
      if (document == null || modelOffset < 0 || modelOffset > document.getLength()) return null;
      int start = Math.max(0, modelOffset - SqlCompletionContext.WINDOW);
      int end = Math.min(document.getLength(), modelOffset + SqlCompletionContext.WINDOW);
      try {
         return AliasSuggestions.detect(document.get(start, end - start), modelOffset - start);
      } catch (BadLocationException e) {
         return null;
      }
   }

   private JoinSuggestions.Query joinSite(int modelOffset) {
      IDocument document = viewer.getDocument();
      if (document == null || modelOffset < 0 || modelOffset > document.getLength()) return new JoinSuggestions.Query(List.of(), null);
      int start = Math.max(0, modelOffset - 4096);
      try {
         String text = document.get(start, modelOffset - start);
         int statement = text.lastIndexOf(';');
         return JoinSuggestions.query(text.substring(statement + 1));
      } catch (BadLocationException e) {
         return new JoinSuggestions.Query(List.of(), null);
      }
   }

   private SqlCompletionContext.Analysis sqlAnalysis(int var1, boolean var2) {
      IDocument var3 = this.viewer.getDocument();
      if (var3 != null && var1 >= 0 && var1 <= var3.getLength()) {
         int var4 = Math.max(0, var1 - 4096);
         int var5 = Math.min(var3.getLength(), var1 + 4096);

         try {
            return SqlCompletionContext.analyze(var3.get(var4, var5 - var4), var1 - var4, var2);
         } catch (BadLocationException var7) {
            return null;
         }
      } else {
         return null;
      }
   }

   private GhostTextAddIn.Context currentContext() {
      if ((this.widget.isFocusControl() || this.picker != null)
         && this.widget.getEditable()
         && !this.widget.getBlockSelection()
         && this.widget.getSelectionRanges().length == 2
         && this.widget.getSelectionCount() == 0) {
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
            prefix, endsLine, this.revision);
      } else {
         return null;
      }
   }

   private void show(GhostTextAddIn.Context context, CompletionChoices.Choice choice, int modelOffset) {
      if (!context.endsLine()) {
         clearPreview();
         return;
      }
      GhostTextAddIn.Preview next = new GhostTextAddIn.Preview(context, choice, false);
      if (!next.equals(preview)) {
         clearPreview();
         preview = next;
         widget.redraw();
      }
   }

   private void paint(PaintEvent var1) {
      if (this.preview != null && !this.preview.nativePaint() && Objects.equals(this.preview.context(), this.currentContext())) {
         Point var2 = this.widget.getLocationAtOffset(this.preview.context().offset());
         Color var3 = var1.gc.getForeground();
         int var4 = var1.gc.getAlpha();
         var1.gc.setForeground(this.widget.getForeground());
         var1.gc.setAlpha(115);
         var1.gc.drawText(this.preview.choice().suffix(), var2.x, var2.y, true);
         var1.gc.setAlpha(var4);
         var1.gc.setForeground(var3);
      }
   }

   private void keyPressed(VerifyEvent var1) {
      if (var1.doit) {
         int var2 = var1.stateMask & SWT.MODIFIER_MASK;
         if (var2 == SWT.SHIFT && (var1.keyCode == SWT.TAB || var1.character == '\t') && this.automaticPicker && this.picker != null) {
            this.picker.loadSamples();
            var1.doit = false;
            return;
         }
         
            if (var2 != 196608
               || this.choices == null
               || !this.choices.context().equals(this.currentContext())
               || this.choices.choices().size() <= 1
               || var1.keyCode != 16777218 && var1.keyCode != 16777217) {
               if (var2 == 0 && var1.keyCode == 27) {
                  var1.doit = this.preview == null && this.picker == null;
                  this.dismissed = this.currentContext();
                  this.clear();
               } else {
                  if (var2 == 0 && this.automaticPicker && this.picker != null) {
                     if (var1.keyCode != 16777218 && var1.keyCode != 16777217) {
                        if ((var1.keyCode == 13 || var1.keyCode == 16777296 || var1.keyCode == 9) && this.picker.acceptSelection()) {
                           var1.doit = false;
                           return;
                        }
                     } else if (this.picker.moveSelection(var1.keyCode == 16777218 ? 1 : -1)) {
                        var1.doit = false;
                        return;
                     }
                  }

                  GhostTextAddIn.Preview var7 = this.preview;
                  if (var7 != null && Objects.equals(var7.context(), this.currentContext()) && (!var7.nativePaint() || this.inlinePainter.hasContentToShow())) {
                     boolean var5 = var2 == 262144 && var1.keyCode == 16777220;
                     boolean var6 = var2 == 0 && (var1.keyCode == 16777220 || var1.keyCode == 9 || var1.character == '\t');
                     if (var5 || var6) {
                        var1.doit = false;
                        this.insert(var7.context(), var7.choice(), var5 || var7.choice().learned() != null);
                     }
                  }
               }
            } else {
               var1.doit = false;
               int var4 = var1.keyCode == 16777218 ? 1 : -1;
               this.selected = CompletionChoices.cycle(this.selected, var4, this.choices.choices().size());
               this.showChoice();
            }

      }
   }

   private void requestPicker() {
      if ("off".equals(GhostPreferences.STORE.getString(GhostPreferences.MODE))) return;
      this.display.asyncExec(() -> {
         if (this.enabled && this.widget != null && !this.widget.isDisposed()) {
            if (this.picker != null) {
               this.picker.focusFilter();
               return;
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
         this.picker = new SuggestionPicker(this.widget.getShell(), var6, var2, !this.automaticPicker, this.editor.getExecutionContext(), var2x -> this.display.asyncExec(() -> {
            if (this.enabled && this.widget != null && !this.widget.isDisposed()) {
               this.widget.setFocus();
               if (var1.equals(this.currentContext())) {
                  this.insert(var1, var2x, false);
               }
            }
         }), () -> {
            this.picker = null;
            this.pickerContext = null;
            this.automaticPicker = false;
         });
         this.picker.update(var2, var3);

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
   }

   private void insert(GhostTextAddIn.Context var1, CompletionChoices.Choice var2, boolean var3) {
      String var4 = var2.suffix();
      String var5 = var3 ? SqlHistory.firstToken(var4) : var4;
      int var6 = var1.offset();
      int var7 = this.widget.getCharCount();
      this.clear();
      this.widget.replaceTextRange(var6, 0, var5);
      int var8 = this.widget.getCharCount() - var7;
      if (var8 > 0) {
         this.widget.setSelection(var6 + var8 - (var3 ? 0 : Math.min(var2.cursorBack(), var8)));
         this.widget.showSelection();
         if (!GhostPreferences.STORE.getBoolean(GhostPreferences.RECORD)) return;
         if (var1.connection() != null && var2.learned() != null) {
            HistoryCapture.HISTORY.accept(var1.connection(), var2.learned());
         } else if (var1.connection() != null && var2.identifier() && var8 == var4.length()) {
            HistoryCapture.HISTORY.acceptIdentifier(var1.connection(), var1.prefix() + var5);
         }
      }
   }

   private void cancelMetadata() {
      this.loadMetadata = null;
      if (this.display != null && !this.display.isDisposed()) {
         this.display.timerExec(-1, this.metadataTimer);
      }
   }

   private void clear() {
      this.closePicker();
      this.choices = null;
      this.selected = 0;
      this.cancelMetadata();
      this.clearPreview();
   }

   private void clearPreview() {
      if (this.preview != null) {
         boolean var1 = this.preview.nativePaint();
         this.preview = null;
         if (var1) {
            this.inlinePainter.removeHint();
         } else {
            this.widget.redraw();
         }
      }
   }

   private record ChoicesAt(GhostTextAddIn.Context context, int modelOffset, List<CompletionChoices.Choice> choices) {
   }

   private record Context(String connection, int offset, String prefix, boolean endsLine, long revision) {
   }

   private record Preview(GhostTextAddIn.Context context, CompletionChoices.Choice choice, boolean nativePaint) {
   }
}
