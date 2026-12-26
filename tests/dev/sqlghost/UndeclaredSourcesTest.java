package dev.sqlghost;

import java.util.List;

/** #152: a column typed in a select list before its FROM comes from recently queried relations. */
public final class UndeclaredSourcesTest {
   public static void main(String[] args) throws Exception {
      var index = new HistoryIndex();
      index.observe("c", "generic", "1", "SELECT id FROM shop.parcels", 1_000, HistoryIndex.ObservationType.EXECUTION);
      index.observe("c", "generic", "2", "SELECT p.id FROM shop.couriers AS p", 2_000, HistoryIndex.ObservationType.EXECUTION);
      var executed = index.latest("c", "generic", List.of("SELECT"), "", Long.MAX_VALUE);

      var sources = SqlCompletionContext.undeclaredSources("SELECT we", 9, executed);
      check(sources != null && sources.prefix().equals("we"), "A typed select-list word has sources");
      check(sources.sources().stream().map(s -> s.relation().table().text()).toList().equals(List.of("couriers", "parcels")),
         "Newest relation first");
      var rows = CompletionChoices.sourceColumns(sources, List.of(List.of("weight", "name"), List.of("weight")), 10);
      check(rows.size() == 1 && rows.getFirst().suffix().equals("ight") && rows.getFirst().replace() == 0,
         "A shared name is one row, inserted bare");

      check(SqlCompletionContext.undeclaredSources("SELECT id, we", 13, executed) != null, "After a comma");
      for (String sql : List.of("SELECT ", "SELECT id we", "SELECT x.we", "SELECT * we", "SELECT we FROM other", "UPDATE we"))
         check(SqlCompletionContext.undeclaredSources(sql, sql.indexOf(" FROM") < 0 ? sql.length() : sql.indexOf(" FROM"),
            executed) == null, "No sources: " + sql);
      // `p` was the alias of couriers in an executed query, so its columns are known before the FROM is written.
      for (String sql : List.of("SELECT p.", "SELECT p.na", "SELECT count(*), sum(p.na",
            "WITH c AS (SELECT p.", "SELECT rank() OVER (PARTITION BY p.na")) {
         var named = SqlCompletionContext.undeclaredSources(sql, sql.length(), executed);
         check(named != null && named.sources().stream().map(s -> s.relation().table().text()).toList().equals(List.of("couriers"))
            && named.prefix().equals(sql.endsWith(".") ? "" : "na"), "Columns behind a learned alias: " + sql);
      }
      for (String sql : List.of("SELECT id p.", "SELECT p.id FROM t WHERE p.", "UPDATE p.", "SELECT 1."))
         check(SqlCompletionContext.undeclaredQualifier(sql, sql.length()) == null, "Not a select-list qualifier: " + sql);
      check(SqlCompletionContext.undeclaredSources("SELECT we", 9, List.of()) == null, "Nothing executed, nothing offered");
      habits();
      gone();
      temporary();
      longestFile();
      System.out.println("UndeclaredSourcesTest passed");
   }

   /** {@code SELECT |} offered only {@code * FROM} and hid the queries this user runs. */
   private static void habits() {
      var star = List.of(new CompletionChoices.Choice("* FROM ", "* FROM", null, false));
      var at = SqlCompletionContext.analyzeStatement("SELECT ", 7, true);
      var columns = new SqlHistory();
      columns.remember("c", "SELECT p.id, p.name FROM shop.couriers p");
      var run = columns.recentContinuations("c", "SELECT ");
      check(run.size() == 1, "The executed query continues SELECT: " + run);
      check(PredictionPipeline.withHabits(star, at, true, List.of()) == star, "Nothing executed: * FROM");
      check(PredictionPipeline.withHabits(star, at, false, run) == null, "Typing is left to the learned statement");
      var rows = PredictionPipeline.withHabits(star, at, true, run);
      check(rows.size() == 2 && rows.getFirst().suffix().startsWith("p.id") && rows.getLast().suffix().startsWith("*"),
         "The habit leads the list, * FROM stays in it: " + rows);
      columns.remember("c", "SELECT * FROM shop.parcels");
      run = columns.recentContinuations("c", "SELECT ");
      check(PredictionPipeline.withHabits(star, at, false, run) == star, "SELECT * is a habit too");
      check(PredictionPipeline.withHabits(star, at, true, run).getFirst() == star.getFirst(), "and then leads the list");
      var other = SqlCompletionContext.analyzeStatement("SEL", 3, true);
      check(PredictionPipeline.withHabits(star, other, false, run) == star, "Other openings are left alone");
   }

