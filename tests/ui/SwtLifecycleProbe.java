import com.sun.jdi.ArrayReference;
import com.sun.jdi.Bootstrap;
import com.sun.jdi.BooleanValue;
import com.sun.jdi.ClassType;
import com.sun.jdi.IntegerValue;
import com.sun.jdi.ObjectReference;
import com.sun.jdi.Value;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.event.BreakpointEvent;
import com.sun.jdi.request.EventRequest;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

public final class SwtLifecycleProbe {
   private static final long WAIT_NANOS = TimeUnit.SECONDS.toNanos(8);

   public static void main(String[] args) throws Exception {
      var socket = Bootstrap.virtualMachineManager().attachingConnectors().stream()
         .filter(connector -> connector.name().equals("com.sun.jdi.SocketAttach")).findFirst().orElseThrow();
      var settings = socket.defaultArguments();
      settings.get("hostname").setValue("127.0.0.1");
      settings.get("port").setValue(args[0]);
      settings.get("timeout").setValue("5000");
      VirtualMachine vm = socket.attach(settings);
      try {
         if (args[1].equals("history")) {
            var capture = type(vm, "dev.sqlghost.HistoryCapture");
            var history = (ObjectReference) capture.getValue(capture.fieldByName("HISTORY"));
            System.out.println(get(history, "revision"));
            return;
         }
         if (args[1].equals("closed")) {
            auditClosedEditors(vm);
            return;
         }
         var addIn = await(() -> vm.classesByName("dev.sqlghost.GhostTextAddIn").stream()
            .flatMap(type -> type.instances(0).stream())
            .filter(value -> get(value, "editor") != null && get(value, "widget") != null).findFirst().orElse(null));
         if (addIn == null) throw new IllegalStateException("Open a writable SQL editor before running this probe");
         switch (args[1]) {
            case "script-position" -> scriptPosition(addIn);
            case "where-newline" -> whereNewline(addIn);
            case "from-newline" -> fromNewline(addIn);
            case "logical-boundary" -> logicalBoundary(addIn);
            case "long-literal" -> longLiteral(addIn, args.length > 2 ? Integer.parseInt(args[2]) : 5000,
               args.length > 3 ? args[3] : "string");
            case "long-literal-edit" -> longLiteralEdit(addIn);
            case "long-literal-closed" -> longLiteralClosed(addIn);
            case "long-dollar-edit" -> longDollarEdit(addIn);
            case "long-dollar-closed" -> longDollarClosed(addIn);
            case "clause-quality" -> clauseQuality(addIn);
            case "alias-learning" -> aliasLearning(addIn);
            case "execution-alias-learning" -> executionAliasLearning(addIn);
            case "native-auto-popup" -> nativeAutoPopup(addIn);
            case "explicit-compact" -> explicitCompact(addIn, false, false);
            case "explicit-samples" -> explicitCompact(addIn, true, false);
            case "explicit-list-focus" -> explicitCompact(addIn, false, true);
            case "long-script" -> longScript(addIn, Integer.parseInt(args[2]));
            case "cancel" -> cancellation(vm, addIn);
            case "listeners" -> closeEditor(vm, addIn);
            case "metadata-delay" -> measureMetadataDelay(vm, addIn, args.length > 2 && args[2].equals("long-document"));
            case "latency" -> measureLatency(addIn, args[2], Integer.parseInt(args[3]));
            case "popup-details" -> popupDetails(addIn, args[2]);
            case "popup-columns" -> popupColumns(addIn, args[2], args[3]);
            case "column-card-async" -> columnCardAsync(vm, addIn, args[2]);
            case "accept-column" -> acceptColumn(addIn, args[2]);
            case "preview" -> {
               var preview = await(() -> (ObjectReference) get(addIn, "preview"));
               if (preview == null) throw new AssertionError("Ghost Text was not offered");
               var choice = (ObjectReference) get(preview, "choice");
               System.out.println(((com.sun.jdi.StringReference) get(choice, "suffix")).value());
            }
            case "dismissed" -> {
               if (await(() -> get(addIn, "preview") == null ? Boolean.TRUE : null) == null)
                  throw new AssertionError("Ghost Text did not clear");
               System.out.println("Ghost Text dismissed");
            }
            default -> throw new IllegalArgumentException("Expected cancel or listeners");
         }
      } finally {
         vm.dispose();
      }
   }

