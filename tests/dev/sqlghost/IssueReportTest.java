package dev.sqlghost;

import java.util.List;

public class IssueReportTest {
   private static void check(boolean condition, Object message) {
      if (!condition) throw new AssertionError(message);
   }

   private static void noLeak(String out, String... leaks) {
      for (String leak : leaks) check(!out.contains(leak), leak + " leaked: " + out);
   }

   public static void main(String[] args) {
      String in = "open /Users/alice/Projects/x.sql and C:\\Users\\Bob\\a.sql jdbc:postgresql://db.corp:5432/sales?password=hunter2 "
         + "mail a.b@corp.com host 10.1.2.3 password=abc123 'SELECT * FROM t' key AbCdEfGhIjKlMnOpQrStUvWxYz012345";
      noLeak(IssueReport.sanitize(in, "alice"), "alice", "Bob", "db.corp", "hunter2", "a.b@corp.com", "10.1.2.3", "abc123", "SELECT", "AbCdEf");

      String log = "!ENTRY dev.sqlghost.dbeaver 4 0 2026-12-13 10:00:00.000\n!MESSAGE failed on SELECT secret FROM orders\n"
         + "!STACK 0\njava.lang.IllegalStateException: connection 'Prod DB' lost\n\tat dev.sqlghost.X.run(X.java:12)\n"
         + "Caused by: java.io.IOException: /Users/alice/f\n\tat a.B.c(B.java:3)\n"
         + "!ENTRY other.bundle 4 0 2026-12-13 10:00:01.000\n!MESSAGE unrelated\n";
      String out = IssueReport.logExcerpt(log, List.of("dev.sqlghost"), 5);
      check(out.contains("java.lang.IllegalStateException") && out.contains("at dev.sqlghost.X.run") && out.contains("Caused by: java.io.IOException"), out);
      noLeak(out, "SELECT", "Prod DB", "alice", "unrelated", "failed on");

      String cont = "!ENTRY dev.sqlghost 4 0 2026-12-13 10:00:00.000\n!MESSAGE Failed\nat /home/alice/private.sql password=hunter2\n... 3 more\n"
         + "!STACK 0\njava.lang.Error: x\n\tat a.B.c(B.java:3)\n\tat /home/alice/x password=hunter2\n\t... 2 more\n";
      String kept = IssueReport.logExcerpt(cont, List.of("dev.sqlghost"), 5);
      noLeak(kept, "alice", "hunter2", "3 more");
      check(kept.contains("at a.B.c(B.java:3)") && kept.contains("... 2 more"), kept);

      String url = IssueReport.issueUrl("https://github.com/o/r", "A b", "x".repeat(100), 10);
      check(url.startsWith("https://github.com/o/r/issues/new?labels=bug&title=A%20b&body=xxxxxxxxxx"), url);
      System.out.println("IssueReportTest passed");
   }
}
