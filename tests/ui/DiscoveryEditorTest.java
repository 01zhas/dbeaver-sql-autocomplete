package dev.sqlghost;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.TextViewerUndoManager;
import org.eclipse.jface.text.source.SourceViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;
import org.eclipse.ui.IWorkbenchPartSite;

/**
 * 3.1.1 (#69, #33, #35, #54, #68): the production {@link GhostTextAddIn} attached to a real JFace SourceViewer, driven by
 * StyledText key events (VerifyKey listeners, then the content change, exactly as typing), with JDBC metadata from a real
 * SQLite connection (attached schema) through the production MetadataSuggestions/JdbcNames path. Asserts the popup the
 * user would see: visible shell, the displayed candidate identities, accepted SQL, Escape, Undo and history precedence;
 * measures key-event-to-visible-candidate latency. Only the DBeaver workbench around the editor is faked (editor site,
 * data source container, execution context shell): not an installed-DBeaver test (see MANUAL-ACCEPTANCE-3.1.1).
 */
public class DiscoveryEditorTest {
   private static Display display;
   private static Shell shell;
   private static SourceViewer viewer;
   private static StyledText widget;
   private static GhostTextAddIn addIn;
   private static SQLEditor editor;
   private static DBCExecutionContext execution;
   private static SQLDialect dialect;
   private static org.jkiss.dbeaver.model.sql.SQLSyntaxManager syntaxManager;
   private static final List<Throwable> errors = new ArrayList<>();
   private static final AtomicInteger opens = new AtomicInteger();
   private static volatile int delayMs;
   private static int checks;

   /** The SQL editor seen by the add-in; allocated without running the workbench constructor. */
   public static class FakeEditor extends SQLEditor {
      @Override public IWorkbenchPartSite getSite() { return site(); }
      @Override public SourceViewer getViewer() { return viewer; }
      @Override public org.eclipse.jface.text.TextViewer getTextViewer() { return viewer; }
      @Override public DBCExecutionContext getExecutionContext() { return execution; }
      @Override public SQLDialect getSQLDialect() { return dialect; }
      @Override public DBPDataSourceContainer getDataSourceContainer() { return container(); }
      @Override public org.jkiss.dbeaver.model.DBPDataSource getDataSource() { return null; }
      @Override public org.jkiss.dbeaver.ui.editors.sql.suggestion.SQLSuggestionTextPainter getSuggestionTextPainter() { return null; }
      @Override public org.jkiss.dbeaver.model.sql.semantics.SQLDocumentSyntaxContext getSyntaxContext() { return null; }
      @Override public org.jkiss.dbeaver.model.sql.SQLSyntaxManager getSyntaxManager() { return syntaxManager; }
      // #106: allocateInstance skips AbstractTextEditor's constructor (no action map); #89 routes Ctrl+Space through these.
      @Override public org.eclipse.jface.action.IAction getAction(String id) { return ACTIONS.get(id); }
      // DBeaver's bracket inserter asks these before it closes a bracket.
      @Override public boolean validateEditorInputState() { return true; }
      @Override public org.eclipse.jface.viewers.ISelectionProvider getSelectionProvider() { return viewer; }
      @Override public void setAction(String id, org.eclipse.jface.action.IAction action) {
         if (action == null) ACTIONS.remove(id); else ACTIONS.put(id, action);
      }
   }
   static final java.util.Map<String, org.eclipse.jface.action.IAction> ACTIONS = new java.util.HashMap<>();

   /** A connected JDBC context whose metadata session reads the real SQLite connection. */
   public static class FakeContext extends JDBCExecutionContext {
      static JDBCSession session;
      public FakeContext() { super((org.jkiss.dbeaver.model.impl.jdbc.JDBCRemoteInstance) null, "fake"); }
      @Override public boolean isConnected() { return true; }
      @Override public long getContextId() { return 4242L; }
      @Override public org.jkiss.dbeaver.model.exec.DBCExecutionContextDefaults getContextDefaults() { return null; }
      @Override public org.jkiss.dbeaver.model.impl.jdbc.JDBCRemoteInstance getOwnerInstance() { return null; }
      @Override public JDBCSession openSession(DBRProgressMonitor monitor, DBCExecutionPurpose purpose, String task) {
         opens.incrementAndGet();
         try { Thread.sleep(delayMs); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
         return session;
      }
   }

