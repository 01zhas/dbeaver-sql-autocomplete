package dev.sqlghost;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;

/**
 * #157, #170: which database user and role learned knowledge belongs to, without any JDBC request: the login, role and
 * initialisation SQL of the datasource's configuration, and the role switches and transaction ends seen in one execution
 * context. The datasource's first seen login without a switched role keeps the untagged namespace, so knowledge learned
 * before this separation stays with it; every other user or role gets a digest suffix. When the role cannot be told
 * (a rolled back SET ROLE, set_config, a DO block, a procedure CALL) the suffix is {@link #UNKNOWN_SUFFIX}: nothing is
 * stored under it. A role change inside a function called by a query cannot be seen.
 */
final class Principals {
   /** Where the first seen login of a datasource is remembered; the plug-in's preference store inside DBeaver. */
   static volatile Map<String, String> homes = new ConcurrentHashMap<>();
   private static final Map<Object, State> SWITCHED = new WeakHashMap<>();
   /** The principal of each datasource's last editor request. */
   private static final Map<String, String> CURRENT = new ConcurrentHashMap<>();
   /** {datasource, suffix} of work that belongs to one principal whatever the editors ask for meanwhile. */
   private static final ThreadLocal<String[]> PINNED = new ThreadLocal<>();
   private static final String UNKNOWN = "\u0000", UNKNOWN_SUFFIX = "\u0001?";
   private static final java.util.regex.Pattern SET_CONFIG = java.util.regex.Pattern.compile(
      "(?i)\\bset_config\\s*\\(\\s*'(role|session_authorization)'");
   private static final java.util.regex.Pattern IN_BLOCK = java.util.regex.Pattern.compile(
      "(?i)\\bset\\s+(?:local\\s+|session\\s+)?(role|session\\s+authorization)\\b");

   /** Slots {session user, role}: null untouched, "" none, {@link #UNKNOWN}. */
   private static final class State {
      final String[] now = new String[2];
      String[] start, keep; // in a transaction that switched: the values before it, and what a commit keeps
      boolean begun, failed;
      int impersonations; // EXECUTE AS not yet undone by REVERT

      void change(String[] to, boolean local, boolean transaction) {
         if (!transaction) {
            if (!local) apply(now, to); // SET LOCAL outside a transaction has no effect
            return;
         }
         if (start == null) {
            start = now.clone();
            keep = now.clone();
         }
         apply(now, to);
         if (!local) apply(keep, to);
      }

      private static void apply(String[] values, String[] to) {
         for (int i = 0; i < 2; i++) if (to[i] != null) values[i] = to[i];
      }

      /** Dialects differ on whether a rollback undoes a session switch: such a slot is unknown. */
      void end(boolean commit) {
         if (start != null) for (int i = 0; i < 2; i++)
            now[i] = commit && !failed ? keep[i] : java.util.Objects.equals(keep[i], start[i]) ? start[i] : UNKNOWN;
         start = keep = null;
         begun = failed = false;
      }

      void rolledBackToSavepoint() {
         if (start != null) for (int i = 0; i < 2; i++)
            if (!java.util.Objects.equals(now[i], start[i]) || !java.util.Objects.equals(keep[i], start[i])) now[i] = keep[i] = UNKNOWN;
         failed = false;
      }
   }

   /**
    * The principal of {@code context}, resolved from its own session now, becomes the one its datasource's knowledge is
    * read and written under. The result wraps work that another thread does for this editor in that same principal.
    */
   static UnaryOperator<Runnable> use(DBCExecutionContext context) {
      String[] principal = of(context);
      if (principal == null) return work -> work;
      CURRENT.put(principal[0], principal[1]);
      return bound(principal[0], principal[1]);
   }

   /** Runs {@code work} under the principal of {@code context}, without changing what the editors read. */
   static void as(DBCExecutionContext context, Runnable work) {
      String[] principal = of(context);
      if (principal == null) work.run();
      else pinned(principal[0], principal[1], work);
   }

