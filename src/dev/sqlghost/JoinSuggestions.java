package dev.sqlghost;

import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.regex.Pattern;

final class JoinSuggestions {
   private static final String ID = "[A-Za-z_][A-Za-z0-9_$]*";
   private static final String QUALIFIED = ID + "(?:\\." + ID + ")?";
   private static final Pattern QUERY = Pattern.compile(
      "(?is)^\\s*select\\s+[^;()'\"`]*?\\bfrom\\s+(" + QUALIFIED + ")(?:\\s+(?:as\\s+)?(" + ID +
      "))?\\s+(?:(?:inner|left|right|full|outer)\\s+)*join\\s+(" + QUALIFIED +
      ")(?:\\s+(?:as\\s+)?(" + ID + "))?\\s+on\\s+$");

   record Site(String leftSchema, String leftTable, String leftAlias, String rightSchema, String rightTable, String rightAlias) {
      Site(String leftTable, String leftAlias, String rightTable, String rightAlias) {
         this(null, leftTable, leftAlias, null, rightTable, rightAlias);
      }
   }

   static Site detect(String sql, int offset) {
      if (offset < 0 || offset > sql.length()) return null;
      String before = sql.substring(0, offset);
      if (before.contains("--") || before.contains("/*")) return null;
      var match = QUERY.matcher(before);
      if (!match.matches()) return null;
      String[] left = match.group(1).split("\\.");
      String[] right = match.group(3).split("\\.");
      String leftTable = left[left.length - 1];
      String rightTable = right[right.length - 1];
      return new Site(left.length == 2 ? left[0] : null, leftTable, match.group(2) == null ? leftTable : match.group(2),
         right.length == 2 ? right[0] : null, rightTable, match.group(4) == null ? rightTable : match.group(4));
   }

   record Query(List<Site> sites, String leftExpression) {}

   /** Comments before the statement, which the editor includes in the statement text. */
   private static final Pattern LEADING_COMMENTS = Pattern.compile("(?s)^(?:\\s*(?:--[^\\n]*(?:\\n|$)|/\\*.*?\\*/))+");

   static Query query(String sql) {
      sql = LEADING_COMMENTS.matcher(sql).replaceFirst("");
      var partial = Pattern.compile("(?is)^(.*\\bon\\s+)(" + ID + "\\." + ID + ")\\s*=\\s+$").matcher(sql);
      if (partial.matches()) {
         String base = partial.group(1);
         List<Site> sites = detectSites(base, base.length());
         return new Query(sites, partial.group(2));
      }
      return new Query(detectSites(sql, sql.length()), null);
   }
   /**
    * The predicate to show as automatic Ghost Text after {@code ON} (#18): only when the loaded metadata names exactly
    * one foreign key between the joined relation and the relations in scope. Several keys (roles, self-joins) and
    * name-similarity candidates alone abstain; the list (explicit request) still shows them all.
    */
   static String inlinePredicate(List<String> loaded, String leftExpression) {
      var keys = loaded.stream().filter(name -> name.startsWith("F:")).map(name -> name.substring(2).split("\t", 2)[0])
         .distinct().toList();
      return keys.size() == 1 ? rightSide(keys.getFirst(), leftExpression) : null;
   }

   static String rightSide(String condition, String leftExpression) {
      if (leftExpression == null) return condition;
      String[] sides = condition.split(" = ", -1);
      if (sides.length != 2 || condition.contains(" AND ")) return null;
      String first = sides[0].replace("\"", "").replace("`", "");
      String second = sides[1].replace("\"", "").replace("`", "");
      if (first.equalsIgnoreCase(leftExpression)) return sides[1];
      if (second.equalsIgnoreCase(leftExpression)) return sides[0];
      return null;
   }

