package dev.sqlghost;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * #38: temporary relations created in one SQL session, offered only in that session.
 * <ul>
 * <li>The registry is fed by DBeaver's query-manager events for the editor's own execution context: a statement that
 * ended without an error, then commit, rollback, autocommit and context open/close. Unexecuted or failed DDL is never
 * seen.</li>
 * <li>It runs no SQL, keeps nothing on disk, and holds each context weakly.</li>
 * <li>Typed transaction control counts like DBeaver's own. After a procedure call or a DO block, which may drop
 * anything, every relation of the session is forgotten.</li>
 * <li>Without autocommit, a new relation is visible to its session until rollback. A rollback forgets every relation
 * created since the last commit. ON COMMIT DROP relations are forgotten on commit, and are never kept under autocommit.</li>
 * <li>Anything it cannot read exactly (a quoted mixed-case name, LIKE, a column after ALTER) is left out rather than
 * guessed: columns are known only from an explicit column list.</li>
 * </ul>
 */
final class TempRelations {
   /**
    * {@code permanent} relations (#112) come from a successful CREATE TABLE or VIEW in this session: {@code schema} is the
    * qualifier written in the statement (null when unqualified) and {@code at} the creation time. They are hints for a
    * limited time ({@value #PERMANENT_TTL_MS} ms) until the live catalog shows them, never persisted or admitted.
    */
   record Relation(String name, List<String> columns, boolean dropOnCommit, String schema, boolean permanent, long at) {
      Relation(String name, List<String> columns, boolean dropOnCommit) { this(name, columns, dropOnCommit, null, false, 0); }
   }
   static final long PERMANENT_TTL_MS = 5 * 60_000;

   private static final String IDENT = "(?:[A-Za-z_][A-Za-z0-9_$]*|\"(?-i:[a-z_][a-z0-9_$]*)\")";
   private static final Pattern LEADING = Pattern.compile("(?s)^(?:\\s+|--[^\\n]*(?:\\n|$)|/\\*.*?\\*/)*");
   private static final Pattern CREATE = Pattern.compile("(?is)CREATE\\s+(?:OR\\s+REPLACE\\s+)?(?:(?:GLOBAL|LOCAL)\\s+)?TEMP(?:ORARY)?\\s+"
      + "(TABLE|VIEW)\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?(?:(?:pg_temp|temp)\\s*\\.\\s*)?(" + IDENT + ")(?=[\\s(;]|$)");
   private static final Pattern CREATE_PERMANENT = Pattern.compile("(?is)CREATE\\s+(?:OR\\s+REPLACE\\s+)?(?:UNLOGGED\\s+)?"
      + "(TABLE|VIEW)\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?(?:(" + IDENT + ")\\s*\\.\\s*)?(" + IDENT + ")(?=[\\s(;]|$)");
   private static final Pattern IF_NOT_EXISTS = Pattern.compile("(?is)\\bIF\\s+NOT\\s+EXISTS\\b");
   private static final Pattern DROP = Pattern.compile("(?is)DROP\\s+(?:TEMPORARY\\s+)?(?:TABLE|VIEW)\\s+(?:IF\\s+EXISTS\\s+)?(.+?)\\s*(?:\\b(?:CASCADE|RESTRICT)\\b\\s*)?;?\\s*$");
   private static final Pattern DROP_SCHEMA = Pattern.compile("(?is)DROP\\s+(?:SCHEMA|DATABASE)\\s+(?:IF\\s+EXISTS\\s+)?(" + IDENT + ").*");
   private static final Pattern ALTER = Pattern.compile("(?is)ALTER\\s+(?:TABLE|VIEW)\\s+(?:IF\\s+EXISTS\\s+)?(?:ONLY\\s+)?(?:(" + IDENT + ")\\s*\\.\\s*)?(" + IDENT + ")");
   private static final Pattern SET_SCHEMA = Pattern.compile("(?is).*\\bSET\\s+SCHEMA\\s+(" + IDENT + ")\\s*;?\\s*");
   private static final Pattern RENAME_TABLE = Pattern.compile("(?is)RENAME\\s+TABLE\\s+(.+?)\\s*;?\\s*");
   private static final String MYSQL_IDENT = "(?:" + IDENT + "|`[^`]+`)";
   private static final Pattern RENAME_PAIR = Pattern.compile("(?is)(?:(" + MYSQL_IDENT + ")\\s*\\.\\s*)?(" + MYSQL_IDENT + ")\\s+TO\\s+(?:(" + MYSQL_IDENT + ")\\s*\\.\\s*)?(" + MYSQL_IDENT + ")");
   private static final Pattern RENAME = Pattern.compile("(?is).*\\bRENAME\\s+TO\\s+(" + IDENT + ")\\s*;?\\s*");
   private static final Pattern ON_COMMIT_DROP = Pattern.compile("(?is)\\bON\\s+COMMIT\\s+DROP\\b");
   private static final Pattern CONSTRAINT = Pattern.compile("(?i)(CONSTRAINT|PRIMARY|FOREIGN|UNIQUE|CHECK|EXCLUDE|LIKE|PERIOD)\\b.*");

