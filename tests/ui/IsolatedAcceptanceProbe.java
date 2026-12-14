import com.sun.jdi.ArrayReference;
import com.sun.jdi.Bootstrap;
import com.sun.jdi.ObjectReference;
import com.sun.jdi.StringReference;
import com.sun.jdi.Value;
import com.sun.jdi.VirtualMachine;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Automated 3.2.0 acceptance (qa/3.0/MANUAL-ACCEPTANCE-3.2.0.md, VA-01..05) inside a disposable, isolated DBeaver
 * started by qa/isolated/isolated.sh. Keys are real X11 events on the container's Xvfb display (xdotool). The add-in's
 * list rows, Ghost Text and saved document are read through JDI on a loopback-only JDWP port. Never run against a
 * user's DBeaver: it clears the editor and executes DDL on the synthetic database.
 *   java --add-modules jdk.jdi IsolatedAcceptanceProbe.java 5005 [VA-01 VA-02 ...]
 *   java --add-modules jdk.jdi IsolatedAcceptanceProbe.java 5005 latency <native|stable|candidate> <repeat>
 * The latency mode (#27) appends one JSON row per case to /out/latency.jsonl for qa/installed-completion-report.py.
 *   java --add-modules jdk.jdi IsolatedAcceptanceProbe.java 5005 provider <ghost|native>   #89: only that provider answers
 *   java --add-modules jdk.jdi IsolatedAcceptanceProbe.java 5005 override   #93: a connection's own auto-activation setting
 *   java --add-modules jdk.jdi IsolatedAcceptanceProbe.java 5005 bind       bind the editor to the connection and exit
 *   java --add-modules jdk.jdi IsolatedAcceptanceProbe.java 5005 responsive <arm>   typing, cancellation, late popups
 *                                                                              while metadata is slow (qa/slowdb)
 *   java -cp /in/postgresql.jar --add-modules jdk.jdi IsolatedAcceptanceProbe.java 5005 staleness <arm> <jdbc-url>
 *       external DDL from another session: how long until a created table is offered, a dropped one withdrawn
 *   java --add-modules jdk.jdi IsolatedAcceptanceProbe.java 5005 choose <ghost|native>     #89: switch, as Preferences does
 *   java --add-modules jdk.jdi IsolatedAcceptanceProbe.java 5005 sqlite                    #84: bundled SQLite self-test
 */
public final class IsolatedAcceptanceProbe {
   private static final long WAIT = TimeUnit.SECONDS.toNanos(10);
   /** The prepared script; in a portable archive (#91) the workspace lives in the archive's data folder. */
   private static final Path SCRIPT = (Files.isDirectory(Path.of("/home/qa/sql-ghost-text-portable"))
      ? Path.of("/home/qa/sql-ghost-text-portable/data/DBeaverData") : Path.of("/home/qa/.local/share/DBeaverData"))
      .resolve("workspace6/General/Scripts/acceptance.sql");
   private static VirtualMachine vm;
   private static final List<String> failures = new ArrayList<>();
   private static final List<String> passed = new ArrayList<>();

   public static void main(String[] args) throws Exception {
      var socket = Bootstrap.virtualMachineManager().attachingConnectors().stream()
         .filter(connector -> connector.name().equals("com.sun.jdi.SocketAttach")).findFirst().orElseThrow();
      var settings = socket.defaultArguments();
      settings.get("hostname").setValue("127.0.0.1");
      settings.get("port").setValue(args[0]);
      vm = socket.attach(settings);
      if (args.length > 1 && (args[1].equals("provider") || args[1].equals("choose") || args[1].equals("sqlite")
            || args[1].equals("index") || args[1].equals("prefs-index") || args[1].equals("prefs-open") || args[1].equals("saved") || args[1].equals("optin") || args[1].equals("override") || args[1].equals("bind") || args[1].equals("role")
            || args[1].equals("responsive") || args[1].equals("staleness"))) {
         try {
            if (!title().contains("<" + CONNECTION + ">")) bind();
            if (args[1].equals("sqlite")) sqlite();
            else if (args[1].equals("index")) index();
            else if (args[1].equals("prefs-index")) preferencesIndex();
            else if (args[1].equals("prefs-open")) preferencesOpen();
            else if (args[1].equals("saved")) savedNames();
            else if (args[1].equals("role")) roleSwitch();
            else if (args[1].equals("optin")) prototypeArm();
            else if (args[1].equals("override")) connectionOverride();
            else if (args[1].equals("bind")) step("bound", true, title());
            else if (args[1].equals("responsive")) responsive(args[2]);
            else if (args[1].equals("staleness")) staleness(args[2], args[3]);
            else if (args[1].equals("choose")) choose(args[2]);
            else exclusive(args[2]);
         } catch (Exception | AssertionError e) {
            failures.add(e.toString());
         } finally {
            vm.dispose();
         }
         failures.forEach(failure -> System.out.println("FAIL " + failure));
         System.out.println("RESULT " + args[1] + " " + (args.length > 2 ? args[2] : "") + " passed=" + passed + " failed=" + failures.size());
         if (!failures.isEmpty()) System.exit(1);
         return;
      }
      if (args.length > 1 && args[1].equals("latency")) {
         try {
            if (!title().contains("<" + CONNECTION + ">")) bind();
            latency(args[2], Integer.parseInt(args[3]));
         } finally {
            vm.dispose();
         }
         return;
      }
      try {
         // A large-document run keeps the prefilled script: binding would clear it.
         if (!Boolean.getBoolean("sqlghost.keep") || !title().contains("<" + CONNECTION + ">")) bind();
         var checks = args.length > 1 ? List.of(args).subList(1, args.length) : List.of("VA-01", "VA-02", "VA-03", "VA-04", "VA-05");
         for (String check : checks) {
            int before = failures.size();
            try {
               switch (check) {
                  case "VA-01" -> virtualKeys();
                  case "VA-02" -> temporaryTables();
                  case "VA-03" -> dateRange();
                  case "VA-04" -> qualifiedColumns();
                  case "VA-05" -> largeCatalog();
                  case "VA-125" -> linkedTemplate();
                  case "VA-125A" -> allTemplates();
                  case "VA-139" -> typedCase();
                  case "VA-140" -> typedRows();
                  case "VA-143" -> listBeforeFrom();
                  case "VA-152C" -> columnsBeforeFrom();
                  case "VA-176" -> freshAfterDdl();
                  case "VA-142" -> snippetUndo();
                  case "VA-142H" -> snippetHistory();
                  case "VA-142D" -> snippetDisposal();
                  case "VA-120" -> bothSurfaces();
                  case "VA-148" -> noOpList();
                  case "VA-148L" -> closeLatency(30);
                  case "VA-WL" -> workload();
                  case "VA-158" -> learnOnce();
                  case "VA-HO" -> holdout();
                  case "VA-H2" -> holdout2();
                  case "VA-182" -> dialect("positive", POSTGRES_OFFERS, true);
                  case "VA-152D" -> dialect("positive", STARROCKS_OFFERS, true);
                  case "VA-183" -> dialect("forbidden", forbidden(), false);
                  case "VA-187" -> recordingOff();
                  case "VA-189" -> phantomLine();
                  case "VA-189H" -> hostLayoutAndCycles();
                  case "VA-189L" -> largeDocuments();
                  default -> throw new IllegalArgumentException(check);
               }
            } catch (Exception | AssertionError e) {
               failures.add(check + ": " + e);
            }
            (failures.size() == before ? passed : new ArrayList<String>()).add(check);
            System.out.println((failures.size() == before ? "PASS " : "FAIL ") + check);
            shot(check);
         }
      } finally {
         vm.dispose();
      }
      failures.forEach(failure -> System.out.println("  " + failure));
      System.out.println("RESULT passed=" + passed + " failed=" + failures.size());
      if (!failures.isEmpty()) System.exit(1);
   }

   // ----- checks -----

   /** VA-01 (#8, #32): a seeded DBeaver virtual key and a declared key with its index note. */
   private static void virtualKeys() throws Exception {
      var labels = list("SELECT * FROM archive.orders o JOIN archive.customer c ON ", true, "Virtual foreign key");
      expect(labels, "Virtual foreign key", "VA-01 virtual key");
      expect(labels, "customer_id", "VA-01 condition");
      var declared = list("SELECT * FROM sales.orders o JOIN sales.customer c ON ", true, "Foreign key");
      expect(declared, "Foreign key", "VA-01 declared key");
      if (declared.stream().anyMatch(label -> label.contains("Virtual foreign key")))
         throw new AssertionError("declared key labelled virtual: " + declared);
   }

   /** VA-02 (#38): a temporary table in the creating session only; gone after DROP. */
   private static void temporaryTables() throws Exception {
      execute("CREATE TEMP TABLE recent_orders (order_id integer, total numeric)");
      expect(list("SELECT * FROM rec", true, "recent_orders"), "recent_orders", "VA-02 relation in the creating session");
      clear();
      type("SELECT  FROM recent_orders r");
      xdo("key", "Home");
      for (int i = 0; i < 7; i++) xdo("key", "Right");
      type("r.");
      var columns = labels(true, "total");
      expect(columns, "order_id", "VA-02 columns");
      expect(columns, "total", "VA-02 columns");
      xdo("key", "Escape");
      // A new script editor gets its own connection context (DBeaver default): the table must not be offered there.
      xdo("key", "ctrl+bracketright");
      Thread.sleep(3000);
      var other = list("SELECT * FROM rec", false);
      if (other.stream().anyMatch(label -> label.contains("recent_orders")))
         throw new AssertionError("temporary table offered in another session: " + other);
      xdo("key", "Escape");
      xdo("key", "ctrl+Page_Up");
      Thread.sleep(1500);
      execute("DROP TABLE recent_orders");
      var after = list("SELECT * FROM rec", false);
      if (after.stream().anyMatch(label -> label.contains("recent_orders")))
         throw new AssertionError("temporary table still offered after DROP: " + after);
   }

   /** VA-03 (#30): the day range before a finished expression, never before a continuing one. */
   private static void dateRange() throws Exception {
      var labels = list("SELECT * FROM analytics.fact_order_events f WHERE f.event_ts >= ", true, " AND f.event_ts <");
      expect(labels, "CURRENT_DATE AND f.event_ts < CURRENT_DATE + 1", "VA-03 range");
      xdo("key", "Escape");
      clear();
      String suffix = " + INTERVAL '1 day'";
      type("SELECT * FROM analytics.fact_order_events f WHERE f.event_ts >= " + suffix);
      for (int i = 0; i < suffix.length(); i++) xdo("key", "Left");
      xdo("key", "ctrl+alt+g");
      var before = labels(false);
      if (before.stream().anyMatch(label -> label.contains(" AND f.event_ts <")))
         throw new AssertionError("range offered before a continuing expression: " + before);
      xdo("key", "Escape");
   }

   /** VA-04 (#55): columns after schema.table., Tab acceptance and Undo, alias negative. */
   private static void qualifiedColumns() throws Exception {
      var labels = list("SELECT * FROM reporting.customer WHERE reporting.customer.", true, "full_name");
      expect(labels, "full_name", "VA-04 columns");
      if (labels.stream().anyMatch(label -> label.startsWith("email"))) throw new AssertionError("other schema's column: " + labels);
      // Close the explicit picker: Tab acceptance is about the inline ghost text after typing in the editor.
      xdo("key", "Escape");
      Thread.sleep(300);
      type("full_");
      Thread.sleep(1500);
      xdo("key", "Tab");
      Thread.sleep(800);
      String accepted = saved();
      if (!accepted.equalsIgnoreCase("SELECT * FROM reporting.customer WHERE reporting.customer.full_name"))
         throw new AssertionError("Tab inserted: " + accepted);
      xdo("key", "ctrl+z");
      Thread.sleep(500);
      String undone = saved();
      if (!undone.equalsIgnoreCase("SELECT * FROM reporting.customer WHERE reporting.customer.full_"))
         throw new AssertionError("one Undo left: " + undone);
      xdo("key", "Escape");
      var aliased = list("SELECT * FROM reporting.customer c WHERE reporting.customer.", false);
      if (!aliased.isEmpty()) throw new AssertionError("alias should hide the table name: " + aliased);
   }

   /** #125: an explicit template, its fields filled with Tab between them, and one Undo back to the typed text. */
   private static void linkedTemplate() throws Exception {
      // The templates are asked for with FROM already written; the list is narrowed to its template rows.
      clear();
      type("SELECT  FROM pg_class");
      xdo("key", "Home", "Right", "Right", "Right", "Right", "Right", "Right", "Right");
      type("cas");
      saved(); // let the automatic popup of the typed text settle before the explicit request
      labels(true, "Snippet");
      type("snippet");
      Thread.sleep(500);
      xdo("key", "Return");
      Thread.sleep(500);
      type("alpha");
      xdo("key", "Tab");
      type("beta");
      xdo("key", "Tab");
      type("gamma");
      // Tab cycles the fields; Escape leaves linked editing. Undo follows at once, before any save.
      xdo("key", "Escape");
      Thread.sleep(500);
      xdo("key", "ctrl+z");
      Thread.sleep(500);
      String undone = saved();
      if (!undone.equalsIgnoreCase("SELECT cas FROM pg_class")) throw new AssertionError("one Undo left: " + undone);
   }

   /**
    * #125: every template the connected engine offers, each accepted, all fields filled, and one Undo back to the typed
    * text. -Dsqlghost.templates is the expected number of distinct templates (PostgreSQL 12).
    */
   private static void allTemplates() throws Exception {
      var fields = java.util.regex.Pattern.compile("(?i)\\b(group_expression|sort_expression|condition|result|fallback|target_type|cte_name|query_expression"
         + "|source_relation|anchor_query|recursive_query|joined_relation|date_part|date_modifier|json_path)\\b");
      var done = new java.util.TreeSet<String>();
      var failed = new ArrayList<String>();
      for (String prefix : List.of("row", "ran", "cas", "sum", "ext", "jso", "dat", "get", "wi", "sel")) {
         boolean query = prefix.equals("wi") || prefix.equals("sel");
         String right = query ? "" : " FROM pg_class";
         String sql = (query ? "" : "SELECT ") + prefix + right;
         for (int index = 0; ; index++) {
            open(sql, right);
            var rows = labels(true, null);
            // Metadata rows may still arrive and move the templates: select by position only once the list is unchanged.
            for (List<String> seen = List.of(); !rows.equals(seen); ) {
               seen = rows;
               Thread.sleep(800);
               rows = visibleLabels().orElse(List.of());
            }
            var snippets = rows.stream().filter(row -> row.endsWith("Snippet") || row.endsWith("Query template")).toList();
            if (index >= snippets.size()) break;
            String row = snippets.get(index), body = row.substring(0, row.lastIndexOf("  ·  "));
            for (int i = 0; i < rows.indexOf(row); i++) { xdo("key", "Down"); Thread.sleep(60); }
            xdo("key", "Return");
            Thread.sleep(700);
            var expected = new StringBuilder();
            var match = fields.matcher(body);
            // A name that occurs twice is one linked field: typed once, mirrored, and Tab does not stop there again.
            var filledNames = new java.util.LinkedHashMap<String, String>();
            while (match.find()) {
               String name = match.group().toLowerCase(Locale.ROOT);
               if (!filledNames.containsKey(name)) {
                  if (!filledNames.isEmpty()) xdo("key", "Tab");
                  filledNames.put(name, "f" + filledNames.size());
                  type(filledNames.get(name));
               }
               match.appendReplacement(expected, filledNames.get(name));
            }
            match.appendTail(expected);
            xdo("key", "Escape");
            Thread.sleep(700);
            // With columns in scope a field shows its own proposal popup, which takes the first Escape.
            if (addIns().stream().anyMatch(addIn -> ((com.sun.jdi.BooleanValue) get(addIn, "snippetSession")).value())) {
               System.out.println("  still in linked editing after one Escape: " + body);
               shot("second-escape");
               xdo("key", "Escape");
               Thread.sleep(700);
            }
            String want = (query ? "" : "SELECT ") + expected + right, filled = saved();
            xdo("key", "ctrl+z");
            Thread.sleep(500);
            String undone = saved();
            if (!filled.equalsIgnoreCase(want)) failed.add(body + " -> " + filled);
            else if (!undone.equalsIgnoreCase(sql)) failed.add(body + " Undo -> " + undone);
            else if (done.add(body.toUpperCase(Locale.ROOT))) System.out.println("  " + filled);
         }
         xdo("key", "Escape");
      }
      System.out.println("  templates verified: " + done.size());
      if (!failed.isEmpty() || done.size() != Integer.getInteger("sqlghost.templates", 12))
         throw new AssertionError(done.size() + " verified; failed: " + failed);
   }

   /** Types {@code sql} and leaves the caret before {@code right}. */
   private static void open(String sql, String right) throws Exception {
      clear();
      type(sql);
      for (int i = 0; i < right.length(); i++) xdo("key", "Left");
      saved(); // lets the automatic suggestions of the typed text settle
   }

   /** #139: an upper-case prefix of a lower-case column gives one upper-case token, in the list and on acceptance. */
   private static void typedCase() throws Exception {
      // -Dsqlghost.seeded=true (MySQL, StarRocks, SQLite): sg_rows is created in the engine's own dialect beforehand.
      if (!Boolean.getBoolean("sqlghost.seeded")) {
         execute("DROP TABLE IF EXISTS sg_rows");
         execute("CREATE TABLE sg_rows (amount numeric(10,2), dt date NOT NULL, flag boolean, "
            + "doc jsonb, label text, PRIMARY KEY (dt)) PARTITION BY RANGE (dt)");
      }
      var labels = list("SELECT * FROM sg_rows WHERE AM", true, "AMOUNT");
      if (!labels.getFirst().toLowerCase().startsWith("amount")) throw new AssertionError("#147 column first: " + labels);
      expect(labels, "AMOUNT", "typed case");
      xdo("key", "Return");
      Thread.sleep(800);
      if (!saved().endsWith(" AMOUNT")) throw new AssertionError("inserted: " + saved());
      xdo("key", "ctrl+z");
      Thread.sleep(500);
      if (!saved().endsWith(" AM")) throw new AssertionError("one Undo left: " + saved());
      xdo("key", "Escape");
   }

   /** #140: leaves the column list of the partitioned table open for the screenshot. Run after VA-139. */
   private static void typedRows() throws Exception {
      expect(list("SELECT * FROM sg_rows WHERE ", true, "amount"), "amount", "columns");
      Thread.sleep(4000);
   }

   /** #143: the explicit list answers while no FROM is written yet. */
   private static void listBeforeFrom() throws Exception {
      expect(list("SELECT cas", true, "Snippet"), "Snippet", "before FROM");
      xdo("key", "Escape");
      expect(list("SELECT a, cas", true, "Snippet"), "Snippet", "second select item");
      xdo("key", "Escape");
   }

   /** #152: before any FROM, a column of an already queried table is listed and inserted bare. Needs sg_rows (VA-139). */
   private static void columnsBeforeFrom() throws Exception {
      execute("SELECT * FROM sg_rows");
      expect(list("SELECT am", true, "sg_rows"), "amount  ·  sg_rows", "queried column before FROM");
      xdo("key", "Return");
      Thread.sleep(800);
      if (!saved().equalsIgnoreCase("SELECT amount")) throw new AssertionError("inserted: " + saved());
      xdo("key", "Escape");
   }

   /**
    * #175, #176, #178: after the plug-in has cached a table list, columns and row labels, DDL run in the editor is
    * reflected: a created, renamed or dropped name is offered or no longer offered, and a changed column type is shown.
    */
   private static void freshAfterDdl() throws Exception {
      execute("DROP TABLE IF EXISTS sg_ddl_one");
      execute("DROP TABLE IF EXISTS sg_ddl_two");
      execute("CREATE TABLE sg_ddl_one (alpha_old integer)");
      expect(list("SELECT * FROM sg_ddl_", true, "sg_ddl_one"), "sg_ddl_one", "first table list");
      var before = list("SELECT * FROM sg_ddl_one WHERE alp", true, "alpha_old");
      expect(before, "alpha_old", "first column list");
      Thread.sleep(2000); // row labels load after the list
      System.out.println("  labels before: " + labels(false, "alpha_old"));
      execute("ALTER TABLE sg_ddl_one RENAME COLUMN alpha_old TO alpha_new");
      execute("ALTER TABLE sg_ddl_one ALTER COLUMN alpha_new TYPE text");
      list("SELECT * FROM sg_ddl_one WHERE alp", true, "alpha_new");
      Thread.sleep(2000);
      var after = labels(false, "alpha_new");
      System.out.println("  labels after: " + after);
      if (after.stream().anyMatch(row -> row.contains("alpha_old"))) throw new AssertionError("renamed column still offered: " + after);
      var row = after.stream().filter(label -> label.contains("alpha_new")).findFirst()
         .orElseThrow(() -> new AssertionError("new column missing: " + after));
      if (row.toLowerCase().contains("int")) throw new AssertionError("stale column type: " + row);
      execute("CREATE TABLE sg_ddl_two (id integer)");
      expect(list("SELECT * FROM sg_ddl_", true, "sg_ddl_two"), "sg_ddl_two", "created table");
      execute("DROP TABLE sg_ddl_one");
      var tables = list("SELECT * FROM sg_ddl_", true, "sg_ddl_two");
      Thread.sleep(2000);
      tables = labels(false, "sg_ddl_two");
      if (tables.stream().anyMatch(label -> label.contains("sg_ddl_one"))) throw new AssertionError("dropped table still offered: " + tables);
      execute("DROP TABLE sg_ddl_two");
      System.out.println("  tables after drop: " + tables);
   }

   /** #142: fill the three linked fields, leave with Escape, and one Undo restores the typed text. */
   private static void snippetUndo() throws Exception {
      list("SELECT cas", true, "Snippet");
      type("snippet");
      Thread.sleep(500);
      xdo("key", "Return");
      Thread.sleep(500);
      type("alpha");
      xdo("key", "Tab");
      type("beta");
      xdo("key", "Tab");
      type("gamma");
      xdo("key", "Escape");
      Thread.sleep(800);
      String filled = saved();
      if (!filled.equalsIgnoreCase("SELECT CASE WHEN alpha THEN beta ELSE gamma END")) throw new AssertionError("filled: " + filled);
      xdo("key", "ctrl+z");
      Thread.sleep(500);
      String undone = saved();
      if (!undone.equalsIgnoreCase("SELECT cas")) throw new AssertionError("one Undo left: " + undone);
      xdo("key", "ctrl+shift+z");
      Thread.sleep(500);
      if (!saved().equalsIgnoreCase(filled)) throw new AssertionError("Redo: " + saved());
   }

   /** #120, #146: both surfaces and the keys of each. Needs sg_rows (VA-139). */
   private static void bothSurfaces() throws Exception {
      String columns = "SELECT * FROM sg_rows s WHERE s.";
      both(columns + "am", "ount", "Tab", columns + "amount", columns + "am");
      both(columns + "am", "ount", "Right", columns + "amount", columns + "am");
      both(columns + "am", "ount", "Return", columns + "amount", columns + "am");
      both("SELECT * FROM sg_r", "ows", "Tab", "SELECT * FROM sg_rows", "SELECT * FROM sg_r");
      // Up/Down move the list only: the ghost stays, Enter takes the selected row, Tab the ghost.
      both(columns + "d", null, "Down Tab", null, columns + "d");
      both(columns + "d", null, "Down Return", null, columns + "d");
      // Escape dismisses both and changes nothing.
      list(columns + "am", false, "amount");
      awaitGhost("'ount'");
      xdo("key", "Escape");
      Thread.sleep(1000);
      if (!ghost().equals("none") || visibleLabels().isPresent()) throw new AssertionError("after Escape: " + ghost() + " " + visibleLabels());
      if (!saved().equalsIgnoreCase(columns + "am")) throw new AssertionError("Escape edited: " + saved());
      // The explicit list has the focus: Enter takes its row as one edit, Escape leaves neither surface.
      for (String key : List.of("Return", "Escape")) {
         list(columns + "am", true, "amount");
         Thread.sleep(1500);
         System.out.println("  explicit list with ghost " + ghost() + ", " + key);
         xdo("key", key);
         Thread.sleep(1000);
         String want = columns + (key.equals("Return") ? "amount" : "am");
         if (!saved().equalsIgnoreCase(want)) throw new AssertionError("explicit " + key + ": " + saved());
         if (!ghost().equals("none") || key.equals("Escape") && visibleLabels().isPresent()) throw new AssertionError("explicit " + key + " left " + ghost() + " " + visibleLabels());
         if (key.equals("Return")) {
            xdo("key", "ctrl+z");
            Thread.sleep(500);
            if (!saved().equalsIgnoreCase(columns + "am")) throw new AssertionError("explicit one Undo: " + saved());
         }
      }
      // #148: a name typed in full leaves Return to the editor.
      list(columns + "amount", false, "amount");
      Thread.sleep(1500);
      xdo("key", "Return");
      type("x");
      Thread.sleep(800);
      if (!saved().replace("\r", "").matches("(?i).*s\\.amount\n\\s*x")) throw new AssertionError("Return after a full name: " + saved().replace("\n", "\\n"));
      xdo("key", "Escape");
      // No suggestions: Tab, Down and Return are the editor's own.
      clear();
      xdo("key", "minus", "minus");
      type(" note");
      Thread.sleep(1500);
      xdo("key", "Tab", "Return");
      type("x");
      Thread.sleep(500);
      if (!saved().replace("\r", "").matches("-- note[\t ]+\n\\s*x")) throw new AssertionError("plain keys: " + saved().replace("\n", "\\n"));
   }

   // ----- #148: an automatic list never offers the name already typed in full -----

   /** JDBC metadata calls since {@link #countJdbc()}: breakpoints that do not suspend anything. */
   private static final java.util.concurrent.atomic.AtomicInteger JDBC = new java.util.concurrent.atomic.AtomicInteger();
   private static int jdbcBreakpoints;
   /** Full ranker invocations and provider executions since {@link #countEngine()}. */
   private static final java.util.concurrent.atomic.AtomicInteger RANKINGS = new java.util.concurrent.atomic.AtomicInteger(),
      PROVIDERS = new java.util.concurrent.atomic.AtomicInteger();
   private static boolean engineCounted;

   /** Non-suspending breakpoints on the full ranker and on the provider run; the classes are loaded once something was typed. */
   private static void countEngine() {
      if (engineCounted) return;
      for (var entry : java.util.Map.of("dev.sqlghost.SharedRanker", "rank", "dev.sqlghost.RecommendationOrchestrator", "collect").entrySet())
         for (var type : vm.classesByName(entry.getKey()))
            for (var method : type.methodsByName(entry.getValue()))
               if (method.location() != null) {
                  var request = vm.eventRequestManager().createBreakpointRequest(method.location());
                  request.putProperty("engine", entry.getValue());
                  request.setSuspendPolicy(com.sun.jdi.request.EventRequest.SUSPEND_NONE);
                  request.enable();
                  engineCounted = true;
               }
      if (!engineCounted) throw new AssertionError("no ranker or provider method to count");
   }

   private static void countJdbc() {
      if (jdbcBreakpoints > 0) return;
      for (var type : vm.classesByName("org.postgresql.jdbc.PgDatabaseMetaData"))
         for (var method : type.methods())
            if (List.of("getColumns", "getPrimaryKeys", "getImportedKeys", "getIndexInfo", "getTables", "getSchemas").contains(method.name())
                  && method.location() != null) {
               var request = vm.eventRequestManager().createBreakpointRequest(method.location());
               request.setSuspendPolicy(com.sun.jdi.request.EventRequest.SUSPEND_NONE);
               request.enable();
               jdbcBreakpoints++;
            }
      if (jdbcBreakpoints == 0) throw new AssertionError("no JDBC metadata method to count");
      var events = new Thread(() -> {
         try {
            while (true) {
               var set = vm.eventQueue().remove();
               for (var event : set) if (event instanceof com.sun.jdi.event.BreakpointEvent hit) {
                  Object kind = hit.request().getProperty("engine");
                  if ("rank".equals(kind)) RANKINGS.incrementAndGet();
                  else if ("collect".equals(kind)) PROVIDERS.incrementAndGet();
                  else JDBC.incrementAndGet();
               }
               set.resume();
            }
         } catch (Exception stopped) {
            // the VM was disposed
         }
      }, "jdbc-count");
      events.setDaemon(true);
      events.start();
   }

   private static long counter(String name) {
      for (var type : vm.classesByName("dev.sqlghost.CompletionSession")) {
         var field = type.fieldByName(name);
         if (field != null && type.getValue(field) instanceof ObjectReference value && get(value, "value") instanceof com.sun.jdi.LongValue number)
            return number.value();
      }
      return -1;
   }

   private static boolean noPicker() {
      return addIns().stream().allMatch(addIn -> get(addIn, "picker") == null);
   }

   private static boolean rowNamed(List<String> rows, String name) {
      return rows.stream().anyMatch(row -> row.split("  ·  ", 2)[0].equalsIgnoreCase(name));
   }

   /** Types one character at a time; returns the rows shown after each (empty when no list is open). */
   private static List<List<String>> typeEach(String text, long gapMs) throws Exception {
      var steps = new ArrayList<List<String>>();
      for (char c : text.toCharArray()) {
         xdo("type", "--delay", "35", "--", String.valueOf(c));
         Thread.sleep(gapMs);
         steps.add(visibleLabels().orElse(List.of()));
      }
      return steps;
   }

   /** The list closed within a few seconds of the last character and never came back for two seconds more. */
   private static void closesAndStays(String what) throws Exception {
      long start = System.nanoTime();
      if (await(() -> noPicker() ? Boolean.TRUE : null, TimeUnit.SECONDS.toNanos(3)) == null)
         throw new AssertionError(what + ": the list is still open with " + visibleLabels());
      System.out.println("  " + what + ": closed after " + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) + " ms");
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
      while (System.nanoTime() < end) {
         if (!noPicker()) throw new AssertionError(what + ": the list reopened with " + visibleLabels());
         Thread.sleep(50);
      }
   }

   /** Total garbage collection time of the other Java processes in the container (DBeaver), for attributing a slow step. */
   private static long gcMillis() throws Exception {
      String bin = System.getProperty("java.home") + "/bin/";
      double seconds = 0;
      for (String pid : new String(new ProcessBuilder(bin + "jps", "-q").start().getInputStream().readAllBytes()).split("\\s+")) {
         if (pid.isBlank() || Long.parseLong(pid) == ProcessHandle.current().pid()) continue;
         var lines = new String(new ProcessBuilder(bin + "jstat", "-gc", pid).start().getInputStream().readAllBytes()).strip().split("\\n");
         if (lines.length < 2) continue;
         var names = lines[0].strip().split("\\s+");
         var values = lines[1].strip().split("\\s+");
         for (int i = 0; i < names.length; i++) if (names[i].equals("GCT")) seconds += Double.parseDouble(values[i]);
      }
      return Math.round(seconds * 1000);
   }

   private static long median(List<Long> values) {
      var sorted = new ArrayList<>(values);
      java.util.Collections.sort(sorted);
      return sorted.get(sorted.size() / 2);
   }

   /**
    * #148: the dismissal is the key's own edit handling. Per cycle: Backspace restores the name from the session, the last
    * character closes the list again; read the in-process stamps of that edit and of the close (no probe round trip in them).
    */
   private static void closeLatency(int cycles) throws Exception {
      countJdbc();
      execute("DROP TABLE IF EXISTS sg148_lat");
      execute("CREATE TABLE sg148_lat (id int)");
      clear();
      type("SELECT * FROM ");
      typeEach("sg148_lat", 300);
      closesAndStays("latency warm-up");
      countEngine();
      var edit = new ArrayList<Long>();
      var cost = new ArrayList<Long>();
      var back = new ArrayList<Long>();
      var seen = new ArrayList<Long>();
      var wall = new ArrayList<Long>();
      var slow = new ArrayList<String>();
      long generations = 0, analyses = 0, jdbc = 0, providers = 0, backRankings = 0, closeRankings = 0;
      for (int i = 0; i < cycles; i++) {
         final int cycle = i;
         long g = counter("GENERATIONS"), a = counter("ANALYSES"), j = JDBC.get(), r = RANKINGS.get(), pr = PROVIDERS.get();
         xdo("key", "BackSpace");
         if (await(() -> visibleLabels().filter(rows -> rowNamed(rows, "sg148_lat")).orElse(null), TimeUnit.SECONDS.toNanos(4)) == null)
            throw new AssertionError("cycle " + cycle + ": Backspace did not restore the name: " + visibleLabels());
         Thread.sleep(400);
         back.add(counter("EDIT_COST_NS"));
         long afterBack = RANKINGS.get();
         backRankings += afterBack - r;
         long stamp = counter("EDIT_NS"), collected = gcMillis();
         long wallStart = System.currentTimeMillis();
         xdo("type", "--delay", "35", "--", "t");
         long sent = System.nanoTime();
         if (await(() -> noPicker() ? Boolean.TRUE : null, TimeUnit.SECONDS.toNanos(3)) == null)
            throw new AssertionError("cycle " + cycle + ": the list is still open with " + visibleLabels());
         long observed = System.nanoTime() - sent;
         long editedAt = counter("EDIT_NS"), closedAt = counter("CLOSE_NS");
         if (editedAt == stamp) throw new AssertionError("cycle " + cycle + ": the edit handler did not run");
         edit.add(closedAt - editedAt);
         cost.add(counter("EDIT_COST_NS"));
         if (closedAt - editedAt > TimeUnit.MILLISECONDS.toNanos(25))
            slow.add(String.format("cycle %d: %.1f ms, garbage collection in that step %d ms", cycle, (closedAt - editedAt) / 1e6, gcMillis() - collected));
         seen.add(observed);
         wall.add(counter("CLOSE_WALL_MS") - wallStart);
         generations += counter("GENERATIONS") - g; analyses += counter("ANALYSES") - a; jdbc += JDBC.get() - j;
         closeRankings += RANKINGS.get() - afterBack; providers += PROVIDERS.get() - pr;
      }
      Thread.sleep(300);
      long worst = java.util.Collections.max(edit), worstCost = java.util.Collections.max(cost);
      System.out.printf("  close latency over %d cycles: edit->close median %.2f ms max %.2f ms; edit handler UI time median %.2f ms max %.2f ms;"
         + " key send->close wall clock (incl. xdotool spawn and its 35 ms typing delay) median %d ms max %d ms; probe-observed (incl. JDI polling) median %d ms max %d ms%n",
         cycles, median(edit) / 1e6, worst / 1e6, median(cost) / 1e6, worstCost / 1e6, median(wall), java.util.Collections.max(wall),
         TimeUnit.NANOSECONDS.toMillis(median(seen)), TimeUnit.NANOSECONDS.toMillis(java.util.Collections.max(seen)));
      System.out.printf("  Backspace restore, edit handler UI time median %.2f ms max %.2f ms%n", median(back) / 1e6, java.util.Collections.max(back) / 1e6);
      System.out.printf("  rankings: Backspace step %d, closing key %d; generations +%d analyses +%d JDBC +%d providers +%d; steps over 25 ms %s%n",
         backRankings, closeRankings, generations, analyses, jdbc, providers, slow);
      // Fast cold typing: the whole name in one go, a list may or may not have had time to open; report the last close after the last edit.
      var late = new ArrayList<String>();
      for (int i = 0; i < 8; i++) {
         clear();
         Thread.sleep(500);
         long wallStart = System.currentTimeMillis();
         type("SELECT * FROM sg148_lat");
         Thread.sleep(1500);
         if (!noPicker()) throw new AssertionError("fast typing left the list open with " + visibleLabels());
         long editedAt = counter("EDIT_NS"), closedAt = counter("CLOSE_NS");
         late.add(closedAt >= editedAt ? String.format("%.1f ms after the last edit", (closedAt - editedAt) / 1e6) : "not open at the last edit");
      }
      System.out.println("  fast cold typing, last edit to close: " + late);
      execute("DROP TABLE IF EXISTS sg148_lat");
      if (generations != 0 || analyses != 0 || jdbc != 0 || backRankings != 0 || closeRankings != 0 || providers != 0)
         throw new AssertionError("closing recomputed: generations +" + generations + " analyses +" + analyses + " JDBC +" + jdbc
            + " rankings on Backspace +" + backRankings + ", on the closing key +" + closeRankings + " providers +" + providers);
      if (worst < 0 || worst > TimeUnit.MILLISECONDS.toNanos(50))
         throw new AssertionError("the list closed " + worst / 1e6 + " ms after the edit, more than 50 ms");
   }

   /** #148: automatic close at the last character, a longer name and a case-changing one kept, Backspace, manual list, keys. */
   private static void noOpList() throws Exception {
      countJdbc();
      for (String name : List.of("sg148_solo", "sg148_arch_old", "sg148_arch", "\"Sg148Mixed\"")) execute("DROP TABLE IF EXISTS " + name);
      execute("CREATE TABLE sg148_solo (id int, amount numeric, note text)");
      execute("CREATE TABLE sg148_arch (id int)");
      execute("CREATE TABLE sg148_arch_old (id int)");
      execute("CREATE TABLE \"Sg148Mixed\" (id int)");
      // 1. Table: open on the last-but-one character, closed at the last one, closed for good, Return is the editor's.
      clear();
      type("SELECT * FROM ");
      var steps = typeEach("sg148_solo", 300);
      var before = steps.get(steps.size() - 2);
      if (!rowNamed(before, "sg148_solo")) throw new AssertionError("table before the last character: " + before);
      closesAndStays("table");
      // Backspace restores the candidates from the session: no new generation, no JDBC call.
      long generations = counter("GENERATIONS"), jdbc = JDBC.get();
      xdo("key", "BackSpace");
      var restored = await(() -> visibleLabels().filter(rows -> rowNamed(rows, "sg148_solo")).orElse(null), TimeUnit.SECONDS.toNanos(4));
      if (restored == null) throw new AssertionError("Backspace did not restore the table: " + visibleLabels());
      Thread.sleep(800);
      System.out.println("  Backspace: generations +" + (counter("GENERATIONS") - generations) + ", JDBC +" + (JDBC.get() - jdbc) + ", rows " + restored);
      if (counter("GENERATIONS") != generations) throw new AssertionError("Backspace ranked again: +" + (counter("GENERATIONS") - generations));
      if (JDBC.get() != jdbc) throw new AssertionError("Backspace asked the database: +" + (JDBC.get() - jdbc));
      type("o");
      closesAndStays("table retyped");
      // The explicit list still offers everything, the name typed in full included.
      xdo("key", "ctrl+alt+g");
      var manual = await(() -> visibleLabels().filter(rows -> rowNamed(rows, "sg148_solo")).orElse(null), WAIT);
      if (manual == null) {
         for (var addIn : addIns()) System.out.println("  no explicit list: picker=" + get(addIn, "picker") + " pickerContext=" + get(addIn, "pickerContext")
            + " automatic=" + get(addIn, "automaticPicker") + " answered=" + get(addIn, "answered") + " spentList=" + get(addIn, "spentList")
            + " dismissed=" + get(addIn, "dismissed") + " providerActive=" + get(addIn, "providerActive") + " text=" + saved());
         throw new AssertionError("the explicit list lost the typed name: " + visibleLabels());
      }
      xdo("key", "Escape");
      Thread.sleep(500);
      // Return belongs to the editor once the list is gone.
      xdo("key", "Return");
      type("x");
      Thread.sleep(500);
      if (!saved().replace("\r", "").matches("(?is).*from sg148_solo\\s*\n\\s*x")) throw new AssertionError("Return after the name: " + saved().replace("\n", "\\n"));
      // 2. A longer name stays; Return takes it and one Undo gives the typed text back.
      clear();
      type("SELECT * FROM ");
      steps = typeEach("sg148_arch", 300);
      var longer = await(() -> visibleLabels().filter(rows -> rowNamed(rows, "sg148_arch_old")).orElse(null), TimeUnit.SECONDS.toNanos(4));
      if (longer == null) throw new AssertionError("the longer name vanished: " + visibleLabels());
      if (rowNamed(longer, "sg148_arch")) throw new AssertionError("the typed name is still a row: " + longer);
      Thread.sleep(800);
      if (visibleLabels().isEmpty()) throw new AssertionError("the list with the longer name closed");
      xdo("key", "Return");
      Thread.sleep(800);
      if (!saved().toLowerCase().endsWith("from sg148_arch_old")) throw new AssertionError("longer name taken: " + saved());
      xdo("key", "ctrl+z");
      Thread.sleep(500);
      if (!saved().toLowerCase().endsWith("from sg148_arch")) throw new AssertionError("one Undo: " + saved());
      // 3. A column of an alias.
      clear();
      type("SELECT * FROM sg148_solo s WHERE s.");
      steps = typeEach("amount", 300);
      if (!rowNamed(steps.get(steps.size() - 2), "amount")) throw new AssertionError("column before the last character: " + steps.get(steps.size() - 2));
      closesAndStays("column");
      xdo("key", "Return");
      type("y");
      Thread.sleep(500);
      if (!saved().replace("\r", "").matches("(?is).*s\\.amount\\s*\n\\s*y")) throw new AssertionError("Return after the column: " + saved().replace("\n", "\\n"));
      // 4. An open quote with its auto-closed partner: accepting the name moves the caret past the closing quote, so the
      // row is an edit, not a no-op. It stays, and Return takes it.
      clear();
      type("SELECT * FROM ");
      typeEach("\"sg148_solo", 300);
      var quoted = await(() -> visibleLabels().filter(rows -> rows.stream().anyMatch(row -> row.startsWith("\"sg148_solo\""))).orElse(null), TimeUnit.SECONDS.toNanos(4));
      if (quoted == null) throw new AssertionError("the quoted name vanished: " + visibleLabels() + " " + saved());
      Thread.sleep(1500);
      if (visibleLabels().isEmpty()) throw new AssertionError("the list closed though accepting the name passes the closing quote");
      xdo("key", "Return");
      type("x");
      Thread.sleep(500);
      if (!saved().replace("\r", "").endsWith("\"sg148_solo\"x")) throw new AssertionError("the caret did not pass the closing quote: " + saved());
      xdo("key", "Escape");
      for (String name : List.of("sg148_solo", "sg148_arch_old", "sg148_arch", "\"Sg148Mixed\"")) execute("DROP TABLE IF EXISTS " + name);
      // The dismissal is immediate and computes nothing.
      closeLatency(30);
   }

   /** Opens the automatic list, requires the ghost beside it, presses the keys, then one Undo. */
   private static void both(String sql, String suffix, String keys, String expected, String undone) throws Exception {
      var labels = list(sql, false, "·");
      String shown = awaitGhost(suffix == null ? null : "'" + suffix + "'");
      String selected = labels.size() > 1 ? labels.get(1).split("  ·")[0] : "";
      if (suffix == null && labels.size() < 2) throw new AssertionError("need two rows: " + labels);
      if (suffix == null) System.out.println("  rows at open " + labels + ", with ghost " + visibleLabels());
      for (String key : keys.split(" ")) {
         xdo("key", key);
         Thread.sleep(400);
         if (key.equals("Down") && !ghost().equals(shown)) throw new AssertionError("ghost after Down: " + shown + " -> " + ghost());
      }
      Thread.sleep(600);
      if (expected == null) expected = sql.substring(0, sql.length() - 1)
         + (keys.endsWith("Tab") ? "d" + shown.substring(1, shown.length() - 1) : selected);
      String text = saved();
      if (!text.equalsIgnoreCase(expected)) throw new AssertionError(keys + " on [" + sql + "]: " + text + ", expected " + expected);
      xdo("key", "ctrl+z");
      Thread.sleep(500);
      if (!saved().equalsIgnoreCase(undone)) throw new AssertionError("one Undo after " + keys + ": " + saved());
      System.out.println("  " + keys + " [" + sql + "] ghost " + shown + " -> " + expected);
      xdo("key", "Escape");
   }

   private static String awaitGhost(String expected) throws InterruptedException {
      String found = await(() -> {
         String now = ghost();
         return visibleLabels().isPresent() && (expected == null ? !now.equals("none") : now.equals(expected)) ? now : null;
      }, TimeUnit.SECONDS.toNanos(8));
      if (found == null) throw new AssertionError("list " + visibleLabels() + " with ghost " + ghost() + ", expected " + expected);
      return found;
   }

   private static String ghost() {
      for (var addIn : addIns()) {
         var preview = (ObjectReference) get(addIn, "preview");
         if (preview != null) return "'" + ((StringReference) get((ObjectReference) get(preview, "choice"), "suffix")).value() + "'";
      }
      return "none";
   }

   /**
    * Stateful analytical workload replay: one document, one connection, accumulated cache and history. Each step types
    * more text and records what the user sees; nothing is asserted, the WL lines are the audit. Synthetic schema
    * qa/acceptance/workload-starrocks.sql mirrors the shape of a real analyst's identifiers.
    */
   private static void workload() throws Exception {
      String table = "QX_WVU_ZY_TSR_CRED_RHUB_REPORT";
      // -Dsqlghost.keep=true: type at the end of the document already in the editor (large-document run).
      if (Boolean.getBoolean("sqlghost.keep")) xdo("key", "ctrl+End");
      else clear();
      for (int round = 1; round <= Integer.getInteger("sqlghost.rounds", 3); round++) {
         String r = "r" + round + ".";
         step(r + "select", "SEL", "SELECT");
         step(r + "function", "ECT get_json_s", "get_json_string");
         step(r + "parameters", "tring(", "get_json_string(");
         type0("r.payload_body, '$.traceId') as traceId , r.*");
         step(r + "from-keyword", " FR", "FROM");
         step(r + "schema", "OM APP", "APPGWX");
         step(r + "tables-of-schema", "GWX.", "QX_");
         step(r + "fragment", "rhub", table);
         xdo("key", "--repeat", "4", "BackSpace");
         step(r + "two-fragments", "cred_rhub", table);
         xdo("key", "--repeat", "9", "BackSpace");
         step(r + "table-prefix", "QX_W", table);
         xdo("key", "--repeat", "4", "BackSpace");
         type0(table + " r");
         newline();
         step(r + "alias-columns", "WHERE r.", "payload_body");
         step(r + "dollar-column", "s$", "s$update_date");
         step(r + "curdate", "update_date > cur", "curdate");
         step(r + "interval", "date() - INTER", "INTERVAL");
         step(r + "unit", "VAL 3 D", "DAY");
         type0("AY");
         newline();
         step(r + "lower", "AND low", "lower");
         step(r + "scoped-in-function", "er(r.", "payload_body");
         step(r + "column", "pay", "payload_body");
         step(r + "like", "load_body) LIK", "LIKE");
         step(r + "like-value", "E ", "'");
         type0("'%x%';");
         execute0();
         newline();
         newline();
         step(r + "second-select", "SELECT * FR", "FROM");
         step(r + "repeat-table", "OM APPGWX.rhub", table);
         xdo("key", "--repeat", "4", "BackSpace");
         type0(table + ";");
         execute0();
         newline();
         newline();
         step(r + "third-from", "SELECT * FROM APPGWX.QX", table);
         xdo("key", "--repeat", "2", "BackSpace");
         type0(table + " r");
         newline();
         step(r + "third-where", "WHERE r.", "s$update_date");
         step(r + "third-curdate", "s$update_date > CUR", "curdate");
         type0("DATE();");
         execute0();
         newline();
         newline();
      }
      String document = saved();
      System.out.println("WL document\n" + document);
      // A run is evidence only if every keystroke reached the editor and nothing was accepted.
      long statements = document.lines().filter("SELECT * FROM APPGWX.QX_WVU_ZY_TSR_CRED_RHUB_REPORT;"::equals).count();
      if (statements != Integer.getInteger("sqlghost.rounds", 3)) throw new AssertionError("replayed document is not the typed one");
   }

   /** Holdout replay: other schema and SQL shapes than VA-WL; the plug-in is not tuned against it. */
   private static void holdout() throws Exception {
      String ledger = "order_item_ledger";
      clear();
      for (int round = 1; round <= Integer.getInteger("sqlghost.rounds", 3); round++) {
         String r = "r" + round + ".";
         step(r + "select", "SEL", "SELECT");
         type0("ECT c.region_code, ");
         step(r + "aggregate", "SU", "sum");
         type0("M(o.amount_net) AS total");
         step(r + "from-keyword", " FR", "FROM");
         step(r + "schema", "OM sho", "shopq");
         step(r + "fragment", "pq.ledg", ledger);
         xdo("key", "--repeat", "4", "BackSpace");
         type0(ledger + " o");
         newline();
         step(r + "join-keyword", "JOI", "JOIN");
         step(r + "join-table", "N shopq.cust", "customer_dim");
         type0("omer_dim c");
         step(r + "on-keyword", " O", "ON");
         step(r + "join-column", "N c.id = o.cust", "customer_id");
         type0("omer_id");
         newline();
         step(r + "where-column", "WHERE o.crea", "created_at");
         step(r + "date-function", "ted_at >= date_s", "date_sub");
         type0("ub(now(), INTERVAL 7 DAY)");
         newline();
         step(r + "group", "GRO", "GROUP");
         step(r + "group-column", "UP BY c.reg", "region_code");
         type0("ion_code");
         newline();
         step(r + "order", "ORD", "ORDER");
         step(r + "order-alias", "ER BY tot", "total");
         step(r + "desc", "al DE", "DESC");
         type0("SC;");
         execute0();
         newline();
         newline();
         step(r + "repeat-table", "SELECT count(*) FROM shopq.item_led", ledger);
         xdo("key", "--repeat", "8", "BackSpace");
         type0(ledger + " o");
         newline();
         step(r + "second-where", "WHERE o.chan", "channel_code");
         type0("nel_code = 'web';");
         execute0();
         newline();
         newline();
      }
      String document = saved();
      System.out.println("WL document\n" + document);
      long statements = document.lines().filter("WHERE o.channel_code = 'web';"::equals).count();
      if (statements != Integer.getInteger("sqlghost.rounds", 3)) throw new AssertionError("replayed document is not the typed one");
   }

   /** Second holdout: CTE, subquery, CASE, HAVING and LIMIT over a mixed-case table; never tuned against. */
   private static void holdout2() throws Exception {
      clear();
      for (int round = 1; round <= Integer.getInteger("sqlghost.rounds", 3); round++) {
         String r = "r" + round + ".";
         step(r + "with", "WIT", "WITH");
         type0("H paid AS (");
         xdo("key", "Delete"); // DBeaver auto-closes the bracket; the CTE body is typed before its ")"
         newline();
         step(r + "select", "SELE", "SELECT");
         type0("CT e.dept_id, ");
         step(r + "avg", "AV", "avg");
         type0("G(e.base_salary) AS avg_pay");
         newline();
         step(r + "table-fragment", "FROM hrx.mast", "Employee_Master");
         xdo("key", "--repeat", "4", "BackSpace");
         type0("Employee_Master e");
         newline();
         step(r + "date-column", "WHERE e.hir", "hire_date");
         type0("e_date < '2020-01-01'");
         newline();
         step(r + "group", "GROUP BY e.dep", "dept_id");
         type0("t_id");
         newline();
         step(r + "having", "HAV", "HAVING");
         step(r + "having-call", "ING cou", "count");
         type0("nt(*) > 3)");
         newline();
         step(r + "main-select", "SELE", "SELECT");
         type0("CT d.dept_name, p.");
         step(r + "cte-column", "avg", "avg_pay");
         type0("_pay,");
         newline();
         step(r + "case", "CAS", "CASE");
         step(r + "when", "E WHE", "WHEN");
         type0("N p.avg_pay > 100 THEN 'high' ");
         step(r + "else", "ELS", "ELSE");
         type0("E 'low' END AS band");
         newline();
         step(r + "from-cte", "FROM pai", "paid");
         type0("d p");
         newline();
         step(r + "join-table", "JOIN hrx.dep", "department_ref");
         type0("artment_ref d ");
         step(r + "on-column", "ON d.id = p.dep", "dept_id");
         type0("t_id");
         newline();
         step(r + "limit", "LIMI", "LIMIT");
         type0("T 20;");
         execute0();
         newline();
         newline();
      }
      String document = saved();
      System.out.println("WL document\n" + document);
      long statements = document.lines().filter("LIMIT 20;"::equals).count();
      if (statements != Integer.getInteger("sqlghost.rounds", 3)) throw new AssertionError("replayed document is not the typed one");
   }

   /** Types text that is not a measured opportunity. */
   /**
    * #158, #152 contract B: execute once, move two lines down, type a related query in the same console; repeated after
    * 0, 1, 2 and 5 executions. Uses the VA-WL fixture. For the restart cell run it, then {@code isolated.sh restart}, then
    * run it again with -Dsqlghost.keep=true -Dsqlghost.restarted=true: nothing is executed before the measurement.
    */
   // Needs the StarRocks workload fixture (as VA-WL): on another database every execution fails and nothing is learned.
   private static void learnOnce() throws Exception {
      String from = " FROM APPGWX.QX_WVU_ZY_TSR_CRED_RHUB_REPORT r WHERE r.payload_status = 'ok' ";
      boolean restarted = Boolean.getBoolean("sqlghost.restarted");
      if (Boolean.getBoolean("sqlghost.keep")) xdo("key", "ctrl+End");
      else clear();
      var missed = new ArrayList<String>();
      for (int runs = 0; runs <= (restarted ? 0 : 5); runs++) {
         if (runs > 0) {
            newline(); // the previous unfinished statement ends at its ";": start the executed one on its own line
            newline();
            type0("SELECT r.report_id" + from + "GROUP BY r.report_id;");
            execute0();
         }
         newline();
         newline();
         if (runs == 3 || runs == 4) continue;
         String id = restarted ? "restart." : "n" + runs + ".";
         step(id + "select", "SEL", "SELECT");
         step(id + "predicate", "ECT r.report_id FROM APPGWX.QX_WVU_ZY_TSR_CRED_RHUB_REPORT r WHERE r.", "payload_status");
         step(id + "group", "payload_status = 'ok' GRO", "GROUP BY");
         String shown = ghost();
         // Only learned SQL can know which column this analyst groups by.
         if ((runs > 0 || restarted) && !shown.contains("r.report_id")) missed.add(id + "group ghost=" + shown);
         type0("UP BY r.report_id;"); // finished but never executed: it teaches nothing
      }
      System.out.println("VA-158 document\n" + saved());
      if (!missed.isEmpty()) throw new AssertionError("learned continuation missing: " + missed);
   }

   private static void type0(String text) throws Exception {
      xdo("type", "--delay", "35", "--", text);
      Thread.sleep(150);
   }

   /** Enter belongs to the editor: close any list first, so it cannot accept a row. */
   private static void newline() throws Exception {
      if (editorAddIns != null && editorAddIns.stream().anyMatch(addIn -> get(addIn, "picker") != null || get(addIn, "preview") != null)) {
         xdo("key", "Escape");
         Thread.sleep(250);
      }
      xdo("key", "Return");
      Thread.sleep(150);
   }

   private static void execute0() throws Exception {
      xdo("key", "Escape");
      Thread.sleep(250);
      xdo("key", "ctrl+Return");
      Thread.sleep(2500);
   }

   private static void step(String id, String text, String expected) throws Exception {
      // One heap walk per step, before typing: each walk pauses the VM for hundreds of ms and would be timed as latency.
      if (editorAddIns == null || editorAddIns.isEmpty()) editorAddIns = addIns();
      var addIns = editorAddIns;
      xdo("type", "--delay", "35", "--", text);
      long start = System.nanoTime();
      String needle = expected.toLowerCase(java.util.Locale.ROOT);
      long listAt = -1, ghostAt = -1;
      int rank = 0;
      List<String> rows = List.of();
      String inline = "none";
      while (System.nanoTime() - start < TimeUnit.MILLISECONDS.toNanos(Integer.getInteger("sqlghost.waitMs", 2500))) {
         var shown = pluginRows(addIns);
         rows = shown == null ? List.of() : shown;
         inline = preview(addIns);
         long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
         int found = rankOf(rows, needle);
         // A call's "(" is answered by parameter information, which is neither a list row nor ghost text.
         if (found == 0 && needle.endsWith("(") && addIns.stream().anyMatch(addIn -> get(addIn, "parameterCall") != null)) found = 1;
         if (found > 0) {
            if (listAt < 0) listAt = ms;
            rank = found;
         }
         if (ghostAt < 0 && !inline.equals("none")) ghostAt = ms;
         if (listAt >= 0 && ms - listAt > 400) break;
         Thread.sleep(20);
      }
      if (rank == 0 && inline.equals("none") && Boolean.getBoolean("sqlghost.diag"))
         for (var addIn : addIns) System.out.println("  miss " + id + " title=" + title() + " revision=" + get(addIn, "revision") + " picker=" + (get(addIn, "picker") != null)
            + " pickerContext=" + (get(addIn, "pickerContext") != null) + " automatic=" + get(addIn, "automaticPicker") + " nativeAssist=" + get(addIn, "nativeAssistActive")
            + " dismissed=" + (get(addIn, "dismissed") != null) + " parameterInfo=" + (get(addIn, "parameterCall") != null) + " text=" + saved().replace("\n", " / "));
      System.out.println("WL\t" + id + "\ttyped=" + text + "\texpect=" + expected + "\trank=" + (listAt < 0 ? 0 : rank) + "\tlistMs=" + listAt
         + "\tghostMs=" + ghostAt + "\tghost=" + inline.replace("\n", "\\n") + "\tlist=" + rows.stream().limit(5).toList());
   }

   private static List<ObjectReference> editorAddIns;

   private static int rankOf(List<String> rows, String needle) {
      for (int i = 0; i < rows.size(); i++) if (rows.get(i).toLowerCase(java.util.Locale.ROOT).contains(needle)) return i + 1;
      return 0;
   }

   private static String preview(List<ObjectReference> addIns) {
      for (var addIn : addIns) {
         var preview = (ObjectReference) get(addIn, "preview");
         if (preview != null) return "'" + ((StringReference) get((ObjectReference) get(preview, "choice"), "suffix")).value() + "'";
      }
      return "none";
   }

   // ----- #152, #182, #183: what DBeaver's real dialect offers at a caret. {word, text before the caret} -----

   private static final String[][] POSTGRES_OFFERS = {
      {"conflict", "INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') ON CONF"},
      {"update", "INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on conflict (product_id) do up"},
      {"nothing", "INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') ON CONFLICT DO NO"},
      {"excluded", "INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on conflict (product_id) do update set product_name = excl"},
      {"returning", "delete from sales.product where product_id = 1 retu"},
      {"recursive", "WITH RECUR"},
      {"recursive", "with re"},
      {"filter", "SELECT customer_id, count(*) FIL"},
      {"filter", "select sum(total_amount) filt"},
      {"where", "SELECT customer_id, count(*) FILTER (WH"},
      {"on", "SELECT DISTINCT O"},
      {"lateral", "SELECT c.customer_id FROM sales.customer c CROSS JOIN LAT"},
      {"over", "SELECT customer_id, row_number() ov"},
      {"row_number", "SELECT customer_id, row_n"},
      {"string_agg", "SELECT customer_id, string_a"},
      {"array_agg", "SELECT customer_id, array_ag"},
      {"ilike", "SELECT customer_id FROM sales.customer WHERE email ILI"},
      {"nulls", "select order_id from sales.orders order by shipped_date nu"},
      {"where", "SELECT order_id FROM sales.orders o w"},
      {"group", "SELECT status, count(*) FROM sales.orders g"},
      {"order", "SELECT order_id FROM sales.orders o WHERE o.total_amount > 0 o"},
      {"limit", "SELECT order_id FROM sales.orders ORDER BY order_id l"},
      {"join", "SELECT o.order_id FROM sales.orders o LEFT j"},
      {"between", "SELECT order_id FROM sales.orders WHERE total_amount b"},
      {"within", "SELECT customer_id, percentile_cont(0.5) with"},
      {"matched", "MERGE INTO sales.product t USING sales.product s ON t.product_id = s.product_id WHEN mat"}};
   private static final String[][] STARROCKS_OFFERS = {
      {"qualify", "SELECT id FROM shopq.order_item_ledger QU"},
      {"qualify", "SELECT id FROM shopq.order_item_ledger WHERE id > 0 qu"},
      {"row_number", "SELECT id FROM shopq.order_item_ledger QUALIFY row_n"},
      {"anti", "SELECT o.id FROM shopq.order_item_ledger o LEFT an"},
      {"semi", "SELECT o.id FROM shopq.order_item_ledger o LEFT se"},
      {"left", "SELECT o.id FROM shopq.order_item_ledger o le"},
      {"sum", "SELECT channel_code, su"},
      {"max_by", "SELECT channel_code, max_b"},
      {"min_by", "SELECT channel_code, min_b"},
      {"group_concat", "SELECT customer_id, group_c"},
      {"approx_count_distinct", "SELECT channel_code, approx_co"},
      {"percentile_approx", "SELECT channel_code, percentile_a"},
      {"bitmap_union_count", "SELECT channel_code, bitmap_union_c"},
      {"row_number", "SELECT id, row_n"},
      {"get_json_string", "SELECT get_json_s"},
      {"date_trunc", "SELECT date_t"},
      {"lateral", "SELECT o.id FROM shopq.order_item_ledger o CROSS JOIN lat"},
      {"unnest", "SELECT o.id FROM shopq.order_item_ledger o CROSS JOIN LATERAL un"},
      {"where", "SELECT id FROM shopq.order_item_ledger o w"},
      {"group", "SELECT channel_code, count(*) FROM shopq.order_item_ledger g"},
      {"order", "SELECT id FROM shopq.order_item_ledger o WHERE o.amount_net > 0 o"},
      {"limit", "SELECT id FROM shopq.order_item_ledger ORDER BY id l"},
      {"join", "SELECT o.id FROM shopq.order_item_ledger o LEFT j"},
      {"between", "SELECT id FROM shopq.order_item_ledger WHERE amount_net b"},
      {"partition", "SELECT id FROM shopq.order_item_ledger part"},
      {"nulls", "SELECT id FROM shopq.order_item_ledger ORDER BY id nu"}};

   /** Words the connection's database rejects at the caret. */
   private static String[][] forbidden() {
      if (CONNECTION.contains("StarRocks")) return new String[][] {
      {"qualify", "SELECT id FROM shopq.order_item_ledger WHERE qu"},
      {"returning", "DELETE FROM shopq.order_item_ledger WHERE id = 1 retu"},
      {"ilike", "SELECT id FROM shopq.order_item_ledger WHERE channel_code il"},
      {"row_number", "SELECT id FROM shopq.order_item_ledger WHERE row_n"},
      {"row_number", "SELECT id, count(*) FROM shopq.order_item_ledger GROUP BY id HAVING row_n"},
      {"max_by", "SELECT id FROM shopq.order_item_ledger WHERE amount_net > 0, max_b"},
      {"conflict", "INSERT INTO shopq.order_item_ledger (id) VALUES (1) ON conf"},
      {"filter", "SELECT count(*) fil"},
      {"recursive", "WITH recur"}};
      if (CONNECTION.contains("MySQL")) return new String[][] {
      {"conflict", "INSERT INTO sales.product (product_id) VALUES (1) ON conf"},
      {"filter", "SELECT count(*) fil"},
      {"on", "SELECT DISTINCT o"},
      {"nulls", "SELECT order_id FROM sales.orders ORDER BY shipped_date nu"},
      {"returning", "DELETE FROM sales.product WHERE product_id = 1 retu"},
      {"qualify", "SELECT row_number() OVER (ORDER BY id) FROM shopq.order_item_ledger qu"},
      {"anti", "SELECT o.id FROM shopq.order_item_ledger o LEFT an"}};
      if (CONNECTION.contains("SQLite")) return new String[][] {
      {"on", "SELECT DISTINCT o"},
      {"qualify", "SELECT row_number() OVER (ORDER BY id) FROM shopq.order_item_ledger qu"}};
      return new String[][] {
      {"filter", "SELECT total_amount fil"},
      {"filter", "SELECT lower(status) fil"},
      {"recursive", "SELECT recur"},
      {"lateral", "SELECT lat"},
      {"row_number", "SELECT order_id FROM sales.orders WHERE row_n"},
      {"row_number", "SELECT count(*) FROM sales.orders GROUP BY row_n"},
      {"row_number", "SELECT count(*) FROM sales.orders GROUP BY customer_id HAVING row_n"},
      {"row_number", "SELECT count(*) FROM sales.orders GROUP BY customer_id, row_n"},
      {"conflict", "SELECT order_id FROM sales.orders o JOIN sales.customer c ON conf"},
      {"conflict", "UPDATE sales.product SET list_price = 1 ON conf"},
      {"excluded", "SELECT order_id FROM sales.orders WHERE status = excl"},
      {"nothing", "SELECT order_id FROM sales.orders WHERE status = noth"},
      {"qualify", "SELECT order_id FROM sales.orders qu"}};
   }

   /**
    * Types each case into the cleared editor and records the automatic suggestions, then the explicit request when no
    * list opened ("explicit"). A word is offered when the inline text completes it or a list row names it.
    */
   private static void dialect(String kind, String[][] cases, boolean wanted) throws Exception {
      var wrong = new ArrayList<String>();
      for (String[] one : cases) {
         String word = one[0], sql = one[1];
         clear();
         var addIns = addIns();
         type0(sql);
         Thread.sleep(1500);
         String inline = preview(addIns);
         var rows = pluginRows(addIns);
         String how = "auto";
         if (rows == null) {
            xdo("key", "ctrl+alt+g");
            Thread.sleep(2500);
            rows = pluginRows(addIns);
            how = "explicit";
            if (inline.equals("none")) inline = preview(addIns);
         }
         if (rows == null) rows = List.of();
         var named = java.util.regex.Pattern.compile("(?i)(?<![A-Za-z0-9_])" + word + "(?![A-Za-z0-9_])");
         int rank = 0;
         for (int i = 0; i < rows.size() && rank == 0; i++) if (named.matcher(rows.get(i).split("  ")[0]).find()) rank = i + 1;
         var typed = java.util.regex.Pattern.compile("[A-Za-z0-9_]*$").matcher(sql);
         typed.find();
         boolean ghost = !inline.equals("none") && named.matcher((typed.group() + inline.substring(1, inline.length() - 1)).strip())
            .lookingAt();
         System.out.println("DIALECT\t" + kind + "\t" + word + "\toffered=" + (rank > 0 || ghost) + "\trank=" + rank + "\tghost="
            + inline.replace("\n", "\\n") + "\t" + how + "\tsql=" + sql + "\tlist=" + rows.stream().limit(6).toList());
         if ((rank > 0 || ghost) != wanted) wrong.add(word + " | " + sql);
         xdo("key", "Escape");
         Thread.sleep(200);
      }
      System.out.println("DIALECT " + kind + " " + (cases.length - wrong.size()) + "/" + cases.length + " as expected");
      if (!wrong.isEmpty()) throw new AssertionError((wanted ? "not offered: " : "offered: ") + wrong);
   }

   /** #142: earlier history, cancelled fields, an edit outside the fields and two templates in a row. */
   private static void snippetHistory() throws Exception {
      // Left without typing: one Undo restores the prefix.
      template("SELECT cas");
      xdo("key", "Escape");
      Thread.sleep(800);
      String skeleton = saved();
      undo(1, "SELECT cas", "cancelled template");
      // Two templates in a row on top of earlier typing: each Undo takes back one, older history stays.
      template("SELECT cas");
      type("alpha");
      xdo("key", "Escape");
      Thread.sleep(800);
      String first = saved();
      xdo("key", "Escape", "End");
      type(", cas");
      accept();
      type("omega");
      xdo("key", "Escape");
      Thread.sleep(800);
      String second = saved();
      if (second.equals(first) || !second.contains("omega") || !second.contains("alpha")) throw new AssertionError("two templates: " + second);
      undo(1, first + ", cas", "second template");
      int steps = 0;
      while (!saved().equalsIgnoreCase(first) && steps++ < 10) { xdo("key", "ctrl+z"); Thread.sleep(300); }
      if (!saved().equalsIgnoreCase(first)) throw new AssertionError("typing after the first template: " + saved());
      undo(1, "SELECT cas", "first template");
      steps = 0;
      while (!saved().isEmpty() && steps++ < 20) { xdo("key", "ctrl+z"); Thread.sleep(300); }
      if (!saved().isEmpty()) throw new AssertionError("older history lost: " + saved());
      steps = 0;
      while (!saved().equalsIgnoreCase(second) && steps++ < 30) { xdo("key", "ctrl+shift+z"); Thread.sleep(300); }
      if (!saved().equalsIgnoreCase(second)) throw new AssertionError("Redo of all: " + saved() + ", expected " + second);
      System.out.println("  history kept through two templates: " + second);
      // An edit outside the fields ends linked editing: nothing is rewritten, Undo walks back to the prefix.
      template("SELECT cas");
      type("alpha");
      xdo("key", "ctrl+Home");
      type("x");
      Thread.sleep(1000);
      String edited = saved();
      if (!edited.toLowerCase().startsWith("xselect case when alpha")) throw new AssertionError("outside edit: " + edited);
      steps = 0;
      while (!saved().equalsIgnoreCase("SELECT cas") && steps++ < 8) { xdo("key", "ctrl+z"); Thread.sleep(300); }
      if (!saved().equalsIgnoreCase("SELECT cas")) throw new AssertionError("Undo after outside edit: " + saved());
      System.out.println("  outside edit undone in " + steps + " steps; skeleton was " + skeleton);
   }

   /** #142: the editor is closed while linked editing is active. Run last: it closes the script. */
   private static void snippetDisposal() throws Exception {
      Path log = SCRIPT.getParent().getParent().getParent().resolve(".metadata/.log");
      long before = Files.size(log);
      template("SELECT cas");
      type("alpha");
      xdo("key", "ctrl+w");
      Thread.sleep(2000);
      shot("closing");
      if (title().contains("Save") || new ProcessBuilder("bash", "-c", "xdotool search --name '^Save' >/dev/null").start().waitFor() == 0) {
         xdo("key", "Return");
         Thread.sleep(2000);
      }
      String added = new String(java.util.Arrays.copyOfRange(Files.readAllBytes(log), (int) before, (int) Files.size(log)));
      if (added.contains("dev.sqlghost") || added.contains("LinkedMode") || added.contains("Widget is disposed"))
         throw new AssertionError("log after closing: " + added.substring(0, Math.min(1500, added.length())));
      System.out.println("  closed in linked editing, title now: " + title());
   }

   private static void template(String sql) throws Exception {
      list(sql, true, "Snippet");
      accept0();
   }

   private static void accept() throws Exception {
      labels(true, "Snippet");
      accept0();
   }

   private static void accept0() throws Exception {
      type("snippet");
      Thread.sleep(500);
      xdo("key", "Return");
      Thread.sleep(600);
   }

   private static void undo(int times, String expected, String what) throws Exception {
      for (int i = 0; i < times; i++) { xdo("key", "ctrl+z"); Thread.sleep(500); }
      if (!saved().equalsIgnoreCase(expected)) throw new AssertionError("one Undo of the " + what + ": " + saved() + ", expected " + expected);
   }

   /** VA-05 (#68): a schema after 120 others, then its relation. */
   private static void largeCatalog() throws Exception {
      var labels = list("SELECT * FROM large_cat", true, "zz_large_catalog_target");
      expect(labels, "zz_large_catalog_target", "VA-05 schema beyond the first page");
      xdo("key", "Return");
      Thread.sleep(800);
      var relations = labels(true, "found_me");
      expect(relations, "found_me", "VA-05 relations of the chosen schema");
      xdo("key", "Escape");
      String text = saved();
      if (!text.toUpperCase().startsWith("SELECT * FROM ZZ_LARGE_CATALOG_TARGET.")) throw new AssertionError("Enter inserted: " + text);
   }

   // ----- #27 installed latency: explicit list invocation, native SQL Assist vs SQL Ghost Text -----

   /** Typed text, caret offset from the end, the expected candidate ("&" joins required parts) and keystrokes saved. */
   private record Case(String name, String sql, int caretFromEnd, String expected, int saved) {
      boolean matches(String row) {
         for (String part : expected.split("&")) if (!row.contains(part)) return false;
         return true;
      }
   }

   private static final List<Case> CASES = List.of(
      new Case("table_prefix", "SELECT * FROM sales.ord", 0, "orders", 3),
      new Case("alias_column", "SELECT * FROM sales.orders o WHERE o.cust", 0, "customer_id", 7),
      new Case("select_list_column", "SELECT f.even FROM analytics.fact_order_events f", " FROM analytics.fact_order_events f".length(), "event_ts", 4),
      new Case("join_condition", "SELECT * FROM sales.orders o JOIN sales.customer c ON ", 0, "customer_id&=", 29),
      new Case("schema_fragment", "SELECT * FROM large_cat", 0, "zz_large_catalog_target", 14));
   /** -Dsqlghost.attemptTimeoutMs: 5 s by default; the slow-database runs (qa/slowdb) allow more. */
   private static final long ATTEMPT_TIMEOUT = TimeUnit.MILLISECONDS.toNanos(Long.getLong("sqlghost.attemptTimeoutMs", 5000));
   /** -Dsqlghost.catalog: the label of the catalog in the rows (qa/slowdb catalogs). */
   private static final String CATALOG = System.getProperty("sqlghost.catalog", "fixture_140_schemas");

   /** -Dsqlghost.connection: the harness connection (qa/isolated/inside.sh, ISOLATED_DB_KIND). */
   private static final String CONNECTION = System.getProperty("sqlghost.connection", "Isolated PostgreSQL");

   /**
    * The five fixture cases, plus with -Dsqlghost.scaleSchema=gen_NNNNN the seeded needle of a synthetic catalog.
    * -Dsqlghost.cases=generated uses only cases on the generated catalog (qa/slowdb/catalog.py), which exist on
    * PostgreSQL and StarRocks alike (no fixture there).
    */
   private static List<Case> cases() {
      String schema = System.getProperty("sqlghost.scaleSchema", "");
      if (schema.isEmpty()) return CASES;
      var all = new ArrayList<>(System.getProperty("sqlghost.cases", "").equals("generated") ? List.of(
         new Case("gen_table_prefix", "SELECT * FROM gen_00000.invoi", 0, "invoices_00002", 8),
         new Case("gen_alias_column", "SELECT * FROM gen_00000.orders_00000 o WHERE o.cust", 0, "customer_id", 7),
         new Case("gen_join_condition", "SELECT * FROM gen_00000.orders_00000 o JOIN gen_00000.customers_00001 c ON o.", 0, "customer_id", 11))
         : CASES);
      all.add(new Case("scale_needle", "SELECT * FROM " + schema + ".zz_sca", 0, "zz_scale_needle_target", 16));
      all.add(new Case("scale_column", "SELECT n.needle_am FROM " + schema + ".zz_scale_needle_target n",
         (" FROM " + schema + ".zz_scale_needle_target n").length(), "needle_amount", 4));
      return all;
   }

   /**
    * One attempt per case. Input time is taken just before the trigger key is sent; the endpoint is the first poll
    * (about every 2 ms, over JDI, no heap walks) at which the list model contains the expected candidate. Both
    * timestamps are System.nanoTime of this probe (CLOCK_MONOTONIC, shared with DBeaver in the container).
    */
   private static void latency(String provider, int repeat) throws Exception {
      boolean plugin = !provider.equals("native");
      var assistants = vm.classesByName("org.jkiss.dbeaver.ui.editors.sql.syntax.SQLContentAssistant").stream()
         .flatMap(type -> type.instances(0).stream()).toList();
      var addIns = addIns();
      assistants.forEach(ObjectReference::disableCollection);
      addIns.forEach(ObjectReference::disableCollection);
      var rows = new StringBuilder();
      boolean insert = Boolean.getBoolean("sqlghost.insert");
      for (Case c : cases()) {
         xdo("key", "Escape", "Escape");
         clear();
         type(c.sql());
         for (int i = 0; i < c.caretFromEnd(); i++) xdo("key", "Left");
         Thread.sleep(1500); // let automatic popups and metadata prefetch of the typed text settle
         xdo("key", "Escape");
         await(() -> nativeRows(assistants) == null && pluginRows(addIns) == null ? Boolean.TRUE : null, TimeUnit.SECONDS.toNanos(2));
         long input = System.nanoTime(), inputWall = System.currentTimeMillis();
         xdo("key", plugin ? "ctrl+alt+g" : "ctrl+space");
         long shown = 0, useful = 0;
         List<String> last = List.of();
         while (System.nanoTime() - input < ATTEMPT_TIMEOUT) {
            var rowsNow = plugin ? pluginRows(addIns) : nativeRows(assistants);
            long now = System.nanoTime();
            if (rowsNow != null) {
               if (shown == 0) shown = now;
               last = rowsNow;
               if (rowsNow.stream().anyMatch(c::matches)) {
                  useful = now;
                  break;
               }
            }
            Thread.sleep(2);
         }
         int rank = -1;
         for (int i = 0; i < last.size() && rank < 0; i++) if (c.matches(last.get(i))) rank = i;
         String outcome = useful > 0 ? "useful" : shown == 0 ? "empty" : last.isEmpty() ? "empty" : "irrelevant";
         if (useful == 0 && System.nanoTime() - input >= ATTEMPT_TIMEOUT && shown == 0) outcome = "timeout";
         // Selection to insertion (-Dsqlghost.insert=true): move to the expected row, press Return, and wait for the
         // document to change; for a saved name this includes the mandatory live check.
         long inserted = 0, accept = 0;
         boolean insertedRight = false, savedRow = rank >= 0 && last.get(rank).contains("Saved name");
         if (insert && rank >= 0) {
            var document = editorDocument();
            String before = document == null ? null : documentText(document);
            for (int i = 0; i < rank; i++) xdo("key", "Down");
            accept = System.nanoTime();
            xdo("key", "Return");
            while (document != null && System.nanoTime() - accept < ATTEMPT_TIMEOUT + TimeUnit.SECONDS.toNanos(5)) {
               String now = documentText(document);
               if (now != null && !now.equals(before)) {
                  inserted = System.nanoTime();
                  insertedRight = now.contains(c.expected().split("&")[0]) && !before.contains(c.expected().split("&")[0])
                     || now.length() > before.length() && now.contains(c.expected().split("&")[0]);
                  break;
               }
               Thread.sleep(2);
            }
         }
         rows.append(String.format(java.util.Locale.ROOT,
            "{\"provider\":\"%s\",\"trigger\":\"manual_list\",\"endpoint\":\"list_contains_expected\",\"metadata\":\"%s\","
               + "\"catalog\":\"" + CATALOG + "\",\"document\":\"one_statement\",\"case\":\"%s\",\"repeat\":%d,"
               + "\"outcome\":\"%s\",\"top1\":%b,\"top5\":%b,\"rank\":%d,\"rows\":%d,\"keystrokes_saved\":%d,"
               + "\"input_ns\":%d,\"shown_ns\":%d,\"useful_paint_ns\":%d,\"accept_ns\":%d,\"inserted_ns\":%d,"
               + "\"inserted_correct\":%b,\"saved_row\":%b,\"profile\":\"%s\",\"phase\":\"%s\",\"input_wall_ms\":%d}%n",
            provider, repeat == 0 ? "first" : "warm", c.name(), repeat, outcome, rank == 0, rank >= 0 && rank < 5, rank,
            last.size(), useful > 0 ? c.saved() : 0, input, shown, useful, accept, inserted, insertedRight, savedRow,
            System.getProperty("sqlghost.profile", "local"), System.getProperty("sqlghost.phase", "steady"), inputWall));
         System.out.printf("%s %s r%d %s %.1f ms rank %d of %d %s%n", provider, c.name(), repeat, outcome,
            useful > 0 ? (useful - input) / 1e6 : -1.0, rank, last.size(), last.subList(0, Math.min(6, last.size())));
         xdo("key", "Escape", "Escape");
      }
      Files.writeString(Path.of("/out/latency.jsonl"), rows, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
   }

   // ----- slow-database responsiveness (#27, #87) -----

   /** The SQL editor's document (the text viewer's input document), found by its current text. */
   private static ObjectReference editorDocument() {
      ObjectReference best = null;
      for (var type : vm.classesByName("org.jkiss.dbeaver.ui.editors.sql.SQLEditor")) {
         for (var editor : type.instances(0)) {
            var viewer = (ObjectReference) get(editor, "fSourceViewer");
            var document = viewer == null ? null : (ObjectReference) get(viewer, "fDocument");
            if (document != null && documentText(document) != null) best = document;
         }
      }
      return best;
   }

   /** The text of a JFace document read from its gap store over JDI, without invoking: the UI thread keeps running. */
   private static String documentText(ObjectReference document) {
      var store = (ObjectReference) get(document, "fStore");
      // A file-buffer document keeps a CopyOnWriteTextStore around a GapTextStore, or a StringTextStore after a copy.
      if (store != null && get(store, "fTextStore") instanceof ObjectReference inner) store = inner;
      if (store != null && get(store, "fText") instanceof StringReference copied) return copied.value();
      if (store == null || store.referenceType().fieldByName("fContent") == null) return null;
      var content = (ArrayReference) get(store, "fContent");
      int gapStart = ((com.sun.jdi.IntegerValue) get(store, "fGapStart")).value(), gapEnd = ((com.sun.jdi.IntegerValue) get(store, "fGapEnd")).value();
      var text = new StringBuilder();
      var values = content.getValues();
      for (int i = 0; i < values.size(); i++) if (i < gapStart || i >= gapEnd) text.append(((com.sun.jdi.CharValue) values.get(i)).value());
      return text.toString();
   }

   /** Milliseconds from sending {@code key} until the document satisfies {@code done}; -1 after 10 s. */
   private static double keyLatency(ObjectReference document, String key, java.util.function.Predicate<String> done) throws Exception {
      long start = System.nanoTime();
      xdo("key", key);
      while (System.nanoTime() - start < TimeUnit.SECONDS.toNanos(10)) {
         String text = documentText(document);
         if (text != null && done.test(text)) return (System.nanoTime() - start) / 1e6;
         Thread.sleep(1);
      }
      return -1;
   }

   /**
    * While metadata is slow or unavailable: every typed character of two statements must reach the document promptly
    * (the time includes starting xdotool, a constant), so must a character typed right after the list is requested,
    * and Escape must cancel the request: no list may appear afterwards (a late popup). One JSON row per case.
    */
   private static void responsive(String provider) throws Exception {
      boolean plugin = !provider.equals("native");
      var assistants = vm.classesByName("org.jkiss.dbeaver.ui.editors.sql.syntax.SQLContentAssistant").stream()
         .flatMap(type -> type.instances(0).stream()).toList();
      var addIns = addIns();
      var rows = new StringBuilder();
      long watch = Long.getLong("sqlghost.lateWatchMs", 8000);
      for (String sql : List.of("SELECT * FROM sales.orders o WHERE o.cust", "SELECT * FROM analytics.fact_order_ev")) {
         clear();
         var document = editorDocument();
         if (document == null) throw new AssertionError("no editor document");
         var typing = new ArrayList<Double>();
         for (char ch : sql.toCharArray()) {
            String expected = (documentText(document) == null ? "" : documentText(document)) + ch;
            String key = ch == ' ' ? "space" : ch == '*' ? "asterisk" : ch == '.' ? "period" : ch == '_' ? "underscore" : String.valueOf(ch);
            // DBeaver converts keyword case while typing (SELECT -> select): compare without case.
            typing.add(keyLatency(document, key, text -> text.equalsIgnoreCase(expected)));
         }
         xdo("key", "Escape", "Escape");
         Thread.sleep(200);
         xdo("key", plugin ? "ctrl+alt+g" : "ctrl+space");
         String before = documentText(document);
         // SQL Ghost's explicit list takes the keyboard into its filter field once it is shown (by design); while
         // metadata is still loading the list is not shown yet and the key must reach the editor promptly.
         boolean listOpen = plugin && pickerOpen(addIns);
         double afterRequest = listOpen ? -1 : keyLatency(document, "x", text -> text.equals(before + "x"));
         if (!listOpen && afterRequest < 0 && plugin && pickerOpen(addIns)) listOpen = true; // opened meanwhile (also while loading)
         double erase = listOpen ? -1 : keyLatency(document, "BackSpace", text -> text.equals(before));
         long escape = System.nanoTime();
         xdo("key", "Escape");
         boolean late = false;
         long closed = 0;
         while (System.nanoTime() - escape < TimeUnit.MILLISECONDS.toNanos(watch)) {
            boolean open = (plugin ? pluginRows(addIns) : nativeRows(assistants)) != null;
            if (!open && closed == 0) closed = System.nanoTime();
            if (open && closed != 0 && System.nanoTime() - closed > TimeUnit.MILLISECONDS.toNanos(300)) late = true;
            Thread.sleep(20);
         }
         var sorted = typing.stream().filter(v -> v >= 0).sorted().toList();
         long lost = typing.stream().filter(v -> v < 0).count();
         rows.append(String.format(java.util.Locale.ROOT,
            "{\"provider\":\"%s\",\"profile\":\"%s\",\"sql\":\"%s\",\"keys\":%d,\"lost\":%d,\"key_p50_ms\":%.1f,"
               + "\"key_p95_ms\":%.1f,\"key_max_ms\":%.1f,\"key_after_request_ms\":%.1f,\"erase_ms\":%.1f,"
               + "\"escape_closed_ms\":%.1f,\"late_popup\":%b,\"key_after_request_target\":\"%s\"}%n",
            provider, System.getProperty("sqlghost.profile", "local"), sql, typing.size(), lost,
            sorted.isEmpty() ? -1 : sorted.get(sorted.size() / 2), sorted.isEmpty() ? -1 : sorted.get((int) Math.ceil(sorted.size() * 0.95) - 1),
            sorted.isEmpty() ? -1 : sorted.getLast(), afterRequest, erase, closed == 0 ? -1 : (closed - escape) / 1e6, late,
            listOpen ? "list_filter" : "editor"));
         System.out.print(rows.substring(rows.lastIndexOf("{")));
         step(provider + " responsive: " + sql, lost == 0 && (listOpen || afterRequest >= 0) && !late, rows.substring(rows.lastIndexOf("{")).strip());
         xdo("key", "Escape", "Escape");
      }
      Files.writeString(Path.of("/out/responsive.jsonl"), rows, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
   }

   /**
    * External schema changes (#85, #87): another session (this probe's own JDBC connection, not DBeaver) creates a
    * table in a schema whose listing the editor already loaded, then drops one it offered. Measures how long until the
    * explicit list offers the new table and stops offering the dropped one (60 s at most, polled every 2 s), and
    * whether accepting the dropped name inserts it.
    */
   private static void staleness(String provider, String url) throws Exception {
      boolean plugin = !provider.equals("native");
      var assistants = vm.classesByName("org.jkiss.dbeaver.ui.editors.sql.syntax.SQLContentAssistant").stream()
         .flatMap(type -> type.instances(0).stream()).toList();
      var addIns = addIns();
      String schema = "stale_" + provider, created = "ext_new_" + Long.toHexString(System.nanoTime() & 0xfffff), dropped = "ext_old_table";
      try (var external = java.sql.DriverManager.getConnection(url); var sql = external.createStatement()) {
         sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
         sql.execute("CREATE SCHEMA " + schema);
         sql.execute("CREATE TABLE " + schema + "." + dropped + " (id int)");
         sql.execute("GRANT ALL ON SCHEMA " + schema + " TO PUBLIC");
         String prefix = "SELECT * FROM " + schema + ".ext_";
         var warm = rowsFor(prefix, plugin, assistants, addIns);
         step(provider + " stale: dropped table offered before the change", warm.stream().anyMatch(r -> r.contains(dropped)), warm);
         long change = System.nanoTime();
         sql.execute("CREATE TABLE " + schema + "." + created + " (id int)");
         sql.execute("DROP TABLE " + schema + "." + dropped);
         double appeared = -1, withdrawn = -1;
         while ((appeared < 0 || withdrawn < 0) && System.nanoTime() - change < TimeUnit.SECONDS.toNanos(60)) {
            var rows = rowsFor(prefix, plugin, assistants, addIns);
            double at = (System.nanoTime() - change) / 1e9;
            if (appeared < 0 && rows.stream().anyMatch(r -> r.contains(created))) appeared = at;
            if (withdrawn < 0 && rows.stream().noneMatch(r -> r.contains(dropped) && !r.contains("Saved name"))) withdrawn = at;
            Thread.sleep(2000);
         }
         String row = String.format(java.util.Locale.ROOT, "{\"provider\":\"%s\",\"profile\":\"%s\",\"created_offered_s\":%.1f,"
            + "\"dropped_withdrawn_s\":%.1f,\"window_s\":60}%n", provider, System.getProperty("sqlghost.profile", "local"), appeared, withdrawn);
         System.out.print(row);
         Files.writeString(Path.of("/out/staleness.jsonl"), row, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
         step(provider + " stale: measured", true, row.strip());
         sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
      }
      clear();
   }

   /** Types {@code sql} into a cleared editor, opens the explicit list and returns its rows after up to 5 s. */
   private static List<String> rowsFor(String sql, boolean plugin, List<ObjectReference> assistants, List<ObjectReference> addIns) throws Exception {
      clear();
      type(sql);
      Thread.sleep(300);
      xdo("key", "Escape");
      xdo("key", plugin ? "ctrl+alt+g" : "ctrl+space");
      List<String> rows = await(() -> plugin ? pluginRows(addIns) : nativeRows(assistants), TimeUnit.SECONDS.toNanos(5));
      Thread.sleep(500);
      var settled = plugin ? pluginRows(addIns) : nativeRows(assistants);
      xdo("key", "Escape", "Escape");
      return settled != null ? settled : rows == null ? List.of() : rows;
   }

   /** Rows of the open native content-assist popup (JFace CompletionProposalPopup), or null when none is open. */
   private static List<String> nativeRows(List<ObjectReference> assistants) {
      for (var assistant : assistants) {
         var popup = (ObjectReference) get(assistant, "fProposalPopup");
         if (popup == null || get(popup, "fProposalShell") == null) continue;
         var proposals = (ObjectReference) get(popup, "fFilteredProposals");
         if (proposals == null) continue;
         var labels = new ArrayList<String>();
         for (Value value : values(proposals)) {
            if (!(value instanceof ObjectReference proposal)) continue;
            Value text = get(proposal, "displayString");
            if (!(text instanceof StringReference)) text = get(proposal, "replacementString");
            labels.add(text instanceof StringReference string ? string.value() : proposal.referenceType().name());
         }
         return labels;
      }
      return null;
   }

   /** Rows of the add-in's visible list, or null when it is not shown. */
   /** Whether a SQL Ghost list exists, including one still loading (no rows yet); it holds the keyboard focus. */
   private static boolean pickerOpen(List<ObjectReference> addIns) {
      return addIns.stream().anyMatch(addIn -> get(addIn, "picker") != null);
   }

   private static List<String> pluginRows(List<ObjectReference> addIns) {
      for (var addIn : addIns) {
         var picker = (ObjectReference) get(addIn, "picker");
         if (picker == null) continue;
         var visible = (ObjectReference) get(picker, "visible");
         if (visible == null) continue;
         var labels = values(visible).stream().map(ObjectReference.class::cast)
            .map(choice -> ((StringReference) get(choice, "label")).value()).toList();
         if (!labels.isEmpty()) return labels;
      }
      return null;
   }

   // ----- #89 exclusive completion provider -----

   /** What appeared while watching: a native popup, the Ghost list, inline Ghost Text. */
   private record Seen(boolean nativePopup, boolean ghostList, boolean ghostText) {}

   private static Seen watch(List<ObjectReference> assistants, List<ObjectReference> addIns, long millis) throws InterruptedException {
      boolean nativePopup = false, ghostList = false, ghostText = false;
      long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
      while (System.nanoTime() < end) {
         nativePopup |= nativeRows(assistants) != null;
         ghostList |= pluginRows(addIns) != null;
         for (var addIn : addIns) ghostText |= get(addIn, "preview") != null;
         Thread.sleep(20);
      }
      return new Seen(nativePopup, ghostList, ghostText);
   }

   private static void step(String name, boolean ok, Object detail) {
      if (ok) passed.add(name); else failures.add(name + ": " + detail);
      System.out.println((ok ? "PASS " : "FAIL ") + name + " " + detail);
   }

   /** Automatic and explicit triggers; exactly the expected provider may answer. */
   private static void exclusive(String expected) throws Exception {
      boolean ghost = expected.equals("ghost");
      var assistants = vm.classesByName("org.jkiss.dbeaver.ui.editors.sql.syntax.SQLContentAssistant").stream()
         .flatMap(type -> type.instances(0).stream()).toList();
      var addIns = addIns();
      var counterType = vm.classesByName("dev.sqlghost.GhostTextAddIn").get(0);
      int breachesBefore = ((com.sun.jdi.IntegerValue) ((ObjectReference) counterType.getValue(counterType.fieldByName("NATIVE_SESSIONS_WHILE_GHOST")))
         .getValue(vm.classesByName("java.util.concurrent.atomic.AtomicInteger").get(0).fieldByName("value"))).value();

      clear();
      type("SELECT * FROM sales.orders o WHERE o.");
      var dot = watch(assistants, addIns, 2500);
      step(expected + " automatic after a dot", ghost ? dot.ghostList() && !dot.nativePopup() : dot.nativePopup() && !dot.ghostList() && !dot.ghostText(), dot);
      shot("provider-" + expected + "-dot");

      xdo("key", "Escape", "Escape");
      Thread.sleep(400);
      xdo("key", "ctrl+space");
      var space = watch(assistants, addIns, 2500);
      step(expected + " Ctrl+Space", ghost ? space.ghostList() && !space.nativePopup() : space.nativePopup() && !space.ghostList(), space);
      shot("provider-" + expected + "-ctrl-space");

      xdo("key", "Escape", "Escape");
      Thread.sleep(400);
      xdo("key", "ctrl+alt+g");
      var explicit = watch(assistants, addIns, 2500);
      step(expected + " Ctrl+Alt+G", ghost ? explicit.ghostList() && !explicit.nativePopup() : !explicit.ghostList() && !explicit.ghostText(), explicit);

      xdo("key", "Escape", "Escape");
      clear();
      type("SELECT * FROM sal");
      var letters = watch(assistants, addIns, 2500);
      step(expected + " typing letters", ghost ? !letters.nativePopup() : !letters.ghostList() && !letters.ghostText(), letters);

      xdo("key", "Escape", "Escape");
      clear();
      type("select 1");
      xdo("key", "ctrl+slash");
      Thread.sleep(500);
      String commented = saved();
      xdo("key", "ctrl+z");
      Thread.sleep(500);
      String undone = saved();
      step(expected + " native editing (toggle comment, Undo)", commented.startsWith("--") && undone.equalsIgnoreCase("select 1"), commented + " / " + undone);

      int breaches = ((com.sun.jdi.IntegerValue) ((ObjectReference) counterType.getValue(counterType.fieldByName("NATIVE_SESSIONS_WHILE_GHOST")))
         .getValue(vm.classesByName("java.util.concurrent.atomic.AtomicInteger").get(0).fieldByName("value"))).value();
      step(expected + " no native session while Ghost active", breaches == breachesBefore, breaches - breachesBefore);
      clear();
   }

   /**
    * #93: the connection's own SQL settings turn DBeaver auto-activation on while Ghost is chosen. Ghost must step
    * aside in that editor (native answers, no Ghost list), the editor must say why, Diagnostics must name the
    * connection, and removing the override must give the editor back to Ghost.
    */
   private static void connectionOverride() throws Exception {
      var assistants = vm.classesByName("org.jkiss.dbeaver.ui.editors.sql.syntax.SQLContentAssistant").stream()
         .flatMap(type -> type.instances(0).stream()).toList();
      var addIns = addIns();
      String key = "SQLEditor.ContentAssistant.auto.activation.enable";
      var ui = uiThread();
      ObjectReference addIn = addIns.stream().filter(a -> {
         try { return call(ui, (ObjectReference) get(a, "editor"), "getDataSourceContainer") != null; } catch (Exception e) { return false; }
      }).findFirst().orElseThrow(() -> new AssertionError("no bound editor"));
      var container = (ObjectReference) call(ui, (ObjectReference) get(addIn, "editor"), "getDataSourceContainer");
      var store = (ObjectReference) call(ui, container, "getPreferenceStore");
      var setBoolean = store.referenceType().methodsByName("setValue", "(Ljava/lang/String;Z)V").get(0);
      store.invokeMethod(ui, setBoolean, List.of(vm.mirrorOf(key), vm.mirrorOf(true)), 0);
      boolean active = ((com.sun.jdi.BooleanValue) call(ui, addIn, "syncProvider")).value();
      boolean announced = ((com.sun.jdi.BooleanValue) get(addIn, "overrideAnnounced")).value();
      var provider = (com.sun.jdi.ClassType) vm.classesByName("dev.sqlghost.CompletionProvider").get(0);
      String described = ((com.sun.jdi.StringReference) provider.invokeMethod(ui, provider.methodsByName("describe").get(0), List.of(), 0)).value();
      ui.resume();
      vm.resume();
      step("override: Ghost inactive in the editor", !active, active);
      step("override: the editor says why (status line)", announced, announced);
      step("override: Diagnostics names the connection", described.contains("Isolated PostgreSQL"), described);
      clear();
      type("SELECT * FROM sales.orders o WHERE o.");
      var dot = watch(assistants, List.of(addIn), 2500);
      // Ghost must step aside. Whether native answers in this already open editor depends on DBeaver re-reading its
      // connection settings (it does for editors opened afterwards); recorded, not asserted.
      step("override: no Ghost list or Ghost Text", !dot.ghostList() && !dot.ghostText(), dot);
      shot("override-native");
      xdo("key", "Escape", "Escape");
      clear();

      var again = uiThread();
      store.invokeMethod(again, store.referenceType().methodsByName("setToDefault").get(0), List.of(vm.mirrorOf(key)), 0);
      active = ((com.sun.jdi.BooleanValue) call(again, addIn, "syncProvider")).value();
      described = ((com.sun.jdi.StringReference) provider.invokeMethod(again, provider.methodsByName("describe").get(0), List.of(), 0)).value();
      again.resume();
      vm.resume();
      step("override removed: Ghost active again", active, active);
      step("override removed: Diagnostics clear", !described.contains("inactive"), described);
      type("SELECT * FROM sales.orders o WHERE o.");
      var back = watch(assistants, List.of(addIn), 2500);
      step("override removed: Ghost list, no native popup", back.ghostList() && !back.nativePopup(), back);
      xdo("key", "Escape", "Escape");
      clear();
   }

   /** Calls CompletionProvider.choose on the UI thread, exactly what OK in the welcome or preferences does. */
   private static void choose(String provider) throws Exception {
      var ui = uiThread();
      var type = (com.sun.jdi.ClassType) vm.classesByName("dev.sqlghost.CompletionProvider").get(0);
      type.invokeMethod(ui, type.methodsByName("choose").get(0), List.of(vm.mirrorOf(provider)), 0);
      ui.resume();
      vm.resume();
      Thread.sleep(1500);
      step("switched to " + provider, true, provider);
   }

   /** #84: the bundled SQLite driver and native library work inside the installed bundle. */
   private static void sqlite() throws Exception {
      var ui = uiThread();
      var type = (com.sun.jdi.ClassType) vm.classesByName("dev.sqlghost.MetadataStore").stream().findFirst().orElse(null);
      if (type == null) {
         // Not loaded yet: load it through the add-in's bundle class loader.
         var addIn = (com.sun.jdi.ClassType) vm.classesByName("dev.sqlghost.GhostTextAddIn").get(0);
         var classType = (com.sun.jdi.ClassType) vm.classesByName("java.lang.Class").get(0);
         var forName = classType.methodsByName("forName", "(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;").get(0);
         var loaded = (com.sun.jdi.ClassObjectReference) classType.invokeMethod(ui, forName,
            List.of(vm.mirrorOf("dev.sqlghost.MetadataStore"), vm.mirrorOf(true), addIn.classLoader()), 0);
         type = (com.sun.jdi.ClassType) loaded.reflectedType();
      }
      var result = ((com.sun.jdi.StringReference) type.invokeMethod(ui, type.methodsByName("selfTest").get(0), List.of(), 0)).value();
      ui.resume();
      vm.resume();
      boolean ok = result.startsWith("ok SQLite ");
      System.out.println((ok ? "PASS" : "FAIL") + " bundled SQLite: " + result);
      if (ok) passed.add("bundled SQLite"); else failures.add("bundled SQLite: " + result);
   }

   /**
    * #85 (ADR-001), installed: with the connection opted in, an accepted table completion enters the persistent index;
    * a table only shown in the list does not; opting out deletes the shard. Off by default (checked first).
    */
   private static void index() throws Exception {
      Path workspace = SCRIPT.getParent().getParent().getParent();
      Path directory = workspace.resolve(".metadata/.plugins/dev.sqlghost.dbeaver/metadata-index");
      String sources = Files.readString(workspace.resolve("General/.dbeaver/data-sources.json"));
      var match = java.util.regex.Pattern.compile("\"([^\"]+)\"\\s*:\\s*\\{[^{}]*?\"name\"\\s*:\\s*\"Isolated PostgreSQL\"").matcher(sources);
      if (!match.find()) throw new AssertionError("no Isolated PostgreSQL datasource in data-sources.json");
      String datasource = match.group(1);

      list("SELECT * FROM sales.ord", true, "orders");
      xdo("key", "Escape");
      step("off by default: no shard", shardText(directory).isEmpty(), directory);

      optIn(datasource, true);
      var rows = list("SELECT * FROM sales.ord", true, "orders");
      int row = -1;
      for (int i = 0; i < rows.size() && row < 0; i++) if (rows.get(i).matches("(?s)orders\\b(?!_).*")) row = i;
      if (row < 0) throw new AssertionError("no orders row: " + rows);
      for (int i = 0; i < row; i++) xdo("key", "Down");
      xdo("key", "Return");
      Thread.sleep(500);
      String text = saved();
      step("accepted orders", text.equalsIgnoreCase("SELECT * FROM sales.orders"), text);
      list("SELECT * FROM sales.cust", true, "customer");
      xdo("key", "Escape");
      Thread.sleep(1500);
      String stored = shardText(directory);
      step("accepted table stored", stored.contains("orders"), directory);
      step("shown-only table not stored", !stored.contains("customer"), "customer");

      optIn(datasource, false);
      Thread.sleep(1000);
      String left;
      try (var files = Files.list(directory)) {
         left = files.map(path -> path.getFileName().toString()).toList().toString();
      }
      step("opt-out deleted the shard", left.equals("[]"), left);
   }

   /**
    * #83 (ADR-001), installed: the real preference page lists the PostgreSQL connection unchecked; checking it and OK
    * opts in; unchecking and Cancel keeps it; Restore Defaults and OK opts out. Driven over JDI on the UI thread.
    */
   private static void preferencesIndex() throws Exception {
      var ui = uiThread();
      try {
         step("listed unchecked, off", checkedInDialog(ui, null, "ok").equals("Isolated PostgreSQL=false") && !enabled(ui), "");
         checkedInDialog(ui, true, "ok");
         step("check + OK opts in", enabled(ui), "");
         String shown = checkedInDialog(ui, false, "cancel");
         step("reopened shows checked; uncheck + Cancel keeps it", shown.equals("Isolated PostgreSQL=true") && enabled(ui), shown);
         checkedInDialog(ui, null, "defaults");
         step("Restore Defaults + OK opts out", !enabled(ui), "");
      } finally {
         ui.resume();
         vm.resume();
      }
   }

   /** Leaves the SQL Ghost Text preference page open (for a screenshot); Escape closes it. */
   private static void preferencesOpen() throws Exception {
      var ui = uiThread();
      try {
         var util = (com.sun.jdi.ClassType) loadClass(ui, "org.eclipse.ui.dialogs.PreferencesUtil");
         var create = util.methodsByName("createPreferenceDialogOn").stream().filter(m -> m.argumentTypeNames().size() == 4).findFirst().orElseThrow();
         var dialog = (ObjectReference) util.invokeMethod(ui, create, java.util.Arrays.asList(null, vm.mirrorOf("dev.sqlghost.preferences"), null, null), 0);
         call(ui, dialog, "setBlockOnOpen", vm.mirrorOf(false));
         call(ui, dialog, "open");
         step("preference page open", true, "");
      } finally {
         ui.resume();
         vm.resume();
      }
   }

   /**
    * Opens the SQL Ghost Text preference page, records the checks as shown, optionally sets the first connection's
    * check, then ok/cancel/defaults.
    */
   private static String checkedInDialog(com.sun.jdi.ThreadReference ui, Boolean check, String close) throws Exception {
      var util = (com.sun.jdi.ClassType) loadClass(ui, "org.eclipse.ui.dialogs.PreferencesUtil");
      var create = util.methodsByName("createPreferenceDialogOn").stream().filter(m -> m.argumentTypeNames().size() == 4).findFirst().orElseThrow();
      var dialog = (ObjectReference) util.invokeMethod(ui, create, java.util.Arrays.asList(null, vm.mirrorOf("dev.sqlghost.preferences"), null, null), 0);
      call(ui, dialog, "setBlockOnOpen", vm.mirrorOf(false));
      call(ui, dialog, "open");
      var pages = vm.classesByName("dev.sqlghost.GhostPreferences").get(0).instances(0);
      ObjectReference page = null;
      for (var candidate : pages) {
         var table = (ObjectReference) get(candidate, "indexed");
         if (table != null && !((com.sun.jdi.BooleanValue) call(ui, table, "isDisposed")).value()) page = candidate;
      }
      if (page == null) throw new AssertionError("preference page not created");
      var table = (ObjectReference) get(page, "indexed");
      int count = ((com.sun.jdi.IntegerValue) call(ui, table, "getItemCount")).value();
      var shown = new StringBuilder();
      for (int i = 0; i < count; i++) {
         var item = (ObjectReference) call(ui, table, "getItem", vm.mirrorOf(i));
         shown.append(i == 0 ? "" : ",").append(((StringReference) call(ui, item, "getText")).value()).append('=')
            .append(((com.sun.jdi.BooleanValue) call(ui, item, "getChecked")).value());
         if (i == 0 && check != null) call(ui, item, "setChecked", vm.mirrorOf(check.booleanValue()));
      }
      if (close.equals("defaults")) call(ui, page, "performDefaults");
      call(ui, dialog, close.equals("cancel") ? "cancelPressed" : "okPressed");
      Thread.sleep(300);
      return shown.toString();
   }

   private static boolean enabled(com.sun.jdi.ThreadReference ui) throws Exception {
      var capture = (com.sun.jdi.ClassType) vm.classesByName("dev.sqlghost.HistoryCapture").get(0);
      var index = (ObjectReference) capture.getValue(capture.fieldByName("METADATA_INDEX"));
      String sources = Files.readString(SCRIPT.getParent().getParent().getParent().resolve("General/.dbeaver/data-sources.json"));
      var match = java.util.regex.Pattern.compile("\"([^\"]+)\"\\s*:\\s*\\{[^{}]*?\"name\"\\s*:\\s*\"Isolated PostgreSQL\"").matcher(sources);
      if (!match.find()) throw new AssertionError("no Isolated PostgreSQL datasource");
      return ((com.sun.jdi.BooleanValue) call(ui, index, "enabled", vm.mirrorOf(match.group(1)))).value();
   }

   private static Value call(com.sun.jdi.ThreadReference ui, ObjectReference target, String name, Value... arguments) throws Exception {
      var method = target.referenceType().methodsByName(name).stream().filter(m -> m.argumentTypeNames().size() == arguments.length)
         .findFirst().orElseThrow(() -> new AssertionError("no method " + name));
      return target.invokeMethod(ui, method, List.of(arguments), 0);
   }

   /** A class through the add-in's bundle class loader (its imports resolve JFace/Eclipse UI types). */
   private static com.sun.jdi.ReferenceType loadClass(com.sun.jdi.ThreadReference ui, String name) throws Exception {
      var loaded = vm.classesByName(name);
      if (!loaded.isEmpty()) return loaded.get(0);
      var addIn = (com.sun.jdi.ClassType) vm.classesByName("dev.sqlghost.GhostTextAddIn").get(0);
      var classType = (com.sun.jdi.ClassType) vm.classesByName("java.lang.Class").get(0);
      var forName = classType.methodsByName("forName", "(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;").get(0);
      return ((com.sun.jdi.ClassObjectReference) classType.invokeMethod(ui, forName,
         List.of(vm.mirrorOf(name), vm.mirrorOf(true), addIn.classLoader()), 0)).reflectedType();
   }

   /**
    * #86 (ADR-001), installed: an accepted table is saved; after it is dropped (the successful DROP drops the live
    * pages, #85) the explicit list shows it as "Saved name (check)"; accepting it checks it live, finds
    * it missing and inserts nothing.
    */
   private static void savedNames() throws Exception {
      Path workspace = SCRIPT.getParent().getParent().getParent();
      String sources = Files.readString(workspace.resolve("General/.dbeaver/data-sources.json"));
      var match = java.util.regex.Pattern.compile("\"([^\"]+)\"\\s*:\\s*\\{[^{}]*?\"name\"\\s*:\\s*\"Isolated PostgreSQL\"").matcher(sources);
      if (!match.find()) throw new AssertionError("no Isolated PostgreSQL datasource");
      String datasource = match.group(1);
      optIn(datasource, true);
      execute("DROP TABLE IF EXISTS sales.idx_saved_probe");
      execute("CREATE TABLE sales.idx_saved_probe (id int)");
      var rows = list("SELECT * FROM sales.idx_saved", true, "idx_saved_probe");
      step("live row before drop", rows.stream().anyMatch(row -> row.contains("idx_saved_probe") && !row.contains("Saved name")), rows);
      pick(rows, "idx_saved_probe");
      step("accepted", saved().equalsIgnoreCase("SELECT * FROM sales.idx_saved_probe"), "");
      Thread.sleep(1000);
      execute("DROP TABLE sales.idx_saved_probe");
      // #85: the successful DROP itself drops the cached live names; no other refresh is needed.
      rows = list("SELECT * FROM sales.idx_saved", true, "Saved name");
      step("dropped table no longer offered live", rows.stream().noneMatch(row -> row.contains("idx_saved_probe  ·  Table")), rows);
      step("saved row shown after drop", rows.stream().anyMatch(row -> row.contains("idx_saved_probe") && row.contains("Saved name (check)")), rows);
      pick(rows, "Saved name (check)");
      Thread.sleep(2500);
      shot("saved-missing");
      String text = saved();
      step("missing saved name not inserted", text.equalsIgnoreCase("SELECT * FROM sales.idx_saved"), text);
      optIn(datasource, false);
   }

   /**
    * #157, installed, PostgreSQL with DBeaver's separate metadata connection (see qa/acceptance/role-isolation.sh): names
    * and SQL learned as the login are not offered after SET ROLE in the editor session, and come back after RESET ROLE.
    */
   private static void roleSwitch() throws Exception {
      String sources = Files.readString(SCRIPT.getParent().getParent().getParent().resolve("General/.dbeaver/data-sources.json"));
      var match = java.util.regex.Pattern.compile("\"([^\"]+)\"\\s*:\\s*\\{[^{}]*?\"name\"\\s*:\\s*\"Isolated PostgreSQL\"").matcher(sources);
      if (!match.find()) throw new AssertionError("no Isolated PostgreSQL datasource");
      String datasource = match.group(1);
      optIn(datasource, true);
      var rows = list("SELECT * FROM sales.idx_role", true, "idx_role_probe");
      pick(rows, "idx_role_probe");
      Thread.sleep(1000);
      // Only learned SQL can know which column follows ORDER BY.
      execute("SELECT zz_role_marker FROM sales.idx_role_probe ORDER BY zz_role_marker;");
      String typed = "SELECT zz_role_marker FROM sales.idx_role_probe ORD";
      list(typed, false);
      Thread.sleep(1500);
      step("login is offered its own SQL", ghost().contains("zz_role_marker"), ghost());
      execute("SET ROLE sg_restricted;");
      rows = list("SELECT * FROM sales.idx_role", true);
      step("no saved name for another role", rows.stream().noneMatch(row -> row.contains("Saved name")), rows);
      rows = list(typed, false);
      Thread.sleep(1500);
      step("login's SQL not offered to the role", !ghost().contains("zz_role_marker"), rows + " ghost=" + ghost());
      execute("RESET ROLE;");
      rows = list(typed, false);
      Thread.sleep(1500);
      step("login's SQL back after RESET ROLE", ghost().contains("zz_role_marker"), rows + " ghost=" + ghost());
      // #170: what the server's role is after each script follows from PostgreSQL's transaction rules.
      roleAfter(typed, false, "BEGIN;", "SET LOCAL ROLE sg_restricted;");
      roleAfter(typed, true, "COMMIT;");
      roleAfter(typed, false, "SET ROLE sg_restricted;", "BEGIN;", "RESET ROLE;", "ROLLBACK;");
      roleAfter(typed, true, "RESET ROLE;");
      roleAfter(typed, false, "SELECT set_config('role', 'sg_restricted', false);");
      roleAfter(typed, true, "RESET ROLE;");
      optIn(datasource, false);
      clear();
   }

   private static void roleAfter(String typed, boolean login, String... script) throws Exception {
      for (String sql : script) execute(sql);
      var rows = list(typed, false);
      Thread.sleep(1500);
      step("login's SQL " + (login ? "offered" : "not offered") + " after " + String.join(" ", script),
         ghost().contains("zz_role_marker") == login, rows + " ghost=" + ghost());
   }

   /** #87: prepares the prototype arm: opted in, identified, and one accepted table admitted (index not empty). */
   private static void prototypeArm() throws Exception {
      String sources = Files.readString(SCRIPT.getParent().getParent().getParent().resolve("General/.dbeaver/data-sources.json"));
      var match = java.util.regex.Pattern.compile("\"([^\"]+)\"\\s*:\\s*\\{[^{}]*?\"name\"\\s*:\\s*\"Isolated PostgreSQL\"").matcher(sources);
      if (!match.find()) throw new AssertionError("no Isolated PostgreSQL datasource");
      optIn(match.group(1), true);
      var rows = list("SELECT * FROM sales.ord", true, "orders");
      pick(rows, "orders  ·  Table");
      Thread.sleep(1500);
      Path index = SCRIPT.getParent().getParent().getParent().resolve(".metadata/.plugins/dev.sqlghost.dbeaver/metadata-index");
      step("prototype arm opted in with a saved name", shardText(index).contains("orders"), index);
      clear();
   }

   private static void pick(List<String> rows, String containing) throws Exception {
      int row = -1;
      for (int i = 0; i < rows.size() && row < 0; i++) if (rows.get(i).contains(containing)) row = i;
      if (row < 0) throw new AssertionError("no row containing " + containing + ": " + rows);
      for (int i = 0; i < row; i++) xdo("key", "Down");
      xdo("key", "Return");
      Thread.sleep(500);
   }

   private static void optIn(String datasource, boolean enabled) throws Exception {
      var ui = uiThread();
      var capture = (com.sun.jdi.ClassType) vm.classesByName("dev.sqlghost.HistoryCapture").get(0);
      var index = (ObjectReference) capture.getValue(capture.fieldByName("METADATA_INDEX"));
      if (index == null) throw new AssertionError("no metadata index in the running bundle");
      var method = index.referenceType().methodsByName("optIn").get(0);
      index.invokeMethod(ui, method, List.of(vm.mirrorOf(datasource), vm.mirrorOf(enabled)), 0);
      ui.resume();
      vm.resume();
   }

   /** The shard bytes (database and WAL) as Latin-1 text, to look for stored names. */
   private static String shardText(Path directory) throws Exception {
      if (!Files.isDirectory(directory)) return "";
      var text = new StringBuilder();
      try (var files = Files.list(directory)) {
         for (Path file : files.toList()) text.append(new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.ISO_8859_1));
      }
      return text.toString();
   }

   /** Suspends the SWT UI thread at the add-in's next method entry (provoked by typing) for an invocation. */
   private static com.sun.jdi.ThreadReference uiThread() throws Exception {
      var requests = vm.eventRequestManager();
      var entry = requests.createMethodEntryRequest();
      entry.addClassFilter("dev.sqlghost.GhostTextAddIn");
      entry.setSuspendPolicy(com.sun.jdi.request.EventRequest.SUSPEND_EVENT_THREAD);
      entry.enable();
      var typing = new Thread(() -> {
         try { Thread.sleep(300); xdo("type", " "); xdo("key", "BackSpace"); } catch (Exception ignored) { }
      });
      typing.start();
      com.sun.jdi.ThreadReference ui = null;
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      while (ui == null && System.nanoTime() < end) {
         var events = vm.eventQueue().remove(500);
         if (events == null) continue;
         for (var event : events) {
            if (ui == null && event instanceof com.sun.jdi.event.MethodEntryEvent method && method.method().name().equals("syncProvider")) ui = method.thread();
            else if (event instanceof com.sun.jdi.event.LocatableEvent other && other.thread() != ui) other.thread().resume();
         }
      }
      entry.disable();
      requests.deleteEventRequest(entry);
      if (ui == null) throw new AssertionError("no UI-thread entry to invoke on");
      return ui;
   }

   // ----- editor driving -----

   private static void bind() throws Exception {
      // The workbench may still be settling after start-up: retry until Ctrl+9 opens the data source chooser.
      boolean chooser = false;
      for (int attempt = 0; attempt < 10 && !chooser; attempt++) {
         clear();
         xdo("key", "ctrl+9");
         chooser = await(() -> title().contains("Data Source") ? Boolean.TRUE : null, TimeUnit.SECONDS.toNanos(3)) != null;
      }
      if (!chooser) throw new AssertionError("Ctrl+9 did not open the data source chooser: " + title());
      type("Isolated");
      Thread.sleep(500);
      xdo("key", "Down", "Return");
      if (await(() -> title().contains("<" + CONNECTION + ">") ? Boolean.TRUE : null, TimeUnit.SECONDS.toNanos(Long.getLong("sqlghost.bindSeconds", 30))) == null)
         throw new AssertionError("editor not bound to " + CONNECTION + ": " + title());
      execute("SELECT 1");
      System.out.println("bound: " + title());
   }

   // ----- #187: history recording off captures nothing -----

   /**
    * Recording off through the plug-in's real preference store: an executed statement, a typed ";", an accepted ghost and
    * a dismissed ghost leave every learned store and both history files as they were. The same actions with recording
    * on change them, so the check cannot pass on a dead path.
    */
   private static void recordingOff() throws Exception {
      var wrong = new ArrayList<String>();
      try {
         for (boolean record : new boolean[] {false, true}) {
            record(record);
            for (String action : List.of("execute", "typed;", "accept", "dismiss")) {
               clear();
               var before = learned();
               switch (action) {
                  case "execute" -> execute("SELECT o.order_id FROM sales.orders o JOIN sales.customer c ON o.customer_id = c.customer_id"
                     + " WHERE o.status = 'zq187" + record + "'");
                  case "typed;" -> type("SELECT c.customer_id FROM sales.customer c;");
                  default -> {
                     // Escape records a dismissal only for a ghost without a list: a list takes the key first.
                     boolean accept = action.equals("accept");
                     type(accept ? "SELECT * FROM sales.ord" : "SEL");
                     if (await(() -> ghost().equals("none") || !accept && visibleLabels().isPresent() ? null : Boolean.TRUE, WAIT) == null)
                        throw new AssertionError("no ghost to " + action + ": ghost " + ghost() + ", list " + visibleLabels());
                     xdo("key", accept ? "Tab" : "Escape");
                  }
               }
               Thread.sleep(7000); // both history files are saved every 5 s
               var after = learned();
               var changed = after.keySet().stream().filter(store -> !after.get(store).equals(before.get(store))).toList();
               System.out.println("  recording " + (record ? "on" : "off") + ", " + action + ": changed " + changed);
               if (!record) changed.forEach(store -> System.out.println("    " + store + ": " + before.get(store) + " -> " + after.get(store)));
               if (record == changed.isEmpty()) wrong.add((record ? "on, nothing captured by " : "off, captured by ") + action + " " + changed);
               if (record && action.equals("dismiss") && !after.get("ux feedback").contains("DISMISSED"))
                  wrong.add("on, Escape recorded no dismissal: " + after.get("ux feedback"));
            }
         }
      } finally {
         record(true);
      }
      if (!wrong.isEmpty()) throw new AssertionError("recording " + wrong);
   }

   private static void record(boolean on) throws Exception {
      var ui = uiThread();
      try {
         var type = (com.sun.jdi.ClassType) vm.classesByName("dev.sqlghost.GhostPreferences").get(0);
         var store = (ObjectReference) type.getValue(type.fieldByName("STORE"));
         var set = store.referenceType().methodsByName("setValue", "(Ljava/lang/String;Z)V").get(0);
         store.invokeMethod(ui, set, List.of(vm.mirrorOf("recordHistory"), vm.mirrorOf(on)), 0);
      } finally {
         ui.resume();
         vm.resume();
      }
   }

   /** A fingerprint of everything learned from the user: both history files and the in-memory stores behind them. */
   private static java.util.Map<String, String> learned() throws Exception {
      var capture = (com.sun.jdi.ClassType) vm.classesByName("dev.sqlghost.HistoryCapture").get(0);
      var history = (ObjectReference) capture.getValue(capture.fieldByName("HISTORY"));
      var feedback = (ObjectReference) capture.getValue(capture.fieldByName("FEEDBACK"));
      var graph = (ObjectReference) capture.getValue(capture.fieldByName("GRAPH"));
      var result = new java.util.LinkedHashMap<String, String>();
      Path state = SCRIPT.getParent().getParent().getParent().resolve(".metadata/.plugins/dev.sqlghost.dbeaver");
      for (String name : List.of("learned-sql.tsv", "prediction-history.tsv")) {
         Path file = state.resolve(name);
         result.put(name, Files.exists(file) ? Files.readString(file) : "");
      }
      result.put("line history", String.valueOf(get(history, "revision")));
      result.put("journal ids", table((ObjectReference) get((ObjectReference) get(feedback, "sessionIds"), "map")).stream()
         .map(entry -> String.valueOf(get(entry, "key"))).sorted().toList().toString());
      result.put("pending acceptance", linked((ObjectReference) get(feedback, "pending")).stream()
         .map(entry -> String.valueOf(get((ObjectReference) get(entry, "value"), "sql"))).toList().toString());
      result.put("ux feedback", linked((ObjectReference) get(feedback, "interactionCounts")).stream()
         .flatMap(connection -> table((ObjectReference) get(connection, "value")).stream())
         .map(count -> get((ObjectReference) get(count, "key"), "name") + "=" + get((ObjectReference) get(count, "value"), "value"))
         .sorted().toList().toString());
      // Metadata lookups add catalogs of verified tables and reorder the map: count only the statements learned from.
      result.put("observed joins", linked((ObjectReference) get(graph, "catalogs")).stream()
         .map(entry -> ((com.sun.jdi.DoubleValue) get((ObjectReference) get(entry, "value"), "completed")).value())
         .filter(completed -> completed > 0).sorted().toList().toString());
      return result;
   }

   /** The entries of a LinkedHashMap, read from its fields. */
   private static List<ObjectReference> linked(ObjectReference map) {
      var result = new ArrayList<ObjectReference>();
      for (var node = (ObjectReference) get(map, "head"); node != null; node = (ObjectReference) get(node, "after")) result.add(node);
      return result;
   }

   /** The entries of a HashMap (also of a HashSet's map). */
   private static List<ObjectReference> table(ObjectReference map) {
      var result = new ArrayList<ObjectReference>();
      if (!(get(map, "table") instanceof ArrayReference buckets)) return result;
      for (var bucket : buckets.getValues())
         for (var node = (ObjectReference) bucket; node != null; node = (ObjectReference) get(node, "next")) result.add(node);
      return result;
   }

   private static String title() {
      try {
         var process = new ProcessBuilder("xdotool", "getactivewindow", "getwindowname").redirectErrorStream(true).start();
         return new String(process.getInputStream().readAllBytes()).strip();
      } catch (java.io.IOException e) {
         return "";
      }
   }

   private static void execute(String sql) throws Exception {
      clear();
      type(sql);
      xdo("key", "ctrl+Return");
      Thread.sleep(2500);
      // DBeaver confirms DROP statements ("Execute drop queries", Cancel is the default): move to OK and press it.
      // Without this the Escape in clear() cancels the DROP silently.
      if (new ProcessBuilder("bash", "-c", "w=$(xdotool search --name '^Execute drop queries' | head -1); [ -n \"$w\" ] && "
            + "xdotool windowactivate --sync \"$w\" key shift+Tab space").inheritIO().start().waitFor() == 0) Thread.sleep(2000);
      clear();
   }

   private static void clear() throws Exception {
      // Escape closes a focused list asynchronously: keys sent in the same burst can still reach the closing popup, so
      // wait for the list to be gone and the workbench to be the active window before editing (cause of the empty list).
      xdo("key", "Escape");
      await(() -> addIns().stream().allMatch(addIn -> get(addIn, "picker") == null) && title().contains("DBeaver") ? Boolean.TRUE : null,
         TimeUnit.SECONDS.toNanos(5));
      xdo("key", "ctrl+a", "BackSpace");
      Thread.sleep(300);
   }

   private static void type(String text) throws Exception {
      xdo("type", "--delay", "35", text);
   }

   /** Types {@code sql} into a cleared editor and returns the list rows; {@code request} opens the list if needed. */
   private static List<String> list(String sql, boolean request) throws Exception {
      return list(sql, request, null);
   }

   /** As {@link #list(String, boolean)}, but waits for a row containing {@code expected} (metadata rows arrive later). */
   private static List<String> list(String sql, boolean request, String expected) throws Exception {
      clear();
      type(sql);
      return labels(request, expected);
   }

   private static List<String> labels(boolean request) throws Exception {
      return labels(request, null);
   }

   private static List<String> labels(boolean request, String expected) throws Exception {
      List<String>[] last = new List[] {List.of()};
      Supplier<List<String>> ready = () -> visibleLabels().map(rows -> {
         last[0] = rows;
         return expected == null || rows.stream().anyMatch(row -> row.contains(expected)) ? rows : null;
      }).orElse(null);
      var shown = await(ready, TimeUnit.SECONDS.toNanos(4));
      if (shown == null && request) {
         if (last[0].isEmpty()) xdo("key", "ctrl+alt+g");
         shown = await(ready, WAIT);
         // An explicit request that shows nothing: record what the add-in held at that moment.
         if (shown == null && last[0].isEmpty()) {
            shot("no-list");
            for (var addIn : addIns()) System.out.println("  no list: title=" + title() + " revision=" + get(addIn, "revision") + " providerActive="
               + get(addIn, "providerActive") + " enabled=" + get(addIn, "enabled") + " dismissed=" + get(addIn, "dismissed") + " picker=" + get(addIn, "picker")
               + " pickerContext=" + get(addIn, "pickerContext") + " nativeAssist=" + get(addIn, "nativeAssistActive") + " text=" + saved());
         }
      }
      return shown == null ? last[0] : shown;
   }

   private static java.util.Optional<List<String>> visibleLabels() {
      for (var addIn : addIns()) {
         var picker = (ObjectReference) get(addIn, "picker");
         if (picker == null) continue;
         // #186: rows exist before the popup is shown and active; a key sent then is lost in the focus change, as it would be for a user.
         var ready = get(picker, "ready");
         if (ready != null && !ready.toString().equals("true")) continue;
         var visible = (ObjectReference) get(picker, "visible");
         if (visible == null) continue;
         var labels = values(visible).stream().map(ObjectReference.class::cast)
            .map(choice -> ((StringReference) get(choice, "label")).value()).toList();
         if (!labels.isEmpty()) return java.util.Optional.of(labels);
      }
      return java.util.Optional.empty();
   }

   private static List<ObjectReference> addIns() {
      return vm.classesByName("dev.sqlghost.GhostTextAddIn").stream().flatMap(type -> type.instances(0).stream())
         .filter(addIn -> get(addIn, "editor") != null && get(addIn, "widget") != null).toList();
   }

   /** ArrayList, List.of/toList (ListN, List12), Arrays.asList and Collections.singletonList. */
   private static List<Value> values(ObjectReference list) {
      var type = list.referenceType();
      if (type.fieldByName("elementData") != null) {
         int size = ((com.sun.jdi.IntegerValue) get(list, "size")).value();
         return ((ArrayReference) get(list, "elementData")).getValues(0, size);
      }
      if (type.fieldByName("elements") != null) return ((ArrayReference) get(list, "elements")).getValues();
      if (type.fieldByName("e0") != null) {
         var result = new ArrayList<Value>();
         result.add(get(list, "e0"));
         Value e1 = get(list, "e1");
         if (e1 != null && !(e1 instanceof ObjectReference o && o.referenceType().name().equals("java.lang.Object"))) result.add(e1);
         return result;
      }
      if (type.fieldByName("a") != null) return ((ArrayReference) get(list, "a")).getValues();
      if (type.fieldByName("element") != null) return List.of(get(list, "element")); // Collections.singletonList
      throw new IllegalStateException("unsupported list " + type.name());
   }

   private static String saved() throws Exception {
      xdo("key", "ctrl+s");
      Thread.sleep(700);
      return Files.readString(SCRIPT).strip();
   }

   private static void expect(List<String> labels, String expected, String what) {
      if (labels.stream().noneMatch(label -> label.contains(expected)))
         throw new AssertionError(what + ": expected a row containing '" + expected + "', got " + labels);
      System.out.println("  " + what + ": " + labels.stream().filter(label -> label.contains(expected)).findFirst().orElseThrow());
   }

   private static void shot(String name) {
      try {
         new ProcessBuilder("scrot", "-o", "/out/" + name + ".png").start().waitFor();
      } catch (Exception ignored) {
         // screenshots are evidence only
      }
   }

   private static Value get(ObjectReference instance, String field) {
      var f = instance.referenceType().fieldByName(field);
      // fieldByName sees only visible fields; private fields of superclasses (AbstractTextEditor.fSourceViewer,
      // TextViewer.fDocument, AbstractDocument.fStore) need a walk up the hierarchy.
      for (var type = instance.referenceType() instanceof com.sun.jdi.ClassType c ? c : null; f == null && type != null; type = type.superclass())
         f = type.fields().stream().filter(candidate -> candidate.name().equals(field)).findFirst().orElse(null);
      return f == null ? null : instance.getValue(f);
   }

   private static <T> T await(Supplier<T> condition, long nanos) throws InterruptedException {
      long end = System.nanoTime() + nanos;
      do {
         T value = condition.get();
         if (value != null) return value;
         Thread.sleep(50);
      } while (System.nanoTime() < end);
      return null;
   }

   // ----- #189: native editing commands while multiline Ghost Text is visible -----

   private static final String[] STATEMENT = {"SELECT o.order_id, o.customer_id, o.status, o.total_amount", "FROM sales.orders o",
      "WHERE o.total_amount > 0", "AND o.status = 'shipped'", "ORDER BY o.order_id;"};

   /** What the editor widget shows for one add-in: the document text and StyledText's own line bookkeeping. */
   private record Layout(String text, int docLines, int widgetLines, String indents, int caret, int reserved, int reservedPixels, boolean preview) {
      @Override public String toString() {
         return "lines doc=" + docLines + " widget=" + widgetLines + " indents=[" + indents + "] caret=" + caret + " reserved=" + reserved + "/"
            + reservedPixels + " preview=" + preview + " head=" + text.substring(0, Math.min(150, text.length())).replace("\n", "\\n");
      }
      boolean sound() {
         String want = reserved >= 0 ? reserved + ":" + reservedPixels : "";
         return docLines == widgetLines && indents.equals(want) && (preview || reserved < 0);
      }
   }

   private static List<ObjectReference> liveAddIns() {
      return addIns().stream().filter(addIn -> {
         var widget = (ObjectReference) get(addIn, "widget");
         return widget != null && (((com.sun.jdi.IntegerValue) get(widget, "state")).value() & 1) == 0 && get(widget, "renderer") != null;
      }).toList();
   }

   private static Layout layout(ObjectReference addIn) {
      var widget = (ObjectReference) get(addIn, "widget");
      var renderer = (ObjectReference) get(widget, "renderer");
      var adapter = (ObjectReference) get(widget, "content");
      var document = (ObjectReference) get(adapter, "fDocument");
      String text = documentText(document);
      // A projection viewer shows a projection of the master document: without folding both read the same.
      if (text == null && get(document, "fMasterDocument") instanceof ObjectReference master) text = documentText(master);
      int rows = ((com.sun.jdi.IntegerValue) get(renderer, "lineCount")).value();
      var infos = (ArrayReference) get(renderer, "lines");
      var indents = new StringBuilder();
      for (int i = 0; infos != null && i < Math.min(rows, infos.length()); i++) {
         var info = (ObjectReference) infos.getValue(i);
         int indent = info == null ? 0 : ((com.sun.jdi.IntegerValue) get(info, "verticalIndent")).value();
         if (indent != 0) indents.append(indents.length() == 0 ? "" : ",").append(i).append(':').append(indent);
      }
      int caret = ((ArrayReference) get(widget, "caretOffsets")).getValues().stream().mapToInt(v -> ((com.sun.jdi.IntegerValue) v).value()).findFirst().orElse(-1);
      return new Layout(text, text.split("\n", -1).length, rows, indents.toString(), caret,
         ((com.sun.jdi.IntegerValue) get(addIn, "reservedLine")).value(), ((com.sun.jdi.IntegerValue) get(addIn, "reservedPixels")).value(),
         get(addIn, "preview") != null);
   }

   private static void lines(String... lines) throws Exception {
      for (int i = 0; i < lines.length; i++) {
         if (i > 0) xdo("key", "Escape", "Return");
         xdo("type", "--delay", "35", "--", lines[i]);
         Thread.sleep(250);
      }
   }

   /** A native command, how to send it, and what the document must be afterwards. Offsets are of the text before it. */
   private record Command(String name, String[] keys, java.util.function.Function<Edit, List<String>> expected, List<String> carets) { }

   /** The document before a command: its text, the caret, the start and end of the caret line. */
   private record Edit(String text, int caret) {
      int lineStart() { return text.lastIndexOf('\n', caret - 1) + 1; }
      int lineEnd() { int end = text.indexOf('\n', caret); return end < 0 ? text.length() : end; }
      String without(int from, int to) { return text.substring(0, from) + text.substring(to); }
   }

   private static final String PASTE = "pasted_one\npasted_two\npasted_three\n";

   private static List<Command> commands() {
      return List.of(
         new Command("delete-line", new String[] {"ctrl+d"}, e -> {
            var allowed = new ArrayList<>(List.of(e.without(e.lineStart(), Math.min(e.lineEnd() + 1, e.text().length()))));
            if (e.lineEnd() == e.text().length() && e.lineStart() > 0) allowed.add(e.without(e.lineStart() - 1, e.lineEnd()));
            return allowed;
         }, List.of("*")),
         new Command("backspace", new String[] {"BackSpace"}, e -> List.of(e.without(e.caret() - 1, e.caret())), List.of("-1")),
         new Command("delete", new String[] {"Delete"}, e -> List.of(e.caret() < e.text().length() ? e.without(e.caret(), e.caret() + 1) : e.text()), List.of("0")),
         new Command("cut-selection", new String[] {"shift+Home", "ctrl+x"}, e -> List.of(e.without(e.lineStart(), e.caret())), List.of("*")),
         new Command("delete-selection", new String[] {"shift+Up", "Delete"}, e -> {
            int previous = e.text().lastIndexOf('\n', e.lineStart() - 2) + 1;
            return List.of(e.without(previous + Math.min(e.caret() - e.lineStart(), e.lineStart() - 1 - previous), e.caret()));
         }, List.of("*")),
         new Command("paste-multiline", new String[] {"ctrl+v"}, e -> List.of(e.text().substring(0, e.caret()) + PASTE + e.text().substring(e.caret())), List.of("*")),
         new Command("undo-redo", new String[] {"ctrl+z", "ctrl+shift+z"}, e -> List.of(e.text()), List.of("0")),
         new Command("delete-line-undo", new String[] {"ctrl+d", "ctrl+z"}, e -> List.of(e.text()), List.of("*")),
         new Command("delete-line-undo-redo", new String[] {"ctrl+d", "ctrl+z", "ctrl+shift+z"}, e -> {
            var allowed = new ArrayList<>(List.of(e.without(e.lineStart(), Math.min(e.lineEnd() + 1, e.text().length()))));
            if (e.lineEnd() == e.text().length() && e.lineStart() > 0) allowed.add(e.without(e.lineStart() - 1, e.lineEnd()));
            return allowed;
         }, List.of("*")),
         new Command("caret-up", new String[] {"Up"}, e -> List.of(e.text()), List.of("*")),
         new Command("caret-home", new String[] {"Home"}, e -> List.of(e.text()), List.of("*")),
         new Command("caret-end-of-document", new String[] {"ctrl+End"}, e -> List.of(e.text()), List.of("*")),
         new Command("editor-switch", new String[] {"ctrl+bracketright", "@switch", "ctrl+w", "@switch"}, e -> List.of(e.text()), List.of("0")));
   }

   /** Typed statement start, one multiline ghost visible at the end of its second line, in a long document or alone. */
   private static final String[] PROJECTION = {"SELECT p.order_id,", "p.customer_id,", "p.status,", "p.total_amount", "FROM sales.orders p"};

   /** Typed statement start, one multiline ghost visible: "end" and "middle" of a long document, or inside a SELECT list. */
   private static Layout arrange(String mode, boolean dropdown) throws Exception {
      clear();
      if (mode.equals("middle")) {
         lines("SELECT 1;\n".repeat(41).split("\n"));
         xdo("key", "Escape", "ctrl+Home", "Return", "Up");
      }
      if (mode.equals("projection")) {
         // The user's scenario: an existing query, the caret between two projection expressions, the rest of the query below.
         xdo("key", "Return");
         lines("p.created_at,", "p.updated_at", PROJECTION[4], "WHERE p.total_amount > 0;");
         xdo("key", "Escape", "ctrl+Home");
         lines(PROJECTION[0], PROJECTION[1].substring(0, 4));
      } else if (dropdown) lines(STATEMENT[0], STATEMENT[1], STATEMENT[2], "AND o.st");
      else lines(STATEMENT[0], STATEMENT[1], "WH");
      boolean list = dropdown;
      String shown = await(() -> ghost().contains("\n") && (mode.equals("projection") || visibleLabels().isPresent() == list) ? ghost() : null, TimeUnit.SECONDS.toNanos(10));
      step("VA-189 " + mode + (dropdown ? "+dropdown" : "") + " precondition: multiline ghost" + (dropdown ? " beside the list" : mode.equals("projection") ? "" : " alone")
         + " is shown", shown != null, shown == null ? ghost() + " " + visibleLabels() : visibleLabels().isPresent() ? "list open" : "");
      Thread.sleep(500);
      return active();
   }

   private static void setClipboard(String text) throws Exception {
      new ProcessBuilder("bash", "-c", "printf '%s' \"$1\" | xclip -selection clipboard -i >/dev/null 2>&1", "bash", text).start().waitFor();
   }

   private static Layout active() throws Exception {
      var layouts = liveAddIns().stream().map(IsolatedAcceptanceProbe::layout).toList();
      // The focused editor holds the typed statement; other open scripts are empty.
      return layouts.stream().filter(l -> l.text().length() > 0).findFirst().orElse(layouts.get(0));
   }

   /** Every open editor: the widget agrees with its document (line count, no leftover room) and with the add-in. */
   private static void sound(String what) {
      for (var addIn : liveAddIns()) {
         var found = layout(addIn);
         step("VA-189 " + what + ": no phantom line", found.sound(), found);
      }
   }

   private static void phantomLine() throws Exception {
      for (int i = 0; i < 3; i++) {
         clear();
         lines(STATEMENT);
         xdo("key", "Escape", "ctrl+a", "ctrl+Return");
         Thread.sleep(2500);
      }
      for (int i = 0; i < 3; i++) {
         clear();
         lines(PROJECTION);
         xdo("key", "Escape", "ctrl+a", "ctrl+Return");
         Thread.sleep(2500);
      }
      for (String mode : List.of("middle", "end", "projection")) {
         for (boolean dropdown : List.of(false, true)) {
            if (mode.equals("projection") && dropdown) continue;
            for (var command : commands()) {
               String id = mode + (dropdown ? "+dropdown " : " ") + command.name();
               if (!id.contains(System.getProperty("sqlghost.only", ""))) continue;
               int executed0 = passed.size() + failures.size(), failed0 = failures.size();
               if (command.name().equals("paste-multiline")) setClipboard(PASTE);
               var before = arrange(mode, dropdown);
               sound(id + " before");
               shot("va189-" + id.replace(' ', '-') + "-1-before");
               var edit = new Edit(before.text(), before.caret());
               for (String key : command.keys()) {
                  if (key.equals("@switch")) { Thread.sleep(2500); sound(id + " switched"); }
                  else xdo("key", key);
                  Thread.sleep(700);
               }
               Thread.sleep(800);
               shot("va189-" + id.replace(' ', '-') + "-2-after");
               sound(id);
               var after = active();
               var allowed = command.expected().apply(edit);
               String shownText = after.text().replace("\n", "\\n");
               step("VA-189 " + id + ": the document is exactly what the command does", allowed.contains(after.text()), shownText.substring(0, Math.min(200, shownText.length())));
               if (command.carets().contains("-1")) step("VA-189 " + id + ": caret", after.caret() == before.caret() - 1, after.caret());
               if (command.carets().contains("0")) step("VA-189 " + id + ": caret", after.caret() == before.caret(), after.caret() + " expected " + before.caret());
               if (command.name().equals("caret-home")) step("VA-189 " + id + ": caret", after.caret() == edit.lineStart(), after.caret());
               if (command.name().equals("caret-end-of-document")) step("VA-189 " + id + ": caret", after.caret() == after.text().length(), after.caret());
               // A new ghost renders and is accepted normally after the command, at the top of the document where a
               // multiline ghost has room below its line (at the bottom of a long document it is cut to one line by design).
               xdo("key", "Escape", "ctrl+Home", "Return", "Return", "Up", "Up");
               lines(STATEMENT[0], STATEMENT[1], "WH");
               String shown = await(() -> ghost().contains("\n") ? ghost() : null, TimeUnit.SECONDS.toNanos(10));
               step("VA-189 " + id + ": a new multiline ghost renders", shown != null, ghost());
               sound(id + " new ghost");
               var typed = active();
               xdo("key", "Tab");
               Thread.sleep(1200);
               var accepted = active();
               String want = typed.text().substring(0, typed.caret()) + (shown == null ? "" : shown.substring(1, shown.length() - 1)) + typed.text().substring(typed.caret());
               step("VA-189 " + id + ": Tab accepts the new ghost", shown != null && accepted.text().equalsIgnoreCase(want),
                  "expected " + want.substring(0, Math.min(want.length(), 160)).replace("\n", "\\n") + " got " + accepted.text().substring(0, Math.min(accepted.text().length(), 160)).replace("\n", "\\n"));
               sound(id + " accepted");
               // Caret navigation across the former ghost position: two lines down from the top, then the line start.
               xdo("key", "ctrl+Home", "Down", "Down", "Home");
               Thread.sleep(300);
               var moved = active();
               int line2 = accepted.text().indexOf('\n', accepted.text().indexOf('\n') + 1) + 1;
               step("VA-189 " + id + ": caret navigation after the cycle", moved.caret() == line2, moved.caret() + " expected " + line2);
               int executed = passed.size() + failures.size() - executed0, failed = failures.size() - failed0;
               System.out.println("COMBO " + id + " executed=" + executed + " passed=" + (executed - failed) + " failed=" + failed);
            }
         }
      }
   }

   private static ObjectReference editorAddIn() {
      return liveAddIns().stream().max(java.util.Comparator.comparingInt(a -> ((com.sun.jdi.IntegerValue) get((ObjectReference) get((ObjectReference) get(a, "widget"), "renderer"), "lineCount")).value())).orElseThrow();
   }

   private static int widgetLines(ObjectReference addIn) {
      return ((com.sun.jdi.IntegerValue) get((ObjectReference) get((ObjectReference) get(addIn, "widget"), "renderer"), "lineCount")).value();
   }

   /** Non-zero vertical indents of the first {@code n} lines, "line:pixels,..." (cheap in a huge document). */
   private static String headIndents(ObjectReference addIn, int n) {
      var infos = (ArrayReference) get((ObjectReference) get((ObjectReference) get(addIn, "widget"), "renderer"), "lines");
      var out = new StringBuilder();
      if (infos == null) return "";
      var values = infos.getValues(0, Math.min(n, infos.length()));
      for (int i = 0; i < values.size(); i++) {
         var info = (ObjectReference) values.get(i);
         int indent = info == null ? 0 : ((com.sun.jdi.IntegerValue) get(info, "verticalIndent")).value();
         if (indent != 0) out.append(out.length() == 0 ? "" : ",").append(i).append(':').append(indent);
      }
      return out.toString();
   }

   private static int reservedLineOf(ObjectReference addIn) {
      return ((com.sun.jdi.IntegerValue) get(addIn, "reservedLine")).value();
   }

   private static void learnStatement() throws Exception {
      for (int i = 0; i < 3; i++) {
         clear();
         lines(STATEMENT);
         xdo("key", "Escape", "ctrl+a", "ctrl+Return");
         Thread.sleep(2500);
      }
   }

   /**
    * #189: host-owned vertical indents on other lines (one exactly the size of the reservation) survive Delete Line and
    * Undo untouched, and repeated create / invalidate / accept cycles leave no residue.
    */
   private static void hostLayoutAndCycles() throws Exception {
      learnStatement();
      clear();
      lines("SELECT 1;\n".repeat(41).split("\n"));
      xdo("key", "Escape", "ctrl+Home", "Return", "Up");
      var ui = uiThread();
      int px;
      try {
         var widget = (ObjectReference) get(editorAddIn(), "widget");
         px = ((com.sun.jdi.IntegerValue) call(ui, widget, "getLineHeight")).value();
         for (int line : new int[] {12, 22}) call(ui, widget, "setLineVerticalIndent", vm.mirrorOf(line), vm.mirrorOf(px));
         call(ui, widget, "setLineVerticalIndent", vm.mirrorOf(32), vm.mirrorOf(5));
      } finally {
         ui.resume();
         vm.resume();
      }
      lines(STATEMENT[0], STATEMENT[1], "WH");
      String shown = await(() -> ghost().contains("\n") ? ghost() : null, TimeUnit.SECONDS.toNanos(10));
      step("VA-189H precondition: multiline ghost shown with host indents around", shown != null, ghost());
      var before = layout(editorAddIn());
      step("VA-189H host indents and the reservation are all present", before.indents().equals("3:" + px + ",14:" + px + ",24:" + px + ",34:5"), before.indents());
      xdo("key", "ctrl+d");
      Thread.sleep(1200);
      var deleted = layout(editorAddIn());
      step("VA-189H Delete Line: only the host's three indents remain, moved up with their lines",
         deleted.indents().equals("13:" + px + ",23:" + px + ",33:5") && deleted.docLines() == deleted.widgetLines(), deleted);
      xdo("key", "ctrl+z");
      Thread.sleep(1200);
      var undone = layout(editorAddIn());
      step("VA-189H Undo: the host's indents are back with their lines and the document is as before",
         (undone.indents().equals("14:" + px + ",24:" + px + ",34:5") || undone.indents().equals("3:" + px + ",14:" + px + ",24:" + px + ",34:5"))
            && undone.text().equals(before.text()), undone);
      shot("va189h-host");
      // Repeated creation, invalidation and acceptance on one document.
      clear();
      lines("SELECT 1;\n".repeat(41).split("\n"));
      for (int cycle = 0; cycle < 8; cycle++) {
         xdo("key", "Escape", "ctrl+Home", "Return", "Up");
         lines(STATEMENT[0], STATEMENT[1], "WH");
         String ghost = await(() -> ghost().contains("\n") ? ghost() : null, TimeUnit.SECONDS.toNanos(10));
         var shownNow = layout(editorAddIn());
         step("VA-189H cycle " + cycle + ": ghost shown with its room", ghost != null && shownNow.sound() && shownNow.reserved() >= 0, shownNow);
         xdo("key", cycle % 2 == 0 ? "ctrl+d" : "Tab");
         Thread.sleep(1000);
         var done = layout(editorAddIn());
         step("VA-189H cycle " + cycle + (cycle % 2 == 0 ? " Delete Line" : " accept") + ": no residue", done.sound() && done.reserved() < 0 && done.indents().isEmpty(), done);
         // Remove what the cycle left at the top so that every cycle starts on the same document.
         int extra = done.docLines() - 41;
         xdo("key", "ctrl+Home");
         for (int i = 0; i < extra; i++) xdo("key", "shift+Down");
         if (extra > 0) xdo("key", "Delete");
         Thread.sleep(500);
      }
   }

   /** #189: cleanup after Delete Line costs the same in 10k, 30k and 100k-line documents. */
   private static void largeDocuments() throws Exception {
      learnStatement();
      for (int size : java.util.Arrays.stream(System.getProperty("sqlghost.sizes", "10000,30000").split(",")).mapToInt(Integer::parseInt).toArray()) {
         Files.writeString(Path.of("/tmp/va189.txt"), "SELECT 1;\n".repeat(size));
         new ProcessBuilder("bash", "-c", "xclip -selection clipboard -i </tmp/va189.txt >/dev/null 2>&1").start().waitFor();
         clear();
         xdo("key", "ctrl+v");
         if (await(() -> widgetLines(editorAddIn()) >= size ? Boolean.TRUE : null, TimeUnit.SECONDS.toNanos(120)) == null)
            throw new AssertionError(size + ": paste did not finish, " + widgetLines(editorAddIn()) + " lines");
         Thread.sleep(2000);
         // Control: the same Delete Line without Ghost Text.
         xdo("key", "Escape", "ctrl+Home", "Down", "Down");
         Thread.sleep(500);
         var addIn = editorAddIn();
         int rows = widgetLines(addIn);
         long start = System.nanoTime();
         xdo("key", "ctrl+d");
         if (await(() -> widgetLines(editorAddIn()) == rows - 1 ? Boolean.TRUE : null, TimeUnit.SECONDS.toNanos(60)) == null) throw new AssertionError("control Delete Line");
         double control = (System.nanoTime() - start) / 1e6;
         // With a multiline ghost and its reserved room on the next line.
         xdo("key", "ctrl+Home", "Return", "Up");
         lines(STATEMENT[0], STATEMENT[1], "WH");
         String shown = await(() -> ghost().contains("\n") ? ghost() : null, TimeUnit.SECONDS.toNanos(45));
         addIn = editorAddIn();
         step("VA-189L " + size + " precondition: multiline ghost with room", shown != null && reservedLineOf(addIn) >= 0, ghost() + " reserved=" + reservedLineOf(addIn));
         int rowsWith = widgetLines(addIn);
         start = System.nanoTime();
         xdo("key", "ctrl+d");
         var finalAddIn = addIn;
         boolean clean = await(() -> widgetLines(finalAddIn) == rowsWith - 1 && reservedLineOf(finalAddIn) < 0 && headIndents(finalAddIn, 80).isEmpty() ? Boolean.TRUE : null,
            TimeUnit.SECONDS.toNanos(60)) != null;
         double withGhost = (System.nanoTime() - start) / 1e6;
         step("VA-189L " + size + ": Delete Line with the ghost leaves no residue", clean, headIndents(addIn, 80) + " reserved=" + reservedLineOf(addIn));
         System.out.printf("LARGE %d lines: Delete Line without ghost %.0f ms, with multiline ghost %.0f ms, difference %.0f ms%n", size, control, withGhost, withGhost - control);
         step("VA-189L " + size + ": the ghost adds no document-size-dependent cost (difference under 300 ms)", withGhost - control < 300, withGhost - control);
      }
   }

   private static void xdo(String... args) throws Exception {
      var command = new ArrayList<>(List.of("xdotool"));
      command.addAll(List.of(args));
      if (new ProcessBuilder(command).inheritIO().start().waitFor() != 0) throw new IllegalStateException("xdotool " + command);
   }
}
