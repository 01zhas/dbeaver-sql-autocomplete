package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The words the grammar of a data-definition or administrative statement allows next, for the few dialects Ghost knows.
 * A table of statement shapes, no parser: {@code words} are the upper-case tokens of the statement before the caret.
 * Sources: the StarRocks SQL reference (CREATE TABLE, CREATE MATERIALIZED VIEW, ALTER TABLE, DROP, TRUNCATE, SHOW), the
 * PostgreSQL and MySQL reference manuals. Null: this grammar says nothing here.
 */
final class DdlGrammar {
   private DdlGrammar() {}

   private static final List<String> SR_TABLE_CLAUSES = List.of(
      "ENGINE", "DUPLICATE KEY", "AGGREGATE KEY", "UNIQUE KEY", "PRIMARY KEY", "COMMENT", "PARTITION BY", "DISTRIBUTED BY", "ORDER BY", "PROPERTIES");
   private static final List<String> COLUMN_ATTRIBUTES = List.of("NOT NULL", "NULL", "DEFAULT", "COMMENT", "AUTO_INCREMENT", "PRIMARY KEY");
   private static final Pattern TYPE_WORD = Pattern.compile(
      "TINYINT|SMALLINT|INT|INTEGER|BIGINT|LARGEINT|BOOLEAN|BOOL|FLOAT|DOUBLE|DECIMAL|NUMERIC|CHAR|VARCHAR|STRING|TEXT|DATE|DATETIME|TIMESTAMP|"
         + "BINARY|VARBINARY|JSON|ARRAY|MAP|STRUCT|HLL|BITMAP|PERCENTILE|SERIAL|BIGSERIAL|UUID|BYTEA|REAL|TIMESTAMPTZ|TIME|INTERVAL|ENUM|BLOB|LONGTEXT|MEDIUMTEXT|YEAR");

   static boolean known(String dialect) {
      String id = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
      return id.contains("starrocks") || id.contains("postgres") || id.contains("mysql");
   }

   /** Every word this table can offer, upper case: the cheap gate before a ghost is looked for. */
   static final java.util.Set<String> VOCABULARY = new java.util.TreeSet<>();
   static {
      for (String clause : SR_TABLE_CLAUSES) VOCABULARY.add(clause.split(" ")[0]);
      for (String attribute : COLUMN_ATTRIBUTES) VOCABULARY.add(attribute.split(" ")[0]);
      VOCABULARY.addAll(List.of("TABLE", "VIEW", "MATERIALIZED", "DATABASE", "SCHEMA", "INDEX", "EXISTS", "ADD", "DROP", "MODIFY", "RENAME",
         "COLUMN", "PARTITION", "ROLLUP", "SWAP", "BUCKETS", "HASH", "RANDOM", "REFRESH", "TRUNCATE", "TABLES", "DATABASES", "COLUMNS",
         "PROCESSLIST", "FUNCTIONS", "PARTITIONS", "ANALYZE", "VERBOSE", "COSTS", "SEQUENCE", "EXTENSION", "TRIGGER", "FUNCTION", "UNIQUE",
         "TEMPORARY", "REPLACE", "CONSTRAINT", "FOREIGN", "CHECK", "REFERENCES", "CASCADE", "RESTRICT", "ASYNC", "SYNC", "AS", "LIKE", "WHERE",
         "STATUS", "VARIABLES", "WARNINGS", "ERRORS", "TYPE", "ROLE", "USER", "PROCEDURE", "EVENT", "ALGORITHM", "UNLOGGED", "COLLATE", "GENERATED"));
   }

   /** True when the statement before the caret is one of the statements this table covers, so its answer replaces the query list. */
   static boolean owns(String before, String dialect) {
      var words = HistoryIndex.tokenize(before).stream().map(HistoryIndex.Lexeme::token).toList();
      return !words.isEmpty() && next(words, dialect) != null;
   }

