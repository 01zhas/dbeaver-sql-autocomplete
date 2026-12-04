package dev.sqlghost;

import java.util.List;

/** #34: SELECT output aliases at ORDER BY name positions, and at GROUP BY where the dialect allows it. */
public class OutputAliasTest {
   private static void expect(String marked, List<String> expected) {
      int caret = marked.indexOf('|');
      var actual = SqlCompletionContext.outputAliases(marked.replace("|", ""), caret);
      if (!actual.equals(expected)) throw new AssertionError(marked + " -> " + actual + ", expected " + expected);
   }

   private static void expectIn(String dialect, String marked, List<String> expected) {
      int caret = marked.indexOf('|');
      var actual = SqlCompletionContext.outputAliases(marked.replace("|", ""), caret, dialect);
      if (!actual.equals(expected)) throw new AssertionError(dialect + ": " + marked + " -> " + actual + ", expected " + expected);
   }

   public static void main(String[] args) {
      String select = "SELECT i.BillingCountry AS country, SUM(i.Total) AS revenue, COUNT(*) n FROM Invoice i GROUP BY i.BillingCountry ";
      // "COUNT(*) n" names its column without AS (#34, implicit alias).
      expect(select + "ORDER BY |", List.of("country", "revenue", "n"));
      expect(select + "ORDER BY r|", List.of("country", "revenue", "n"));
      expect(select + "ORDER BY revenue DESC, |", List.of("country", "revenue", "n"));
      expect("SELECT CASE WHEN Total > 5 THEN 'big' ELSE 'small' END bucket, Total FROM Invoice ORDER BY |", List.of("bucket"));
      expect("SELECT max(Total) OVER (PARTITION BY CustomerId) FROM Invoice ORDER BY |", List.of());
      expect("SELECT a.Title t FROM Album a ORDER BY |", List.of());
      // #34: HAVING names output aliases, aggregates included, only where the dialect resolves them.
      String having = "SELECT BillingCountry AS country, SUM(Total) AS revenue FROM Invoice GROUP BY BillingCountry HAVING ";
      for (String dialect : List.of("MySQL", "mariadb", "sqlite")) {
         expectIn(dialect, having + "|", List.of("country", "revenue"));
         expectIn(dialect, having + "revenue > 10 AND |", List.of("country", "revenue"));
      }
      for (String dialect : java.util.Arrays.asList("postgresql", "oracle", "sqlserver", "StarRocks", null)) expectIn(dialect, having + "|", List.of());
      expectIn("sqlite", "SELECT Total AS t FROM Invoice WHERE Total > 1 AND |", List.of());
      expectIn("sqlite", having + "revenue |", List.of());
      expect("SELECT a.Title AS \"Album title\" FROM Album a\nORDER BY |", List.of("\"Album title\""));
      // Nested SELECT: only the scope holding the caret.
      expect("SELECT x.t AS outer_name FROM (SELECT Title AS inner_name FROM Album ORDER BY |", List.of("inner_name"));
      expect("SELECT x.t AS outer_name FROM (SELECT Title AS inner_name FROM Album) x ORDER BY |", List.of("outer_name"));
      // Not a name position or not ORDER BY.
      for (String negative : List.of(select + "ORDER BY i.|", select + "ORDER BY revenue |", select.replace("GROUP BY i.BillingCountry ", "") + "WHERE |",
            select.replace("GROUP BY i.BillingCountry ", "GROUP BY |"), "SELECT Total AS t FROM Invoice HAVING |",
select + "ORDER BY revenue LIMIT |",
            "SELECT Title AS t FROM Album -- ORDER BY |", "SELECT Title AS t FROM Album WHERE Title = 'ORDER BY |"))
         expect(negative, List.of());
      // #34: ORDER BY after a set operation sorts the whole result and uses the first arm's names; GROUP BY stays in its arm.
      expect("SELECT Title AS t FROM Album UNION SELECT Name AS n FROM Artist ORDER BY |", List.of("t"));
      expect("SELECT 1 AS a UNION ALL SELECT 2 AS b ORDER BY |", List.of("a"));
      expect("SELECT Title AS t, AlbumId AS id FROM Album EXCEPT SELECT Name, ArtistId FROM Artist ORDER BY id, |", List.of("t", "id"));
      expect("SELECT x.k FROM (SELECT Title AS t FROM Album UNION SELECT Name AS n FROM Artist ORDER BY |", List.of("t"));
      expectIn("postgresql", "SELECT Title AS t FROM Album UNION SELECT Name AS n FROM Artist GROUP BY |", List.of("n"));
      // GROUP BY: only where the dialect resolves output aliases, and never an aggregate or window alias.
      String grouped = "SELECT i.BillingCountry AS country, SUM(i.Total) AS revenue, upper(i.BillingCity) AS city, "
         + "row_number() OVER (ORDER BY i.Total) AS rn FROM Invoice i GROUP BY ";
      for (String dialect : List.of("postgresql", "MySQL", "mariadb", "sqlite", "StarRocks"))
         expectIn(dialect, grouped + "|", List.of("country", "city"));
      expectIn("postgresql", grouped + "country, |", List.of("country", "city"));
      expectIn("postgresql", "SELECT count(*) AS n FROM Invoice GROUP BY |", List.of());
      expectIn("postgresql", "SELECT coalesce(max(Total), 0) AS top FROM Invoice GROUP BY |", List.of());
      for (String dialect : java.util.Arrays.asList("oracle", "sqlserver", "", null)) expectIn(dialect, grouped + "|", List.of());
      expectIn("postgresql", grouped + "country ORDER BY |", List.of("country", "revenue", "city", "rn"));
      var choices = CompletionChoices.outputAliases(List.of("country", "revenue"), "re");
      if (choices.size() != 1 || !choices.getFirst().suffix().equals("venue") || !choices.getFirst().label().equals("revenue  ·  Output alias"))
         throw new AssertionError("Choices: " + choices);
      // The offered first-arm name executes. SQLite also accepts later arms' names; PostgreSQL names the result by the
      // first arm only, so that is the portable choice.
      try (var db = java.sql.DriverManager.getConnection("jdbc:sqlite::memory:"); var statement = db.createStatement()) {
         statement.execute("CREATE TABLE Album (AlbumId INTEGER, Title TEXT)");
         statement.execute("CREATE TABLE Artist (ArtistId INTEGER, Name TEXT)");
         String union = "SELECT Title AS t FROM Album UNION SELECT Name AS n FROM Artist ORDER BY ";
         statement.executeQuery(union + SqlCompletionContext.outputAliases(union, union.length()).getFirst()).close();
         // HAVING and implicit aliases as offered for SQLite execute there.
         statement.execute("CREATE TABLE Invoice (BillingCountry TEXT, Total REAL)");
         String sqliteHaving = "SELECT BillingCountry AS country, SUM(Total) AS revenue FROM Invoice GROUP BY BillingCountry HAVING ";
         for (String alias : SqlCompletionContext.outputAliases(sqliteHaving, sqliteHaving.length(), "sqlite"))
            statement.executeQuery(sqliteHaving + alias + " IS NOT NULL").close();
         String implicit = "SELECT COUNT(*) n FROM Invoice ORDER BY ";
         statement.executeQuery(implicit + SqlCompletionContext.outputAliases(implicit, implicit.length()).getFirst()).close();
      } catch (java.sql.SQLException e) {
         throw new AssertionError(e);
      }
      System.out.println("Output alias scenarios passed");
   }
}