   /** Real keyboard replay in a disposable SQLite SQL Script with Album metadata warmed. */
   private static void scriptPosition(ObjectReference addIn) throws Exception {
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      xdo("type", "--delay", "65", "SELECT * FROM Artist ar");
      xdo("key", "Return", "Return");
      xdo("type", "--delay", "100", "S");
      expectSuffix(addIn, "ELECT");
      xdo("type", "--delay", "100", "EL");
      expectSuffix(addIn, "ECT");
      xdo("key", "Tab");
      expectSuffix(addIn, " * FROM ");
      xdo("key", "Tab");
      xdo("type", "--delay", "100", "Al");
      expectSuffix(addIn, "bum");
      System.out.println("Real SQL Script events delivered second-statement SELECT and Album previews");
   }

   private static void logicalBoundary(ObjectReference addIn) throws Exception {
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      String prefix = "SELECT * FROM Artist ar\n \t\u00a0\u200b\ufeff\u2060\n";
      pasteText(addIn, prefix);
      xdo("type", "--delay", "100", "SEL");
      expectSuffix(addIn, "ECT");
      System.out.println("SQL Script preview followed a mixed invisible-character blank line");
   }

   private static void longLiteral(ObjectReference addIn, int size, String kind) throws Exception {
      String opener = switch (kind) {
         case "string" -> "SELECT '";
         case "string-escape" -> "SELECT 'foo''bar";
         case "identifier-escape" -> "SELECT \"foo\"\"bar";
         case "quoted" -> "SELECT \"";
         case "backtick" -> "SELECT `";
         case "comment" -> "SELECT /*";
         case "dollar" -> "SELECT $tag$";
         case "dollar-empty" -> "SELECT $$";
         case "dollar-case" -> "SELECT $Tag$ $tag$";
         default -> throw new IllegalArgumentException(kind);
      };
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      pasteText(addIn, opener + "x".repeat(size) + "\n\n");
      xdo("type", "--delay", "100", "SEL");
      Thread.sleep(1000);
      if (!suffix(addIn).isEmpty()) throw new AssertionError("Prediction leaked into a cropped " + kind + ": " + suffix(addIn));
      System.out.println("No preview inside cropped " + kind + " (" + size + " characters)");
   }

   private static void longScript(ObjectReference addIn, int statements) throws Exception {
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      pasteText(addIn, "SELECT * FROM Artist ar\n\n".repeat(statements));
      xdo("type", "--delay", "100", "SEL");
      expectSuffix(addIn, "ECT");
      System.out.println("Prediction remained available after " + statements + " previous statements");
   }

   private static void longLiteralClosed(ObjectReference addIn) throws Exception {
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      pasteText(addIn, "SELECT '" + "x".repeat(5000) + "'\n\n");
      xdo("type", "--delay", "100", "SEL");
      expectSuffix(addIn, "ECT");
      System.out.println("Closed cropped string permits prediction after a real blank boundary");
   }

   private static void longDollarEdit(ObjectReference addIn) throws Exception {
      longLiteral(addIn, 5000, "dollar");
      xdo("key", "Escape", "Escape", "ctrl+Home", "Right", "Right", "Right", "Right", "Right", "Right", "Right", "Delete");
      xdo("key", "ctrl+End");
      expectSuffix(addIn, "ECT");
      xdo("key", "Escape", "Escape", "ctrl+z", "ctrl+End");
      Thread.sleep(600);
      if (!suffix(addIn).isEmpty()) throw new AssertionError("Undo left a preview inside a dollar string");
      xdo("key", "ctrl+shift+z", "ctrl+End");
      expectSuffix(addIn, "ECT");
      System.out.println("Dollar tag edit, undo and redo updated prediction state");
   }

   private static void longDollarClosed(ObjectReference addIn) throws Exception {
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      pasteText(addIn, "SELECT $tag$" + "x".repeat(5000) + "$tag$\n\n");
      xdo("type", "--delay", "100", "SEL");
      expectSuffix(addIn, "ECT");
      System.out.println("Closed cropped dollar string permits prediction after a blank boundary");
   }