   private static final class Session {
      final Map<String, Relation> committed = new LinkedHashMap<>();
      final Map<String, Relation> pending = new LinkedHashMap<>();
      /** Committed entries a still open transaction dropped or renamed: removed on commit, kept on rollback. */
      final java.util.Set<String> touched = new java.util.HashSet<>();
      /** A typed BEGIN or SAVEPOINT; a failed statement while changes were pending. */
      boolean begun, failed;
   }

   private final Map<Object, Session> sessions = Collections.synchronizedMap(new WeakHashMap<>());
   private final java.util.function.LongSupplier clock;

   TempRelations() { this(System::currentTimeMillis); }

   TempRelations(java.util.function.LongSupplier clock) { this.clock = clock; }

   /** A statement of {@code context} ended without an error. */
   void executed(Object context, String sql, boolean autoCommit) {
      executed(context, sql, () -> autoCommit, null);
   }

   void executed(Object context, String sql, java.util.function.BooleanSupplier autoCommitState) {
      executed(context, sql, autoCommitState, null);
   }

   /** {@code autoCommit} is asked only for a statement that creates a temporary relation. */
   void executed(Object context, String sql, java.util.function.BooleanSupplier autoCommitState, String activeSchema) {
      if (context == null || sql == null) return;
      for (String statement : Principals.statements(sql))
         if (!control(context, statement)) apply(context, statement, autoCommitState, activeSchema);
   }

   /** Typed transaction control and statements that drop relations without naming them; true when it was one. */
   private boolean control(Object context, String sql) {
      String text = LEADING.matcher(sql).replaceFirst("").strip();
      List<String> words = List.of(text.toUpperCase(Locale.ROOT).split("[\\s;(]+", 8));
      switch (words.get(0)) {
         case "BEGIN", "SAVEPOINT" -> begin(context);
         case "START" -> {
            if (!words.contains("TRANSACTION")) return false;
            begin(context);
         }
         case "COMMIT", "END", "ROLLBACK", "ABORT" -> {
            if (words.get(0).equals("COMMIT") || words.get(0).equals("END")) committed(context);
            else rolledBack(context);
            if (words.contains("TO") || words.contains("CHAIN") && !words.contains("NO")) begin(context);
         }
         case "DISCARD" -> {
            if (words.contains("ALL") || words.contains("TEMP") || words.contains("TEMPORARY")) synchronized (sessions) {
               Session session = sessions.get(context);
               if (session != null) {
                  session.committed.values().removeIf(relation -> !relation.permanent());
                  session.pending.values().removeIf(relation -> !relation.permanent());
               }
            }
         }
         case "CALL", "DO" -> forgetAll(context, null);
         case "DROP" -> {
            Matcher schema = DROP_SCHEMA.matcher(text);
            if (!schema.matches()) return false;
            forgetAll(context, unquote(schema.group(1)));
         }
         default -> { return false; }
      }
      return true;
   }