   /** Statement start, then the clause words; null when the statement is not one this table knows. */
   static List<String> next(List<String> words, String dialect) {
      if (words.isEmpty() || !known(dialect)) return null;
      String id = dialect.toLowerCase(Locale.ROOT);
      boolean sr = id.contains("starrocks"), pg = id.contains("postgres"), my = id.contains("mysql");
      String s = String.join(" ", words) + " ";
      String first = words.getFirst();
      return switch (first) {
         case "CREATE" -> create(words, s, sr, pg, my);
         case "ALTER" -> alter(words, s, sr, pg);
         case "DROP" -> drop(s, sr, pg, my);
         case "TRUNCATE" -> s.equals("TRUNCATE ") ? List.of("TABLE") : s.matches("TRUNCATE TABLE (ONLY )?\\S+ ") ? (sr ? List.of("PARTITION")
            : pg ? List.of("CASCADE", "RESTRICT", "RESTART IDENTITY", "CONTINUE IDENTITY") : null) : null;
         case "SHOW" -> show(s, sr, pg, my);
         case "EXPLAIN" -> s.equals("EXPLAIN ") ? explain(sr, pg) : s.equals("EXPLAIN ANALYZE ") && !my ? List.of("SELECT", "INSERT", "UPDATE", "DELETE", "WITH") : null;
         case "MERGE" -> s.matches("MERGE INTO \\S+ (AS \\S+ |\\S+ )?") && !s.endsWith("AS ") ? List.of("USING") : null;
         default -> null;
      };
   }

   private static List<String> explain(boolean sr, boolean pg) {
      return sr ? List.of("SELECT", "VERBOSE", "COSTS", "ANALYZE", "INSERT")
         : pg ? List.of("SELECT", "ANALYZE", "VERBOSE", "INSERT", "UPDATE", "DELETE", "WITH") : List.of("SELECT", "ANALYZE", "FORMAT", "INSERT", "UPDATE", "DELETE");
   }

   private static List<String> show(String s, boolean sr, boolean pg, boolean my) {
      if (pg) return null; // PostgreSQL's SHOW names a setting.
      if (s.equals("SHOW ")) return sr
         ? List.of("TABLES", "DATABASES", "COLUMNS", "CREATE", "PARTITIONS", "FUNCTIONS", "PROCESSLIST", "VARIABLES", "CATALOGS", "MATERIALIZED VIEWS",
            "ROUTINE LOAD", "LOAD", "BACKENDS", "FRONTENDS", "TABLET", "GRANTS", "INDEX", "STATUS", "FULL")
         : List.of("TABLES", "DATABASES", "COLUMNS", "CREATE", "INDEX", "FULL", "PROCESSLIST", "VARIABLES", "STATUS", "WARNINGS", "ERRORS", "GRANTS",
            "TABLE STATUS", "TRIGGERS", "FUNCTION STATUS", "PROCEDURE STATUS", "ENGINES", "CHARACTER SET", "COLLATION");
      if (s.equals("SHOW CREATE ")) return sr ? List.of("TABLE", "VIEW", "MATERIALIZED VIEW", "DATABASE", "CATALOG", "ROUTINE LOAD")
         : List.of("TABLE", "VIEW", "DATABASE", "SCHEMA", "PROCEDURE", "FUNCTION", "TRIGGER", "EVENT");
      if (s.equals("SHOW FULL ")) return List.of("TABLES", "COLUMNS", "PROCESSLIST", "FIELDS");
      return null;
   }

   private static List<String> drop(String s, boolean sr, boolean pg, boolean my) {
      if (s.equals("DROP ")) return sr ? List.of("TABLE", "VIEW", "MATERIALIZED VIEW", "DATABASE", "INDEX", "FUNCTION", "USER", "ROLE", "CATALOG", "RESOURCE")
         : pg ? List.of("TABLE", "VIEW", "MATERIALIZED VIEW", "INDEX", "SCHEMA", "DATABASE", "SEQUENCE", "FUNCTION", "TYPE", "ROLE", "TRIGGER", "EXTENSION")
         : List.of("TABLE", "VIEW", "DATABASE", "SCHEMA", "INDEX", "FUNCTION", "PROCEDURE", "TRIGGER", "EVENT", "USER", "TEMPORARY TABLE");
      if (s.matches("DROP (TEMPORARY )?(TABLE|VIEW|MATERIALIZED VIEW|DATABASE|SCHEMA|INDEX|SEQUENCE|FUNCTION|PROCEDURE|TRIGGER|EVENT|TYPE|EXTENSION|USER|ROLE) ")) return List.of("IF EXISTS");
      if (s.matches("DROP .*IF ")) return List.of("EXISTS");
      if (pg && s.matches("DROP (TABLE|VIEW|MATERIALIZED VIEW|SCHEMA|INDEX|SEQUENCE|TYPE) (IF EXISTS )?\\S+ ")) return List.of("CASCADE", "RESTRICT");
      if (my && s.matches("DROP (TABLE|VIEW|DATABASE|SCHEMA) (IF EXISTS )?\\S+ ")) return List.of("CASCADE", "RESTRICT");
      return null;
   }