   private static void clauseQuality(ObjectReference addIn) throws Exception {
      for (var item : java.util.Map.of("SELECT x FROM t GROU", "P BY", "SELECT x FROM t ORDE", "R BY",
            "SELECT x FROM t WHER", "E").entrySet()) {
         xdo("key", "Escape", "Escape");
         xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
         xdo("type", "--delay", "30", item.getKey());
         expectSuffix(addIn, item.getValue());
      }
      System.out.println("Real editor delivered clause completions");
   }

   private static void aliasLearning(ObjectReference addIn) throws Exception {
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      xdo("type", "--delay", "50", "SELECT * FROM Album ");
      xdo("key", "Escape");
      xdo("key", "ctrl+alt+g");
      var alias = await(() -> {
         var picker = (ObjectReference)get(addIn, "picker");
         if (picker == null) return null;
         var visible = (ObjectReference)get(picker, "visible");
         if (visible == null) return null;
         var storage = visible.referenceType().fieldByName("elementData");
         if (storage == null) storage = visible.referenceType().fieldByName("elements");
         if (storage == null) return null;
         var items = (ArrayReference)visible.getValue(storage);
         var sizeField = visible.referenceType().fieldByName("size");
         int size = sizeField == null ? items.length() : ((IntegerValue)visible.getValue(sizeField)).value();
         for (int i = 0; i < size; i++) {
            var item = (ObjectReference)items.getValue(i);
            var label = ((com.sun.jdi.StringReference)get(item, "label")).value();
            if (label.endsWith("  ·  Alias")) return i + ":" + label.substring(0, label.indexOf("  ·  Alias"));
         }
         return null;
      });
      if (alias == null) throw new AssertionError("Alias suggestion did not appear");
      int split = alias.indexOf(':');
      int row = Integer.parseInt(alias.substring(0, split));
      alias = alias.substring(split + 1);
      for (int i = 0; i < row; i++) xdo("key", "Down");
      xdo("key", "Return");
      if (await(() -> get(addIn, "picker") == null ? Boolean.TRUE : null) == null)
         throw new AssertionError("Alias selection did not close");
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      xdo("type", "--delay", "50", "SELECT * FROM Album ");
      expectSuffix(addIn, alias);
      System.out.println("Accepted alias became a subsequent suggestion: " + alias);
   }

   private static void executionAliasLearning(ObjectReference addIn) throws Exception {
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      xdo("type", "--delay", "35", "SELECT * FROM Album al");
      xdo("key", "Escape", "ctrl+Return");
      Thread.sleep(1200);
      xdo("mousemove", "400", "145", "click", "1");
      xdo("key", "ctrl+Return");
      Thread.sleep(1200);
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      xdo("type", "--delay", "35", "SELECT * FROM Album ");
      expectSuffix(addIn, "al");
      System.out.println("Two executed queries taught a scoped alias in the editor");
   }

   private static void nativeAutoPopup(ObjectReference addIn) throws Exception {
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      xdo("type", "--delay", "50", "SELECT * FROM Album a WHERE a");
      xdo("key", "period");
      if (await(() -> ((BooleanValue)get(addIn, "nativeAssistActive")).value() ? Boolean.TRUE : null) == null)
         throw new AssertionError("Native completion did not open");
      Thread.sleep(500);
      if (get(addIn, "picker") != null) throw new AssertionError("Plugin opened a second automatic popup");
      if (System.getenv("SQL_GHOST_SCREENSHOT_DIR") != null)
         new ProcessBuilder("import", "-window", "root", System.getenv("SQL_GHOST_SCREENSHOT_DIR") + "/native-auto.png").start().waitFor();
      xdo("key", "Escape");
      if (await(() -> !((BooleanValue)get(addIn, "nativeAssistActive")).value() ? Boolean.TRUE : null) == null)
         throw new AssertionError("Native completion did not close");
      System.out.println("Native automatic completion opened without a second plugin popup");
   }