   /** A learned line is dropped only when loaded metadata proves that a name of it no longer exists. */
   private static void gone() {
      java.util.function.Function<SqlCompletionContext.Target, MetadataSuggestions.Result> loaded = target -> {
         if (target.tableSearch()) return new MetadataSuggestions.Result(List.of(), List.of("couriers", "parcels"), null, true);
         boolean known = target.relation().table().text().equalsIgnoreCase("couriers");
         return new MetadataSuggestions.Result(List.of(), known ? List.of("id", "name") : List.of(), null, known);
      };
      for (String sql : List.of("SELECT p.old FROM shop.couriers p", "SELECT id FROM old_table",
            "SELECT p.id FROM couriers p JOIN old_table o ON o.id = p.id", "SELECT p.id FROM couriers p WHERE p.old = 1",
            "SELECT id FROM couriers WHERE EXISTS (SELECT id FROM parcels) AND EXISTS (SELECT id FROM old_table)",
            "SELECT p.id FROM couriers p, shop.old_table o", "SELECT p.id + p.old FROM couriers p",
            "SELECT id FROM couriers p WHERE id <> p.old", "SELECT count(p.old) FROM couriers p", "SELECT (p.id + (p.old)) FROM couriers p", "SELECT EXTRACT(YEAR FROM p.old) FROM couriers p",
            "SELECT q.any FROM parcels q WHERE EXISTS (SELECT 1 FROM couriers p WHERE lower(p.old) = 'x')"))
         check(SqlCompletionContext.namesGone(sql, "starrocks", false, loaded), "Gone: " + sql);
      for (String sql : List.of("SELECT p.\"ID\" FROM couriers p", "SELECT id FROM shop.old_table", "SELECT p.old FROM couriers p"))
         check(SqlCompletionContext.namesGone(sql, "postgresql", false, loaded), "Gone on PostgreSQL: " + sql);
      check(!SqlCompletionContext.namesGone("SELECT o.id FROM old_table o", "postgresql", false, target -> target.tableSearch() ? loaded.apply(target)
         : new MetadataSuggestions.Result(List.of(), List.of(), null, true)), "The table can stand in another schema of the search path");
      for (String sql : List.of("SELECT id, NAME FROM couriers", "SELECT p.id FROM shop.couriers p", "SELECT couriers.id FROM couriers",
            "SELECT EXTRACT(YEAR FROM created_at) FROM couriers", "SELECT TRIM(BOTH FROM name) FROM couriers",
            "SELECT id FROM couriers WHERE name IS DISTINCT FROM other", "SELECT anything FROM parcels",
            "SELECT SESSION_USER FROM couriers", "SELECT SQL_CALC_FOUND_ROWS id FROM couriers", "SELECT count(id) AS n, CURRENT_DATE FROM couriers", "SELECT p.id FROM",
            "WITH c AS (SELECT id AS x FROM couriers) SELECT c.x FROM c", "SELECT s.y FROM (SELECT id AS y FROM couriers) s",
            "SELECT p.id FROM couriers p, parcels q WHERE q.any = p.id",
            "SELECT p.id FROM couriers p JOIN p.parcels q ON p.id = q.id", "SELECT p.id FROM couriers p, p.parcels q",
            "SELECT x.id FROM (WITH c AS (SELECT id FROM couriers) SELECT id FROM c) x",
            "WITH c(a, b) AS (SELECT id, name FROM couriers) SELECT id FROM parcels UNION SELECT a FROM c",
            "SELECT p.id FROM couriers p, parcels q FOR SHARE OF p, q",
            "INSERT INTO couriers (id, name) SELECT id, name FROM parcels ON DUPLICATE KEY UPDATE name = VALUES(name), id = 1",
            "SELECT p.id::p.mytype FROM couriers p", "SELECT CAST(p.id AS p.mytype) FROM couriers p", "SELECT p.name COLLATE p.mine FROM couriers p",
            "SELECT p.id FROM couriers p FOR UPDATE OF p", "SELECT p.id INTO fresh FROM couriers p", "SELECT p.id INTO TEMP fresh FROM couriers p",
            "INSERT INTO couriers SELECT q.any FROM parcels q ON CONFLICT (id) DO UPDATE SET name = excluded.name",
            "SELECT * FROM ROWS FROM (generate_series(1, 2)) x", "SELECT t.u FROM couriers p, unnest(p.name) AS t(u)",
            "SELECT p.id FROM (couriers p JOIN parcels q ON p.id = q.id)", "SELECT substring(p.name FROM p.id) FROM couriers p",
            "SELECT row_number() OVER w FROM couriers p WINDOW w AS (PARTITION BY p.id ORDER BY p.name)",
            "SELECT shop.couriers.id FROM shop.couriers", "SELECT p.id FROM couriers p USE INDEX (ix) WHERE p.id = 1",
            "SELECT p.x FROM couriers AS p(x, y)", "SELECT p.id FROM other.analytics.events p",
            "SELECT p.\"id\", p.ID FROM couriers p", "SELECT id FROM ONLY couriers", "SELECT couriers.id, p.old FROM ONLY couriers p", "SELECT 1 FROM dual", "SELECT relname FROM pg_class",
            "SELECT p.ctid, count(p.id) FROM couriers p", "SELECT EXTRACT(YEAR FROM p.name) FROM couriers p",
            "SELECT p.id FROM couriers p WHERE EXISTS (SELECT 1 FROM ONLY parcels p WHERE p.old = 1)"))
         for (String dialect : List.of("starrocks", "postgresql"))
            check(!SqlCompletionContext.namesGone(sql, dialect, false, loaded), dialect + ", still valid or unknown: " + sql);
      java.util.function.Function<SqlCompletionContext.Target, MetadataSuggestions.Result> odd =
         target -> new MetadataSuggestions.Result(List.of(), List.of("\"a\"\"b\"", "`c``d`"), null, true);
      check(!SqlCompletionContext.namesGone("SELECT p.\"a\"\"b\", p.`c``d` FROM couriers p", "postgresql", false, odd), "A quote inside a name");
      check(SqlCompletionContext.namesGone("SELECT p.\"ab\" FROM couriers p", "postgresql", false, odd), "Another name without it");
      java.util.function.Function<SqlCompletionContext.Target, MetadataSuggestions.Result> upper =
         target -> new MetadataSuggestions.Result(List.of(), target.tableSearch() ? List.of("couriers") : List.of("\"ID\"", "Name"), null, true);
      check(SqlCompletionContext.namesGone("SELECT p.id FROM couriers p", "postgresql", false, upper), "PostgreSQL reads id, not \"ID\"");
      check(!SqlCompletionContext.namesGone("SELECT p.\"ID\", p.NAME, p.\"Name\" FROM couriers p", "postgresql", false, upper), "Names that are listed");
      check(!SqlCompletionContext.namesGone("SELECT p.id FROM couriers p", "starrocks", false, upper), "Case does not matter elsewhere");
      check(SqlCompletionContext.namesGone("SELECT id FROM Couriers", "mysql", true, loaded)
         && !SqlCompletionContext.namesGone("SELECT ID FROM couriers p WHERE p.ID = 1", "mysql", true, loaded), "Tables by case, columns not");
      check(!SqlCompletionContext.namesGone("SELECT p.`ID` FROM couriers p", "mysql", false, loaded), "MySQL and StarRocks ignore the case of a quoted column");
      check(!SqlCompletionContext.namesGone("SELECT old FROM old_table", "mysql", false,
         target -> new MetadataSuggestions.Result(List.of(), List.of(), null, false)), "Nothing loaded proves nothing");
   }