   private void begin(Object context) {
      synchronized (sessions) {
         sessions.computeIfAbsent(context, ignored -> new Session()).begun = true;
      }
   }

   /** Forgets every relation, or those that are or may be in {@code schema} (MySQL drops temporary ones with it). */
   private void forgetAll(Object context, String schema) {
      synchronized (sessions) {
         Session session = sessions.get(context);
         if (session == null) return;
         for (var map : List.of(session.committed, session.pending))
            map.values().removeIf(relation -> schema == null
               || !relation.permanent() || relation.schema() == null || relation.schema().equalsIgnoreCase(schema));
      }
   }

   /** A failed statement: PostgreSQL then turns the transaction's commit into a rollback. */
   void failed(Object context) {
      synchronized (sessions) {
         Session session = sessions.get(context);
         if (session != null && (!session.pending.isEmpty() || !session.touched.isEmpty())) session.failed = true;
      }
   }

   private void apply(Object context, String sql, java.util.function.BooleanSupplier statementAutoCommit, String activeSchema) {
      String text = LEADING.matcher(sql).replaceFirst("");
      Relation created = parseCreate(text);
      if (created == null) created = parsePermanent(text, clock.getAsLong(), activeSchema);
      synchronized (sessions) {
         Session open = sessions.get(context);
         java.util.function.BooleanSupplier autoCommitState = open != null && open.begun ? () -> false : statementAutoCommit;
         if (created != null) {
            boolean autoCommit = autoCommitState.getAsBoolean();
            if (autoCommit && created.dropOnCommit()) return;
            if (created.permanent() && !plain(created.name())) return;
            Session session = sessions.computeIfAbsent(context, ignored -> new Session());
            String key = storageKey(created);
            // IF NOT EXISTS may be a no-op: it never replaces what this session already knows about the relation (Codex on #122).
            if (IF_NOT_EXISTS.matcher(header(text)).find() && (session.pending.containsKey(key) || session.committed.containsKey(key))) return;
            forget(session, key, autoCommit);
            (autoCommit ? session.committed : session.pending).put(key, created);
            return;
         }
         Session session = sessions.get(context);
         if (session == null) return;
         for (String[] ref : parseDropRefs(text)) {
            String found = resolve(session, ref[0], ref[1], activeSchema);
            if (found != null) forget(session, found, autoCommitState.getAsBoolean());
         }
         // MySQL: RENAME TABLE a TO b [, c TO d]; a pair that cannot be parsed forgets what it may have named.
         Matcher renameTable = RENAME_TABLE.matcher(text);
         if (renameTable.lookingAt() && renameTable.matches()) {
            boolean autoCommit = autoCommitState.getAsBoolean();
            for (String part : renameTable.group(1).split(",")) {
               Matcher pair = RENAME_PAIR.matcher(part.strip());
               if (!pair.matches()) continue;
               String from = resolve(session, pair.group(1) == null ? null : unquote(pair.group(1)), unquote(pair.group(2)), activeSchema);
               if (from == null) continue;
               Relation old = session.pending.containsKey(from) ? session.pending.get(from) : session.committed.get(from);
               String target = pair.group(3) == null ? old.schema() : unquote(pair.group(3));
               Relation next = new Relation(unquote(pair.group(4)), null, old.dropOnCommit(), old.permanent() ? target : old.schema(), old.permanent(), old.at());
               forget(session, from, autoCommit);
               if (!plain(next.name()) || next.schema() != null && !plain(next.schema())) continue;
               (autoCommit ? session.committed : session.pending).put(storageKey(next), next);
            }
            return;
         }
         // ALTER keeps the relation (under its new name after RENAME TO, in its new schema after SET SCHEMA) but its columns are no longer known.
         Matcher alter = ALTER.matcher(text);
         if (!alter.lookingAt()) return;
         Matcher rename = RENAME.matcher(text);
         String renamed = rename.matches() ? unquote(rename.group(1)) : null;
         Matcher move = SET_SCHEMA.matcher(text);
         String moved = move.matches() ? unquote(move.group(1)) : null;
         String schema = alter.group(1) == null ? null : unquote(alter.group(1));
         // One visible relation across both maps (a temporary table shadows a permanent one), changed in the transaction it ran in.
         String found = resolve(session, schema, unquote(alter.group(2)), activeSchema);
         if (found == null) return;
         Relation old = session.pending.containsKey(found) ? session.pending.get(found) : session.committed.get(found);
         boolean autoCommit = autoCommitState.getAsBoolean();
         Relation next = new Relation(renamed != null ? renamed : old.name(), null, old.dropOnCommit(),
            moved != null && old.permanent() ? moved : old.schema(), old.permanent(), old.at());
         String nextKey = storageKey(next);
         if (!nextKey.equals(found)) forget(session, found, autoCommit);
         if (next.permanent() && (!plain(next.name()) || next.schema() != null && !plain(next.schema()))) return;
         (autoCommit ? session.committed : session.pending).put(nextKey, next);
      }
   }