   /** The Eclipse editors preference store, in memory (allocated without the instance scope it would need). */
   public static class MemoryStore extends org.eclipse.ui.preferences.ScopedPreferenceStore {
      static final org.eclipse.jface.preference.PreferenceStore MEMORY = new org.eclipse.jface.preference.PreferenceStore();
      public MemoryStore() { super(null, ""); }
      @Override public void addPropertyChangeListener(org.eclipse.jface.util.IPropertyChangeListener listener) {}
      @Override public void removePropertyChangeListener(org.eclipse.jface.util.IPropertyChangeListener listener) {}
      @Override public boolean contains(String name) { return MEMORY.contains(name); }
      @Override public boolean getBoolean(String name) { return MEMORY.getBoolean(name); }
      @Override public int getInt(String name) { return MEMORY.getInt(name); }
      @Override public long getLong(String name) { return MEMORY.getLong(name); }
      @Override public String getString(String name) { return MEMORY.getString(name); }
      @Override public boolean getDefaultBoolean(String name) { return MEMORY.getDefaultBoolean(name); }
      @Override public int getDefaultInt(String name) { return MEMORY.getDefaultInt(name); }
      @Override public String getDefaultString(String name) { return MEMORY.getDefaultString(name); }
      @Override public boolean isDefault(String name) { return MEMORY.isDefault(name); }
      @Override public void setDefault(String name, boolean value) { MEMORY.setDefault(name, value); }
      @Override public void setDefault(String name, int value) { MEMORY.setDefault(name, value); }
      @Override public void setDefault(String name, String value) { MEMORY.setDefault(name, value); }
      @Override public void setValue(String name, boolean value) { MEMORY.setValue(name, value); }
      @Override public void setValue(String name, int value) { MEMORY.setValue(name, value); }
      @Override public void setValue(String name, String value) { MEMORY.setValue(name, value); }
   }