   private static List<String> create(List<String> words, String s, boolean sr, boolean pg, boolean my) {
      if (s.equals("CREATE ")) return sr ? List.of("TABLE", "VIEW", "MATERIALIZED VIEW", "DATABASE", "EXTERNAL CATALOG", "INDEX", "FUNCTION", "USER", "ROLE", "RESOURCE")
         : pg ? List.of("TABLE", "VIEW", "MATERIALIZED VIEW", "INDEX", "UNIQUE INDEX", "SCHEMA", "DATABASE", "SEQUENCE", "FUNCTION", "TYPE", "ROLE",
            "TRIGGER", "EXTENSION", "TEMPORARY TABLE", "UNLOGGED TABLE", "OR REPLACE")
         : List.of("TABLE", "VIEW", "DATABASE", "SCHEMA", "INDEX", "UNIQUE INDEX", "FUNCTION", "PROCEDURE", "TRIGGER", "EVENT", "USER", "TEMPORARY TABLE", "OR REPLACE");
      if (s.equals("CREATE UNIQUE ") && !sr) return List.of("INDEX");
      if (s.matches("CREATE OR ")) return List.of("REPLACE");
      if (s.equals("CREATE OR REPLACE ")) return pg ? List.of("VIEW", "FUNCTION", "TRIGGER", "RULE") : my ? List.of("VIEW", "FUNCTION", "PROCEDURE") : List.of("VIEW");
      if (s.matches("CREATE (OR REPLACE )?(TEMPORARY |UNLOGGED |EXTERNAL )?(TABLE|VIEW|MATERIALIZED VIEW|DATABASE|SCHEMA|INDEX|UNIQUE INDEX|SEQUENCE|EXTENSION) "))
         return List.of("IF NOT EXISTS");
      if (s.matches("CREATE .*IF ")) return List.of("NOT EXISTS");
      if (s.matches("CREATE .*IF NOT ")) return List.of("EXISTS");
      if (s.matches("CREATE (OR REPLACE )?VIEW (IF NOT EXISTS )?\\S+ ")) return List.of("AS", "(");
      if (s.matches("CREATE (OR REPLACE )?(DATABASE|SCHEMA) (IF NOT EXISTS )?\\S+ ")) return sr ? List.of("COMMENT", "PROPERTIES")
         : pg ? List.of("OWNER", "ENCODING", "TEMPLATE", "AUTHORIZATION") : List.of("CHARACTER SET", "COLLATE");
      if (s.matches("CREATE MATERIALIZED VIEW .*") && sr) return materialized(words);
      if (s.matches("CREATE (OR REPLACE )?(UNIQUE )?INDEX (IF NOT EXISTS )?\\S+ ") && !sr) return List.of("ON");
      if (s.matches("CREATE (OR REPLACE )?(TEMPORARY |UNLOGGED |EXTERNAL )?TABLE (IF NOT EXISTS )?\\S+ ")) return sr ? List.of("(", "AS", "LIKE")
         : pg ? List.of("(", "AS", "PARTITION OF", "OF") : List.of("(", "AS", "LIKE", "SELECT");
      if (s.matches("CREATE .*TABLE .*")) return table(words, sr, pg);
      return null;
   }

