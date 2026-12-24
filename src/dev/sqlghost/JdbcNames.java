package dev.sqlghost;

import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class JdbcNames {
   private static final String[] TABLE_TYPES = new String[]{"TABLE", "BASE TABLE", "VIEW", "MATERIALIZED VIEW", "FOREIGN TABLE"};
   /** #54: a bucket starting with this marker looks up tables and views whose name contains the rest. */
   static final String CONTAINS = "\u0001";
   /** 3.1.1 (#68): this bucket loads the schemas (or catalogs, where the driver has no schemas) of the connection. */
   static final String SCHEMAS = "\u0002";
   private static final Pattern UNQUOTED = Pattern.compile("[\\p{L}_][\\p{L}\\p{M}\\p{N}_$]*");

   /** #152: JDBC metadata requests sent, by kind; "otherCase" and "retry" are the repeats among them. */
   private static final java.util.Map<String, java.util.concurrent.atomic.LongAdder> REQUESTS = new java.util.concurrent.ConcurrentHashMap<>();

   static void count(String kind) {
      REQUESTS.computeIfAbsent(kind, ignored -> new java.util.concurrent.atomic.LongAdder()).increment();
   }

   static java.util.Map<String, Long> requests() {
      var counts = new java.util.TreeMap<String, Long>();
      REQUESTS.forEach((kind, count) -> counts.put(kind, count.sum()));
      return counts;
   }

   /** The whole table list of a schema, kept so that every later prefix is answered in memory. */
   static final int LISTING = 20_000;

   static List<String> read(DatabaseMetaData var0, String var1, String var2, SqlCompletionContext.Target var3, String var4) throws SQLException {
      return load(var0, var1, var2, var3, var4).names();
   }

   static CompletionCache.Loaded load(DatabaseMetaData metadata, String catalog, String schema, SqlCompletionContext.Target target, String bucket) throws SQLException {
      boolean[] complete = {false};
      if (bucket.startsWith(SCHEMAS)) {
         String fragment = bucket.substring(SCHEMAS.length());
         if (metadata.getDatabaseProductName().equalsIgnoreCase("PostgreSQL")) {
            if (catalog != null && !sameScope(metadata, catalog, metadata.getConnection().getCatalog())) {
               return new CompletionCache.Loaded(List.of(), false);
            }
            return postgresSchemas(metadata, fragment);
         }
         if (!fragment.isEmpty()) return schemasMatching(metadata, catalog, fragment);
         return new CompletionCache.Loaded(schemas(metadata, catalog, complete), complete[0]);
      }
      boolean[] partial = {false};
      var names = read(metadata, catalog, schema, target, bucket, complete, partial);
      return new CompletionCache.Loaded(names, complete[0], partial[0], true);
   }

   private static List<String> read(DatabaseMetaData var0, String var1, String var2, SqlCompletionContext.Target var3,
         String var4, boolean[] complete, boolean[] partial) throws SQLException {
      SqlCompletionContext.Relation var5 = var3.relation();
      SqlCompletionContext.Name var6 = var5 == null ? null : var5.catalog();
      SqlCompletionContext.Name var7 = var5 == null ? var3.schema() : var5.schema();
      String var8 = var6 == null ? var1 : identifier(var0, var6);
      String var9 = var7 == null ? var2 : identifier(var0, var7);
      if (var7 != null && var6 == null && !var0.supportsSchemasInTableDefinitions() && var0.supportsCatalogsInTableDefinitions()) {
         var8 = var9;
         var9 = null;
      }

      boolean contains = var4.startsWith(CONTAINS) && var5 == null;
      if (var4.startsWith(CONTAINS)) var4 = var4.substring(CONTAINS.length());
      String anywhere = contains ? "%" : "";
      int cap = var5 == null && var4.isEmpty() && !contains && SqlCompletionContext.openQuote(var3.prefix()) == 0 ? LISTING : CompletionCache.MAX_NAMES;
      if ((var9 != null || !var0.supportsSchemasInTableDefinitions()) && (var8 != null || !var0.supportsCatalogsInTableDefinitions())) {
         String var10 = var5 == null ? null : identifier(var0, var5.table());
         String var11 = identifier(var0, new SqlCompletionContext.Name(var4, SqlCompletionContext.openQuote(var3.prefix()) != 0));
         String var12 = var0.getDatabaseProductName();
         if (var12.equalsIgnoreCase("SQLite") && var10 == null && var0.getDatabaseMinorVersion() >= 37) {
            String var33 = "SELECT name FROM pragma_table_list WHERE schema = ? AND type IN ('table','view','virtual') AND name NOT LIKE 'sqlite!_%' ESCAPE '!' AND name LIKE ? ESCAPE '!' ORDER BY name LIMIT ?";

            List var40;
            try (PreparedStatement var36 = var0.getConnection().prepareStatement(var33)) {
               var36.setString(1, var9 != null ? var9 : (var8 != null ? var8 : "main"));
               var36.setString(2, anywhere + literalPattern(var11, "!") + "%");
               var40 = boundedNames(var36, var0, 3, SqlCompletionContext.openQuote(var3.prefix()) != 0, complete, cap);
            }

            return var40;
         } else if (var12.equalsIgnoreCase("SQLite") && var10 != null) {
            String var32 = "SELECT name FROM pragma_table_xinfo(?, ?) WHERE hidden <> 1 AND name LIKE ? ESCAPE '!' ORDER BY cid LIMIT ?";

            List var39;
            try (PreparedStatement var35 = var0.getConnection().prepareStatement(var32)) {
               var35.setString(1, var10);
               var35.setString(2, var9 != null ? var9 : var8);
               var35.setString(3, literalPattern(var11, "!") + "%");
               var39 = boundedNames(var35, var0, 4, SqlCompletionContext.openQuote(var3.prefix()) != 0, complete);
            }

            return var39;
         } else if (var12.equalsIgnoreCase("PostgreSQL") && var9 != null) {
            String var31 = var10 == null
               ? "SELECT c.relname FROM pg_catalog.pg_class c JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = ? AND c.relkind IN ('r','p','v','m','f') AND c.relname LIKE ? ESCAPE '!' ORDER BY c.relname LIMIT ?"
               : "SELECT a.attname FROM pg_catalog.pg_attribute a JOIN pg_catalog.pg_class c ON c.oid = a.attrelid JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = ? AND c.relname = ? AND a.attnum > 0 AND NOT a.attisdropped AND a.attname LIKE ? ESCAPE '!' ORDER BY a.attnum LIMIT ?";

            List var41;
            try (PreparedStatement var34 = var0.getConnection().prepareStatement(var31)) {
               var34.setQueryTimeout(2);
               var34.setString(1, var9);
               int var37 = 2;
               if (var10 != null) {
                  var34.setString(var37++, var10);
               }

               var34.setString(var37++, (var10 == null ? anywhere : "") + literalPattern(var11, "!") + "%");
               var41 = boundedNames(var34, var0, var37, SqlCompletionContext.openQuote(var3.prefix()) != 0, complete, cap);
            }

            return var41;
         } else {
            String var13 = var0.getSearchStringEscape();
            String var14 = var9 == null ? null : literalPattern(var9, var13);
            if (var9 != null && var14 == null) {
               return List.of();
            } else {
               String var15 = literalPattern(var11, var13);
               if (var15 == null) {
                  return List.of();
               } else {
                  String var16 = var15 + "%";
                  String var17 = var10 == null ? anywhere + var16 : literalPattern(var10, var13);
                  if (var17 == null) {
                     return List.of();
                  } else {
                     ArrayList var18 = new ArrayList(Math.min(cap, 96));
                     var seen = new java.util.HashSet<String>();
                     int var19 = 0;
                     boolean full = false, caseIgnored = false;
                     // #154: a server that keeps identifier case may also match patterns case-sensitively (StarRocks), so a
                     // table typed in the other case is asked for too.
                     // shortcut: MixedCase names still need their own case, until a driver offers a case-insensitive search.
                     var patterns = var5 != null || SqlCompletionContext.openQuote(var3.prefix()) != 0 || var4.isEmpty()
                           || var0.storesUpperCaseIdentifiers() || var0.storesLowerCaseIdentifiers() ? List.of(var17)
                        : java.util.stream.Stream.of(
                              var3.prefix().chars().anyMatch(Character::isUpperCase) ? var17.toUpperCase(Locale.ROOT) : var17,
                              var17.toUpperCase(Locale.ROOT), var17.toLowerCase(Locale.ROOT),
                              contains ? capitalized(var17) : var17).distinct().toList();

                     for (String pattern : patterns) {
                        // A prefix lookup that answered needs no other case; a fragment may match names in both.
                        // #159: the capitalized spelling (mast -> Master) is asked only when nothing else matched.
                        // shortcut: a fragment spanning two capitalized words is still missed.
                        if (caseIgnored || !var18.isEmpty() && (!contains || pattern.equals(capitalized(var17)))) break;
                        // #162: a newer lookup is waiting; the other spellings are asked when this one is wanted again.
                        if (!pattern.equals(patterns.getFirst()) && CompletionCache.superseded()) {
                           partial[0] = true;
                           break;
                        }
                        var19 = 0;
                        count(var5 == null ? "tables" : "columns");
                        if (!pattern.equals(patterns.getFirst())) count("otherCase");
                        try (ResultSet var20 = var5 == null ? var0.getTables(var8, var14, pattern, TABLE_TYPES) : var0.getColumns(var8, var14, var17, var16)) {
                           while (var18.size() < cap && var19 < (cap > CompletionCache.MAX_NAMES ? cap : 192) && var20.next()) {
                              var19++;
                              String var21 = var20.getString("TABLE_NAME");
                              String var22 = var5 == null ? var21 : var20.getString("COLUMN_NAME");
                              String shown = spelling(var0, var22, SqlCompletionContext.openQuote(var3.prefix()) != 0);
                              if (shown != null
                                 && (contains ? var22.toLowerCase(java.util.Locale.ROOT).contains(var4.toLowerCase(java.util.Locale.ROOT))
                                    : var22.regionMatches(true, 0, var4, 0, var4.length()))
                                 && (var9 == null || sameScope(var0, var9, var20.getString("TABLE_SCHEM")))
                                 && (var8 == null || sameScope(var0, var8, var20.getString("TABLE_CAT")))
                                 && (var10 == null || sameScope(var0, var10, var21))) {
                                 if (seen.add(shown)) var18.add(shown);
                                 // A name matched in another case proves the server ignores case: one request is enough.
                                 caseIgnored |= pattern.equals(patterns.getFirst())
                                 && !var22.contains(pattern.equals(var17) ? var4 : var4.toUpperCase(Locale.ROOT));
                              }
                           }
                        }
                        full |= var18.size() >= cap || var19 >= (cap > CompletionCache.MAX_NAMES ? cap : 192);
                     }

                     complete[0] = !full && !partial[0];
                     return var18;
                  }
               }
            }
         }
      } else {
         return List.of();
      }
   }

   /** {@code %mast%} -> {@code %Mast%}. */
   private static String capitalized(String pattern) {
      for (int i = 0; i < pattern.length(); i++)
         if (Character.isLetter(pattern.charAt(i))) return pattern.substring(0, i)
            + Character.toUpperCase(pattern.charAt(i)) + pattern.substring(i + 1).toLowerCase(Locale.ROOT);
      return pattern;
   }

   private static List<String> boundedNames(PreparedStatement var0, DatabaseMetaData var1, int var2, boolean quoted, boolean[] complete) throws SQLException {
      return boundedNames(var0, var1, var2, quoted, complete, CompletionCache.MAX_NAMES);
   }

   private static List<String> boundedNames(PreparedStatement var0, DatabaseMetaData var1, int var2, boolean quoted, boolean[] complete, int cap) throws SQLException {
      count("query");
      var0.setInt(var2, cap);
      ArrayList var3 = new ArrayList(Math.min(cap, 96));
      int visited = 0;

      try (ResultSet var4 = var0.executeQuery()) {
         while (var3.size() < cap && var4.next()) {
            visited++;
            String var5 = var4.getString(1);
            String shown = spelling(var1, var5, quoted);
            if (shown != null) var3.add(shown);
         }
      }

      complete[0] = visited < cap;
      return var3;
   }

   private static CompletionCache.Loaded postgresSchemas(DatabaseMetaData metadata, String fragment) throws SQLException {
      String sql = """
            SELECT nspname FROM pg_catalog.pg_namespace
            WHERE nspname !~ '^pg_(toast|temp)(_|$)'
              AND lower(nspname) LIKE lower(?) ESCAPE '!'
            ORDER BY CASE WHEN lower(nspname) = lower(?) THEN 0
                          WHEN lower(nspname) LIKE lower(?) ESCAPE '!' THEN 1 ELSE 2 END, nspname
            LIMIT ?
            """;
      var names = new ArrayList<String>();
      try (var statement = metadata.getConnection().prepareStatement(sql)) {
         String pattern = literalPattern(fragment, "!");
         statement.setQueryTimeout(2);
         statement.setString(1, "%" + pattern + "%");
         statement.setString(2, fragment);
         statement.setString(3, pattern + "%");
         statement.setInt(4, CompletionCache.MAX_NAMES + 1);
         count("schemas");
         try (var rows = statement.executeQuery()) {
            while (rows.next()) {
               if (names.size() == CompletionCache.MAX_NAMES) return new CompletionCache.Loaded(names, false);
               String name = rows.getString(1);
               names.add(canInsert(metadata, name, false) ? name : "\"" + name.replace("\"", "\"\"") + "\"");
            }
         }
      }
      return new CompletionCache.Loaded(names, true);
   }

   /**
    * 3.1.1 (#68): at most 96 schema names in insertable spelling (quoted where an unquoted name would change), from the
    * driver's metadata only: SQLite attached databases, otherwise schemas, or catalogs where the driver has no schemas.
    */
   static List<String> schemas(DatabaseMetaData metadata, String catalog, boolean[] complete) throws SQLException {
      var names = new ArrayList<String>();
      count("schemas");
      int visited = 0;
      boolean sqlite = metadata.getDatabaseProductName().equalsIgnoreCase("SQLite");
      boolean catalogs = !sqlite && !metadata.supportsSchemasInTableDefinitions() && metadata.supportsCatalogsInTableDefinitions();
      try (var statement = sqlite ? metadata.getConnection().prepareStatement("SELECT name FROM pragma_database_list WHERE name <> 'temp' ORDER BY seq") : null;
           ResultSet rows = sqlite ? statement.executeQuery() : catalogs ? metadata.getCatalogs() : metadata.getSchemas(catalog, null)) {
         while (names.size() < 96 && visited < 192 && rows.next()) {
            visited++;
            String name = rows.getString(sqlite ? "name" : catalogs ? "TABLE_CAT" : "TABLE_SCHEM");
            if (name == null || name.length() > 128) continue;
            names.add(canInsert(metadata, name, false) ? name : "\"" + name.replace("\"", "\"\"") + "\"");
         }
         complete[0] = names.size() < 96 && visited < 192 && !rows.next();
      }
      return names;
   }

   /** Rows read at most by a client-side fragment scan; beyond it the result is marked incomplete. */
   static final int SCAN_LIMIT = 20_000;

   /**
    * #68 for every driver: schema (or catalog) names containing {@code fragment}, a literal case-insensitive substring,
    * exact and prefix matches first, at most 96. Drivers that fold identifiers filter on the server with
    * {@code getSchemas(catalog, pattern)}; otherwise the driver's list is scanned, bounded by {@link #SCAN_LIMIT}.
    */
   static CompletionCache.Loaded schemasMatching(DatabaseMetaData metadata, String catalog, String fragment) throws SQLException {
      String typed = fragment.toLowerCase(Locale.ROOT);
      boolean sqlite = metadata.getDatabaseProductName().equalsIgnoreCase("SQLite");
      boolean catalogs = !sqlite && !metadata.supportsSchemasInTableDefinitions() && metadata.supportsCatalogsInTableDefinitions();
      String escape = metadata.getSearchStringEscape();
      String pattern = null;
      if (!sqlite && !catalogs && escape != null && !escape.isEmpty()
            && (metadata.storesLowerCaseIdentifiers() || metadata.storesUpperCaseIdentifiers())) {
         String folded = metadata.storesUpperCaseIdentifiers() ? fragment.toUpperCase(Locale.ROOT) : typed;
         pattern = "%" + literalPattern(folded, escape) + "%";
      }
      var matches = new ArrayList<String>();
      int visited = 0;
      boolean scanned;
      count("schemas");
      try (var statement = sqlite ? metadata.getConnection().prepareStatement("SELECT name FROM pragma_database_list WHERE name <> 'temp' ORDER BY seq") : null;
           ResultSet rows = sqlite ? statement.executeQuery() : catalogs ? metadata.getCatalogs() : metadata.getSchemas(catalog, pattern)) {
         while (visited < SCAN_LIMIT && rows.next()) {
            visited++;
            String name = rows.getString(sqlite ? "name" : catalogs ? "TABLE_CAT" : "TABLE_SCHEM");
            if (name != null && name.length() <= 128 && name.toLowerCase(Locale.ROOT).contains(typed)) matches.add(name);
         }
         scanned = visited < SCAN_LIMIT || !rows.next();
      }
      matches.sort(java.util.Comparator.<String>comparingInt(name -> name.equalsIgnoreCase(fragment) ? 0
            : name.toLowerCase(Locale.ROOT).startsWith(typed) ? 1 : 2).thenComparing(String.CASE_INSENSITIVE_ORDER));
      var names = new ArrayList<String>();
      for (String name : matches.subList(0, Math.min(matches.size(), CompletionCache.MAX_NAMES))) {
         String shown = canInsert(metadata, name, false) ? name : doubleQuoted(metadata, name);
         if (shown != null) names.add(shown);
      }
      return new CompletionCache.Loaded(names, scanned && matches.size() <= CompletionCache.MAX_NAMES);
   }

   /**
    * #73: how a name is listed. A name that can be inserted as typed is listed as is; one that needs quoting (spaces, a
    * folded case, a leading digit) is listed in quoted spelling, so an unquoted prefix still finds it. Null: not usable.
    */
   static String spelling(DatabaseMetaData metadata, String name, boolean quoted) throws SQLException {
      if (canInsert(metadata, name, quoted)) return name;
      return name == null || name.length() > 128 || name.isEmpty() ? null : doubleQuoted(metadata, name);
   }

   /**
    * The double-quoted spelling of a name, only where the driver quotes identifiers with double quotes. Where it uses a
    * backtick (MySQL without ANSI_QUOTES) or nothing, a double-quoted name would be a string literal or invalid, so the
    * name is not offered (Codex P1 on #122).
    */
   static String doubleQuoted(DatabaseMetaData metadata, String name) throws SQLException {
      if (!"\"".equals(metadata.getIdentifierQuoteString())) return null;
      return "\"" + name.replace("\"", "\"\"") + "\"";
   }

   private static boolean canInsert(DatabaseMetaData var0, String var1, boolean quoted) throws SQLException {
      if (quoted) return var1 != null && var1.length() <= 128;
      return var1 != null
         && var1.length() <= 128
         && UNQUOTED.matcher(var1).matches()
         && var1.equals(identifier(var0, new SqlCompletionContext.Name(var1, false)));
   }

   private static boolean sameScope(DatabaseMetaData var0, String var1, String var2) throws SQLException {
      return var1.equals(var2) || var2 != null && !var0.storesUpperCaseIdentifiers() && !var0.storesLowerCaseIdentifiers() && var1.equalsIgnoreCase(var2);
   }

   static String literalPattern(String var0, String var1) {
      if (var1 != null && !var1.isEmpty()) {
         return var0.replace(var1, var1 + var1).replace("%", var1 + "%").replace("_", var1 + "_");
      } else {
         return var0.indexOf(95) < 0 && var0.indexOf(37) < 0 ? var0 : null;
      }
   }

   private static String identifier(DatabaseMetaData var0, SqlCompletionContext.Name var1) throws SQLException {
      if (var1.quoted()) {
         return var1.text();
      } else if (var0.storesLowerCaseIdentifiers()) {
         return var1.text().toLowerCase(Locale.ROOT);
      } else {
         return var0.storesUpperCaseIdentifiers() ? var1.text().toUpperCase(Locale.ROOT) : var1.text();
      }
   }

   static String suffix(List<String> var0, String var1) {
      return suffix(var0, var1, null);
   }

   static String suffix(List<String> var0, String var1, String var2) {
      return suffixes(var0, var1, var2).stream().findFirst().orElse("");
   }

   static List<String> suffixes(List<String> var0, String var1, String var2) {
      return suffixes(var0, var1, var2, 8);
   }

   static List<String> suffixes(List<String> var0, String var1, String var2, int var3) {
      ArrayList var4 = new ArrayList();

      for (String var6 : var0) {
         if (var6.length() > var1.length() && var6.regionMatches(SqlCompletionContext.openQuote(var1) == 0, 0, var1, 0, var1.length())) {
            var4.add(var6.substring(var1.length()));
         }
      }

      var4.sort(
         Comparator.<String, Boolean>comparing(var1x -> !var1x.equalsIgnoreCase(var2))
            .thenComparingInt(String::length)
            .thenComparing(String.CASE_INSENSITIVE_ORDER)
      );
      return var4.stream().distinct().limit(var3).toList();
   }
}