   /** Runs {@code work} under {@code suffix}, taken earlier from {@link #suffix(String)}. */
   static void pinned(String connection, String suffix, Runnable work) {
      String[] before = PINNED.get();
      PINNED.set(new String[] {connection, suffix});
      try {
         work.run();
      } finally {
         if (before == null) PINNED.remove();
         else PINNED.set(before);
      }
   }

   private static String[] of(DBCExecutionContext context) {
      var source = context == null ? null : context.getDataSource();
      var container = source == null ? null : source.getContainer();
      var configuration = container == null ? null : container.getActualConnectionConfiguration();
      if (configuration == null) return null;
      var bootstrap = configuration.getBootstrap();
      return new String[] {container.getId(), resolve(container.getId(), context, configuration.getUserName(),
         configuration.getProviderProperty("@dbeaver-chosen-role@"),
         bootstrap == null ? List.of() : bootstrap.getInitQueries(), bootstrap != null && bootstrap.isIgnoreErrors())};
   }

   static UnaryOperator<Runnable> use(String connection, Object context, String login, String configuredRole) {
      return use(connection, context, login, configuredRole, List.of(), false);
   }

   static UnaryOperator<Runnable> use(String connection, Object context, String login, String configuredRole,
         List<String> initQueries, boolean ignoreErrors) {
      String suffix = resolve(connection, context, login, configuredRole, initQueries, ignoreErrors);
      CURRENT.put(connection, suffix);
      return bound(connection, suffix);
   }

   /** Work for another thread under the principal selected now, whatever other editors select by the time it runs (#170). */
   private static UnaryOperator<Runnable> bound(String connection, String suffix) {
      return work -> () -> pinned(connection, suffix, work);
   }

   private static String resolve(String connection, Object context, String login, String configuredRole,
         List<String> initQueries, boolean ignoreErrors) {
      State initial = new State();
      if (initQueries != null) for (String query : initQueries) for (String one : statements(query)) follow(initial, one, () -> true);
      // A failed initialisation query that DBeaver ignores leaves the login's role: either may be true.
      if (ignoreErrors) for (int i = 0; i < 2; i++) if (initial.now[i] != null) initial.now[i] = UNKNOWN;
      String[] switched;
      synchronized (SWITCHED) {
         State state = SWITCHED.get(context);
         switched = state == null ? new String[2] : state.now.clone();
      }
      for (int i = 0; i < 2; i++) if (switched[i] == null) switched[i] = initial.now[i];
      boolean ownUser = switched[0] == null || switched[0].isEmpty();
      String user = !ownUser ? switched[0] : login == null ? "" : login;
      String role = switched[1] != null ? switched[1] : configuredRole == null ? "" : configuredRole;
      if (user.equals(UNKNOWN) || role.equals(UNKNOWN)) return UNKNOWN_SUFFIX;
      String own = digest(login == null ? "" : login);
      boolean home = ownUser && role.isEmpty() && own.equals(homes.computeIfAbsent(connection, ignored -> own));
      return home ? "" : "\u0001" + digest(user + "\0" + role);
   }

   /** "" or the suffix of the principal last used on this datasource. */
   static String suffix(String connection) {
      if (connection == null) return "";
      String[] pinned = PINNED.get();
      return pinned != null && pinned[0].equals(connection) ? pinned[1] : CURRENT.getOrDefault(connection, "");
   }

   /** Whether a dialect key or namespace belongs to no known principal: nothing may be stored under it. */
   static boolean unknown(String key) {
      return key != null && key.contains(UNKNOWN_SUFFIX);
   }

   /** The dialect key of the current principal: what history is stored and looked up under. */
   static String tag(String connection, String dialect) {
      dialect = ServerFlavor.stored(connection, dialect);
      String suffix = suffix(connection);
      return suffix.isEmpty() ? dialect : java.util.Objects.toString(dialect, "") + suffix;
   }

   /** The suffix a stored dialect key carries. */
   static String suffixOf(String dialect) {
      int at = dialect == null ? -1 : dialect.indexOf('\u0001');
      return at < 0 ? "" : dialect.substring(at);
   }