   /** Column definitions, then (StarRocks) the table clauses in their fixed order. */
   private static List<String> table(List<String> words, boolean sr, boolean pg) {
      int open = words.indexOf("(");
      if (open < 0) return null;
      int depth = 0, close = -1;
      for (int i = open; i < words.size(); i++) {
         if (words.get(i).equals("(")) depth++;
         else if (words.get(i).equals(")") && --depth == 0) { close = i; break; }
      }
      if (close < 0) return columnAttributes(words, open + 1, pg);
      if (sr) return tableClauses(words.subList(close + 1, words.size()));
      var tail = words.subList(close + 1, words.size());
      if (pg) return tail.isEmpty() ? List.of("PARTITION BY", "WITH", "TABLESPACE", "INHERITS")
         : tail.getLast().equals("PARTITION") ? List.of("BY") : tail.getLast().equals("BY") && tail.size() >= 2 && tail.get(tail.size() - 2).equals("PARTITION")
         ? List.of("RANGE (", "LIST (", "HASH (") : null;
      return tail.isEmpty() ? List.of("ENGINE", "DEFAULT CHARSET", "COMMENT", "AUTO_INCREMENT", "COLLATE", "PARTITION BY")
         : tail.getLast().equals("PARTITION") ? List.of("BY") : tail.getLast().equals("DEFAULT") ? List.of("CHARSET", "CHARACTER SET", "COLLATE") : null;
   }

   private static List<String> columnAttributes(List<String> words, int from, boolean pg) {
      int start = from, depth = 0;
      for (int i = from; i < words.size(); i++) {
         String word = words.get(i);
         if (word.equals("(")) depth++;
         else if (word.equals(")")) depth--;
         else if (word.equals(",") && depth == 0) start = i + 1;
      }
      var column = words.subList(start, words.size());
      if (column.size() < 2 || depth != 0) return null;
      String last = column.getLast();
      if (last.equals("NOT")) return List.of("NULL");
      if (last.equals("PRIMARY") || last.equals("FOREIGN")) return List.of("KEY");
      if (!TYPE_WORD.matcher(last).matches() && !last.equals(")") && !last.equals("NULL") && !COLUMN_ATTRIBUTES.contains(last)) return null;
      var offered = new ArrayList<>(COLUMN_ATTRIBUTES);
      if (pg) offered.addAll(List.of("UNIQUE", "REFERENCES", "CHECK", "GENERATED", "COLLATE"));
      offered.removeIf(attribute -> column.contains(attribute.split(" ")[0]));
      return offered;
   }

   private static List<String> tableClauses(List<String> after) {
      if (after.isEmpty()) return SR_TABLE_CLAUSES;
      String last = after.getLast();
      if (java.util.Set.of("DUPLICATE", "AGGREGATE", "UNIQUE", "PRIMARY").contains(last)) return List.of("KEY");
      if (last.equals("DISTRIBUTED") || last.equals("PARTITION") || last.equals("ORDER")) return List.of("BY");
      if (last.equals("BY") && after.size() >= 2 && after.get(after.size() - 2).equals("DISTRIBUTED")) return List.of("HASH(", "RANDOM");
      if (last.equals("BY") && after.size() >= 2 && after.get(after.size() - 2).equals("PARTITION")) return List.of("RANGE(", "LIST(", "date_trunc(");
      // The last clause written decides what may follow; only top-level words count.
      int depth = 0, at = -1;
      for (int i = 0; i < after.size(); i++) {
         String word = after.get(i);
         if (word.equals("(")) depth++;
         else if (word.equals(")")) depth--;
         else if (depth == 0) {
            int index = clauseIndex(after, i);
            if (index >= 0) at = Math.max(at, index);
         }
      }
      var next = new ArrayList<String>();
      if (after.contains("DISTRIBUTED") && !after.contains("BUCKETS") && last.equals(")")) next.add("BUCKETS");
      if (at < 0) return SR_TABLE_CLAUSES;
      for (int i = at + 1; i < SR_TABLE_CLAUSES.size(); i++) next.add(SR_TABLE_CLAUSES.get(i));
      // The four key kinds are alternatives at one position.
      if (at >= 1 && at <= 4) next.removeIf(clause -> clause.endsWith(" KEY"));
      return next;
   }