   /**
    * Replaces the top-level SELECT projection with {@code *}: the JOIN pair depends only on FROM and JOIN, so
    * aggregates, comments, literals and quoted names in the projection must not hide it. Returns the text unchanged
    * when it does not start with SELECT or has no top-level FROM.
    */
   static String withoutProjection(String sql) {
      var select = Pattern.compile("(?is)^\\s*select\\s").matcher(sql);
      if (!select.lookingAt()) return sql;
      int depth = 0;
      for (int i = select.end(); i < sql.length(); i++) {
         char c = sql.charAt(i);
         if (c == '\'' || c == '"' || c == '`' || c == '[') {
            int end = sql.indexOf(c == '[' ? ']' : c, i + 1);
            while (end >= 0 && c != '[' && end + 1 < sql.length() && sql.charAt(end + 1) == c) end = sql.indexOf(c, end + 2);
            if (end < 0) return sql;
            i = end;
         } else if (c == '-' && sql.startsWith("--", i)) {
            int end = sql.indexOf('\n', i);
            if (end < 0) return sql;
            i = end;
         } else if (c == '/' && sql.startsWith("/*", i)) {
            int end = sql.indexOf("*/", i + 2);
            if (end < 0) return sql;
            i = end + 1;
         } else if (c == '(') depth++;
         else if (c == ')') { if (--depth < 0) return sql; }
         else if (c == ';') return sql;
         else if (depth == 0 && (c == 'f' || c == 'F') && sql.regionMatches(true, i, "from", 0, 4)
               && !Character.isJavaIdentifierPart(sql.charAt(i - 1))
               && (i + 4 == sql.length() || !Character.isJavaIdentifierPart(sql.charAt(i + 4))))
            return "SELECT * " + sql.substring(i);
      }
      return sql;
   }

   /** Returns pairs between each earlier relation and the newly joined table. */
   static List<Site> detectSites(String sql, int offset) {
      if (offset < 0 || offset > sql.length()) return List.of();
      String before = sql.substring(0, offset), projected = withoutProjection(before);
      if (!projected.equals(before)) return detectSites(projected, projected.length());
      Site simple = detect(sql, offset);
      if (simple != null) return List.of(simple);
      var chain = chainSites(before);
      if (!chain.isEmpty() || before.contains("--") || before.contains("/*") || before.indexOf(';') >= 0) return chain;
      // CTE statements, subqueries and comma lists: the scope analysis knows which relations are real tables (#29).
      var relations = SqlCompletionContext.joinRelations(before, before.length());
      if (relations.isEmpty()) return List.of();
      var joined = relations.getLast();
      List<Site> result = new ArrayList<>();
      for (var previous : relations.subList(0, relations.size() - 1))
         result.add(new Site(previous.schema(), previous.table(), previous.qualifier(), joined.schema(), joined.table(), joined.qualifier()));
      return List.copyOf(result);
   }

   private static List<Site> chainSites(String before) {
      if (before.contains("--") || before.contains("/*") || before.indexOf(';') >= 0
            || before.indexOf('(') >= 0 || before.indexOf(')') >= 0 || before.indexOf('\'') >= 0
            || before.indexOf('"') >= 0 || before.indexOf('`') >= 0) return List.of();
      var start = Pattern.compile("(?is)^\\s*select\\s+.*?\\bfrom\\s+(" + QUALIFIED + ")\\s+(?:as\\s+)?(" + ID + ")\\s+").matcher(before);
      if (!start.find()) return List.of();
      List<String[]> tables = new ArrayList<>();
      tables.add(new String[]{start.group(1), start.group(2)});
      int position = start.end();
      Pattern join = Pattern.compile("(?is)(?:(?:inner|left|right|full|outer)\\s+)*join\\s+(" + QUALIFIED + ")\\s+(?:as\\s+)?(" + ID + ")\\s+on\\s+");
      Pattern condition = Pattern.compile("(?is)" + ID + "\\." + ID + "\\s*=\\s*" + ID + "\\." + ID + "(?:\\s+and\\s+" + ID + "\\." + ID + "\\s*=\\s*" + ID + "\\." + ID + ")*\\s+");
      while (position < before.length()) {
         var part = join.matcher(before); part.region(position, before.length());
         if (!part.lookingAt()) return List.of();
         String[] next = {part.group(1), part.group(2)};
         position = part.end();
         if (position == before.length()) {
            List<Site> result = new ArrayList<>();
            for (String[] previous : tables) result.add(site(previous, next));
            return List.copyOf(result);
         }
         var predicate = condition.matcher(before); predicate.region(position, before.length());
         if (!predicate.lookingAt()) return List.of();
         position = predicate.end();
         tables.add(next);
      }
      return List.of();
   }
   private static Site site(String[] left, String[] right) {
      String[] a = left[0].split("\\."), b = right[0].split("\\.");
      return new Site(a.length == 2 ? a[0] : null, a[a.length - 1], left[1], b.length == 2 ? b[0] : null, b[b.length - 1], right[1]);
   }

   record ForeignKey(String condition, String name) {}

