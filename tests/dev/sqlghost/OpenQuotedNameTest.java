package dev.sqlghost;

import java.util.List;
import java.util.Map;

/** #173, #174: a name typed inside an open (or auto-closed) identifier quote is completed and closed; a string is not a name. */
public final class OpenQuotedNameTest {
   private static final List<String> NAMES = List.of("payload_body", "payer");

   public static void main(String[] args) throws Exception {
      for (String[] dialect : new String[][] {{"starrocks", "`"}, {"mysql", "`"}, {"postgresql", "\""}, {"sqlite", "\""}, {"sqlserver", "["}, {"mssql", "["}}) {
         String q = dialect[1], end = q.equals("[") ? "]" : q;
         // One relation after an alias, unqualified, a table name; each with and without the editor's closing quote.
         for (String marked : List.of("SELECT * FROM s.t r WHERE r.Qpayl|", "SELECT * FROM s.t r WHERE r.Qpayl|Q",
               "SELECT Qpayl| FROM s.t r", "SELECT Qpayl|Q FROM s.t r", "SELECT * FROM s.Qpayl|", "SELECT * FROM s.Qpayl|Q"))
            offers(marked.replaceFirst("Q", java.util.regex.Matcher.quoteReplacement(q)).replace("Q", end), dialect[0], "oad_body" + end);
         // Several relations.
         String several = "SELECT * FROM s.t a, s.u b WHERE " + q + "payl";
         var sources = SqlCompletionContext.listSources(several, several.length(), dialect[0]);
         check(sources != null, dialect[0] + " sources of " + several);
         var rows = CompletionChoices.sourceColumns(sources, List.of(NAMES, List.of("id")), 8);
         check(rows.size() == 1 && rows.getFirst().suffix().equals(q + "payload_body" + end) && rows.getFirst().replace() == 5,
            dialect[0] + " source rows " + rows);
         // Strings and closed names stay as they are.
         for (String marked : List.of("SELECT * FROM s.t r WHERE r.x = 'payl|", "SELECT * FROM s.t r WHERE r.x = 'Qpayl|",
               "SELECT * FROM s.t r WHERE r.QpaylE|"))
            check(rows(marked.replace("Q", q).replace("E", end), dialect[0]).stream().noneMatch(row -> row.insertion().startsWith("oad_body")),
               "offered in " + marked.replace("Q", q));
      }
      // The other quote is not an identifier quote: on StarRocks and MySQL "..." is a string.
      for (String dialect : List.of("starrocks", "mysql")) {
         check(rows("SELECT * FROM s.t r WHERE r.x = \"payl|", dialect).isEmpty(), dialect + " string as a name");
         check(rows("SELECT * FROM s.t r WHERE r.x = \"payl|\"", dialect).isEmpty(), dialect + " auto-closed string as a name");
      }
      check(rows("SELECT * FROM s.t r WHERE r.`payl|", "postgresql").isEmpty(), "backtick is not a PostgreSQL quote");

      // #174: `]` is written `]]` inside a bracket name, and brackets mean nothing to other dialects.
      check(SqlCompletionContext.analyzeStatement("SELECT [a]] FROM s.t r", 11, true, "sqlserver").target().prefix().equals("[a]]"), "escaped prefix");
      var two = SqlCompletionContext.listSources("SELECT * FROM s.t a, s.u b WHERE [a", 35, "sqlserver");
      var escaped = new SqlCompletionContext.Sources("[a", two.sources());
      var odd = CompletionChoices.sourceColumns(escaped, List.of(List.of("a]b"), List.of("id")), 8);
      check(odd.size() == 1 && odd.getFirst().suffix().equals("[a]]b]") && odd.getFirst().replace() == 2, "escaped " + odd);
      for (String dialect : List.of("postgresql", "mysql", "sqlite", "starrocks")) {
         for (String marked : List.of("SELECT * FROM s.t r WHERE r.tags[payl|", "SELECT * FROM s.t r WHERE r.tags[payl|]",
               "SELECT * FROM s.t r WHERE [payl|", "SELECT * FROM s.t r WHERE r.[payl|]"))
            check(rows(marked, dialect).isEmpty(), dialect + " bracket as a name: " + marked);
         check(SqlCompletionContext.listSources("SELECT * FROM s.t a, s.u b WHERE [payl", 38, dialect) == null, dialect + " sources");
         check(!CompletionChoices.closesOpenQuote("WHERE tags[payl", "]", dialect), dialect + " subscript bracket replaced");
      }
      check(CompletionChoices.closesOpenQuote("WHERE r.[payl", "]", "sqlserver")
         && CompletionChoices.closesOpenQuote("WHERE r.[a]]", "]", "sqlserver"), "auto-closed bracket kept");
      check(!CompletionChoices.closesOpenQuote("WHERE r.[payl]", "]", "sqlserver")
         && !CompletionChoices.closesOpenQuote("WHERE x = '[payl", "]", "sqlserver"), "an unrelated bracket replaced");

      // Acceptance replaces the closing quote the editor added, and only that one.
      check(CompletionChoices.closesOpenQuote("WHERE r.`payl", "`", "mysql") && CompletionChoices.closesOpenQuote("WHERE r.\"payl", "\"", "mysql"),
         "auto-closed quote kept");
      check(!CompletionChoices.closesOpenQuote("WHERE r.payl", "`", "mysql") && !CompletionChoices.closesOpenQuote("`a` = r.", "`", "mysql")
         && !CompletionChoices.closesOpenQuote("WHERE r.`payl", " ", "mysql") && !CompletionChoices.closesOpenQuote("WHERE r.`payl", "", "mysql"),
         "an unrelated character replaced");

      // The lookup answers a backtick prefix in backtick spelling.
      try (var metadata = new MetadataSuggestions()) {
         var relation = new SqlCompletionContext.Relation(null, null, new SqlCompletionContext.Name("t", false));
         var done = new java.util.concurrent.CountDownLatch(1);
         metadata.cache.requestResult(new MetadataSuggestions.Lookup("ds", 1, null, null, relation, null, "", true),
            () -> new CompletionCache.Loaded(NAMES, true), done::countDown);
         done.await();
         var found = metadata.cached(new MetadataSuggestions.Scope("ds", 1, null, null),
            new SqlCompletionContext.Target(relation, null, "`", null)).names();
         check(found.contains("`payload_body`"), "lookup " + found);
         found = metadata.cached(new MetadataSuggestions.Scope("ds", 1, null, null),
            new SqlCompletionContext.Target(relation, null, "[", null)).names();
         check(found.contains("[payload_body]"), "lookup " + found);
      }
      System.out.println("OpenQuotedNameTest passed");
   }