   private static int clauseIndex(List<String> words, int i) {
      String word = words.get(i), following = i + 1 < words.size() ? words.get(i + 1) : "";
      if (word.equals("ENGINE")) return 0;
      if (java.util.Set.of("DUPLICATE", "AGGREGATE", "UNIQUE", "PRIMARY").contains(word) && following.equals("KEY")) return 1 + List.of("DUPLICATE", "AGGREGATE", "UNIQUE", "PRIMARY").indexOf(word);
      if (word.equals("COMMENT")) return 5;
      if (word.equals("PARTITION")) return 6;
      if (word.equals("DISTRIBUTED")) return 7;
      if (word.equals("ORDER")) return 8;
      if (word.equals("PROPERTIES")) return 9;
      return -1;
   }

   private static List<String> materialized(List<String> words) {
      var present = new ArrayList<String>();
      int depth = 0;
      for (String word : words) {
         if (word.equals("(")) depth++;
         else if (word.equals(")")) depth--;
         else if (depth == 0) present.add(word);
      }
      if (present.contains("AS")) return null;
      var offered = new ArrayList<>(List.of("COMMENT", "REFRESH", "PARTITION BY", "DISTRIBUTED BY", "ORDER BY", "PROPERTIES"));
      offered.removeIf(clause -> present.contains(clause.split(" ")[0]));
      String last = words.getLast();
      if (last.equals("REFRESH")) return List.of("ASYNC", "MANUAL", "SYNC");
      if (last.equals("DISTRIBUTED") || last.equals("PARTITION") || last.equals("ORDER")) return List.of("BY");
      if (words.size() <= 4 && !present.contains("REFRESH") || words.size() > 4) offered.add("AS");
      return offered;
   }

   private static List<String> alter(List<String> words, String s, boolean sr, boolean pg) {
      if (s.equals("ALTER ")) return sr ? List.of("TABLE", "VIEW", "MATERIALIZED VIEW", "DATABASE", "SYSTEM", "USER", "RESOURCE GROUP", "ROUTINE LOAD")
         : pg ? List.of("TABLE", "VIEW", "MATERIALIZED VIEW", "INDEX", "SCHEMA", "DATABASE", "SEQUENCE", "FUNCTION", "ROLE", "TYPE")
         : List.of("TABLE", "VIEW", "DATABASE", "SCHEMA", "FUNCTION", "PROCEDURE", "EVENT", "USER");
      if (!s.startsWith("ALTER TABLE ")) return null;
      if (s.matches("ALTER TABLE (IF EXISTS )?(ONLY )?\\S+ ")) return sr
         ? List.of("ADD", "DROP", "MODIFY", "RENAME", "COMMENT", "ORDER BY", "SWAP WITH", "SET", "COMPACT")
         : pg ? List.of("ADD", "DROP", "ALTER", "RENAME", "OWNER TO", "SET", "RESET", "ENABLE", "DISABLE", "ATTACH PARTITION", "DETACH PARTITION")
         : List.of("ADD", "DROP", "MODIFY", "CHANGE", "ALTER", "RENAME", "ENGINE", "COMMENT", "CONVERT TO", "AUTO_INCREMENT");
      String last = words.getLast();
      if (words.size() >= 4 && s.matches("ALTER TABLE (IF EXISTS )?(ONLY )?\\S+ (ADD|DROP|MODIFY) ")) return switch (last) {
         case "ADD" -> sr ? List.of("COLUMN", "PARTITION", "ROLLUP", "INDEX") : pg ? List.of("COLUMN", "CONSTRAINT", "PRIMARY KEY", "UNIQUE", "FOREIGN KEY", "CHECK")
            : List.of("COLUMN", "INDEX", "PRIMARY KEY", "UNIQUE", "FOREIGN KEY", "CONSTRAINT", "PARTITION");
         case "DROP" -> sr ? List.of("COLUMN", "PARTITION", "ROLLUP", "INDEX") : pg ? List.of("COLUMN", "CONSTRAINT", "IF EXISTS")
            : List.of("COLUMN", "INDEX", "PRIMARY KEY", "FOREIGN KEY", "CONSTRAINT", "PARTITION");
         default -> sr ? List.of("COLUMN", "PARTITION", "COMMENT") : List.of("COLUMN");
      };
      return null;
   }
}