   private static boolean detailsHidden(ObjectReference addIn) {
      var picker = (ObjectReference)get(addIn, "picker");
      if (picker == null) return false;
      var side = (ObjectReference)get(picker, "side");
      if (side == null) return false;
      var layout = (ObjectReference)get(side, "layoutData");
      return layout != null && ((BooleanValue)get(layout, "exclude")).value();
   }

   private static void explicitCompact(ObjectReference addIn, boolean samples, boolean listFocus) throws Exception {
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      xdo("type", "--delay", "50", "SELECT * FROM Album a WHERE a");
      xdo("key", "period", "Escape", "Escape", "ctrl+alt+g");
      if (await(() -> detailsHidden(addIn) ? Boolean.TRUE : null) == null)
         throw new AssertionError("Explicit compact picker did not open");
      if (System.getenv("SQL_GHOST_SCREENSHOT_DIR") != null)
         new ProcessBuilder("import", "-window", "root", System.getenv("SQL_GHOST_SCREENSHOT_DIR") + "/explicit-compact.png").start().waitFor();
      if (listFocus) xdo("mousemove", "600", "252", "click", "1");
      xdo("key", "F2");
      if (await(() -> get(addIn, "picker") != null && !detailsHidden(addIn) ? Boolean.TRUE : null) == null)
         throw new AssertionError("F2 did not show details");
      if (System.getenv("SQL_GHOST_SCREENSHOT_DIR") != null)
         new ProcessBuilder("import", "-window", "root", System.getenv("SQL_GHOST_SCREENSHOT_DIR") + "/explicit-details.png").start().waitFor();
      xdo("key", "F2");
      if (await(() -> detailsHidden(addIn) ? Boolean.TRUE : null) == null)
         throw new AssertionError("F2 did not hide details");
      if (samples) {
         if (await(() -> {
            var picker = (ObjectReference)get(addIn, "picker");
            return picker != null && get(picker, "info") != null ? Boolean.TRUE : null;
         }) == null) throw new AssertionError("Column metadata was not loaded");
         xdo("key", "shift+Tab");
         if (await(() -> get(addIn, "picker") != null && !detailsHidden(addIn) ? Boolean.TRUE : null) == null)
            throw new AssertionError("Shift+Tab did not open the examples panel");
         System.out.println("Shift+Tab opened the examples panel");
         xdo("key", "Escape");
         return;
      }
      int before = documentLength(addIn);
      xdo("key", "Return");
      if (await(() -> documentLength(addIn) > before && get(addIn, "picker") == null ? Boolean.TRUE : null) == null)
         throw new AssertionError("Enter did not accept the selected completion");
      System.out.println("Explicit compact picker supports F2 details and Enter");
   }

   private static void longLiteralEdit(ObjectReference addIn) throws Exception {
      longLiteral(addIn, 5000, "string");
      xdo("key", "Escape", "Escape", "ctrl+Home", "Right", "Right", "Right", "Right", "Right", "Right", "Right", "Delete");
      xdo("key", "ctrl+End", "BackSpace", "BackSpace", "BackSpace");
      xdo("type", "--delay", "100", "SEL");
      expectSuffix(addIn, "ECT");
      xdo("key", "Escape", "Escape", "ctrl+Home", "Right", "Right", "Right", "Right", "Right", "Right", "Right", "apostrophe", "ctrl+End");
      if (await(() -> documentLength(addIn) == 5013 ? Boolean.TRUE : null) == null)
         throw new AssertionError("Opening quote was not restored");
      Thread.sleep(600);
      if (!suffix(addIn).isEmpty()) throw new AssertionError("Quote edit left a stale preview");
      xdo("key", "ctrl+z", "ctrl+End");
      if (await(() -> documentLength(addIn) == 5012 ? Boolean.TRUE : null) == null)
         throw new AssertionError("Undo did not remove the quote");
      expectSuffix(addIn, "ECT");
      xdo("key", "Escape", "Escape", "ctrl+shift+z", "ctrl+End");
      if (await(() -> documentLength(addIn) == 5013 ? Boolean.TRUE : null) == null)
         throw new AssertionError("Redo did not restore the quote");
      Thread.sleep(600);
      if (!suffix(addIn).isEmpty()) throw new AssertionError("Redo left a stale preview inside a quote");
      System.out.println("Edit, undo and redo before the cropped window updated the SQL partition");
   }

