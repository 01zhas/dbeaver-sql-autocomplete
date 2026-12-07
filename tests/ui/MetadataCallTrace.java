import com.sun.jdi.Bootstrap;
import com.sun.jdi.ReferenceType;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.event.BreakpointEvent;
import com.sun.jdi.request.EventRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Who calls JDBC metadata (#103): attaches to an isolated DBeaver over JDI, sets breakpoints on the PostgreSQL
 * driver's DatabaseMetaData methods, types one statement and requests the SQL Ghost list several times (the first is
 * cold, the rest warm), and prints the SQL Ghost frames of every call. Diagnostic only; changes nothing.
 *
 *   isolated.sh probe <arm> /probes/MetadataCallTrace.java 5005 "<sql>" [repeats=3] [trigger=ctrl+alt+g]
 */
public final class MetadataCallTrace {
   private static final List<String> METHODS = List.of("getColumns", "getPrimaryKeys", "getImportedKeys", "getIndexInfo", "getTables");

   public static void main(String[] args) throws Exception {
      var socket = Bootstrap.virtualMachineManager().attachingConnectors().stream()
         .filter(connector -> connector.name().equals("com.sun.jdi.SocketAttach")).findFirst().orElseThrow();
      var settings = socket.defaultArguments();
      settings.get("hostname").setValue("127.0.0.1");
      settings.get("port").setValue(args[0]);
      VirtualMachine vm = socket.attach(settings);
      String sql = args[1];
      int repeats = args.length > 2 ? Integer.parseInt(args[2]) : 3;
      String trigger = args.length > 3 ? args[3] : "ctrl+alt+g";
      var requests = new ArrayList<EventRequest>();
      for (ReferenceType type : vm.classesByName("org.postgresql.jdbc.PgDatabaseMetaData"))
         for (var method : type.methods())
            if (METHODS.contains(method.name()) && method.location() != null) {
               var request = vm.eventRequestManager().createBreakpointRequest(method.location());
               request.setSuspendPolicy(EventRequest.SUSPEND_EVENT_THREAD);
               request.enable();
               requests.add(request);
            }
      System.out.println("breakpoints " + requests.size());
      long start = System.nanoTime();
      var phase = new String[] {"setup"};
      var listener = new Thread(() -> {
         try {
            while (true) {
               var events = vm.eventQueue().remove();
               for (var event : events) {
                  if (event instanceof BreakpointEvent hit) {
                     var frames = hit.thread().frames();
                     String arguments = frames.get(0).getArgumentValues().toString();
                     var ours = new ArrayList<String>();
                     for (var frame : frames) {
                        String where = frame.location().declaringType().name() + "." + frame.location().method().name() + ":" + frame.location().lineNumber();
                        if (where.startsWith("dev.sqlghost")) ours.add(where);
                     }
                     System.out.printf("%s +%.2fs %s%s thread=%s%n    %s%n", phase[0], (System.nanoTime() - start) / 1e9,
                        hit.location().method().name(), arguments, hit.thread().name(), ours.isEmpty() ? "(no SQL Ghost frame)" : String.join("\n    ", ours));
                  }
               }
               events.resume();
            }
         } catch (Exception e) { /* detached */ }
      });
      listener.setDaemon(true);
      listener.start();
      for (int r = 0; r < repeats; r++) {
         phase[0] = "r" + r + "-typing";
         xdo("key", "Escape", "Escape", "ctrl+a", "BackSpace");
         Thread.sleep(300);
         xdo("type", "--delay", "35", sql);
         Thread.sleep(1500);
         phase[0] = "r" + r + "-request";
         xdo("key", "Escape");
         xdo("key", trigger);
         Thread.sleep(TimeUnit.SECONDS.toMillis(4));
         xdo("key", "Escape", "Escape");
         Thread.sleep(500);
      }
      requests.forEach(EventRequest::disable);
      vm.dispose();
   }

   private static void xdo(String... args) throws Exception {
      var command = new ArrayList<>(List.of("xdotool"));
      command.addAll(List.of(args));
      if (new ProcessBuilder(command).inheritIO().start().waitFor() != 0) throw new IllegalStateException("xdotool " + command);
   }
}