   /** A proxy answering defaults: false, 0, null, and inert proxies for interface results. */
   static Object inert(Class<?> type) {
      return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, params) -> {
         Class<?> result = method.getReturnType();
         return switch (method.getName()) {
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == params[0];
            case "toString" -> "inert " + type.getSimpleName();
            default -> result == boolean.class ? false : result == int.class ? 0 : result == long.class ? 0L
               : result == double.class ? 0d : result == float.class ? 0f : result.isInterface() ? inert(result) : null;
         };
      });
   }

   private static sun.misc.Unsafe unsafe() throws Exception {
      Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
      field.setAccessible(true);
      return (sun.misc.Unsafe) field.get(null);
   }

   private static IWorkbenchPartSite site() {
      return (IWorkbenchPartSite) Proxy.newProxyInstance(IWorkbenchPartSite.class.getClassLoader(), new Class<?>[]{IWorkbenchPartSite.class},
         (proxy, method, params) -> switch (method.getName()) {
            case "getShell" -> shell;
            case "getService" -> Proxy.newProxyInstance(IWorkbenchPartSite.class.getClassLoader(), new Class<?>[]{(Class<?>) params[0]},
               (p, m, a) -> m.getName().equals("hashCode") ? 1 : m.getName().equals("equals") ? p == a[0] : null);
            case "hashCode" -> 7;
            case "equals" -> proxy == params[0];
            default -> null;
         });
   }

   private static DBPDataSourceContainer container() {
      return (DBPDataSourceContainer) Proxy.newProxyInstance(DBPDataSourceContainer.class.getClassLoader(), new Class<?>[]{DBPDataSourceContainer.class},
         (proxy, method, params) -> switch (method.getName()) {
            case "getId" -> "discovery-fixture";
            case "getName" -> "Discovery fixture";
            case "hashCode" -> 11;
            case "equals" -> proxy == params[0];
            case "toString" -> "discovery-fixture";
            default -> method.getReturnType() == boolean.class ? false : null;
         });
   }

   // ---- typing through the production key path ----------------------------------------------------------------

   private static void key(int keyCode, char character) {
      var event = new Event();
      event.keyCode = keyCode;
      event.character = character;
      event.doit = true;
      widget.notifyListeners(SWT.KeyDown, event);
      var up = new Event();
      up.keyCode = keyCode;
      up.character = character;
      widget.notifyListeners(SWT.KeyUp, up);
   }

   private static void type(String text) {
      for (char c : text.toCharArray()) {
         key(Character.isLetter(c) ? Character.toLowerCase(c) : c, c);
         pump(() -> false, 15);
      }
   }

   private static void pump(BooleanSupplier done, long timeoutMs) {
      long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
      while (!done.getAsBoolean() && System.nanoTime() < deadline) {
         try {
            if (!display.readAndDispatch()) Thread.sleep(1);
         } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
         } catch (Throwable error) {
            synchronized (errors) { if (errors.size() < 3) error.printStackTrace(); errors.add(error); }
         }
      }
   }

   private static SuggestionPicker picker() {
      try {
         Field field = GhostTextAddIn.class.getDeclaredField("picker");
         field.setAccessible(true);
         return (SuggestionPicker) field.get(addIn);
      } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
   }

   /** Names the user sees in the open popup (the picker's visible rows), or an empty list when no popup is shown. */
   @SuppressWarnings("unchecked")
   private static List<String> shown() {
      var picker = picker();
      if (picker == null || picker.getShell() == null || picker.getShell().isDisposed() || !picker.getShell().isVisible()) return List.of();
      try {
         Field field = SuggestionPicker.class.getDeclaredField("visible");
         field.setAccessible(true);
         var visible = (List<CompletionChoices.Choice>) field.get(picker);
         if (visible == null) return List.of();
         Field rows = SuggestionPicker.class.getDeclaredField("rows");
         rows.setAccessible(true);
         var table = (org.eclipse.swt.widgets.Table) rows.get(picker);
         if (table == null || table.isDisposed() || table.getItemCount() != visible.size())
            return List.of();
         var info = SuggestionPicker.class.getDeclaredMethod("cachedInfo", CompletionChoices.Choice.class);
         info.setAccessible(true);
         var result = new ArrayList<String>();
         for (var choice : visible) {
            var row = SuggestionPicker.row(choice, (ColumnInspector.Info) info.invoke(picker, choice), null);
            result.add(row.name() + ":" + row.kind());
         }
         return result;
      } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
   }

   private static boolean shows(String name) {
      return shown().stream().anyMatch(row -> row.startsWith(name + ":"));
   }

   private static void check(boolean condition, String message) {
      checks++;
      if (!condition) throw new AssertionError(message + " | text=" + widget.getText() + " | shown=" + shown() + " | " + state());
   }

   private static String state() {
      var out = new StringBuilder();
      for (String name : List.of("widget", "revision", "automaticPickerRevision", "pickerContext", "automaticPicker", "preview", "dismissed",
            "nativeAssistActive", "enabled"))
         try {
            Field field = GhostTextAddIn.class.getDeclaredField(name);
            field.setAccessible(true);
            Object value = field.get(addIn);
            out.append(name).append('=').append(name.equals("widget") ? value != null : value).append(' ');
         } catch (ReflectiveOperationException e) { out.append(name).append("=? "); }
      var traces = PredictionDiagnostics.snapshot();
      out.append("len=").append(widget.getCharCount()).append(" traces=").append(traces.subList(Math.max(0, traces.size() - 6), traces.size())).append(' ');
      return out.append("focus=").append(widget.isFocusControl()).toString();
   }

   private static void reset(String text, int caret) {
      key(SWT.ESC, (char) 27);
      pump(() -> picker() == null, 300);
      widget.setText(text);
      widget.setCaretOffset(caret);
      pump(() -> false, 60);
   }

   private static long awaitShown(String name, long timeoutMs) {
      long start = System.nanoTime();
      pump(() -> shows(name), timeoutMs);
      return shows(name) ? System.nanoTime() - start : -1;
   }

   // ---- scenarios ----------------------------------------------------------------------------------------------

   private static void relations() {
      reset("", 0);
      type("SELECT * FROM ");
      check(awaitShown("orders", 2000) >= 0, "FROM | lists tables automatically");
      check(shows("reporting"), "FROM | lists schemas");
      check(shown().contains("reporting:SCHEMA") && shown().contains("orders:TABLE"), "schemas and tables are distinguished");
      type("rep");
      check(awaitShown("reporting", 1000) >= 0, "FROM rep| keeps the schema");
      key(SWT.CR, '\r');
      pump(() -> widget.getText().endsWith("reporting."), 500);
      check(widget.getText().equals("SELECT * FROM reporting."), "Enter inserts the schema and its separator");
      check(awaitShown("daily_sales", 2000) >= 0, "the relations of the chosen schema open");
      check(!shows("orders"), "relations of another schema are out of scope after reporting.");
      type("sal");
      check(awaitShown("sales", 1000) >= 0, "FROM reporting.sal| finds sales");
      check(shows("daily_sales"), "FROM reporting.sal| finds daily_sales by fragment");
      check(shown().getFirst().startsWith("sales:"), "prefix match ranks before the fragment: " + shown());
      key(SWT.TAB, '\t');
      pump(() -> widget.getText().equals("SELECT * FROM reporting.sales"), 500);
      check(widget.getText().equals("SELECT * FROM reporting.sales"), "Tab inserts the relation");
      var undo = viewer.getUndoManager();
      undo.undo();
      check(widget.getText().equals("SELECT * FROM reporting.sal"), "one Undo restores the typed fragment");

      reset("", 0);
      type("SELECT * FROM invoice");
      check(awaitShown("fact_supplier_invoice_daily_snapshot", 2000) >= 0, "FROM invoice| discovers a non-prefix table");
      check(shown().getFirst().startsWith("invoice:"), "the exact identifier ranks first: " + shown());

      reset("", 0);
      type("SELECT * FROM orders o JOIN invoice");
      check(awaitShown("fact_supplier_invoice_daily_snapshot", 2000) >= 0, "JOIN invoice| discovers a non-prefix table");
   }

   private static void columns() {
      reset("", 0);
      type("SELECT * FROM orders WHERE date");
      check(awaitShown("created_date", 2000) >= 0, "WHERE date| finds created_date by fragment");
      check(shows("payment_date"), "WHERE date| finds payment_date by fragment");
      check(!shows("sale_id"), "no column of another relation");

      reset("", 0);
      type("SELECT * FROM orders o WHERE o.");
      check(awaitShown("customer_id", 2000) >= 0, "o.| lists columns");
      type("date");
      check(awaitShown("created_date", 1000) >= 0, "o.date| finds created_date");
      key(SWT.ARROW_DOWN, (char) 0);
      pump(() -> false, 50);
      String before = widget.getText();
      key(SWT.CR, '\r');
      pump(() -> !widget.getText().equals(before), 500);
      check(widget.getText().matches("SELECT \\* FROM orders o WHERE o\\.(created_date|payment_date)"), "Enter inserts the selected column only");

      // Right context: the caret before an existing FROM.
      reset("SELECT  FROM orders", 7);
      type("cust");
      check(awaitShown("customer_id", 2000) >= 0, "SELECT cust| FROM orders opens with SQL to the right");
      key(SWT.CR, '\r');
      pump(() -> widget.getText().startsWith("SELECT customer_id"), 500);
      check(widget.getText().equals("SELECT customer_id FROM orders"), "right context preserved byte for byte");

      reset("SELECT  FROM orders", 7);
      type(" ");
      reset("SELECT  FROM orders", 7);
      key('c', 'c');
      check(awaitShown("customer_id", 2000) >= 0, "first typed letter opens the list");
   }

   /**
    * DBeaver closes a typed bracket and keeps the caret inside it in linked mode: the inserted pair and every edit inside
    * it reach the document directly, so the widget sends no Modify event. The list must still follow the typing.
    */
   private static void insideClosedBracket() {
      var inserter = new org.jkiss.dbeaver.ui.editors.sql.util.SQLSymbolInserter(editor);
      inserter.setCloseBracketsEnabled(true);
      viewer.prependVerifyKeyListener(inserter);
      try {
         reset("", 0);
         type("SELECT * FROM orders o WHERE lower(");
         check(widget.getText().equals("SELECT * FROM orders o WHERE lower()"), "the inserter closes the bracket");
         type("o.");
         check(awaitShown("customer_id", 2000) >= 0, "lower(o.|) lists the alias columns inside the closed bracket");
         type("pay");
         check(awaitShown("payment_date", 1000) >= 0 && !shows("customer_id"), "lower(o.pay|) narrows the list");
      } finally {
         viewer.removeVerifyKeyListener(inserter);
      }
   }

   private static void interaction() {
      reset("", 0);
      type("SELECT * FROM orders WHERE cust");
      check(awaitShown("customer_id", 2000) >= 0, "list open before Escape");
      key(SWT.ESC, (char) 27);
      pump(() -> picker() == null, 500);
      check(picker() == null, "Escape dismisses the popup");
      pump(() -> picker() != null, 400);
      check(picker() == null, "a dismissed list does not reopen by itself");
      check(widget.getText().equals("SELECT * FROM orders WHERE cust"), "Escape inserts nothing");
      type("o");
      check(awaitShown("customer_id", 1000) >= 0, "a new typing action reopens the list");
      key(SWT.BS, '\b');
      pump(() -> false, 80);
      check(shows("customer_id"), "backspace keeps filtering the same list");
      type(" ");
      pump(() -> picker() == null, 500);
      check(picker() == null, "a space after the identifier closes the list");
      check(widget.getText().equals("SELECT * FROM orders WHERE cust "), "the space was typed normally, nothing inserted");
   }

   private static void historyDoesNotSuppress() throws Exception {
      for (int i = 0; i < 3; i++)
         HistoryCapture.HISTORY.remember("discovery-fixture", "SELECT * FROM orders o WHERE o.status = 1", dialect.getDialectId(), "main", "main");
      HistoryCapture.INDEX.observe("discovery-fixture", dialect.getDialectId(), "r1", "SELECT * FROM orders o WHERE o.status = 1",
         System.currentTimeMillis(), HistoryIndex.ObservationType.EXECUTION);
      reset("", 0);
      type("SELECT * FROM ord");
      check(awaitShown("orders", 2000) >= 0, "learned history must not suppress the relation list");
   }

   private static void latency() {
      var samples = new ArrayList<Long>();
      for (int i = 0; i < 20; i++) {
         reset("SELECT * FROM orders WHERE ", 27);
         long start = System.nanoTime();
         key('d', 'd');
         pump(() -> shows("created_date"), 2000);
         check(shows("created_date"), "warm fragment list");
         samples.add(System.nanoTime() - start);
      }
      samples.sort(null);
      double p50 = samples.get(samples.size() / 2) / 1e6, p95 = samples.get((int) Math.ceil(samples.size() * 0.95) - 1) / 1e6;
      System.out.printf(Locale.ROOT, "DISCOVERY EDITOR: warm key-to-visible-candidate latency p50 %.1f ms p95 %.1f ms (n=%d, budget 100 ms)%n",
         p50, p95, samples.size());
      check(p95 < 100, "warm picker P95 budget");
   }

   private static void delayedMetadata() throws Exception {
      HistoryCapture.METADATA.clear("discovery-fixture");
      delayMs = 400;
      reset("", 0);
      type("SELECT * FROM orders WHERE pay");
      key(SWT.ESC, (char) 27);
      pump(() -> false, 900);
      check(picker() == null, "late metadata must not reopen a dismissed list");
      type("m");
      check(awaitShown("payment_date", 2000) >= 0, "after the load, typing shows the column");
      delayMs = 0;
   }

   /** Multi-schema PostgreSQL (qa/acceptance/postgres-fixture.sql), selected with -Ddiscovery.postgres=<jdbc url>. */
   private static void postgres() throws Exception {
      // Cold metadata: the first list of a session must still open once the slow load finishes, without another key.
      HistoryCapture.METADATA.clear("discovery-fixture");
      delayMs = 1500;
      reset("", 0);
      type("SELECT * FROM ");
      check(awaitShown("app_user", 6000) >= 0, "PG: cold FROM | opens when the metadata arrives");
      delayMs = 0;
      reset("", 0);
      type("SELECT * FROM ");
      check(awaitShown("app_user", 3000) >= 0, "PG: FROM | lists the default schema's tables");
      // Schemas load separately; once loaded they join the open list (no extra key).
      pump(() -> shown().contains("archive:SCHEMA"), 3000);
      for (String schema : List.of("sales", "finance", "reporting", "staging", "analytics", "archive"))
         check(shown().contains(schema + ":SCHEMA"), "PG: FROM | lists schema " + schema + ": " + shown());
      type("rep");
      check(awaitShown("reporting", 1000) >= 0, "PG: FROM rep| keeps reporting");
      key(SWT.CR, '\r');
      pump(() -> widget.getText().endsWith("reporting."), 500);
      check(widget.getText().equals("SELECT * FROM reporting."), "PG: Enter inserts reporting.");
      check(awaitShown("fact_supplier_invoice_daily_snapshot", 3000) >= 0, "PG: reporting.| lists its relations");
      pump(() -> shown().contains("v_invoice_aging:VIEW"), 2000);
      check(shown().contains("v_invoice_aging:VIEW") && shown().contains("sales_daily_summary:TABLE"), "PG: views are listed and marked: " + shown());
      check(!shows("orders"), "PG: no relation of another schema after reporting.");
      type("sales");
      check(awaitShown("sales_daily_summary", 1000) >= 0 && shows("sales_by_region_monthly"), "PG: reporting.sales| narrows by prefix");
      check(!shows("fact_supplier_invoice_daily_snapshot"), "PG: reporting.sales| drops non-matching relations");

      reset("", 0);
      type("SELECT * FROM reporting.invoice");
      check(awaitShown("fact_supplier_invoice_daily_snapshot", 3000) >= 0, "PG: reporting.invoice| finds a long name by fragment");

      reset("", 0);
      type("SELECT * FROM finance.invoice WHERE date");
      check(awaitShown("invoice_date", 3000) >= 0 && shows("due_date") && shows("payment_date"), "PG: WHERE date| finds temporal columns");

      reset("", 0);
      type("SELECT * FROM sales.orders o WHERE o.date");
      check(awaitShown("order_date", 3000) >= 0 && shows("created_date") && shows("shipped_date"), "PG: o.date| finds temporal columns");
      check(!shows("invoice_date"), "PG: o.date| has no column of another relation");

      reset("", 0);
      type("SELECT * FROM reporting.customer c WHERE c.");
      check(awaitShown("full_name", 3000) >= 0, "PG: same-named table resolves in its own schema");
      check(!shows("email"), "PG: reporting.customer does not show sales.customer columns");
      reset("", 0);
      type("SELECT * FROM archive.customer c WHERE c.");
      check(awaitShown("email", 3000) >= 0 && !shows("full_name"), "PG: archive.customer has its own columns");

      reset("", 0);
      type("SELECT * FROM sales.orders o JOIN sales.cust");
      check(awaitShown("customer", 3000) >= 0, "PG: JOIN sales.cust| lists customer");
      reset("SELECT  FROM sales.orders o", 7);
      type("ord");
      check(awaitShown("order_id", 3000) >= 0 && shows("order_date"), "PG: SELECT ord| FROM sales.orders o lists columns");
      key(SWT.CR, '\r');
      pump(() -> !widget.getText().startsWith("SELECT ord FROM"), 500);
      check(widget.getText().matches("SELECT order_(id|date) FROM sales\\.orders o"), "PG: right context preserved: " + widget.getText());
      reset("", 0);
      type("SELECT * FROM finance.invoice WHERE amount");
      check(awaitShown("amount", 3000) >= 0 && shown().getFirst().startsWith("amount:"), "PG: exact column first: " + shown());
      reset("", 0);
      type("SELECT * FROM sales.ord");
      check(awaitShown("orders", 3000) >= 0 && shows("order_line"), "PG: FROM sales.ord| lists orders and order_line");

      reset("", 0);
      type("SELECT * FROM staging.\"R");
      check(awaitShown("\"Raw Events\"", 3000) >= 0, "PG: after a quote, a relation that needs quoting is listed: " + shown());
      key(SWT.CR, '\r');
      pump(() -> widget.getText().contains("Raw Events"), 500);
      check(widget.getText().startsWith("SELECT * FROM staging.\"Raw Events"), "PG: Enter completes the quoted name: " + widget.getText());
   }

   public static void main(String[] args) throws Exception {
      display = new Display();
      shell = new Shell(display);
      shell.setLayout(new FillLayout());
      shell.setSize(700, 400);
      viewer = new SourceViewer(shell, null, SWT.MULTI | SWT.V_SCROLL | SWT.H_SCROLL);
      viewer.setDocument(new Document());
      var undo = new TextViewerUndoManager(100);
      viewer.setUndoManager(undo);
      undo.connect(viewer);
      widget = viewer.getTextWidget();
      shell.open();
      widget.setFocus();
      pump(() -> widget.isFocusControl(), 2000);
      if (!widget.isFocusControl()) {
         System.out.println("DISCOVERY EDITOR: BLOCKED — the test process cannot take keyboard focus (the add-in offers nothing without it)");
         System.exit(3);
      }
      Thread.setDefaultUncaughtExceptionHandler((thread, error) -> { error.printStackTrace(); synchronized (errors) { errors.add(error); } });
      String postgresUrl = System.getProperty("discovery.postgres");
      try (var db = DriverManager.getConnection(postgresUrl != null ? postgresUrl : "jdbc:sqlite::memory:")) {
         if (postgresUrl == null) try (var sql = db.createStatement()) {
            sql.execute("CREATE TABLE orders(order_id INTEGER PRIMARY KEY, customer_id INTEGER, created_date TEXT, payment_date TEXT, status INTEGER)");
            sql.execute("CREATE TABLE invoice(invoice_id INTEGER PRIMARY KEY, total REAL)");
            sql.execute("CREATE TABLE fact_supplier_invoice_daily_snapshot(id INTEGER)");
            sql.execute("CREATE TABLE customer(customer_id INTEGER, name TEXT)");
            sql.execute("ATTACH DATABASE ':memory:' AS reporting");
            sql.execute("CREATE TABLE reporting.sales(sale_id INTEGER, amount REAL)");
            sql.execute("CREATE TABLE reporting.daily_sales(sale_id INTEGER, gross_total REAL)");
         }
         var jdbc = db.getMetaData();
         var metadata = (JDBCDatabaseMetaData) Proxy.newProxyInstance(JDBCDatabaseMetaData.class.getClassLoader(),
            new Class<?>[]{JDBCDatabaseMetaData.class}, (proxy, method, params) -> {
               try {
                  return java.sql.DatabaseMetaData.class.getMethod(method.getName(), method.getParameterTypes()).invoke(jdbc, params);
               } catch (java.lang.reflect.InvocationTargetException error) { throw error.getCause(); }
            });
         FakeContext.session = (JDBCSession) Proxy.newProxyInstance(JDBCSession.class.getClassLoader(), new Class<?>[]{JDBCSession.class},
            (proxy, method, params) -> switch (method.getName()) {
               case "getMetaData" -> metadata;
               case "getCatalog" -> null;
               case "getSchema" -> postgresUrl != null ? "public" : "main";
               case "close" -> null;
               default -> throw new UnsupportedOperationException(method.getName());
            });
         var unsafe = unsafe();
         execution = (DBCExecutionContext) unsafe.allocateInstance(FakeContext.class);
         try {
            dialect = (SQLDialect) Class.forName(postgresUrl != null ? "org.jkiss.dbeaver.ext.postgresql.model.PostgreDialect"
               : "org.jkiss.dbeaver.ext.sqlite.model.SQLiteSQLDialect").getConstructor().newInstance();
         } catch (Throwable unavailable) {
            dialect = new org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect() {};
         }
         // The plug-in's history service as started by the bundle: in memory, no files.
         Field activeField = HistoryCapture.class.getDeclaredField("active");
         activeField.setAccessible(true);
         var capture = (HistoryCapture) unsafe.allocateInstance(HistoryCapture.class);
         Field editors = HistoryCapture.class.getDeclaredField("editors");
         editors.setAccessible(true);
         editors.set(capture, java.util.concurrent.ConcurrentHashMap.newKeySet());
         activeField.set(null, capture);
         // 3.1.1: automatic identifier lists are the standard behavior, by default and without any flag.
         if (!"auto".equals(GhostPreferences.STORE.getString(GhostPreferences.MODE))) throw new AssertionError("default suggestion mode must be auto");

         // SQLEditorBase's static initializer reads the Eclipse editors preference store: provide one in memory.
         var editorsPlugin = unsafe.allocateInstance(org.eclipse.ui.internal.editors.text.EditorsPlugin.class);
         for (Field field : org.eclipse.ui.internal.editors.text.EditorsPlugin.class.getDeclaredFields())
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) && field.getType() == org.eclipse.ui.internal.editors.text.EditorsPlugin.class) {
               field.setAccessible(true);
               field.set(null, editorsPlugin);
            }
         Field store = org.eclipse.ui.plugin.AbstractUIPlugin.class.getDeclaredField("preferenceStore");
         store.setAccessible(true);
         store.set(editorsPlugin, unsafe.allocateInstance(MemoryStore.class));

         // DBeaver UI classes ask the platform for preferences while initializing: an inert platform answers defaults.
         // 26.2.4 (the Linux image) holds an application workbench there instead of the platform.
         Field platform = java.util.Arrays.stream(org.jkiss.dbeaver.runtime.DBWorkbench.class.getDeclaredFields())
            .filter(field -> field.getName().equals("platform") || field.getName().equals("applicationWorkbench")).findFirst().orElseThrow();
         platform.setAccessible(true);
         platform.set(null, inert(platform.getType()));

         // Without OSGi bundles icon locations cannot resolve (and the fallback recurses): every icon is a blank image.
         Class.forName("org.jkiss.dbeaver.ui.DBeaverIcons", true, DiscoveryEditorTest.class.getClassLoader());
         Class<?> descriptor = Class.forName("org.jkiss.dbeaver.ui.DBeaverIcons$IconDescriptor");
         var newDescriptor = descriptor.getDeclaredConstructor(String.class, org.eclipse.swt.graphics.Image.class,
            org.eclipse.jface.resource.ImageDescriptor.class);
         newDescriptor.setAccessible(true);
         var blank = new org.eclipse.swt.graphics.Image(display, 16, 16);
         var icons = new java.util.concurrent.ConcurrentHashMap<String, Object>() {
            @Override public Object get(Object key) {
               return computeIfAbsent(String.valueOf(key), id -> {
                  try { return newDescriptor.newInstance(id, blank, org.eclipse.jface.resource.ImageDescriptor.createFromImage(blank)); }
                  catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
               });
            }
         };
         for (String name : List.of("imageMap", "compositeMap")) {
            Field map = Class.forName("org.jkiss.dbeaver.ui.DBeaverIcons").getDeclaredField(name);
            unsafe.putObject(unsafe.staticFieldBase(map), unsafe.staticFieldOffset(map), name.equals("imageMap") ? icons : new java.util.concurrent.ConcurrentHashMap<>());
         }

         syntaxManager = new org.jkiss.dbeaver.model.sql.SQLSyntaxManager();
         syntaxManager.init(dialect, (org.jkiss.dbeaver.model.preferences.DBPPreferenceStore) inert(org.jkiss.dbeaver.model.preferences.DBPPreferenceStore.class));
         PredictionDiagnostics.enabled(true);
         addIn = new GhostTextAddIn();
         editor = (SQLEditor) unsafe.allocateInstance(FakeEditor.class);
         addIn.init(editor);
         pump(() -> false, 200);
         // #89/#106: with Ghost as the provider, Ctrl+Space (the content-assist action) opens the Ghost list.
         var assist = ACTIONS.get(org.eclipse.ui.texteditor.ITextEditorActionConstants.CONTENT_ASSIST);
         if (assist == null || !"Show SQL Ghost Text Suggestions".equals(assist.getText())
             || !org.eclipse.ui.texteditor.ITextEditorActionDefinitionIds.CONTENT_ASSIST_PROPOSALS.equals(assist.getActionDefinitionId()))
            throw new AssertionError("Ctrl+Space must be routed to the Ghost list: " + assist);

         if (postgresUrl != null) postgres();
         else {
            insideClosedBracket();
            relations();
            columns();
            interaction();
            historyDoesNotSuppress();
            latency();
            delayedMetadata();
         }
      }
      synchronized (errors) {
         if (!errors.isEmpty()) {
            errors.getFirst().printStackTrace();
            throw new AssertionError("UI errors: " + errors.size());
         }
      }
      System.out.println("DISCOVERY EDITOR: " + checks + " checks passed through the production add-in (metadata sessions " + opens.get() + ")");
      display.dispose();
   }
}