   /** Relations visible now: pending ones, then committed ones a running transaction has not dropped or renamed. */
   private static List<Relation> live(Session session) {
      List<Relation> relations = new ArrayList<>(session.pending.values());
      for (var entry : session.committed.entrySet()) if (!session.touched.contains(entry.getKey())) relations.add(entry.getValue());
      return relations;
   }

   /** A name that can be inserted without quotes in every dialect; the hint is dropped otherwise (Codex on #122). */
   private static boolean plain(String name) {
      return name != null && name.matches("[A-Za-z_][A-Za-z0-9_$]*");
   }

   /** Removes {@code key}; inside a transaction a committed entry is only marked, so a rollback restores it. */
   private static void forget(Session session, String key, boolean autoCommit) {
      session.pending.remove(key);
      if (autoCommit) session.committed.remove(key);
      else if (session.committed.containsKey(key)) session.touched.add(key);
   }

   /** The key of the relation a statement names across pending and committed: a temporary table first, then the schema's table. */
   private static String resolve(Session session, String schema, String name, String activeSchema) {
      for (boolean temporary : new boolean[] {true, false})
         for (var map : List.of(session.pending, session.committed)) {
            String found = locate(map, schema, name, activeSchema, temporary);
            if (found != null && (map == session.pending || !session.touched.contains(found))) return found;
         }
      return null;
   }

   private static String header(String text) {
      int open = text.indexOf('(');
      return open < 0 ? text : text.substring(0, open);
   }

   /** Temporary relations are keyed by bare name, permanent ones by schema and name (sales.orders is not archive.orders). */
   private static String storageKey(Relation relation) {
      return relation.permanent() ? permanentKey(relation.schema(), relation.name()) : key(relation.name());
   }

   private static String permanentKey(String schema, String name) {
      return "perm:" + (schema == null ? "?" : schema.toLowerCase(Locale.ROOT)) + "." + key(name);
   }

   private static String locate(Map<String, Relation> map, String schema, String name, String activeSchema, boolean temporary) {
      boolean temp = schema == null || schema.equalsIgnoreCase("pg_temp") || schema.equalsIgnoreCase("temp");
      if (temporary) return temp && map.containsKey(key(name)) ? key(name) : null;
      if (schema != null && temp) return null;
      String permanent = permanentKey(schema != null ? schema : activeSchema, name);
      if (map.containsKey(permanent)) return permanent;
      return schema == null && map.containsKey(permanentKey(null, name)) ? permanentKey(null, name) : null;
   }