   /** A new or closed session starts as its login again. */
   static void reset(Object context) {
      synchronized (SWITCHED) {
         SWITCHED.remove(context);
      }
   }

   static void executed(Object context, String sql) {
      executed(context, sql, () -> true);
   }

   /**
    * Follows a successful execution of {@code context}: SET/RESET ROLE, SESSION AUTHORIZATION, EXECUTE AS and REVERT,
    * DISCARD ALL, set_config, DO blocks, procedure calls and typed transaction control. {@code autoCommit} is asked only
    * for a role change. True when the session's identity may have changed.
    */
   static boolean executed(Object context, String sql, java.util.function.BooleanSupplier autoCommit) {
      if (context == null || sql == null) return false;
      boolean changed = false;
      synchronized (SWITCHED) {
         for (String statement : statements(sql)) {
            State state = SWITCHED.get(context);
            State next = state == null ? new State() : state;
            boolean switched = next.start != null;
            Follow result = follow(next, statement, autoCommit);
            if (result != Follow.NOTHING && state == null) SWITCHED.put(context, next);
            changed |= result == Follow.IDENTITY || switched && next.start == null;
         }
      }
      return changed;
   }

   /**
    * The statements of one execution, split at top-level semicolons. A definition or a block (CREATE, ALTER, DO, DECLARE,
    * BEGIN with a body) stays whole: what its body says was not run.
    */
   static List<String> statements(String sql) {
      List<String> statements = new ArrayList<>();
      var tokens = SqlCompletionContext.TOKEN.matcher(sql);
      int start = 0, words = 0;
      String first = null;
      while (tokens.find()) {
         if (tokens.group("ignored") != null) continue;
         if (tokens.group().equals(";")) {
            if (words > 0) statements.add(sql.substring(start, tokens.start()));
            start = tokens.end();
            words = 0;
            continue;
         }
         String word = tokens.group().toUpperCase(Locale.ROOT);
         if (first == null) {
            first = word;
            if (Set.of("CREATE", "ALTER", "DO", "DECLARE").contains(first)) return List.of(sql);
         } else if (words == 1 && statements.isEmpty() && first.equals("BEGIN")
               && !Set.of("TRANSACTION", "WORK", "ISOLATION", "READ", "DEFERRED", "IMMEDIATE", "EXCLUSIVE").contains(word)) {
            return List.of(sql);
         }
         words++;
      }
      if (words > 0) statements.add(sql.substring(start));
      return statements;
   }

   /** A failed statement: PostgreSQL then turns the transaction's commit into a rollback. */
   static void failed(Object context) {
      synchronized (SWITCHED) {
         State state = SWITCHED.get(context);
         if (state != null && state.start != null) state.failed = true;
      }
   }

   static void committed(Object context) {
      synchronized (SWITCHED) {
         State state = SWITCHED.get(context);
         if (state != null) state.end(true);
      }
   }

   static void rolledBack(Object context, boolean toSavepoint) {
      synchronized (SWITCHED) {
         State state = SWITCHED.get(context);
         if (state == null) return;
         if (toSavepoint) state.rolledBackToSavepoint();
         else state.end(false);
      }
   }

   private enum Follow { NOTHING, TRANSACTION, IDENTITY }

