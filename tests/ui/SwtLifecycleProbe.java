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
         if (args[1].equals("closed")) {
            auditClosedEditors(vm);
            return;
         }
         var addIn = await(() -> vm.classesByName("dev.sqlghost.GhostTextAddIn").stream()
            .flatMap(type -> type.instances(0).stream())
            .filter(value -> get(value, "editor") != null && get(value, "widget") != null).findFirst().orElse(null));
         if (addIn == null) throw new IllegalStateException("Open a writable SQL editor before running this probe");
         switch (args[1]) {
            case "cancel" -> cancellation(vm, addIn);
            case "listeners" -> closeEditor(vm, addIn);
            default -> throw new IllegalArgumentException("Expected cancel or listeners");
         }
      } finally {
         vm.dispose();
      }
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