   void committed(Object context) {
      synchronized (sessions) {
         Session session = sessions.get(context);
         if (session == null) return;
         if (session.failed) {
            rolledBack(context);
            return;
         }
         session.begun = false;
         for (String key : session.touched) session.committed.remove(key);
         session.touched.clear();
         for (var entry : session.pending.entrySet())
            if (!entry.getValue().dropOnCommit()) session.committed.put(entry.getKey(), entry.getValue());
         session.pending.clear();
      }
   }

   /** Rollback, also to a savepoint: forgets everything since the last commit (it may still exist; it is not guessed). */
   void rolledBack(Object context) {
      synchronized (sessions) {
         Session session = sessions.get(context);
         if (session != null) {
            // It may be a rollback to a savepoint: entries a transaction changed are no longer certain either way, so they are forgotten.
            for (String key : session.touched) session.committed.remove(key);
            session.pending.clear();
            session.touched.clear();
            session.begun = session.failed = false;
         }
      }
   }

   /** The context was opened, reconnected or closed: its temporary relations are gone. */
   void reset(Object context) {
      sessions.remove(context);
   }

   /** Names visible to {@code context} that start with {@code prefix} (case-insensitive). */
   List<String> names(Object context, String prefix) {
      String typed = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
      List<String> names = new ArrayList<>();
      synchronized (sessions) {
         Session session = context == null ? null : sessions.get(context);
         if (session == null) return List.of();
         for (Relation relation : live(session))
               if (!relation.permanent() && relation.name().toLowerCase(Locale.ROOT).startsWith(typed) && !names.contains(relation.name())) names.add(relation.name());
      }
      return names;
   }

   /** Columns of a visible temporary relation, or null when the relation or its columns are unknown. */
   List<String> columns(Object context, String relation) {
      if (context == null || relation == null) return null;
      synchronized (sessions) {
         Session session = sessions.get(context);
         if (session == null) return null;
         Relation found = session.pending.get(key(relation));
         if (found == null && !session.touched.contains(key(relation))) found = session.committed.get(key(relation));
         return found == null || found.permanent() ? null : found.columns();
      }
   }

   private static boolean visible(Relation relation, String schema, String activeSchema, long now) {
      if (!relation.permanent() || now - relation.at() > PERMANENT_TTL_MS) return false;
      String wanted = schema != null ? schema : activeSchema;
      // The schema is the one written in the statement, else the one active when it ran (null: unknown, offered unqualified only).
      if (relation.schema() == null) return schema == null;
      return wanted != null && relation.schema().equalsIgnoreCase(wanted);
   }

   /** #112: tables and views this session created, in {@code schema} (null: the active one), starting with {@code prefix}. */
   List<String> createdNames(Object context, String prefix, String schema, String activeSchema, long now) {
      String typed = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
      List<String> names = new ArrayList<>();
      synchronized (sessions) {
         Session session = context == null ? null : sessions.get(context);
         if (session == null) return List.of();
         for (Relation relation : live(session))
               if (visible(relation, schema, activeSchema, now) && relation.name().toLowerCase(Locale.ROOT).startsWith(typed)
                  && !names.contains(relation.name())) names.add(relation.name());
      }
      return names;
   }

   /** Explicit columns of a table this session created, or null when unknown (AS SELECT, LIKE, a view, after ALTER). */
   List<String> createdColumns(Object context, String table, String schema, String activeSchema, long now) {
      if (context == null || table == null) return null;
      synchronized (sessions) {
         Session session = sessions.get(context);
         if (session == null) return null;
         String at = resolve(session, schema, table, activeSchema);
         Relation found = at == null ? null : session.pending.containsKey(at) ? session.pending.get(at) : session.committed.get(at);
         return found != null && visible(found, schema, activeSchema, now) ? found.columns() : null;
      }
   }