   private static void pasteText(ObjectReference addIn, String prefix) throws Exception {
      var clipboard = new ProcessBuilder("python3", "-c",
         "import sys,tkinter; s=sys.stdin.read(); w=tkinter.Tk(); w.withdraw(); w.clipboard_clear(); w.clipboard_append(s); w.update(); w.after(10000,w.destroy); w.mainloop()")
         .inheritIO().redirectInput(ProcessBuilder.Redirect.PIPE).start();
      try {
         try (var input = clipboard.getOutputStream()) { input.write(prefix.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
         Thread.sleep(500);
         if (!clipboard.isAlive()) throw new IllegalStateException("Tk clipboard fixture did not start");
         xdo("key", "ctrl+v");
         if (await(() -> documentLength(addIn) == prefix.length() ? Boolean.TRUE : null) == null)
            throw new AssertionError("Clipboard paste did not produce the expected document length; got " + documentLength(addIn));
      } finally {
         clipboard.destroy();
      }
   }

   // JDI reads the disposable editor's JFace gap store without invoking methods on its UI thread.
   private static int documentLength(ObjectReference addIn) {
      var widget = (ObjectReference) get(addIn, "widget");
      var adapter = (ObjectReference) get(widget, "content");
      var projection = (ObjectReference) get(adapter, "fDocument");
      var masterField = projection.referenceType().fieldByName("fMasterDocument");
      var master = masterField == null ? projection : (ObjectReference) projection.getValue(masterField);
      if (master == null) return -1;
      var wrapper = (ObjectReference) get(master, "fStore");
      if (wrapper == null) return -1;
      var storeField = wrapper.referenceType().fieldByName("fTextStore");
      var store = storeField == null ? wrapper : (ObjectReference) wrapper.getValue(storeField);
      if (store == null || store.referenceType().fieldByName("fContent") == null) return -1;
      var chars = (ArrayReference) get(store, "fContent");
      int start = ((IntegerValue) get(store, "fGapStart")).value();
      int end = ((IntegerValue) get(store, "fGapEnd")).value();
      return chars.length() - (end - start);
   }

   private static void fromNewline(ObjectReference addIn) throws Exception {
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      xdo("type", "--delay", "65", "SELECT * FROM");
      xdo("key", "Escape", "Return");
      if (await(() -> documentLength(addIn) == "SELECT * FROM\n".length() ? Boolean.TRUE : null) == null)
         throw new AssertionError("Expected a single newline after FROM");
      Thread.sleep(800);
      if (!suffix(addIn).isEmpty()) throw new AssertionError("Unjustified table preview with multiple tables: " + suffix(addIn));
      xdo("type", "--delay", "100", "Al");
      expectSuffix(addIn, "bum");
      System.out.println("FROM newline avoided a guess and completed a verified table prefix");
   }

   private static void whereNewline(ObjectReference addIn) throws Exception {
      xdo("key", "Escape", "Escape");
      xdo("mousemove", "375", "145", "click", "1", "key", "ctrl+a");
      xdo("type", "--delay", "65", "SELECT * FROM Album a WHERE");
      xdo("key", "Escape");
      xdo("key", "Return");
      expectSuffix(addIn, "a.");
      System.out.println("Real SQL Script event delivered a visible-alias preview on the next line");
   }

   private static void expectSuffix(ObjectReference addIn, String expected) throws Exception {
      if (await(() -> suffix(addIn).equals(expected) ? Boolean.TRUE : null) == null)
         throw new AssertionError("Expected Ghost Text suffix " + expected + ", got " + suffix(addIn));
   }

   private static void popupDetails(ObjectReference addIn, String expected) throws Exception {
      var rows = await(() -> {
         var picker = (ObjectReference) get(addIn, "picker");
         if (picker == null || get(picker, "details") == null) return null;
         var details = (ObjectReference) get(picker, "details");
         var items = (ArrayReference) get(details, "items");
         if (items == null) return null;
         var lines = items.getValues().stream().filter(ObjectReference.class::isInstance)
            .map(ObjectReference.class::cast).map(item -> (ArrayReference) get(item, "strings"))
            .filter(java.util.Objects::nonNull)
            .map(cells -> cells.getValues().stream().filter(com.sun.jdi.StringReference.class::isInstance)
               .map(com.sun.jdi.StringReference.class::cast).map(com.sun.jdi.StringReference::value)
               .collect(java.util.stream.Collectors.joining(": ")))
            .toList();
         return lines.stream().anyMatch(line -> line.contains(expected)) ? lines : null;
      });
      if (rows == null) throw new AssertionError("Popup details did not contain " + expected);
      rows.forEach(System.out::println);
   }

   private static void popupColumns(ObjectReference addIn, String expected, String forbidden) throws Exception {
      popupDetails(addIn, expected);
      var picker = (ObjectReference) get(addIn, "picker");
      var visible = (ObjectReference) get(picker, "visible");
      var storage = (ArrayReference) get(visible, "elementData");
      int size = ((IntegerValue) get(visible, "size")).value();
      var labels = storage.getValues(0, size).stream().map(ObjectReference.class::cast)
         .map(choice -> ((com.sun.jdi.StringReference) get(choice, "label")).value()).toList();
      if (labels.stream().noneMatch(label -> label.contains(expected))
            || labels.stream().anyMatch(label -> label.contains(forbidden)))
         throw new AssertionError("Unexpected visible column choices: " + labels);
      System.out.println("Visible choices: " + labels);
   }

   private static void columnCardAsync(VirtualMachine vm, ObjectReference addIn, String expected) throws Exception {
      var breakpoint = vm.eventRequestManager().createBreakpointRequest(
         type(vm, "dev.sqlghost.ColumnInspector").methodsByName("read").getFirst().location());
      breakpoint.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
      breakpoint.enable();
      xdo("key", "ctrl+alt+g");
      var events = vm.eventQueue().remove(8_000);
      try {
         if (events == null || events.stream().noneMatch(BreakpointEvent.class::isInstance))
            throw new AssertionError("Column metadata worker did not reach JDBC read");
         popupDetails(addIn, "Loading column details");
      } finally {
         breakpoint.disable();
         if (events != null) events.resume();
      }
      popupDetails(addIn, expected);
   }

   private static void acceptColumn(ObjectReference addIn, String expectedDocument) throws Exception {
      xdo("key", "Return");
      if (await(() -> get(addIn, "picker") == null ? Boolean.TRUE : null) == null)
         throw new AssertionError("Enter did not close the popup");
      xdo("key", "ctrl+s");
      if (await(() -> savedDocument().equals(expectedDocument) ? Boolean.TRUE : null) == null)
         throw new AssertionError("Popup acceptance changed the wrong document or inserted no column");
      System.out.println("Enter inserted the selected column and preserved the entire surrounding document");
   }

   private static String savedDocument() {
      try {
         return java.nio.file.Files.readString(java.nio.file.Path.of("/qa/Test1.sql"));
      } catch (java.io.IOException error) {
         throw new java.io.UncheckedIOException(error);
      }
   }

   private static void measureMetadataDelay(VirtualMachine vm, ObjectReference addIn, boolean longDocument) throws Exception {
      var breakpoint = vm.eventRequestManager().createBreakpointRequest(
         type(vm, "dev.sqlghost.MetadataSuggestions").methodsByName("load").getFirst().location());
      breakpoint.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
      breakpoint.enable();
      if (longDocument) xdo("key", "ctrl+End", "Home", "shift+End");
      else xdo("mousemove", "375", "164", "click", "1", "key", "ctrl+a");
      xdo("type", "SELECT * FROM zq");
      var events = vm.eventQueue().remove(8_000);
      if (events == null || events.stream().noneMatch(BreakpointEvent.class::isInstance)) {
         if (events != null) events.resume();
         throw new IllegalStateException("Metadata worker did not hit the cold lookup");
      }
      long start = System.nanoTime();
      try {
         xdo("type", "More");
         xdo("key", "Escape", "ctrl+s");
         if (await(() -> {
            String text = savedDocument();
            boolean saved = longDocument ? text.length() >= 100_000 && text.endsWith("\nSELECT * FROM zqMore")
               : text.equals("SELECT * FROM zqMore");
            return saved ? Boolean.TRUE : null;
         }) == null) throw new AssertionError("Typing and saving blocked behind metadata");
         long inputMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
         xdo("key", "ctrl+w");
         if (await(() -> get(addIn, "editor") == null ? Boolean.TRUE : null) == null)
            throw new AssertionError("Closing the editor blocked behind metadata");
         long delay = 3_100 - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
         if (delay > 0) Thread.sleep(delay);
         System.out.printf("Metadata worker held for %d ms, typing and save finished after %d ms%n",
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), inputMs);
      } finally {
         events.resume();
      }
   }

   private static String suffix(ObjectReference addIn) {
      var preview = (ObjectReference) get(addIn, "preview");
      if (preview == null) return "";
      var choice = (ObjectReference) get(preview, "choice");
      return ((com.sun.jdi.StringReference) get(choice, "suffix")).value();
   }

   private static void measureLatency(ObjectReference addIn, String kind, int samples) throws Exception {
      var robot = new java.awt.Robot();
      var start = java.awt.event.KeyEvent.VK_L;
      boolean popup = switch (kind) {
         case "ghost" -> false;
         case "popup" -> true;
         default -> throw new IllegalArgumentException(kind);
      };
      for (int i = -20; i < samples; i++) {
         long begin = System.nanoTime();
         if (popup) {
            robot.keyPress(java.awt.event.KeyEvent.VK_CONTROL);
            robot.keyPress(java.awt.event.KeyEvent.VK_ALT);
            press(robot, java.awt.event.KeyEvent.VK_G);
            robot.keyRelease(java.awt.event.KeyEvent.VK_ALT);
            robot.keyRelease(java.awt.event.KeyEvent.VK_CONTROL);
         } else press(robot, start);
         long timeout = begin + TimeUnit.SECONDS.toNanos(2);
         boolean ready;
         do {
            var picker = (ObjectReference) get(addIn, "picker");
            ready = popup ? picker != null && get(picker, "rows") != null && get(picker, "visible") != null
               && !((BooleanValue) get(picker, "loading")).value() : suffix(addIn).equals("ECT");
            if (!ready) Thread.sleep(1);
         } while (!ready && System.nanoTime() < timeout);
         if (!ready) throw new AssertionError(kind + " timed out on sample " + i);
         if (i >= 0) System.out.printf(java.util.Locale.ROOT, "%.4f%n", (System.nanoTime() - begin) / 1e6);
         if (popup) Thread.sleep(25);
         press(robot, popup ? java.awt.event.KeyEvent.VK_ESCAPE : java.awt.event.KeyEvent.VK_BACK_SPACE);
         if (popup) {
            Thread.sleep(30);
            if (get(addIn, "picker") != null) {
               xdo("mousemove", "140", "300", "click", "1", "mousemove", "375", "164", "click", "1", "key", "End");
            }
         }
         if (await(() -> (popup ? get(addIn, "picker") == null : !suffix(addIn).equals("ECT")) ? Boolean.TRUE : null) == null)
            throw new AssertionError("Could not reset " + kind + " fixture");
         Thread.sleep(25);
      }
   }

   private static void press(java.awt.Robot robot, int key) {
      robot.keyPress(key);
      robot.keyRelease(key);
   }

   private static void auditClosedEditors(VirtualMachine vm) {
      var preferences = type(vm, "dev.sqlghost.GhostPreferences");
      var store = (ObjectReference) preferences.getValue(preferences.fieldByName("STORE"));
      var addIns = type(vm, "dev.sqlghost.GhostTextAddIn").instances(0);
      for (var addIn : addIns) {
         if (((BooleanValue) get(addIn, "enabled")).value()) throw new AssertionError("Active editor in closed fixture");
         for (String field : java.util.List.of("editor", "viewer", "widget", "inlinePainter", "picker", "pickerContext",
               "loadMetadata", "prediction", "preview", "choices", "previousPrediction", "handlers", "showCommand", "clearCommand")) {
            if (get(addIn, field) != null) throw new AssertionError("Closed editor still holds " + field);
         }
         if (registered(store, get(addIn, "preferencesChanged"))) throw new AssertionError("Closed editor still has a listener");
      }
      if (vm.allThreads().stream().anyMatch(thread -> thread.name().equals("SQL Ghost prediction")))
         throw new AssertionError("Prediction worker survived closure");
      System.out.printf("Closed add-ins audited: %d%n", addIns.size());
   }

   private static void closeEditor(VirtualMachine vm, ObjectReference addIn) throws Exception {
      var preferences = type(vm, "dev.sqlghost.GhostPreferences");
      var store = (ObjectReference) preferences.getValue(preferences.fieldByName("STORE"));
      var listener = get(addIn, "preferencesChanged");
      if (!registered(store, listener)) throw new IllegalStateException("Preference listener was not initially registered");
      addIn.disableCollection();
      xdo("key", "ctrl+s", "ctrl+w");
      Boolean closed = await(() -> get(addIn, "editor") == null && !((BooleanValue) get(addIn, "enabled")).value()
         ? Boolean.TRUE : null);
      if (closed == null || get(addIn, "editor") != null) throw new IllegalStateException("Editor did not close");
      if (registered(store, listener)) throw new AssertionError("Closed editor still owns a registered preferences listener");
      System.out.println("SWT editor closed and released its preferences listener");
   }

   private static boolean registered(ObjectReference store, Value listener) {
      var listeners = (ObjectReference) get(store, "listenerList");
      return listeners != null && ((ArrayReference) get(listeners, "listeners")).getValues().contains(listener);
   }

   private static void cancellation(VirtualMachine vm, ObjectReference addIn) throws Exception {
      xdo("mousemove", "357", "164", "click", "1", "key", "End", "space");
      var worker = await(() -> vm.allThreads().stream()
         .filter(thread -> thread.name().equals("SQL Ghost prediction")).findFirst().orElse(null));
      if (worker == null) throw new IllegalStateException("Typing did not start production prediction");
      var requests = vm.eventRequestManager();
      for (var method : type(vm, "dev.sqlghost.PredictionEngine").methodsByName("context")) {
         var breakpoint = requests.createBreakpointRequest(method.location());
         breakpoint.addThreadFilter(worker);
         breakpoint.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
         breakpoint.enable();
      }
      xdo("type", "a");
      var events = vm.eventQueue().remove(8_000);
      if (events == null || events.stream().noneMatch(BreakpointEvent.class::isInstance)) {
         if (events != null) events.resume();
         throw new IllegalStateException("Production predictor did not reach the breakpoint");
      }
      try {
         var before = await(() -> (ObjectReference) get(addIn, "prediction"));
         if (before == null || state(before) != 0) throw new IllegalStateException("Expected one running FutureTask");
         xdo("type", "b");
         var replaced = await(() -> before.equals(get(addIn, "prediction")) ? null : Boolean.TRUE);
         if (replaced == null) throw new IllegalStateException("Editing did not supersede the prediction");
         if (state(before) != 6) throw new AssertionError("Superseded prediction FutureTask was not interrupted");
         System.out.println("SWT edit cancelled and interrupted the previous production prediction");
      } finally {
         events.resume();
      }
   }

   private static int state(ObjectReference future) {
      return ((IntegerValue) get(future, "state")).value();
   }

   private static Value get(ObjectReference instance, String field) {
      return instance.getValue(instance.referenceType().fieldByName(field));
   }

   private static ClassType type(VirtualMachine vm, String name) {
      return (ClassType) vm.classesByName(name).getFirst();
   }

   private static <T> T await(Supplier<T> condition) throws InterruptedException {
      long deadline = System.nanoTime() + WAIT_NANOS;
      do {
         T value = condition.get();
         if (value != null) return value;
         Thread.sleep(25);
      } while (System.nanoTime() < deadline);
      return null;
   }

   private static void xdo(String... args) throws Exception {
      var command = new java.util.ArrayList<>(java.util.List.of("xdotool"));
      command.addAll(java.util.List.of(args));
      var process = new ProcessBuilder(command).inheritIO().start();
      if (!process.waitFor(5, TimeUnit.SECONDS) || process.exitValue() != 0) throw new IllegalStateException(command.toString());
   }
}
