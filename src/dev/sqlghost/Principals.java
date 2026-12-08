package dev.sqlghost;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;

/**
 * #157: which database user and role learned knowledge belongs to, without any JDBC request: the login of the
 * datasource's configuration and the role switches seen in successful user statements of one execution context.
 * The datasource's first seen login without a switched role keeps the untagged namespace, so knowledge learned before
 * this separation stays with it; every other user or role gets a digest suffix. A role change the plug-in does not see
 * as a user statement (server login defaults, functions, a rolled back SET ROLE) is not followed.
 */
final class Principals {
   /** Where the first seen login of a datasource is remembered; the plug-in's preference store inside DBeaver. */
   static volatile Map<String, String> homes = new ConcurrentHashMap<>();
   private static final Map<Object, String[]> SWITCHED = new WeakHashMap<>(); // context -> {session user, role}
   private static final Map<String, String> CURRENT = new ConcurrentHashMap<>();

   /** The principal of {@code context} becomes the one its datasource's knowledge is read and written under. */
   static void use(DBCExecutionContext context) {
      var source = context == null ? null : context.getDataSource();
      var container = source == null ? null : source.getContainer();
      var configuration = container == null ? null : container.getActualConnectionConfiguration();
      if (configuration == null) return;
      use(container.getId(), context, configuration.getUserName(), configuration.getProviderProperty("@dbeaver-chosen-role@"));
   }

   static void use(String connection, Object context, String login, String configuredRole) {
      String[] switched;
      synchronized (SWITCHED) {
         String[] state = SWITCHED.get(context);
         switched = state == null ? new String[2] : state.clone();
      }
      String user = switched[0] != null ? switched[0] : login == null ? "" : login;
      String role = switched[1] != null ? switched[1] : configuredRole == null ? "" : configuredRole;
      String own = digest(login == null ? "" : login);
      boolean home = switched[0] == null && role.isEmpty() && own.equals(homes.computeIfAbsent(connection, ignored -> own));
      CURRENT.put(connection, home ? "" : "\u0001" + digest(user + "\0" + role));
   }

   /** "" or the suffix of the principal last used on this datasource. */
   static String suffix(String connection) {
      return connection == null ? "" : CURRENT.getOrDefault(connection, "");
   }

   /** The dialect key of the current principal: what history is stored and looked up under. */
   static String tag(String connection, String dialect) {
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

   /** Follows a successful statement of {@code context}: SET/RESET ROLE, SESSION AUTHORIZATION, EXECUTE AS, DISCARD ALL. */
   static void executed(Object context, String sql) {
      if (context == null || sql == null) return;
      List<String> words = new ArrayList<>();
      var tokens = SqlCompletionContext.TOKEN.matcher(sql);
      while (words.size() < 24 && tokens.find()) {
         // Comments are skipped; a quoted user or role name is a string literal to this scanner.
         if (tokens.group("ignored") != null && !tokens.group().startsWith("'")) continue;
         if (tokens.group().equals(";")) break;
         words.add(tokens.group());
      }
      if (words.size() < 2) return;
      String verb = words.remove(0).toUpperCase(Locale.ROOT);
      // SET SESSION ROLE, SET LOCAL ROLE, SET SESSION SESSION AUTHORIZATION: drop the scope word.
      if (verb.equals("SET") && words.size() > 1 && (words.get(0).equalsIgnoreCase("LOCAL")
            || words.get(0).equalsIgnoreCase("SESSION") && !words.get(1).equalsIgnoreCase("AUTHORIZATION"))) words.remove(0);
      String head = words.get(0).toUpperCase(Locale.ROOT);
      boolean authorization = head.equals("AUTHORIZATION")
         || head.equals("SESSION") && words.size() > 1 && words.get(1).equalsIgnoreCase("AUTHORIZATION");
      synchronized (SWITCHED) {
         if (verb.equals("DISCARD") && head.equals("ALL") || verb.equals("RESET") && authorization) SWITCHED.remove(context);
         else if (verb.equals("RESET") && head.equals("ROLE")) SWITCHED.computeIfAbsent(context, ignored -> new String[2])[1] = null;
         else if (verb.equals("SET") && head.equals("ROLE"))
            SWITCHED.computeIfAbsent(context, ignored -> new String[2])[1] = value(words.subList(1, words.size()));
         else if (verb.equals("SET") && authorization)
            SWITCHED.put(context, new String[] {value(words.subList(head.equals("SESSION") ? 2 : 1, words.size())), null});
         else if (verb.equals("EXECUTE") && head.equals("AS") && words.size() > 1)
            SWITCHED.put(context, new String[] {value(words.subList(1, words.size())), null});
      }
   }

   /** The named user or roles, quotes removed; null for NONE or DEFAULT (back to the login's own). */
   private static String value(List<String> words) {
      String value = String.join("", words).replace("'", "").replace("\"", "").replace("`", "");
      return value.isEmpty() || value.equalsIgnoreCase("NONE") || value.equalsIgnoreCase("DEFAULT") ? null : value;
   }

   private static String digest(String value) {
      try {
         return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)), 0, 8);
      } catch (NoSuchAlgorithmException impossible) {
         throw new IllegalStateException(impossible);
      }
   }
}