   static Relation parsePermanent(String text, long now, String activeSchema) {
      Matcher create = CREATE_PERMANENT.matcher(text);
      if (!create.lookingAt()) return null;
      String kind = create.group(1);
      String schema = create.group(2) == null ? activeSchema : unquote(create.group(2));
      String name = unquote(create.group(3));
      String rest = text.substring(create.end()).stripLeading();
      List<String> columns = null;
      // IF NOT EXISTS may be a no-op on an existing table: its column list proves nothing (Codex P1 on #122).
      if (kind.equalsIgnoreCase("TABLE") && rest.startsWith("(") && !IF_NOT_EXISTS.matcher(create.group()).find()) {
         int end = closing(rest);
         if (end > 0) columns = columns(rest.substring(1, end));
      }
      return new Relation(name, columns, false, schema, true, now);
   }

   static Relation parseCreate(String text) {
      Matcher create = CREATE.matcher(text);
      if (!create.lookingAt()) return null;
      String name = unquote(create.group(2));
      String rest = text.substring(create.end()).stripLeading();
      List<String> columns = null;
      if (create.group(1).equalsIgnoreCase("TABLE") && rest.startsWith("(")) {
         int end = closing(rest);
         if (end < 0) return null;
         columns = columns(rest.substring(1, end));
         rest = rest.substring(end + 1);
      }
      return new Relation(name, columns, ON_COMMIT_DROP.matcher(rest).find());
   }

   static List<String> parseDrop(String text) {
      List<String> names = new ArrayList<>();
      for (String[] ref : parseDropRefs(text)) names.add(ref[1]);
      return names;
   }

   /** {schema or null, name} of each relation a DROP names. */
   static List<String[]> parseDropRefs(String text) {
      Matcher drop = DROP.matcher(text);
      if (!drop.lookingAt()) return List.of();
      List<String[]> refs = new ArrayList<>();
      Pattern qualified = Pattern.compile("(?:(" + IDENT + ")\\s*\\.\\s*)?(" + IDENT + ")");
      for (String part : drop.group(1).split(",")) {
         Matcher m = qualified.matcher(part.strip());
         if (m.matches()) refs.add(new String[] {m.group(1) == null ? null : unquote(m.group(1)), unquote(m.group(2))});
      }
      return refs;
   }

   private static List<String> columns(String list) {
      List<String> columns = new ArrayList<>();
      int depth = 0, start = 0;
      for (int i = 0; i <= list.length(); i++) {
         char c = i < list.length() ? list.charAt(i) : ',';
         if (c == '(') depth++;
         else if (c == ')') depth--;
         else if (c == '\'' || c == '"') {
            int close = list.indexOf(c, i + 1);
            if (close < 0) return null;
            i = close;
         } else if (c == ',' && depth == 0) {
            String element = list.substring(start, i).strip();
            start = i + 1;
            if (element.isEmpty()) return null;
            if (CONSTRAINT.matcher(element).matches()) {
               if (element.regionMatches(true, 0, "LIKE", 0, 4)) return null;
               continue;
            }
            Matcher name = Pattern.compile("(" + IDENT + ")(?:\\s|$).*", Pattern.DOTALL).matcher(element);
            if (!name.matches()) return null;
            columns.add(unquote(name.group(1)));
         }
      }
      return columns.isEmpty() ? null : List.copyOf(columns);
   }

   private static int closing(String text) {
      int depth = 0;
      for (int i = 0; i < text.length(); i++) {
         char c = text.charAt(i);
         if (c == '\'' || c == '"') {
            int close = text.indexOf(c, i + 1);
            if (close < 0) return -1;
            i = close;
         } else if (c == '(') depth++;
         else if (c == ')' && --depth == 0) return i;
      }
      return -1;
   }

   private static String unquote(String name) {
      return name.startsWith("\"") || name.startsWith("`") ? name.substring(1, name.length() - 1) : name;
   }

   private static String key(String name) {
      return unquote(name.strip()).toLowerCase(Locale.ROOT);
   }
}