   static List<String> read(DatabaseMetaData metadata, String catalog, String schema, Site site) throws SQLException {
      return readNamed(metadata, catalog, schema, site).stream().map(ForeignKey::condition).distinct().toList();
   }

   static List<ForeignKey> readNamed(DatabaseMetaData metadata, String catalog, String schema, Site site) throws SQLException {
      Map<String, List<Column>> keys = new LinkedHashMap<>();
      String leftSchema = site.leftSchema() == null ? schema : fold(metadata, site.leftSchema());
      String rightSchema = site.rightSchema() == null ? schema : fold(metadata, site.rightSchema());
      collect(metadata, catalog, leftSchema, rightSchema, fold(metadata, site.leftTable()), fold(metadata, site.rightTable()), site.leftAlias(), site.rightAlias(), keys);
      collect(metadata, catalog, rightSchema, leftSchema, fold(metadata, site.rightTable()), fold(metadata, site.leftTable()), site.rightAlias(), site.leftAlias(), keys);
      List<ForeignKey> results = new ArrayList<>();
      for (var entry : keys.entrySet()) {
         List<Column> columns = entry.getValue();
         columns.sort(java.util.Comparator.comparingInt(Column::sequence));
         if (columns.isEmpty() || columns.stream().anyMatch(column -> column.condition() == null)) continue;
         List<String> conditions = new ArrayList<>();
         for (Column column : columns) conditions.add(column.condition());
         String name = entry.getKey().substring(entry.getKey().indexOf('/') + 1);
         results.add(new ForeignKey(String.join(" AND ", conditions), name));
      }
      return results.stream().distinct().toList();
   }

   /** Heuristic matches are kept separate from declared keys and never presented as certain. */
   static List<String> similar(DatabaseMetaData metadata, String catalog, String schema, Site site) throws SQLException {
      String leftSchema = site.leftSchema() == null ? schema : fold(metadata, site.leftSchema());
      String rightSchema = site.rightSchema() == null ? schema : fold(metadata, site.rightSchema());
      List<TypedColumn> left = columns(metadata, catalog, leftSchema, fold(metadata, site.leftTable()));
      List<TypedColumn> right = columns(metadata, catalog, rightSchema, fold(metadata, site.rightTable()));
      List<String> result = new ArrayList<>();
      for (TypedColumn l : left) for (TypedColumn r : right) {
         if (result.size() >= 12) break;
         if (compatible(l.type(), r.type()) && matches(l.name(), site.leftTable(), r.name(), site.rightTable())) {
            result.add(site.leftAlias() + "." + quote(metadata, l.name()) + " = " + site.rightAlias() + "." + quote(metadata, r.name()));
         }
      }
      return result;
   }
   private static List<TypedColumn> columns(DatabaseMetaData metadata, String catalog, String schema, String table) throws SQLException {
      String escape = metadata.getSearchStringEscape();
      String pattern = JdbcNames.literalPattern(table, escape);
      String schemaPattern = schema == null ? null : JdbcNames.literalPattern(schema, escape);
      if (pattern == null || schema != null && schemaPattern == null) return List.of();
      List<TypedColumn> result = new ArrayList<>();
      try (ResultSet rows = metadata.getColumns(catalog, schemaPattern, pattern, null)) {
         while (result.size() < 128 && rows.next()) {
            if (table.equalsIgnoreCase(rows.getString("TABLE_NAME"))) result.add(new TypedColumn(rows.getString("COLUMN_NAME"), rows.getInt("DATA_TYPE")));
         }
      }
      return result;
   }
   private static boolean matches(String left, String leftTable, String right, String rightTable) {
      if (left == null || right == null) return false;
      String l = left.replace("_", "").toLowerCase(Locale.ROOT), r = right.replace("_", "").toLowerCase(Locale.ROOT);
      if (l.equals(r)) return !l.equals("id");
      return l.equals("id") && r.equals(singular(leftTable) + "id") || r.equals("id") && l.equals(singular(rightTable) + "id");
   }
   private static String singular(String table) {
      String value = table.replace("_", "").toLowerCase(Locale.ROOT);
      if (value.endsWith("ies") && value.length() > 3) return value.substring(0, value.length() - 3) + "y";
      if (value.endsWith("s") && !value.endsWith("ss") && value.length() > 1) return value.substring(0, value.length() - 1);
      return value;
   }
   private static boolean compatible(int a, int b) {
      if (a == b) return a != java.sql.Types.OTHER;
      return numeric(a) && numeric(b) || text(a) && text(b);
   }
   private static boolean numeric(int t) { return switch (t) { case java.sql.Types.TINYINT, java.sql.Types.SMALLINT, java.sql.Types.INTEGER, java.sql.Types.BIGINT, java.sql.Types.NUMERIC, java.sql.Types.DECIMAL -> true; default -> false; }; }
   private static boolean text(int t) { return switch (t) { case java.sql.Types.CHAR, java.sql.Types.VARCHAR, java.sql.Types.LONGVARCHAR, java.sql.Types.NCHAR, java.sql.Types.NVARCHAR -> true; default -> false; }; }
   private record TypedColumn(String name, int type) {}

