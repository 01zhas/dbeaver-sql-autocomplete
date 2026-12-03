package dev.sqlghost;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public class TypingFlowTest {
   private static final String QUERY = "SELECT * FROM ghost_catalog_0033 gco";
   private static final List<String> DIALECT = List.of("SET", "SHOW", "SAVEPOINT", "SIGNAL", "SYNC", "STOP", "START", "SEND");

   private static SqlCompletionContext.Analysis analyze(String sql, int cursor) {
      return SqlCompletionContext.analyze(sql, cursor, false);
   }

   private static List<CompletionChoices.Choice> opening(String sql, int cursor) {
      var context = analyze(sql, cursor);
      String line = sql.substring(sql.lastIndexOf('\n', cursor - 1) + 1, cursor);
      return SqlSyntax.openingChoices(context == null ? null : context.syntax(), line, false, DIALECT, java.util.Map.of());
   }

   private static void expectOpening(String sql, String suffix) {
      var choices = opening(sql, sql.length());
      if (choices == null || (suffix == null ? !choices.isEmpty() : choices.isEmpty() || !choices.getFirst().suffix().equals(suffix))) {
         throw new AssertionError("Opening [" + sql + "] expected [" + suffix + "], got " + choices);
      }
      if (choices.stream().anyMatch(choice -> choice.suffix().contains("ghost") || choice.suffix().contains("gc."))) {
         throw new AssertionError("Table or alias before FROM: " + choices);
      }
   }

   private static void expectAlias(String sql, String suffix) {
      var choices = CompletionChoices.predicateAliases(analyze(sql, sql.length()));
      if (suffix == null ? !choices.isEmpty() : choices.isEmpty() || !choices.getFirst().suffix().equals(suffix))
         throw new AssertionError("Predicate [" + sql + "] expected [" + suffix + "], got " + choices);
   }

   public static void main(String[] args) {
      if (!CompletionChoices.continuesQualifiedPrefix("SELECT a.", "SELECT a.T")
            || !CompletionChoices.continuesQualifiedPrefix("SELECT a.", "SELECT a.Title")
            || !CompletionChoices.continuesQualifiedPrefix("SELECT a.Ti", "SELECT a.T")
            || !CompletionChoices.continuesQualifiedPrefix("SELECT a.T", "SELECT a."))
         throw new AssertionError("Typing or deleting a column prefix should keep its completion list");
      // #33: names typed without a qualifier keep their list while the same name is edited.
      if (!CompletionChoices.continuesQualifiedPrefix("SELECT * FROM A", "SELECT * FROM Al")
            || !CompletionChoices.continuesQualifiedPrefix("SELECT * FROM Alb", "SELECT * FROM Al")
            || !CompletionChoices.continuesQualifiedPrefix("SELECT * FROM A", "SELECT * FROM "))
         throw new AssertionError("Typing or deleting a table prefix should keep its completion list");
      for (String changed : List.of("SELECT * FROM Al ", "SELECT * FROM Al,", "SELECT * FROM", "SELECT * FROM x.A"))
         if (CompletionChoices.continuesQualifiedPrefix("SELECT * FROM A", changed))
            throw new AssertionError("A changed SQL context must close the table list: " + changed);
      if (CompletionChoices.continuesQualifiedPrefix("SELECT * FROM ", "SELECT * FROM A"))
         throw new AssertionError("Without a typed name or qualifier there is no list to continue");
      for (String changed : List.of("SELECT b.T", "SELECT a.T ", "SELECT a.T;", "SELECT a.\"T", "SELECT a"))
         if (CompletionChoices.continuesQualifiedPrefix("SELECT a.T", changed))
            throw new AssertionError("A changed SQL context must close the completion list: " + changed);
      var noise = new ArrayList<>(List.of(
         "SELECT * FROM ghost_catalog_0033 gc WHERE gc.Title",
         "SELECT * FROM Album a\nWHERE a.Title",
         "SELECT gc.Title FROM ghost_catalog_0033 gc",
         "SELECT * FROM ghost_orders go WHERE go.created_at IS NULL",
         "SELECT * FROM ghost_catalog_0033 gco\nWHERE gco.Title",
         "SELECT * FROM ghost_catalog_0033 gc\nWHERE gc.Title",
         "ghost_catalog_0033", "ghost_orders", "SELECT * FROM Album"));
      for (int seed = 0; seed < 24; seed++) {
         Collections.shuffle(noise, new Random(seed));
         var history = new SqlHistory();
         for (String query : noise) history.remember("sample", query);
         history.acceptIdentifier("sample", "SELECT * FROM ghost_catalog_0033");
         if (history.suggestions("sample", "SEL", false).isEmpty()
               || history.suggestions("sample", "WHERE", false).stream().noneMatch(s -> s.suffix().contains("a.Title")))
            throw new AssertionError("Fixture must contain competing learned completions");

         expectOpening("", null);
         expectOpening("   ", null);
         if (opening("SELECT * FROM\n", "SELECT * FROM\n".length()) != null)
            throw new AssertionError("A table continuation on a new line must reach metadata providers");
         expectOpening("S", "ELECT");
         expectOpening("SEL", "ECT");
         expectOpening("sel", "ect");
         expectOpening("SELECT", " * FROM ");
         expectOpening("SELECT ", "* FROM ");
         expectOpening("SELECT *", " FROM ");
         expectOpening("SELECT * ", "FROM ");
         expectOpening("select * fr", "om ");
         expectOpening("SELECT * fr", "om ");
         expectOpening("select * FR", "OM ");
         expectOpening("SELECT * FROM", null);
         String accepted = "S";
         for (int step = 0; step < 2; step++) {
            accepted += opening(accepted, accepted.length()).getFirst().suffix();
         }
         if (!accepted.equals("SELECT * FROM ") || opening(accepted, accepted.length()) != null)
            throw new AssertionError("Accepting successive suggestions should reach table lookup: " + accepted);
         expectOpening(QUERY + ";\nS", "ELECT");
         expectOpening(QUERY + ";\n", null);
         expectOpening("SELECT\n* ", "FROM ");
         expectOpening("SELECT *", " FROM "); // Delete FROM and continue.
         expectOpening("SEL", "ECT"); // Backspace to the keyword again.
         String beforeTable = "SELECT * FROM ";
         var target = analyze(beforeTable, beforeTable.length()).target();
         if (opening(beforeTable, beforeTable.length()) != null || target == null || !target.tableSearch())
            throw new AssertionError("Metadata must become available after FROM and space");

         expectAlias(QUERY + "\nWHERE", " gco.");
         expectAlias(QUERY + "\nWHERE ", "gco.");
         expectAlias(QUERY + "\nWHERE g", "co.");
         expectAlias(QUERY + "\nWHERE gco", ".");
         expectAlias("SELECT * FROM Album AS \"My Alias\" WHERE ", "\"My Alias\".");
         expectAlias(QUERY + " WHERE 1 ", null);
         expectAlias(QUERY + " WHERE gco.", null);
         expectAlias("SELECT * ", null);
         expectAlias("SELECT * FROM Album a;\n" + QUERY + "\nWHERE ", "gco.");
         String first = "SELECT * FROM ghost_catalog_0001 gc0\nJOIN Album";
         String second = "\n\nSELECT * FROM ghost_catalog_0001 gho\nWHERE";
         expectOpening(first + "\n\nS", "ELECT");
         if (SqlCompletionContext.activeStatement(first + "\nSEL", (first + "\nSEL").length()).start() != 0)
            throw new AssertionError("A single newline must preserve editor context");
         String adjacent = first + second;
         var aliases = CompletionChoices.predicateAliases(analyze(adjacent, adjacent.length()));
         if (aliases.size() != 1 || !aliases.getFirst().suffix().equals(" gho."))
            throw new AssertionError("One alias in current SELECT: " + aliases);
         String wrong = adjacent + " gc0.";
         if (analyze(wrong, wrong.length()).target() != null)
            throw new AssertionError("Alias from previous SELECT must not resolve");
         String right = adjacent + " gho.";
         if (!analyze(right, right.length()).atQualifiedColumnStart())
            throw new AssertionError("Current alias must resolve even without a semicolon");
         String later = QUERY + "\nWHERE \nSELECT * FROM Album a";
         int whereCursor = later.indexOf("\nSELECT", 1);
         if (!CompletionChoices.predicateAliases(analyze(later, whereCursor)).getFirst().suffix().equals("gco."))
            throw new AssertionError("Following SELECT must not leak an alias into the current query");
         String qualified = QUERY + "\nWHERE gco.";
         if (!analyze(qualified, qualified.length()).atQualifiedColumnStart())
            throw new AssertionError("Accepting gco. should open the column picker");
         String existingFrom = "SELECT * FROM Album a";
         if (opening(existingFrom, "SELECT * ".length()) != null)
            throw new AssertionError("Do not insert a second FROM when editing before an existing FROM");

         String album = "SELECT * FROM Album a\nWHERE a.T";
         if (history.recentContinuations("sample", album).stream().noneMatch(s -> s.suffix().equals("itle")))
            throw new AssertionError("Matching multiline history should continue a.Title");
         if (!history.recentContinuations("sample", QUERY + "\nWHERE a").isEmpty())
            throw new AssertionError("History must not substitute another qualifier");
         if (!history.recentContinuations("sample", QUERY + "\nWHERE gc.").isEmpty())
            throw new AssertionError("History must not match the end of a different statement");
      }
      var recent = new SqlHistory();
      for (int i = 0; i < 12; i++) recent.remember("sample", "SELECT * FROM ghost_orders");
      recent.remember("sample", "SELECT * FROM ghost_customers");
      recent.remember("other", "SELECT * FROM ghost_products");
      String active = SqlCompletionContext.statementPrefix("SELECT ';';\nSELECT * FROM ghost_", true);
      var continuations = recent.recentContinuations("sample", active);
      if (continuations.isEmpty() || !continuations.getFirst().suffix().equals("customers"))
         throw new AssertionError("Latest match on active connection must win: " + continuations);
      if (SqlCompletionContext.statementPrefix("SELECT * FROM ghost_", false) != null)
         throw new AssertionError("A cropped SQL statement must not be used as a full history prefix");
      String union = "SELECT id FROM first\nUNION ALL\nSELECT id FROM second";
      if (SqlCompletionContext.activeStatement(union, union.length()).start() != 0)
         throw new AssertionError("UNION ALL SELECT must stay inside the same statement");
      String multilineFrom = "SELECT * FROM\nS";
      var table = analyze(multilineFrom, multilineFrom.length()).target();
      if (table == null || !table.tableSearch() || !table.prefix().equals("S"))
         throw new AssertionError("S on the line after FROM is a table prefix");
      String nested = "SELECT * FROM (\nSELECT id FROM Album\n) a WHERE ";
      expectAlias(nested, "a.");
      var stats = new SqlHistory();
      for (int i = 0; i < 12; i++) stats.remember("admin", "SHOW TABLES");
      var start = analyze("S", 1).syntax();
      var learnedStart = SqlSyntax.openingChoices(start, "S", false, DIALECT, stats.statementStarts("admin"));
      if (!learnedStart.getFirst().suffix().equals("HOW"))
         throw new AssertionError("Repeated SHOW must outrank the SELECT prior: " + learnedStart);
      var otherStart = SqlSyntax.openingChoices(start, "S", false, DIALECT, stats.statementStarts("sample"));
      if (!otherStart.getFirst().suffix().equals("ELECT"))
         throw new AssertionError("Statement counts must stay inside the connection: " + otherStart);
      System.out.println("Typing flow passed with 24 shuffled histories and recency checks");
   }
}
