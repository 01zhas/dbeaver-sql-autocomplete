import com.sun.jdi.ArrayReference;
import com.sun.jdi.Bootstrap;
import com.sun.jdi.ObjectReference;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.StringReference;
import com.sun.jdi.Value;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.event.BreakpointEvent;
import com.sun.jdi.event.ModificationWatchpointEvent;
import com.sun.jdi.request.EventRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * #172: what is really rendered between keystrokes, in a disposable isolated DBeaver (qa/isolated/flicker.sh).
 * Keys are real X11 events; the database is the synthetic StarRocks fixture behind qa/slowdb/metaproxy.py, whose log
 * is the server-side JDBC record and whose config.json (/proxy/proxy.json) makes metadata slow or unreachable.
 *
 * Observed: every editor paint (StyledText.handlePaint) and the ghost text SQL Ghost really draws in it (GC.drawText
 * called from dev.sqlghost, not the picker), so no add-in class name is needed for what the user sees. The counters
 * are method-entry breakpoints, listed in {@link #HOOKS}; re-point one with -Dsqlghost.hook.<name>=Class#method[,...].
 * A hook that matches no method is printed as MISSING and its count is not evidence.
 */
public final class FlickerProbe {
   private static final Map<String, String> HOOKS = new LinkedHashMap<>();
   static {
      HOOKS.put("generation", "dev.sqlghost.RecommendationOrchestrator#collect");     // all providers run
      HOOKS.put("ranking", "dev.sqlghost.SharedRanker#rank");
      HOOKS.put("analysis", "dev.sqlghost.SqlCompletionContext#analyzeStatement");
      HOOKS.put("semantic", "dev.sqlghost.SemanticAliases#inspect");
      HOOKS.put("refresh", "dev.sqlghost.GhostTextAddIn#refreshResolved");
      HOOKS.put("pickerNew", "dev.sqlghost.SuggestionPicker#<init>");
      HOOKS.put("pickerOpen", "dev.sqlghost.SuggestionPicker#open");                  // inherited from PopupDialog: see hook()
      HOOKS.put("pickerClose", "dev.sqlghost.SuggestionPicker#close");
      HOOKS.put("pickerSuspend", "dev.sqlghost.SuggestionPicker#suspend");
      HOOKS.put("pickerRebuild", "dev.sqlghost.SuggestionPicker#refresh");            // rows rebuilt
      HOOKS.put("pickerDetails", "dev.sqlghost.SuggestionPicker#showDetails");
   }
   private static final String TABLE = "QX_WVU_ZY_TSR_CRED_RHUB_REPORT";
   private static final Path PROXY_LOG = Path.of("/proxy/proxy.jsonl"), PROXY_CONFIG = Path.of("/proxy/proxy.json");
   private static final Path SCRIPT = Path.of("/home/qa/.local/share/DBeaverData/workspace6/General/Scripts/acceptance.sql");

   private record Event(long at, String kind, String detail) {}
   private static final List<Event> events = new CopyOnWriteArrayList<>();
   private static final List<EventRequest> counting = new ArrayList<>(), painting = new ArrayList<>();
   private static VirtualMachine vm;
   private static ObjectReference addIn;
   private static final List<String> results = new ArrayList<>();

   public static void main(String[] args) throws Exception {
      var socket = Bootstrap.virtualMachineManager().attachingConnectors().stream()
         .filter(c -> c.name().equals("com.sun.jdi.SocketAttach")).findFirst().orElseThrow();
      var settings = socket.defaultArguments();
      settings.get("hostname").setValue("127.0.0.1");
      settings.get("port").setValue(args[0]);
      vm = socket.attach(settings);
      try {
         proxy(0, 0);
         bind();
         warm();
         addIn = vm.classesByName("dev.sqlghost.GhostTextAddIn").stream().flatMap(t -> t.instances(0).stream())
            .filter(a -> get(a, "editor") != null && get(a, "widget") != null).findFirst().orElseThrow();
         listen();
         install();
         var wanted = args.length > 1 ? List.of(args).subList(1, args.length) : List.of("flicker", "multiline", "keys", "late", "latency");
         if (wanted.contains("flicker")) flicker();
         if (wanted.contains("multiline")) multiline();
         if (wanted.contains("keys")) keys();
         if (wanted.contains("late")) late();
         if (wanted.contains("latency")) latency();
      } finally {
         proxy(0, 0);
         vm.dispose();
      }
      results.forEach(System.out::println);
      long red = results.stream().filter(r -> r.startsWith("RED")).count();
      System.out.println("RESULT checks=" + results.stream().filter(r -> r.startsWith("RED") || r.startsWith("GREEN")).count() + " red=" + red);
      if (red > 0) System.exit(1);
   }

   // ----- scenarios -----

   private static final String FROM = "SELECT * FROM APPGWX.";
   private static final String WHERE = "SELECT * FROM APPGWX." + TABLE + " r WHERE r.";

   private static void warm() throws Exception {
      for (String sql : List.of(WHERE + "payload_body LIKE 'x';", "SELECT * FROM APPGWX." + TABLE + ";")) execute(sql);
      for (String sql : List.of("SEL", FROM, WHERE, FROM + "rhu")) {
         clear();
         type(sql);
         Thread.sleep(3000);
      }
      clear();
   }

   /** One typing scenario. {@code strict}: a compatible extension or contraction, where nothing may be redone. */
   private static void scenario(String name, String setup, List<String> keys, String target, long gapMs, boolean strict) throws Exception {
      clear();
      type(setup);
      Thread.sleep(3000);
      run(name, keys, target, gapMs, strict);
   }

   private static void run(String name, List<String> keys, String target, long gapMs, boolean strict) throws Exception {
      for (var r : counting) r.enable();
      for (var r : painting) r.enable();
      // One repaint so the state before the first key is on record.
      xdo("key", "shift");
      Thread.sleep(300);
      boolean ghostBefore = lastFrameGhost(events.size()) != null;
      String listBefore = String.valueOf(rows());
      int from = events.size();
      var sessionBefore = sessionCounters();
      long start = System.currentTimeMillis();
      int recall = 0;
      for (String key : keys) {
         press(key);
         Thread.sleep(gapMs);
         if (gapMs >= 300 && offered(target)) recall++;
      }
      Thread.sleep(2500);
      int to = events.size();
      long end = System.currentTimeMillis();
      for (var r : counting) r.disable();
      for (var r : painting) r.disable();

      var window = new ArrayList<>(events.subList(from, to));
      var counts = new LinkedHashMap<String, Integer>();
      HOOKS.keySet().forEach(k -> counts.put(k, 0));
      for (String k : List.of("previewShow", "previewClear", "previewSwap")) counts.put(k, 0);
      int frames = 0, blank = 0, flickers = 0;
      boolean previous = ghostBefore;
      long blankSince = 0, longest = 0;
      String ghost = null;
      var painted = new ArrayList<String>();
      boolean inFrame = false;
      for (var event : window) {
         if (event.kind().equals("frame") || event.kind().equals("end")) continue;
         if (event.kind().equals("ghost")) { painted.add(event.detail()); continue; }
         counts.merge(event.kind(), 1, Integer::sum);
      }
      for (var frame : frames(window)) {
         frames++;
         boolean has = frame.ghost() != null;
         if (!has) blank++;
         if (previous && !has) { flickers++; blankSince = frame.at(); }
         if (has && blankSince != 0) { longest = Math.max(longest, frame.at() - blankSince); blankSince = 0; }
         previous = has;
         ghost = frame.ghost();
      }
      var jdbc = requests(start, end);
      String document = saved();
      System.out.println("SCENARIO " + name + " keys=" + keys.size() + " gapMs=" + gapMs + " ghostBefore=" + ghostBefore
         + " listBefore=" + (listBefore.length() > 90 ? listBefore.substring(0, 90) : listBefore));
      System.out.println("  rendered: frames=" + frames + " blank=" + blank + " ghost->blank=" + flickers + " longestGapMs=" + longest
         + " lastGhost=" + quote(ghost) + " lastList=" + head(rows()));
      System.out.println("  distinctGhosts=" + painted.stream().distinct().map(FlickerProbe::quote).limit(8).toList());
      System.out.println("  counts: " + counts);
      var session = sessionCounters();
      session.replaceAll((k, v) -> v - sessionBefore.getOrDefault(k, 0L));
      System.out.println("  session counters: " + (session.isEmpty() ? "none in this build" : session));
      System.out.println("  jdbc=" + jdbc.size() + " " + jdbc.stream().limit(3).toList());
      if (gapMs >= 300) System.out.println("  recall=" + recall + "/" + keys.size() + " target=" + target);
      System.out.println("  document=" + document.replace("\n", "\\n"));
      System.out.println("TABLE|" + name + "|" + frames + "|" + blank + "|" + flickers + "|" + longest + "|" + counts.get("previewClear")
         + "/" + counts.get("previewShow") + "|" + counts.get("pickerOpen") + "/" + counts.get("pickerClose") + "/" + counts.get("pickerSuspend")
         + "|" + counts.get("generation") + "|" + counts.get("analysis") + "+" + counts.get("semantic") + "|" + counts.get("ranking")
         + "|" + jdbc.size() + "|" + (gapMs >= 300 ? recall + "/" + keys.size() : "-"));
      if (strict) {
         check(name + " precondition: a ghost or a list before typing", ghostBefore || !listBefore.equals("null"), "ghost=" + ghostBefore + " list=" + !listBefore.equals("null"));
         if (ghostBefore) check(name + " no intermediate blank frame", blank == 0, blank + " of " + frames);
         check(name + " no picker open/close/suspend", counts.get("pickerOpen") + counts.get("pickerClose") + counts.get("pickerSuspend") == 0,
            counts.get("pickerOpen") + "/" + counts.get("pickerClose") + "/" + counts.get("pickerSuspend"));
         check(name + " zero full provider generations", counts.get("generation") == 0, counts.get("generation"));
         // #172 owner ruling: a lookup for metadata not yet read is allowed; asking again for an answered one is not.
         // SET CATALOG and KILL QUERY are session housekeeping, reported in jdbc= and tracked as a separate issue.
         var other = jdbc.stream().filter(sql -> !housekeeping(sql) && !sql.matches("(?is)\\s*(select\\b.*|show\\b.*|desc.*)")).toList();
         check(name + " only metadata lookups reach the database", other.isEmpty(), other);
         var repeated = repeated(start, end);
         check(name + " no repeated metadata lookup", repeated.isEmpty(), repeated);
         // offered() judges a one-line completion only; a multiline ghost is covered by the blank-frame check.
         if (gapMs >= 300 && !name.startsWith("multiline")) check(name + " rendering keeps up with every key", recall == keys.size(), recall + " of " + keys.size());
      }
   }

   /** The fix's own static counters, where the build has them (reported, never part of a verdict). */
   private static Map<String, Long> sessionCounters() {
      var result = new LinkedHashMap<String, Long>();
      for (var type : vm.classesByName("dev.sqlghost.CompletionSession"))
         for (String name : List.of("ANALYSES", "GENERATIONS", "INCREMENTAL", "REUSED")) {
            var field = type.fieldByName(name);
            if (field != null && type.getValue(field) instanceof ObjectReference counter
                  && get(counter, "value") instanceof com.sun.jdi.LongValue value) result.put(name, value.value());
         }
      return result;
   }

   private static List<String> chars(String text) {
      return text.chars().mapToObj(c -> String.valueOf((char) c)).toList();
   }

   private static List<String> times(String key, int n) {
      return java.util.Collections.nCopies(n, "key:" + key);
   }

   private static void flicker() throws Exception {
      scenario("select-consume", "SEL", chars("EC"), "SELECT", 350, true);
      run("select-last-char", chars("T"), "SELECT", 350, false);
      scenario("long-name", FROM + "QX_W", chars("VU_ZY_TSR_CRED_R"), TABLE, 350, true);
      run("backspace", times("BackSpace", 6), TABLE, 350, true);
      run("mismatch", chars("zz"), TABLE, 350, false);
      run("mismatch-backspace", times("BackSpace", 2), TABLE, 350, false);
      // The same without anything between typing and Backspace (each run() above ends by saving the script).
      var undo = new ArrayList<>(chars("VU_ZY"));
      undo.addAll(times("BackSpace", 5));
      scenario("type-then-backspace", FROM + "QX_W", undo, TABLE, 350, true);
      scenario("rapid", FROM + "QX_W", chars("VU_ZY_TSR_CRED_R"), TABLE, 40, true);
      scenario("alias-column", WHERE + "pay", chars("load_b"), "payload_body", 350, true);
      scenario("quoted-column", WHERE + "`pay", chars("load_b"), "payload_body", 350, true);
      // Its type labels are not cached yet: with 1.5 s metadata, rendering may not wait for them.
      proxy(1500, 0);
      scenario("internal-fragment", FROM + "rhu", chars("b_rep"), TABLE, 350, true);
      proxy(0, 0);
      proxy(1500, 0);
      scenario("slow-jdbc-warm", FROM + "QX_W", chars("VU_ZY_TSR_CRED_R"), TABLE, 350, true);
      proxy(0, 1);
      scenario("disconnected-warm", WHERE + "pay", chars("load_b"), "payload_body", 350, true);
      proxy(0, 0);
   }

   /** A statement executed three times over three lines, then its first line and the start of its second typed again. */
   private static void multiline() throws Exception {
      String first = "SELECT * FROM APPGWX." + TABLE + " r";
      for (int i = 0; i < 3; i++) {
         clear();
         lines(first, "WHERE r.report_id = 1", "AND r.payload_status = 'a';");
         xdo("key", "Escape", "ctrl+a", "ctrl+Return");
         Thread.sleep(2500);
      }
      clear();
      lines(first, "WH");
      Thread.sleep(3000);
      run("multiline-ghost", chars("ERE"), "WHERE", 350, true);
      boolean multi = events.stream().anyMatch(e -> e.kind().equals("ghost") && e.detail().contains("r.payload_status"));
      check("multiline-ghost precondition: a ghost of several lines was painted", multi, multi);
   }

   private static void lines(String... lines) throws Exception {
      for (int i = 0; i < lines.length; i++) {
         if (i > 0) xdo("key", "Escape", "Return");
         type(lines[i]);
         Thread.sleep(300);
      }
   }

   /** Tab, Right, Enter, Escape, selection and Undo after a typed extension: correctness, expected GREEN on any build. */
   private static void keys() throws Exception {
      for (var r : painting) r.enable();
      for (String key : List.of("Tab", "Right", "Escape", "Return", "Down-Return")) {
         clear();
         type(FROM + "QX_W");
         Thread.sleep(2500);
         type("VU");
         Thread.sleep(2000);
         xdo("key", "shift");
         Thread.sleep(300);
         String ghost = lastFrameGhost(events.size());
         var rows = rows();
         String typed = saved();
         for (String part : key.split("-")) { xdo("key", part); Thread.sleep(300); }
         Thread.sleep(800);
         String after = saved();
         xdo("key", "ctrl+z");
         Thread.sleep(500);
         String undone = saved();
         System.out.println("KEY " + key + " ghost=" + quote(ghost) + " list=" + head(rows) + " typed=" + typed + " after=" + after.replace("\n", "\\n")
            + " undo=" + undone.replace("\n", "\\n"));
         switch (key) {
            case "Tab" -> {
               check("Tab inserts exactly the painted ghost", ghost != null && after.equalsIgnoreCase(typed + ghost), after);
               check("Undo after Tab restores the typed text", undone.equalsIgnoreCase(typed), undone);
            }
            case "Right" -> check("Right accepts a leading part of the ghost", ghost != null && after.length() > typed.length()
               && (typed + ghost).toLowerCase(Locale.ROOT).startsWith(after.toLowerCase(Locale.ROOT)), after);
            case "Escape" -> check("Escape inserts nothing", after.equalsIgnoreCase(typed), after);
            default -> {
               int index = key.startsWith("Down") ? 1 : 0;
               if (rows == null || rows.size() <= index) { check(key + " precondition: list", false, rows); continue; }
               String name = rows.get(index).split("  ·  ")[0];
               // A list label shows a multiline insertion on one line.
               check(key + " inserts the selected row",
                  after.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT).endsWith(name.toLowerCase(Locale.ROOT)), after + " row=" + name);
            }
         }
      }
      // #173: accepting inside a quoted name leaves exactly one properly closed name.
      for (boolean closed : new boolean[] {false, true}) {
         clear();
         type(WHERE + "`pay");
         if (closed) { type("`"); xdo("key", "Left"); }
         Thread.sleep(2500);
         type("loa");
         Thread.sleep(2000);
         var rows = rows();
         String typed = saved();
         xdo("key", rows == null ? "Tab" : "Return");
         Thread.sleep(800);
         String after = saved();
         System.out.println("KEY quoted closed=" + closed + " list=" + head(rows) + " typed=" + typed + " after=" + after);
         check("accept inside a " + (closed ? "closed" : "open") + " backtick name", after.toLowerCase(Locale.ROOT).endsWith("r.`payload_body`")
            && after.chars().filter(c -> c == '`').count() == 2, after);
      }
      for (var r : painting) r.disable();
   }

   /** Metadata answering after the caret moved on must not show in the newer revision. */
   private static void late() throws Exception {
      for (var r : painting) r.enable();
      proxy(4000, 0);
      clear();
      type("SELECT * FROM APPGWX.QX_WVU_ZY_TSR_LOAN_13 r WHERE r.");
      Thread.sleep(600);
      clear();
      type("SEL");
      Thread.sleep(6000);
      xdo("key", "shift");
      Thread.sleep(300);
      String ghost = lastFrameGhost(events.size());
      var rows = rows();
      System.out.println("LATE ghost=" + quote(ghost) + " list=" + head(rows) + " document=" + saved());
      check("late metadata does not overwrite a newer revision",
         "ECT".equalsIgnoreCase(String.valueOf(ghost)) && (rows == null || rows.stream().noneMatch(r -> r.contains("payload_body"))),
         quote(ghost) + " " + head(rows));
      proxy(0, 0);
      for (var r : painting) r.disable();
   }

   /** Key sent to the first editor paint with a ghost that completes the target; only the paint hooks are enabled. */
   private static void latency() throws Exception {
      record Path_(String setup, String keys, String target, String typed) {}
      var cases = List.of(new Path_("SEL", "EC", "SELECT", "SEL"),
         new Path_(FROM + "QX_W", "VU_ZY_TSR_CRED_R", TABLE, "QX_W"),
         new Path_(WHERE + "pay", "load_b", "payload_body", "pay"));
      var samples = new ArrayList<Long>();
      int keys = 0;
      for (int round = 0; round < Integer.getInteger("sqlghost.rounds", 5); round++)
         for (var c : cases) {
            clear();
            type(c.setup());
            Thread.sleep(2500);
            for (var r : painting) r.enable();
            String typed = c.typed();
            for (char key : c.keys().toCharArray()) {
               typed += key;
               String rest = c.target().substring(typed.length()).toLowerCase(Locale.ROOT);
               int from = events.size();
               long start = System.nanoTime();
               press(String.valueOf(key));
               keys++;
               long found = -1;
               while (found < 0 && System.nanoTime() - start < TimeUnit.MILLISECONDS.toNanos(1500)) {
                  for (int i = from; i < events.size() && found < 0; i++) {
                     var e = events.get(i);
                     if (e.kind().equals("ghost") && !rest.isEmpty() && e.detail().toLowerCase(Locale.ROOT).startsWith(rest))
                        found = (e.at() * 1_000_000 - start) / 1_000_000;
                  }
                  Thread.sleep(2);
               }
               if (found >= 0) samples.add(found);
               Thread.sleep(250);
            }
            for (var r : painting) r.disable();
         }
      var sorted = samples.stream().sorted().toList();
      System.out.println("LATENCY useful-ghost-paint ms (includes starting xdotool): keys=" + keys + " painted=" + sorted.size()
         + " P50=" + percentile(sorted, 50) + " P95=" + percentile(sorted, 95) + " P99=" + percentile(sorted, 99)
         + " max=" + percentile(sorted, 100));
   }

   private static long percentile(List<Long> sorted, int p) {
      return sorted.isEmpty() ? -1 : sorted.get(Math.max(0, (int) Math.ceil(p / 100.0 * sorted.size()) - 1));
   }

   private static void check(String name, boolean ok, Object detail) {
      results.add((ok ? "GREEN " : "RED ") + name + " [" + detail + "]");
   }

   // ----- observation -----

   private record Frame(long at, String ghost) {}

   /** Editor paints; the ghost of a frame is what SQL Ghost drew in it (several lines are joined). */
   private static List<Frame> frames(List<Event> window) {
      var result = new ArrayList<Frame>();
      for (var e : window) {
         if (e.kind().equals("frame")) result.add(new Frame(e.at(), null));
         else if (e.kind().equals("ghost") && !result.isEmpty()) {
            var last = result.get(result.size() - 1);
            result.set(result.size() - 1, new Frame(last.at(), last.ghost() == null ? e.detail() : last.ghost() + "\n" + e.detail()));
         }
      }
      return result;
   }

   private static String lastFrameGhost(int to) {
      var frames = frames(new ArrayList<>(events.subList(Math.max(0, to - 200), to)));
      return frames.isEmpty() ? null : frames.get(frames.size() - 1).ghost();
   }

   private static boolean offered(String target) {
      var rows = rows();
      if (rows != null && rows.stream().anyMatch(r -> r.toLowerCase(Locale.ROOT).contains(target.toLowerCase(Locale.ROOT)))) return true;
      String ghost = lastFrameGhost(events.size());
      return ghost != null && !ghost.isEmpty() && target.toLowerCase(Locale.ROOT).endsWith(ghost.toLowerCase(Locale.ROOT));
   }

   private static void install() {
      var requests = vm.eventRequestManager();
      for (var entry : HOOKS.entrySet()) {
         String spec = System.getProperty("sqlghost.hook." + entry.getKey(), entry.getValue());
         int found = 0;
         for (String one : spec.split(",")) {
            String type = one.substring(0, one.indexOf('#')), method = one.substring(one.indexOf('#') + 1);
            found += hook(type, method, entry.getKey(), counting);
         }
         System.out.println("HOOK " + entry.getKey() + " = " + spec + (found == 0 ? "  MISSING" : ""));
      }
      var widget = (ObjectReference) get(addIn, "widget");
      int paints = hook("org.eclipse.swt.custom.StyledText", "handlePaint", "frame", painting);
      for (var r : painting) r.disable();
      int draws = hook("org.eclipse.swt.graphics.GC", "drawText", "draw", painting) + hook("org.eclipse.swt.graphics.GC", "drawString", "draw", painting);
      if (paints == 0 || draws == 0) throw new AssertionError("no paint hooks: " + paints + "/" + draws);
      // Only the SQL editor's widget counts as a frame.
      var first = (com.sun.jdi.request.BreakpointRequest) painting.get(0);
      requests.deleteEventRequest(first);
      var frame = requests.createBreakpointRequest(first.location());
      frame.addInstanceFilter(widget);
      frame.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
      frame.putProperty("kind", "frame");
      painting.set(0, frame);
      var preview = addIn.referenceType().fieldByName("preview");
      if (preview != null) {
         var watch = requests.createModificationWatchpointRequest(preview);
         watch.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
         counting.add(watch);
      } else System.out.println("HOOK previewShow/previewClear = GhostTextAddIn.preview  MISSING");
   }

   private static int hook(String typeName, String method, String kind, List<EventRequest> into) {
      int found = 0;
      for (ReferenceType type : vm.classesByName(typeName)) {
         var methods = type.methodsByName(method);
         // A method the class only inherits (PopupDialog.open) is hooked where it is declared, for instances of this type.
         boolean inherited = methods.stream().noneMatch(m -> m.declaringType().equals(type));
         for (var m : methods) {
            if (m.location() == null || m.isBridge() || !inherited && !m.declaringType().equals(type)) continue;
            var request = vm.eventRequestManager().createBreakpointRequest(m.location());
            request.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
            request.putProperty("kind", kind);
            if (inherited) request.putProperty("only", typeName);
            into.add(request);
            found++;
         }
      }
      return found;
   }

   private static void listen() {
      var listener = new Thread(() -> {
         try {
            while (true) {
               var set = vm.eventQueue().remove();
               for (var event : set) {
                  long now = System.nanoTime() / 1_000_000;
                  if (event instanceof ModificationWatchpointEvent change) {
                     boolean was = change.valueCurrent() != null, is = change.valueToBe() != null;
                     if (was || is) events.add(new Event(now, was && is ? "previewSwap" : is ? "previewShow" : "previewClear", ""));
                  } else if (event instanceof BreakpointEvent hit) {
                     String kind = (String) hit.request().getProperty("kind");
                     String only = (String) hit.request().getProperty("only");
                     if (only != null && !hit.thread().frame(0).thisObject().referenceType().name().equals(only)) continue;
                     if (kind.equals("draw")) {
                        if (hit.thread().frameCount() < 2) continue;
                        String caller = hit.thread().frame(1).location().declaringType().name();
                        if (!caller.startsWith("dev.sqlghost.") || caller.contains("Picker") || caller.contains("Popup")) continue;
                        var text = hit.thread().frame(0).getArgumentValues().get(0);
                        events.add(new Event(now, "ghost", ((StringReference) text).value()));
                     } else events.add(new Event(now, kind, ""));
                  }
               }
               set.resume();
            }
         } catch (com.sun.jdi.VMDisconnectedException | InterruptedException e) {
            // detached
         } catch (Exception e) {
            System.out.println("listener failed: " + e);
         }
      });
      listener.setDaemon(true);
      listener.start();
   }

   private static List<String> requests(long from, long to) throws Exception {
      var result = new ArrayList<String>();
      if (!Files.exists(PROXY_LOG)) throw new AssertionError("no proxy log: JDBC cannot be counted");
      var line = java.util.regex.Pattern.compile("\"ts\": ([0-9.]+).*\"sql\": \"((?:[^\"\\\\]|\\\\.)*)\"");
      for (String row : Files.readAllLines(PROXY_LOG)) {
         var m = line.matcher(row);
         if (!m.find()) continue;
         long at = (long) (Double.parseDouble(m.group(1)) * 1000);
         // The probe's own Ctrl+S sends nothing; everything in the window is the editor's.
         if (at >= from && at <= to) result.add(m.group(2).replaceAll("/\\*.*?\\*/ ?", ""));
      }
      return result;
   }

   private static boolean housekeeping(String sql) {
      return sql.startsWith("SET CATALOG") || sql.startsWith("KILL QUERY");
   }

   /** Lookups in the window whose full text the server had already answered since the proxy started. */
   private static List<String> repeated(long from, long to) throws Exception {
      var line = java.util.regex.Pattern.compile("\"ts\": ([0-9.]+).*\"sql\": \"((?:[^\"\\\\]|\\\\.)*)\", \"digest\": \"(\\w+)\".*\"outcome\": \"(\\w+)\"");
      var answered = new java.util.HashSet<String>();
      var result = new ArrayList<String>();
      boolean any = false;
      for (String row : Files.readAllLines(PROXY_LOG)) {
         var m = line.matcher(row);
         if (!m.find()) continue;
         any = true;
         long at = (long) (Double.parseDouble(m.group(1)) * 1000);
         String sql = m.group(2).replaceAll("/\\*.*?\\*/ ?", "");
         if (housekeeping(sql)) continue;
         if (at >= from && at <= to && answered.contains(m.group(3))) result.add(sql);
         if (m.group(4).equals("ok")) answered.add(m.group(3));
      }
      if (!any) throw new AssertionError("the proxy log has no digests: repeats cannot be detected");
      return result;
   }

   private static void proxy(int delayMs, int failRate) throws Exception {
      Files.writeString(PROXY_CONFIG, "{\"meta_delay_ms\": " + delayMs + ", \"fail_rate\": " + failRate + "}");
      Thread.sleep(300);
   }

   /** The open list's rows, or null; read from the add-in's heap without invoking. */
   private static List<String> rows() {
      if (addIn == null) return null;
      var picker = (ObjectReference) get(addIn, "picker");
      var visible = picker == null ? null : (ObjectReference) get(picker, "visible");
      if (visible == null) return null;
      var labels = values(visible).stream().map(ObjectReference.class::cast)
         .map(c -> ((StringReference) get(c, "label")).value()).toList();
      return labels.isEmpty() ? null : labels;
   }

   private static List<Value> values(ObjectReference list) {
      var type = list.referenceType();
      if (type.fieldByName("elementData") != null)
         return ((ArrayReference) get(list, "elementData")).getValues().subList(0, ((com.sun.jdi.IntegerValue) get(list, "size")).value());
      if (type.fieldByName("elements") != null) return ((ArrayReference) get(list, "elements")).getValues();
      if (type.fieldByName("e0") != null) {
         var result = new ArrayList<Value>();
         result.add(get(list, "e0"));
         Value e1 = get(list, "e1");
         if (e1 != null && !(e1 instanceof ObjectReference o && o.referenceType().name().equals("java.lang.Object"))) result.add(e1);
         return result;
      }
      if (type.fieldByName("a") != null) return ((ArrayReference) get(list, "a")).getValues();
      if (type.fieldByName("element") != null) return List.of(get(list, "element"));
      throw new IllegalStateException("unsupported list " + type.name());
   }

   private static Value get(ObjectReference instance, String field) {
      var f = instance.referenceType().fieldByName(field);
      return f == null ? null : instance.getValue(f);
   }

   private static String head(List<String> rows) {
      return rows == null ? "none" : rows.size() + " " + rows.stream().limit(3).toList();
   }

   private static String quote(String text) {
      return text == null ? "none" : "'" + text.replace("\n", "\\n") + "'";
   }

   // ----- editor driving -----

   /** The editor is bound by the caller (qa/isolated/flicker.sh); this proves the connection goes through the proxy. */
   private static void bind() throws Exception {
      if (!title().contains("<Isolated-StarRocks>")) throw new AssertionError("editor not bound: " + title());
      execute("SELECT 2");
      if (!title().contains("<Isolated-StarRocks>") || requests(0, Long.MAX_VALUE).isEmpty()) throw new AssertionError("no connection: " + title());
      System.out.println("bound: " + title());
   }

   private static String title() {
      try {
         return new String(new ProcessBuilder("xdotool", "getactivewindow", "getwindowname").start().getInputStream().readAllBytes()).strip();
      } catch (java.io.IOException e) {
         return "";
      }
   }

   private static void execute(String sql) throws Exception {
      clear();
      type(sql);
      xdo("key", "Escape", "ctrl+Return");
      Thread.sleep(2500);
      clear();
   }

   private static void clear() throws Exception {
      xdo("key", "Escape");
      Thread.sleep(300);
      xdo("key", "Escape", "ctrl+a", "BackSpace");
      Thread.sleep(500);
   }

   private static void type(String text) throws Exception {
      xdo("type", "--delay", "35", "--", text);
   }

   private static void press(String key) throws Exception {
      if (key.startsWith("key:")) xdo("key", key.substring(4));
      else xdo("type", "--delay", "0", "--", key);
   }

   private static String saved() throws Exception {
      xdo("key", "ctrl+s");
      Thread.sleep(700);
      return Files.readString(SCRIPT).strip();
   }

   private static void xdo(String... args) throws Exception {
      var command = new ArrayList<>(List.of("xdotool"));
      command.addAll(List.of(args));
      if (new ProcessBuilder(command).inheritIO().start().waitFor() != 0) throw new IllegalStateException("xdotool " + command);
   }
}