   /** Applies one statement to {@code state}; the state has to be kept unless {@link Follow#NOTHING}. */
   private static Follow follow(State state, String sql, java.util.function.BooleanSupplier autoCommit) {
      List<String> words = new ArrayList<>();
      var tokens = SqlCompletionContext.TOKEN.matcher(sql);
      while (words.size() < 24 && tokens.find()) {
         // Comments are skipped; a quoted user or role name is a string literal to this scanner.
         if (tokens.group("ignored") != null && !tokens.group().startsWith("'")) continue;
         if (tokens.group().equals(";")) break;
         words.add(tokens.group());
      }
      if (words.isEmpty()) return Follow.NOTHING;
      String verb = words.remove(0).toUpperCase(Locale.ROOT);
      String head = words.isEmpty() ? "" : words.get(0).toUpperCase(Locale.ROOT);
      if (verb.equals("BEGIN") || verb.equals("START") && head.equals("TRANSACTION")) {
         state.begun = true;
         return Follow.TRANSACTION;
      }
      boolean commit = verb.equals("COMMIT") || verb.equals("END");
      if (commit || verb.equals("ROLLBACK") || verb.equals("ABORT")) {
         if (!commit && words.stream().anyMatch("TO"::equalsIgnoreCase)) {
            state.rolledBackToSavepoint();
            return Follow.NOTHING;
         }
         state.end(commit);
         // AND CHAIN starts the next transaction at once.
         state.begun = words.stream().anyMatch("CHAIN"::equalsIgnoreCase) && words.stream().noneMatch("NO"::equalsIgnoreCase);
         return state.begun ? Follow.TRANSACTION : Follow.NOTHING;
      }
      String[] to = null;
      boolean local = false;
      var config = SET_CONFIG.matcher(sql);
      var block = IN_BLOCK.matcher(sql);
      if (config.find()) to = unknownSlot(config.group(1));
      else if (verb.equals("DO") && block.find()) to = unknownSlot(block.group(1));
      // A procedure may switch the role and leave it so; only a server request could tell.
      else if (verb.equals("CALL")) to = new String[] {null, UNKNOWN};
      else if (verb.equals("REVERT")) {
         if (state.impersonations == 0) return Follow.NOTHING;
         // Nested impersonation: which user is left cannot be told.
         to = --state.impersonations == 0 ? new String[] {"", ""} : new String[] {UNKNOWN, ""};
      }
      else if (!words.isEmpty()) {
         // SET SESSION ROLE, SET LOCAL ROLE, SET SESSION SESSION AUTHORIZATION: drop the scope word.
         if (verb.equals("SET") && words.size() > 1 && (head.equals("LOCAL")
               || head.equals("SESSION") && !words.get(1).equalsIgnoreCase("AUTHORIZATION"))) {
            local = head.equals("LOCAL");
            words.remove(0);
            head = words.get(0).toUpperCase(Locale.ROOT);
         }
         boolean authorization = head.equals("AUTHORIZATION")
            || head.equals("SESSION") && words.size() > 1 && words.get(1).equalsIgnoreCase("AUTHORIZATION");
         if (verb.equals("DISCARD") && head.equals("ALL") || verb.equals("RESET") && authorization) to = new String[] {"", ""};
         else if (verb.equals("RESET") && head.equals("ROLE")) to = new String[] {null, ""};
         else if (verb.equals("SET") && head.equals("ROLE")) to = new String[] {null, value(words.subList(1, words.size()))};
         else if (verb.equals("SET") && authorization)
            to = new String[] {value(words.subList(head.equals("SESSION") ? 2 : 1, words.size())), ""};
         else if (verb.equals("EXECUTE") && head.equals("AS") && words.size() > 1) {
            to = new String[] {value(words.subList(1, words.size())), ""};
            state.impersonations++;
         }
      }
      if (to == null) return Follow.NOTHING;
      state.change(to, local, state.begun || !autoCommit.getAsBoolean());
      return Follow.IDENTITY;
   }

   private static String[] unknownSlot(String setting) {
      return setting.equalsIgnoreCase("role") ? new String[] {null, UNKNOWN} : new String[] {UNKNOWN, UNKNOWN};
   }

   /** The named user or roles, quotes removed; "" for NONE or DEFAULT (back to the login's own). */
   private static String value(List<String> words) {
      // PostgreSQL also spells it SET role TO x and SET role = x.
      if (words.size() > 1 && (words.get(0).equals("=") || words.get(0).equalsIgnoreCase("TO"))) words = words.subList(1, words.size());
      String value = String.join("", words).replace("'", "").replace("\"", "").replace("`", "");
      return value.equalsIgnoreCase("NONE") || value.equalsIgnoreCase("DEFAULT") ? "" : value;
   }

   private static String digest(String value) {
      try {
         return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)), 0, 8);
      } catch (NoSuchAlgorithmException impossible) {
         throw new IllegalStateException(impossible);
      }
   }
}
