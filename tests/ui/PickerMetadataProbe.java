package dev.sqlghost;

import java.lang.reflect.Proxy;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;

/**
 * #7: the production picker in the lightweight SWT fixture with a delayed JDBC metadata session. Measures, on the UI
 * thread, open to the first labelled row, F2 to a painted details pane (cold while row labels are loading, and warm),
 * rapid selection with details open, and closing while requests are pending. Not an installed-DBeaver benchmark.
 */
public class PickerMetadataProbe {
   private static Display display;
   private static Shell shell;
   private static final List<Throwable> errors = new ArrayList<>();

   public static void main(String[] args) throws Exception {
      int samples = Integer.getInteger("sqlghost.qa.samples", 20);
      display = new Display();
      shell = new Shell(display);
      shell.setLayout(new FillLayout());
      shell.setSize(600, 400);
      shell.open();
      Thread.setDefaultUncaughtExceptionHandler((thread, error) -> { error.printStackTrace(); synchronized (errors) { errors.add(error); } });
      try (var db = DriverManager.getConnection("jdbc:sqlite::memory:")) {
         try (var sql = db.createStatement()) {
            for (int size : new int[] {1, 10, 100})
               sql.execute("CREATE TABLE probe_" + size + " (" + java.util.stream.IntStream.range(0, size)
                  .mapToObj(i -> "candidate_" + i + (i == 0 ? " INTEGER PRIMARY KEY" : " TEXT")).collect(java.util.stream.Collectors.joining(", ")) + ")");
         }
         for (int delay : new int[] {30, 300})
            for (int size : new int[] {1, 10, 100}) measure(db, size, delay, delay > 100 ? Math.max(3, samples / 4) : samples);
      } finally {
         shell.dispose();
         display.dispose();
      }
      synchronized (errors) { if (!errors.isEmpty()) throw new AssertionError("Uncaught errors: " + errors); }
      System.out.println("PICKER METADATA PROBE passed");
   }

   private static void measure(java.sql.Connection db, int size, int delay, int samples) throws Exception {
      var firstRow = new ArrayList<Double>(); var cold = new ArrayList<Double>(); var warm = new ArrayList<Double>();
      var rapid = new ArrayList<Double>();
      int obsolete = 0, sessions = 0;
      for (int sample = 0; sample < samples; sample++) {
         var opens = new AtomicInteger();
         var context = context(db, delay, opens);
         var choices = choices(size);
         // Open to the first labelled row (row labels come from the bounded preload).
         var picker = open(choices, context);
         long start = System.nanoTime();
         var top = choices.getFirst().column();
         pump(() -> HistoryCapture.INSPECTOR.cachedInfo(context, top) != null, 10_000);
         firstRow.add(ms(start));
         // Cold F2 on the last row while the preload is still filling labels.
         int last = size - 1;
         select(picker, last);
         start = System.nanoTime();
         picker.toggleDetails();
         pump(() -> useful(picker), 10_000);
         display.update();
         cold.add(ms(start));
         // Warm F2: hide and show the same row's details.
         picker.toggleDetails();
         start = System.nanoTime();
         picker.toggleDetails();
         pump(() -> useful(picker), 10_000);
         display.update();
         warm.add(ms(start));
         // Rapid selection with details open: ten moves, only the final row must be shown.
         if (size >= 10) {
            int before = opens.get();
            start = System.nanoTime();
            int target = 0;
            for (int move = 0; move < 10; move++) { target = (last - 1 - move + size) % size; select(picker, target); }
            pump(() -> useful(picker), 10_000);
            display.update();
            rapid.add(ms(start));
            // The final row may wait for one running lookup and its own, never for every row passed on the way.
            if (rapid.getLast() > 4.0 * delay + 500) throw new AssertionError("Rapid selection waited " + rapid.getLast()
               + " ms behind obsolete metadata requests, size " + size + ", jdbc " + delay + " ms");
            String shown = details(picker).getItem(0).getText(0) + " " + details(picker).getItem(0).getText(1);
            var expected = HistoryCapture.INSPECTOR.cachedInfo(context, choices.get(target).column());
            if (expected == null) throw new AssertionError("Final rapid selection " + target + " has no cached details, size " + size + ", shown: " + shown);
            int moves = opens.get() - before;
            obsolete += Math.max(0, moves - 1);
            if (shown.isBlank()) throw new AssertionError("Empty details after rapid selection");
         }
         // Close while a request is pending: no callback may touch the disposed picker.
         select(picker, 0);
         picker.toggleDetails(); picker.toggleDetails();
         picker.close();
         long drain = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(3L * delay + 200);
         pump(() -> System.nanoTime() > drain, 10_000);
         sessions += opens.get();
         HistoryCapture.INSPECTOR.release(context);
      }
      System.out.printf(Locale.ROOT, "%d candidates, jdbc %d ms, n=%d: first labelled row %s; F2 cold %s; F2 warm %s%s; sessions %d%n",
         size, delay, samples, stats(firstRow), stats(cold), stats(warm),
         rapid.isEmpty() ? "" : "; rapid 10 moves " + stats(rapid) + ", obsolete sessions " + obsolete, sessions);
   }