   private static List<Recommendation> rows(String marked, String dialect) {
      int cursor = marked.indexOf('|');
      String sql = marked.substring(0, cursor) + marked.substring(cursor + 1);
      var analysis = SqlCompletionContext.analyzeStatement(sql, cursor, true, dialect);
      if (analysis == null || analysis.target() == null) return List.of();
      String typed = analysis.target().prefix();
      char q = SqlCompletionContext.openQuote(typed);
      // As the lookup spells names for this prefix.
      var names = NAMES.stream().map(name -> q == 0 ? name : SqlCompletionContext.quote(name, q)).toList();
      var context = new Recommendation.Context(1, 1, "c", dialect, "", "s", sql, cursor, typed, analysis, Familiarity.NONE, true,
         Long.MAX_VALUE);
      var batch = IdentifierProvider.names(names, List.of(), List.of(), IdentifierProvider.Arguments.NONE, false).provide(context);
      return SharedRanker.rank(context, Map.of("names", batch)).ranked();
   }

   private static void offers(String marked, String dialect, String insertion) {
      var rows = rows(marked, dialect);
      check(rows.stream().anyMatch(row -> row.insertion().equals(insertion) && row.replaced() == 0),
         dialect + " " + marked + " lacks " + insertion + ": " + rows.stream().map(Recommendation::insertion).toList());
   }

   private static void check(boolean ok, String message) {
      if (!ok) throw new AssertionError(message);
   }
}
