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
 * <li>Without autocommit, a new relation is visible to its session until rollback. A rollback forgets every relation
 * created since the last commit. ON COMMIT DROP relations are forgotten on commit, and are never kept under autocommit.</li>
 * <li>Anything it cannot read exactly (a quoted mixed-case name, LIKE, a column after ALTER) is left out rather than
 * guessed: columns are known only from an explicit column list.</li>
 * </ul>
 */
final class TempRelations {
   record Relation(String name, List<String> columns, boolean dropOnCommit) {}

   private static final String IDENT = "(?:[A-Za-z_][A-Za-z0-9_$]*|\"(?-i:[a-z_][a-z0-9_$]*)\")";
   private static final Pattern LEADING = Pattern.compile("(?s)^(?:\\s+|--[^\\n]*(?:\\n|$)|/\\*.*?\\*/)*");
   private static final Pattern CREATE = Pattern.compile("(?is)CREATE\\s+(?:OR\\s+REPLACE\\s+)?(?:(?:GLOBAL|LOCAL)\\s+)?TEMP(?:ORARY)?\\s+"
      + "(TABLE|VIEW)\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?(?:(?:pg_temp|temp)\\s*\\.\\s*)?(" + IDENT + ")(?=[\\s(;]|$)");
   private static final Pattern DROP = Pattern.compile("(?is)DROP\\s+(?:TABLE|VIEW)\\s+(?:IF\\s+EXISTS\\s+)?(.+?)\\s*(?:\\b(?:CASCADE|RESTRICT)\\b\\s*)?;?\\s*$");
   private static final Pattern ALTER = Pattern.compile("(?is)ALTER\\s+(?:TABLE|VIEW)\\s+(?:IF\\s+EXISTS\\s+)?(?:ONLY\\s+)?(?:(?:pg_temp|temp)\\s*\\.\\s*)?(" + IDENT + ")");
   private static final Pattern RENAME = Pattern.compile("(?is).*\\bRENAME\\s+TO\\s+(" + IDENT + ")\\s*;?\\s*");
   private static final Pattern ON_COMMIT_DROP = Pattern.compile("(?is)\\bON\\s+COMMIT\\s+DROP\\b");
   private static final Pattern CONSTRAINT = Pattern.compile("(?i)(CONSTRAINT|PRIMARY|FOREIGN|UNIQUE|CHECK|EXCLUDE|LIKE|PERIOD)\\b.*");

   private static final class Session {
      final Map<String, Relation> committed = new LinkedHashMap<>();
      final Map<String, Relation> pending = new LinkedHashMap<>();
   }

   private final Map<Object, Session> sessions = Collections.synchronizedMap(new WeakHashMap<>());

   /** A statement of {@code context} ended without an error. */
   void executed(Object context, String sql, boolean autoCommit) {
      executed(context, sql, () -> autoCommit);
   }

   /** {@code autoCommit} is asked only for a statement that creates a temporary relation. */
   void executed(Object context, String sql, java.util.function.BooleanSupplier autoCommitState) {
      if (context == null || sql == null) return;
      String text = LEADING.matcher(sql).replaceFirst("");
      Relation created = parseCreate(text);
      synchronized (sessions) {
         if (created != null) {
            boolean autoCommit = autoCommitState.getAsBoolean();
            if (autoCommit && created.dropOnCommit()) return;
            Session session = sessions.computeIfAbsent(context, ignored -> new Session());
            String key = key(created.name());
            session.committed.remove(key);
            (autoCommit ? session.committed : session.pending).put(key, created);
            return;
         }
         Session session = sessions.get(context);
         if (session == null) return;
         for (String name : parseDrop(text)) {
            session.committed.remove(key(name));
            session.pending.remove(key(name));
         }
         // ALTER keeps the relation (under its new name after RENAME TO) but its columns are no longer known.
         Matcher alter = ALTER.matcher(text);
         if (!alter.lookingAt()) return;
         Matcher rename = RENAME.matcher(text);
         String renamed = rename.matches() ? unquote(rename.group(1)) : null;
         for (var map : List.of(session.committed, session.pending)) {
            Relation old = map.remove(key(alter.group(1)));
            if (old == null) continue;
            String name = renamed != null ? renamed : old.name();
            map.put(key(name), new Relation(name, null, old.dropOnCommit()));
         }
      }
   }

   void committed(Object context) {
      synchronized (sessions) {
         Session session = sessions.get(context);
         if (session == null) return;
         for (var entry : session.pending.entrySet())
            if (!entry.getValue().dropOnCommit()) session.committed.put(entry.getKey(), entry.getValue());
         session.pending.clear();
      }
   }

   /** Rollback, also to a savepoint: forgets everything since the last commit (it may still exist; it is not guessed). */
   void rolledBack(Object context) {
      synchronized (sessions) {
         Session session = sessions.get(context);
         if (session != null) session.pending.clear();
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
         for (var map : List.of(session.pending, session.committed))
            for (Relation relation : map.values())
               if (relation.name().toLowerCase(Locale.ROOT).startsWith(typed) && !names.contains(relation.name())) names.add(relation.name());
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
         if (found == null) found = session.committed.get(key(relation));
         return found == null ? null : found.columns();
      }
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
      Matcher drop = DROP.matcher(text);
      if (!drop.lookingAt()) return List.of();
      List<String> names = new ArrayList<>();
      for (String part : drop.group(1).split(",")) {
         String name = part.strip().replaceFirst("(?i)^(?:pg_temp|temp)\\s*\\.\\s*", "");
         if (name.matches(IDENT)) names.add(unquote(name));
      }
      return names;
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
      return name.startsWith("\"") ? name.substring(1, name.length() - 1) : name;
   }

   private static String key(String name) {
      return unquote(name.strip()).toLowerCase(Locale.ROOT);
   }
}