   private static void collect(DatabaseMetaData metadata, String catalog, String schema, String primarySchema, String foreignTable,
         String primaryTable, String foreignAlias, String primaryAlias, Map<String, List<Column>> keys) throws SQLException {
      if ("SQLite".equalsIgnoreCase(metadata.getDatabaseProductName())) {
         if (schema != null && primarySchema != null && !schema.equalsIgnoreCase(primarySchema)) return;
         collectSqlite(metadata, schema != null ? schema : catalog, foreignTable, primaryTable, foreignAlias, primaryAlias, keys);
         return;
      }
      try (ResultSet rows = metadata.getImportedKeys(catalog, schema, foreignTable)) {
         while (rows.next()) {
            if (!primaryTable.equalsIgnoreCase(rows.getString("PKTABLE_NAME"))) continue;
            String targetSchema = rows.getString("PKTABLE_SCHEM");
            String targetCatalog = rows.getString("PKTABLE_CAT");
            if (primarySchema != null && targetSchema != null && !primarySchema.equals(targetSchema)) continue;
            if (catalog != null && targetCatalog != null && !catalog.equals(targetCatalog)) continue;
            String foreignColumn = rows.getString("FKCOLUMN_NAME");
            String primaryColumn = rows.getString("PKCOLUMN_NAME");
            if (foreignColumn == null || primaryColumn == null) continue;
            String name = rows.getString("FK_NAME");
            int sequence = rows.getInt("KEY_SEQ");
            // An unnamed composite key cannot be distinguished reliably from adjacent unnamed keys.
            if (name == null || name.isBlank()) continue;
            String key = foreignAlias + "/" + name;
            String condition = foreignAlias + "." + quote(metadata, foreignColumn) + " = " +
               primaryAlias + "." + quote(metadata, primaryColumn);
            keys.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new Column(sequence, condition));
         }
      }
   }

   private static void collectSqlite(DatabaseMetaData metadata, String schema, String foreignTable,
         String primaryTable, String foreignAlias, String primaryAlias, Map<String, List<Column>> keys) throws SQLException {
      try (var query = metadata.getConnection().prepareStatement(
            "SELECT id, seq, \"table\", \"from\", \"to\" FROM pragma_foreign_key_list(?, ?) ORDER BY id, seq")) {
         query.setString(1, foreignTable);
         query.setString(2, schema == null ? "main" : schema);
         try (ResultSet rows = query.executeQuery()) {
            while (rows.next()) {
               if (!primaryTable.equalsIgnoreCase(rows.getString(3))) continue;
               String foreignColumn = rows.getString(4);
               String primaryColumn = rows.getString(5);
               // SQLite allows omitted referenced column names. Skip these until resolved.
               String key = foreignAlias + "/" + rows.getInt(1);
               String condition = foreignColumn == null || primaryColumn == null ? null
                  : foreignAlias + "." + quote(metadata, foreignColumn) + " = " +
                     primaryAlias + "." + quote(metadata, primaryColumn);
               keys.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new Column(rows.getInt(2), condition));
            }
         }
      }
   }

   private static String fold(DatabaseMetaData metadata, String name) throws SQLException {
      if (metadata.storesLowerCaseIdentifiers()) return name.toLowerCase(Locale.ROOT);
      if (metadata.storesUpperCaseIdentifiers()) return name.toUpperCase(Locale.ROOT);
      return name;
   }

   private static String quote(DatabaseMetaData metadata, String name) throws SQLException {
      String quote = metadata.getIdentifierQuoteString();
      if (quote == null || quote.isBlank()) throw new SQLException("Identifier quoting is unavailable");
      return quote + name.replace(quote, quote + quote) + quote;
   }

   private record Column(int sequence, String condition) {}
}
