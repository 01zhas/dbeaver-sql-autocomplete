package dev.sqlghost;

public class IssueReportTest {
   public static void main(String[] args) {
      String expected = "Plugin: SQL Ghost Text 4.0\nDBeaver: 26.2\nPlatform: Linux amd64\n\nWhat happened:\n";
      String actual = IssueReport.text("SQL Ghost Text", "4.0", "26.2", "Linux amd64");
      if (!expected.equals(actual)) throw new AssertionError(actual);
      System.out.println("IssueReportTest passed");
   }
}