   /** A temporary table hides the permanent one of the same name, whose columns prove nothing about it. */
   private static void temporary() {
      var temp = new TempRelations();
      Object session = new Object();
      temp.executed(session, "CREATE TEMPORARY TABLE couriers (temp_only int)", true);
      java.util.function.Function<SqlCompletionContext.Target, MetadataSuggestions.Result> permanent = target ->
         new MetadataSuggestions.Result(List.of(), target.tableSearch() ? List.of("couriers") : List.of("id"), null, true);
      String learned = "SELECT p.temp_only FROM couriers p";
      check(SqlCompletionContext.namesGone(learned, "postgresql", false, permanent), "Not a column of the permanent table");
      check(!SqlCompletionContext.namesGone(learned, "mysql", false,
         target -> MetadataSuggestions.withTemporary(temp, session, target, null, permanent.apply(target))), "A column of the temporary table");
   }

   /** A full history of long non-Latin lines must be readable again: a refused file loses everything learned. */
   private static void longestFile() throws java.io.IOException {
      var directory = java.nio.file.Files.createTempDirectory("sql-ghost-lines-");
      var path = directory.resolve("learned-sql.tsv");
      try {
         String scope = "\u8868".repeat(1024);
         var rows = new java.util.ArrayList<SqlHistory.Learned>();
         for (int i = 0; i < SqlHistory.MAX_ENTRIES; i++)
            rows.add(new SqlHistory.Learned(scope, (i + "\u5217").concat("\u5217".repeat(512)).substring(0, 512), 1000, 1000, true));
         var file = new HistoryFile(path);
         file.write(rows);
         check(file.read().size() == rows.size(), "The largest valid history is read back");
      } finally {
         java.nio.file.Files.deleteIfExists(path);
         java.nio.file.Files.deleteIfExists(directory);
      }
   }

   private static void check(boolean condition, String message) {
      if (!condition) throw new AssertionError(message);
   }
}