   private static SuggestionPicker open(List<CompletionChoices.Choice> choices, DBCExecutionContext context) {
      var picker = new SuggestionPicker(shell, shell.toDisplay(20, 40), shell.toDisplay(20, 20), choices, false, context,
         choice -> {}, () -> {});
      picker.open();
      return picker;
   }

   private static List<CompletionChoices.Choice> choices(int size) {
      var relation = new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("probe_" + size, false));
      var choices = new ArrayList<CompletionChoices.Choice>();
      for (int i = 0; i < size; i++)
         choices.add(new CompletionChoices.Choice("candidate_" + i, "candidate_" + i, null, true,
            new ColumnInspector.Ref(relation, "candidate_" + i), 0, null, null, 0));
      return choices;
   }

   private static DBCExecutionContext context(java.sql.Connection db, int delay, AtomicInteger opens) throws Exception {
      var jdbc = db.getMetaData();
      var metadata = (JDBCDatabaseMetaData) Proxy.newProxyInstance(JDBCDatabaseMetaData.class.getClassLoader(),
         new Class<?>[]{JDBCDatabaseMetaData.class}, (proxy, method, params) -> {
            try {
               return java.sql.DatabaseMetaData.class.getMethod(method.getName(), method.getParameterTypes()).invoke(jdbc, params);
            } catch (java.lang.reflect.InvocationTargetException error) { throw error.getCause(); }
         });
      var session = (JDBCSession) Proxy.newProxyInstance(JDBCSession.class.getClassLoader(), new Class<?>[]{JDBCSession.class},
         (proxy, method, params) -> switch (method.getName()) {
            case "getMetaData" -> metadata;
            case "close" -> null;
            default -> throw new UnsupportedOperationException(method.getName());
         });
      return (DBCExecutionContext) Proxy.newProxyInstance(DBCExecutionContext.class.getClassLoader(),
         new Class<?>[]{DBCExecutionContext.class}, (proxy, method, params) -> switch (method.getName()) {
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == params[0];
            case "toString" -> "probe-context";
            case "isConnected" -> true;
            case "getContextDefaults" -> null;
            case "openSession" -> { opens.incrementAndGet(); Thread.sleep(delay); yield session; }
            default -> throw new UnsupportedOperationException(method.getName());
         });
   }

   private static void select(SuggestionPicker picker, int row) throws Exception {
      Table rows = table(picker, "rows");
      rows.setSelection(row);
      rows.notifyListeners(SWT.Selection, new Event());
   }

   private static boolean useful(SuggestionPicker picker) {
      Table details;
      try { details = details(picker); } catch (Exception e) { throw new AssertionError(e); }
      return details.getItemCount() > 0 && !(details.getItem(0).getText(0) + details.getItem(0).getText(1)).startsWith("Loading");
   }

   private static Table details(SuggestionPicker picker) throws Exception { return table(picker, "details"); }

   private static Table table(SuggestionPicker picker, String name) throws Exception {
      var field = SuggestionPicker.class.getDeclaredField(name);
      field.setAccessible(true);
      return (Table) field.get(picker);
   }

   private static void pump(BooleanSupplier done, long timeoutMs) {
      long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
      while (!done.getAsBoolean()) {
         if (System.nanoTime() > deadline) throw new AssertionError("Timed out waiting in the UI loop");
         if (!display.readAndDispatch()) try { Thread.sleep(1); } catch (InterruptedException e) { throw new AssertionError(e); }
      }
   }

   private static double ms(long start) { return (System.nanoTime() - start) / 1e6; }

   private static String stats(List<Double> values) {
      var sorted = values.stream().sorted().toList();
      return String.format(Locale.ROOT, "P50=%.1f P95=%.1f P99=%.1f ms", pct(sorted, .50), pct(sorted, .95), pct(sorted, .99));
   }

   private static double pct(List<Double> sorted, double p) {
      return sorted.get(Math.min(sorted.size() - 1, (int) Math.ceil(p * sorted.size()) - 1));
   }
}
