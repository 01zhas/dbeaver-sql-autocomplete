package dev.sqlghost;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;

/** A read-only function view on the prediction thread. Refreshes use a bounded metadata queue. */
final class DatabaseCapabilities {
   private static final Pattern NAME = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]{0,127}");
   private static final Set<String> EXPRESSION_START = Set.of(
      "SELECT", "DISTINCT", "ALL", "WHERE", "ON", "HAVING", "QUALIFY", "AND", "OR", "NOT",
      "THEN", "ELSE", "WHEN", "BY", "RETURNING", "(", ",", "=", "<", ">", "+", "-", "*", "/", "%");
   /** StarRocks 3.3 reports these as aggregates, but they are valid only with OVER (never in HAVING). */
   private static final Set<String> RANKING = Set.of("row_number", "rank", "dense_rank");
   private static final Set<String> WINDOW_ONLY = Set.of("row_number", "rank", "dense_rank", "ntile", "lag", "lead",
      "first_value", "last_value", "cume_dist", "percent_rank");
   /** Window-only functions with no argument in every engine: the offer brings {@code OVER (} along. */
   private static final Set<String> NO_ARGUMENT_WINDOWS = Set.of("row_number", "rank", "dense_rank", "percent_rank", "cume_dist");
   private static final Set<String> UNCALLABLE_RESULTS = Set.of("internal", "trigger", "event_trigger");
   private static final CompletionCache<Lookup> CACHE = new CompletionCache<>(64, 4, System::nanoTime,
      key -> key.identity().connectionId(), ignored -> null);
   private static final String STARROCKS_DOCS = "https://docs.starrocks.io/docs/sql-reference/sql-functions/";
   private static final List<Descriptor> STARROCKS = starRocksPack();
   private static final String ORACLE_DOCS = "https://docs.oracle.com/en/database/oracle/oracle-database/";
   private static final List<OracleFunction> ORACLE = oraclePack();
   private record OracleFunction(String since, Descriptor descriptor) {}
   private static final IdentifierIndex STARROCKS_NAMES = new IdentifierIndex(STARROCKS.stream().map(Descriptor::name).toList());
   private static final Map<String, List<Descriptor>> STARROCKS_BY_NAME = starRocksByName();
   private static final Snapshot EMPTY = new Snapshot("", "", "", List.of(), List.of(), false);

   enum Kind { SCALAR_FUNCTION, AGGREGATE_FUNCTION, WINDOW_FUNCTION, TABLE_FUNCTION, PROCEDURE, UNKNOWN }
   enum Source { NATIVE, KNOWLEDGE_PACK, DIALECT, JDBC }
   enum Verification { VERIFIED, SUPPORTED_BY_DIALECT, UNKNOWN }

   record DatabaseIdentity(String connectionId, String databaseProduct, String databaseVersion, String dialectId,
         String driverId, String catalog, String schema) {}
   private record Lookup(DatabaseIdentity identity, long contextId, String bucket) {}

   enum SignatureCompleteness { COMPLETE, PARTIAL, UNKNOWN }
   record Argument(String name, String type, int position, boolean optional, boolean variadic) {}
   record FunctionSignature(List<Argument> arguments, String returnType, Kind kind,
         SignatureCompleteness signatureCompleteness) {
      FunctionSignature { arguments = List.copyOf(arguments); }
   }

   private static List<Argument> packArguments(String encoded) {
      var args = new ArrayList<Argument>();
      if (!encoded.isEmpty()) for (String type : encoded.split(",")) {
         if (type.equals("...") && !args.isEmpty()) {
            var previous = args.removeLast();
            args.add(new Argument("", previous.type(), previous.position(), false, true));
         } else {
            args.add(new Argument("", type.equals("...") ? "" : type, args.size() + 1, false, type.equals("...")));
         }
      }
      return args;
   }

   record Descriptor(String canonicalId, String name, String schema, Kind kind, String arguments, String returnType,
         Source source, Verification verification, String documentationUrl, FunctionSignature structured) {
      Descriptor(String id, String name, String schema, Kind kind, String args, String returns,
            Source source, Verification verification, String url) {
         this(id, name, schema, kind, args, returns, source, verification, url,
            new FunctionSignature(source == Source.KNOWLEDGE_PACK ? packArguments(args) : List.of(), returns, kind,
               source == Source.KNOWLEDGE_PACK ? SignatureCompleteness.COMPLETE
                  : args.equals("?") ? SignatureCompleteness.UNKNOWN : SignatureCompleteness.PARTIAL));
      }
      boolean verified() { return verification == Verification.VERIFIED; }
      String signature() { return name + "(" + (arguments.equals("?") ? "…" : arguments) + ")"; }
      String details() {
         return "Name: " + name + "\nSignature: " + signature() + "\nCategory: " + kind.name().replace('_', ' ')
            + "\nResult: " + returnType + "\nSignature data: " + structured.signatureCompleteness() + "\nSource: " + (documentationUrl.isBlank() ? source : documentationUrl);
      }
   }

   record FunctionInfo(List<Descriptor> overloads, int argumentIndex) {
      FunctionInfo(List<Descriptor> overloads) { this(overloads, -1); }

      String summary() {
         var first = overloads.getFirst();
         return (argumentIndex < 0 ? "" : "Argument " + (argumentIndex + 1) + "  ·  ")
            + first.signature() + (first.returnType().isBlank() ? "" : " → " + first.returnType())
            + (overloads.size() < 2 ? "" : "  ·  " + overloads.size() + " overloads");
      }

      Compatibility compatibility(String actualType) {
         if (actualType == null || actualType.isBlank()) return Compatibility.UNKNOWN;
         boolean unknown = false;
         for (var overload : overloads) {
            var signature = overload.structured();
            var args = signature.arguments();
            Argument expected = argumentIndex < args.size() ? args.get(argumentIndex)
               : !args.isEmpty() && args.getLast().variadic() ? args.getLast() : null;
            if (expected == null || expected.type().isBlank()) {
               unknown |= signature.signatureCompleteness() != SignatureCompleteness.COMPLETE || expected != null;
            } else if (expected.type().equalsIgnoreCase(actualType)) return Compatibility.COMPATIBLE;
         }
         return unknown ? Compatibility.UNKNOWN : Compatibility.INCOMPATIBLE;
      }

      String details() {
         var head = overloads.getFirst();
         var details = new StringBuilder(head.details());
         if (overloads.size() > 1) {
            details.append("\nOverloads: ").append(overloads.size());
            for (Descriptor overload : overloads.subList(1, Math.min(7, overloads.size())))
               details.append("\n").append(overload.signature()).append(" → ").append(overload.returnType());
         }
         if (argumentIndex >= 0) details.append("\nCurrent argument: ").append(argumentIndex + 1);
         return details.toString();
      }
   }

   enum Compatibility { COMPATIBLE, INCOMPATIBLE, UNKNOWN }

   record Snapshot(String product, String version, String bucket, List<String> encoded, List<String> dialect, boolean complete) {
      FunctionInfo arguments(SqlCompletionContext.FunctionCall call) {
         var overloads = new LinkedHashSet<Descriptor>();
         if (call.name().startsWith(bucket)) for (String row : encoded) {
            if (!row.startsWith(call.name() + "\t")) continue;
            var descriptor = decode(row);
            if (descriptor.verified()) overloads.add(descriptor);
         }
         if ("starrocks".equals(product) && starRocksPackMatches(version))
            overloads.addAll(STARROCKS_BY_NAME.getOrDefault(call.name(), List.of()));
         if ("oracle".equals(product)) oracleFunctions(version).filter(f -> f.name().equalsIgnoreCase(call.name())).forEach(overloads::add);
         var applicable = overloads.stream().filter(descriptor -> {
            var signature = descriptor.structured();
            var args = signature.arguments();
            return signature.signatureCompleteness() != SignatureCompleteness.COMPLETE
               || call.argumentIndex() < args.size() || !args.isEmpty() && args.getLast().variadic()
               || call.argumentIndex() == 0 && args.isEmpty();
         }).toList();
         return applicable.isEmpty() ? null : new FunctionInfo(applicable, call.argumentIndex());
      }

      String best(PredictionEngine.SQLContext context, long deadline) {
         var matches = matching(context, deadline, true);
         if (matches.isEmpty()) return "";
         String name = matches.getFirst().name();
         if (matches.stream().anyMatch(match -> !match.name().equalsIgnoreCase(name))) return "";
         return insertion(context, name, matches.getFirst(), "starrocks".equals(product));
      }

      List<CompletionChoices.Choice> popup(PredictionEngine.SQLContext context, long deadline) {
         var grouped = new java.util.LinkedHashMap<String, List<Descriptor>>();
         for (var function : matching(context, deadline, false))
            grouped.computeIfAbsent(function.name().toLowerCase(Locale.ROOT), ignored -> new ArrayList<>()).add(function);
         return grouped.values().stream().limit(24)
            .map(overloads -> {
               var function = overloads.getFirst();
               String tail = insertion(context, function.name(), function, "starrocks".equals(product));
               int replace = 0;
               if (!tail.isEmpty()) {
                  // The "SQL keyword case" setting also styles function names: replace the typed part with the styled name.
                  String mode = GhostPreferences.STORE.getString(GhostPreferences.KEYWORD_CASE), typed = context.partialToken();
                  boolean styled = "upper".equals(mode) || "lower".equals(mode);
                  if (styled && function.name().length() >= typed.length() && tail.length() >= function.name().length() - typed.length()) {
                     String name = "upper".equals(mode) ? function.name().toUpperCase(Locale.ROOT) : function.name().toLowerCase(Locale.ROOT);
                     tail = name + tail.substring(function.name().length() - typed.length());
                     replace = typed.length();
                  }
               }
               return new CompletionChoices.Choice(tail, function.signature() + "  ·  Function",
                  null, false, null, 0, new FunctionInfo(List.copyOf(overloads)), null, replace);
            })
            .filter(choice -> !choice.suffix().isEmpty()).toList();
      }

      private List<Descriptor> matching(PredictionEngine.SQLContext context, long deadline, boolean automatic) {
         if (!functionSite(context) || System.nanoTime() >= deadline) return List.of();
         String prefix = context.partialToken();
         var matches = new ArrayList<Descriptor>();
         if ("starrocks".equals(product) && starRocksPackMatches(version) && (!automatic || complete)) {
            var names = STARROCKS_NAMES.matching(prefix, deadline);
            if (names == null) return List.of();
            for (String name : names) for (var descriptor : STARROCKS_BY_NAME.getOrDefault(name, List.of()))
               if (allowedKind(context, descriptor.kind(), automatic)) matches.add(descriptor);
         }
         // MySQL and MariaDB publish no function catalog: their documented window functions stand in (MySQL 8.0.2, MariaDB 10.2),
         // so they need neither a loaded catalog nor a verified bucket.
         if ("mysql".equals(product) && mysqlWindows(version))
            for (var descriptor : MYSQL_WINDOWS)
               if (matches(prefix, descriptor.name()) && allowedKind(context, descriptor.kind(), automatic)
                     && matches.stream().noneMatch(existing -> existing.name().equalsIgnoreCase(descriptor.name()))) matches.add(descriptor);
         // Documented, never verified on a server: list rows only, no automatic offer.
         if ("oracle".equals(product) && !automatic) oracleFunctions(version)
            .filter(f -> matches(prefix, f.name()) && allowedKind(context, f.kind(), false)).forEach(matches::add);
         if (prefix.toLowerCase(Locale.ROOT).startsWith(bucket) && (!automatic || complete)) {
            for (String row : encoded) {
               var descriptor = decode(row);
               if (matches(prefix, descriptor.name()) && allowed(context, descriptor, automatic)
                     && (!automatic || descriptor.verified()))
                  matches.add(descriptor);
            }
         }
         if (!automatic && allowedKind(context, Kind.UNKNOWN, false)) {
            for (String name : dialect) {
               if (name == null || !NAME.matcher(name).matches() || !matches(prefix, name)
                     || matches.stream().anyMatch(existing -> existing.name().equalsIgnoreCase(name))) continue;
               matches.add(new Descriptor(name, name, "", Kind.UNKNOWN, "?", "Unknown",
                  Source.DIALECT, Verification.SUPPORTED_BY_DIALECT, ""));
            }
         }
         if (System.nanoTime() >= deadline || Thread.currentThread().isInterrupted()) return List.of();
         var priority = new java.util.LinkedHashMap<String, Descriptor>();
         matches.stream().sorted(java.util.Comparator.comparing(Descriptor::source)).forEach(function ->
            priority.putIfAbsent(function.signature() + " → " + function.returnType(), function));
         return List.copyOf(priority.values());
      }
   }

   private static final java.util.Set<String> TRACED = java.util.concurrent.ConcurrentHashMap.newKeySet();

   /** Function lists of the last session (names only, stale): set by HistoryCapture, null in tests. */
   static volatile LookupStore store;
   private static final String SAVED = "\u0003";

   static {
      CACHE.operation = key -> "functions";
      CACHE.publish = (key, rows) -> {
         var saved = store;
         if (saved == null || key.bucket().isEmpty()) return;
         var id = key.identity();
         saved.put(id.connectionId(), new LookupStore.Entry(id.catalog(), id.schema(), id.databaseProduct() + "|" + id.databaseVersion(),
            false, SAVED + key.bucket(), rows));
      };
   }

   private static void seed(Lookup key, Runnable ready) {
      var saved = store;
      if (saved == null) return;
      var id = key.identity();
      var storedKey = new LookupStore.Key(id.catalog(), id.schema(), id.databaseProduct() + "|" + id.databaseVersion(),
         false, SAVED + key.bucket());
      synchronized (CACHE) {
         var entry = saved.find(id.connectionId(), storedKey, ready);
         if (entry != null) CACHE.seed(key, entry.names());
      }
   }

   private DatabaseCapabilities() {}

   static Snapshot snapshot(String connection, DBCExecutionContext context, String dialect, List<String> dialectFunctions,
         String prefix, Runnable ready) {
      if (context == null || !context.isConnected() || connection == null) return EMPTY;
      var source = context.getDataSource();
      if (source == null || source.getInfo() == null) return EMPTY;
      var info = source.getInfo();
      var driver = source.getContainer() == null ? null : source.getContainer().getDriver();
      String driverId = driver == null ? "" : driver.getId();
      String product = product(info.getDatabaseProductName(), info.getDatabaseProductVersion(), driverId, dialect);
      // StarRocks behind the MySQL driver: only the server's own answer (ServerFlavor) overrides the product name, never the dialect id.
      if ("mysql".equals(product) && ServerFlavor.confirmed(connection)) product = "starrocks";
      var defaults = MetadataSuggestions.cachedDefault(context);
      var id = new DatabaseIdentity(connection, product, info.getDatabaseProductVersion(), dialect, driverId,
         defaults == null ? null : defaults.catalogName(), defaults == null ? null : defaults.schemaName());
      if (prefix.length() < 2 || !NAME.matcher(prefix).matches())
         return new Snapshot(product, id.databaseVersion(), "", List.of(), dialectFunctions, false);
      String bucket = prefix.substring(0, 2).toLowerCase(Locale.ROOT);
      var key = new Lookup(id, MetadataSuggestions.sourceId(context), bucket);
      var saved = CACHE.snapshot(key);
      if (saved.names() == null) {
         seed(key, ready);
         saved = CACHE.snapshot(key);
      }
      String outcome = saved.names() == null ? "miss" : saved.refresh() ? "stale" : "hit";
      if (TRACED.size() < 200 && TRACED.add(outcome + id.connectionId() + key.contextId() + bucket))
         MetadataSuggestions.say("SQL Ghost cache " + outcome + " (functions) db=" + Integer.toHexString(connection.hashCode())
            + " key=" + Integer.toHexString(key.hashCode()) + " names=" + (saved.names() == null ? 0 : saved.names().size()));
      if (saved.refresh() && List.of("starrocks", "postgresql", "mysql", "sqlite").contains(product))
         CACHE.requestResult(key, () -> load(context, key), ready);
      return new Snapshot(product, id.databaseVersion(), bucket, saved.saved() || saved.names() == null ? List.of() : saved.names(),
         dialectFunctions, saved.complete());
   }

   static void contextClosed(String connection, long context) {
      CACHE.invalidate(key -> key.contextId() == context && key.identity().connectionId().equals(connection));
   }

   static void invalidate(String connection) { DUMPS.keySet().removeIf(id -> id.startsWith(connection + "|")); CACHE.invalidate(key -> key.identity().connectionId().equals(connection)); }
   static void close() { CACHE.close(); }

   static boolean changesCatalog(String sql) {
      if (sql == null) return false;
      var tokens = SqlCompletionContext.TOKEN.matcher(sql);
      if (!tokens.find()) return false;
      while (tokens.group("ignored") != null) if (!tokens.find()) return false;
      return switch (tokens.group().toUpperCase(Locale.ROOT)) {
         case "SET", "RESET", "USE", "CREATE", "ALTER", "DROP", "GRANT", "REVOKE", "DISCARD" -> true;
         // StarRocks EXECUTE AS <user> switches the session user (not PostgreSQL's EXECUTE of a prepared statement).
         case "EXECUTE" -> {
            do if (!tokens.find()) yield false; while (tokens.group("ignored") != null);
            yield tokens.group().equalsIgnoreCase("AS");
         }
         default -> false;
      };
   }

   static String builtInCompletion(String product, String version, String dialect, String sql, int cursor) {
      var ctx = PredictionEngine.context("capability-test", dialect, "", sql, cursor, "");
      String resolved = product(product, version, "", dialect);
      return new Snapshot(resolved, version, "", List.of(), List.of(), "starrocks".equals(resolved) && starRocksPackMatches(version))
         .best(ctx, Long.MAX_VALUE);
   }

   static String product(String product, String version, String driver, String dialect) {
      String actual = identify(product);
      if (actual != null) return actual;
      if (product != null && !product.isBlank()) return "unknown:" + product.strip().toLowerCase(Locale.ROOT);
      String dialectProduct = identify(dialect);
      if (dialectProduct != null) return dialectProduct;
      String driverProduct = identify(driver);
      return driverProduct == null ? "" : driverProduct;
   }

   private static String identify(String value) {
      if (value == null || value.isBlank()) return null;
      String name = value.toLowerCase(Locale.ROOT);
      if (name.contains("starrocks")) return "starrocks";
      if (name.contains("doris")) return "doris";
      // MariaDB speaks the MySQL catalog (INFORMATION_SCHEMA.ROUTINES); its own product name used to skip every MySQL lookup.
      if (name.contains("mariadb")) return "mysql";
      if (name.contains("postgresql")) return "postgresql";
      if (name.contains("sqlite")) return "sqlite";
      if (name.contains("mysql")) return "mysql";
      if (name.contains("oracle")) return "oracle";
      return null;
   }

   private static boolean functionSite(PredictionEngine.SQLContext context) {
      if (context == null || context.parser().syntax() == null || context.partialToken().length() < 2
            || !NAME.matcher(context.partialToken()).matches() || context.tokens().isEmpty()) return false;
      String last = context.tokens().getLast();
      return context.parser().syntax().slot() == SqlSyntax.Slot.EXPRESSION && EXPRESSION_START.contains(last)
         || context.parser().syntax().slot() == SqlSyntax.Slot.RELATION && Set.of("FROM", "JOIN").contains(last)
         || lateralSource(context)
         || last.equals("CALL");
   }

   /** {@code FROM t, |} and {@code LATERAL |}: the parser calls these a clause position; only a table function fits. */
   private static boolean lateralSource(PredictionEngine.SQLContext context) {
      if (context.parser().syntax().slot() != SqlSyntax.Slot.CLAUSE) return false;
      String last = context.tokens().getLast();
      return last.equals("LATERAL") || last.equals(",") && "FROM".equals(SqlSnippets.clause(context.leftText()));
   }

   private static boolean allowed(PredictionEngine.SQLContext context, Descriptor function, boolean automatic) {
      String name = function.name().toLowerCase(Locale.ROOT);
      // Only StarRocks lists these as aggregates, so a MySQL driver (dialect id mysql) is covered by the kind.
      if (WINDOW_ONLY.contains(name) && (function.kind() == Kind.AGGREGATE_FUNCTION
            || context.dialect().toLowerCase(Locale.ROOT).contains("starrocks"))) {
         // QUALIFY (StarRocks 2.5+) filters on a ranking function.
         if (context.tokens().getLast().equals("QUALIFY")) return RANKING.contains(name);
         if (context.tokens().getLast().equals("HAVING")) return false;
      }
      return allowedKind(context, function.kind(), automatic);
   }

   private static boolean allowedKind(PredictionEngine.SQLContext context, Kind kind, boolean automatic) {
      String last = context.tokens().getLast();
      if (last.equals("CALL")) return !automatic && kind == Kind.PROCEDURE;
      if (context.parser().syntax().slot() == SqlSyntax.Slot.RELATION || lateralSource(context)) return kind == Kind.TABLE_FUNCTION;
      boolean selectList = Set.of("SELECT", "DISTINCT", "ALL").contains(last)
         || last.equals(",") && SqlSnippets.inSelectList(context.leftText());
      return switch (kind) {
         case SCALAR_FUNCTION -> true;
         case AGGREGATE_FUNCTION -> selectList || last.equals("HAVING");
         case WINDOW_FUNCTION -> selectList;
         case UNKNOWN -> !automatic;
         case TABLE_FUNCTION, PROCEDURE -> false;
      };
   }

   private static boolean existingOver(String right) {
      var tokens = HistoryIndex.tokenize(right);
      if (tokens.isEmpty() || !tokens.getFirst().token().equals("(")) return false;
      int depth = 0;
      for (int i = 0; i < tokens.size(); i++) {
         String token = tokens.get(i).token();
         if (token.equals("(")) depth++;
         if (token.equals(")") && --depth == 0)
            return i + 1 < tokens.size() && tokens.get(i + 1).token().equals("OVER");
      }
      return false;
   }

   private static String insertion(PredictionEngine.SQLContext context, String name, Descriptor function, boolean starrocks) {
      String prefix = context.partialToken();
      String rendered = prefix.equals(prefix.toUpperCase(Locale.ROOT)) ? name.toUpperCase(Locale.ROOT) : name;
      // A window function is not a call until OVER follows: a call without arguments (row_number, rank) brings it along.
      // Only the window function itself: a scalar rank(text) or a PostgreSQL rank(...) WITHIN GROUP aggregate is a plain call. StarRocks lists its window functions as aggregates.
      boolean window = function.kind() == Kind.WINDOW_FUNCTION || starrocks && function.kind() == Kind.AGGREGATE_FUNCTION;
      boolean over = window && NO_ARGUMENT_WINDOWS.contains(name.toLowerCase(Locale.ROOT)) && !existingOver(context.rightText());
      String call = over ? (prefix.equals(prefix.toUpperCase(Locale.ROOT)) ? "() OVER (" : "() over (") : "(";
      return PredictionEngine.validatedInsertion(context, rendered.substring(prefix.length()) + call);
   }

   private static boolean matches(String prefix, String name) {
      return name.regionMatches(true, 0, prefix, 0, prefix.length());
   }

   private static final List<Descriptor> MYSQL_WINDOWS = java.util.stream.Stream.of(
         new String[] {"ROW_NUMBER", ""}, new String[] {"RANK", ""}, new String[] {"DENSE_RANK", ""}, new String[] {"PERCENT_RANK", ""},
         new String[] {"CUME_DIST", ""}, new String[] {"NTILE", "buckets"}, new String[] {"LAG", "expr"}, new String[] {"LEAD", "expr"},
         new String[] {"FIRST_VALUE", "expr"}, new String[] {"LAST_VALUE", "expr"}, new String[] {"NTH_VALUE", "expr, n"})
      .map(row -> new Descriptor("mysql:" + row[0], row[0].toLowerCase(Locale.ROOT), "", Kind.WINDOW_FUNCTION, row[1], "Number", Source.KNOWLEDGE_PACK,
         Verification.SUPPORTED_BY_DIALECT, "https://dev.mysql.com/doc/refman/8.0/en/window-function-descriptions.html")).toList();

   /** Window functions: MySQL 8.0.2, MariaDB 10.2 (its version string may lead with the replication prefix 5.5.5-). */
   static boolean mysqlWindows(String version) {
      if (version == null) return false;
      boolean maria = version.toLowerCase(Locale.ROOT).contains("mariadb");
      String plain = version.replaceFirst("^5\\.5\\.5-", "");
      return SqlSyntax.oracleAtLeast(plain, maria ? "10.2" : "8.0.2");
   }

   private static boolean starRocksPackMatches(String version) {
      return version != null && version.matches("3\\.5\\.8(?:[-+].*)?");
   }

   private static List<Descriptor> starRocksPack() {
      try (var stream = DatabaseCapabilities.class.getResourceAsStream("/dev/sqlghost/knowledge/starrocks-3.5.8.tsv")) {
         if (stream == null) return List.of();
         try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            var result = new ArrayList<Descriptor>();
            for (String line; (line = reader.readLine()) != null;) {
               if (line.startsWith("#") || line.isBlank()) continue;
               String[] row = line.split("\t", -1);
               result.add(new Descriptor(row[1], row[0], "", Kind.SCALAR_FUNCTION, row[2], row[3],
                  Source.KNOWLEDGE_PACK, Verification.VERIFIED, STARROCKS_DOCS));
            }
            return List.copyOf(result);
         }
      } catch (IOException | IllegalArgumentException malformedPack) {
         return List.of();
      }
   }

   private static java.util.stream.Stream<Descriptor> oracleFunctions(String version) {
      return ORACLE.stream().filter(f -> SqlSyntax.oracleAtLeast(version, f.since())).map(OracleFunction::descriptor);
   }

   private static List<OracleFunction> oraclePack() {
      try (var stream = DatabaseCapabilities.class.getResourceAsStream("/dev/sqlghost/knowledge/oracle-functions.tsv")) {
         if (stream == null) return List.of();
         try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            var result = new ArrayList<OracleFunction>();
            for (String line; (line = reader.readLine()) != null;) {
               if (line.startsWith("#") || line.isBlank()) continue;
               String[] row = line.split("\t", -1);
               Kind kind = Kind.valueOf(row[1] + "_FUNCTION");
               var arguments = new ArrayList<Argument>();
               // Names only: with no type, a column is never judged incompatible.
               for (String argument : row[3].isEmpty() ? new String[0] : row[3].split(", "))
                  arguments.add(new Argument(argument, "", arguments.size() + 1, false, false));
               result.add(new OracleFunction(row[2], new Descriptor("oracle:" + row[0], row[0], "", kind, row[3], row[4],
                  Source.KNOWLEDGE_PACK, Verification.SUPPORTED_BY_DIALECT, ORACLE_DOCS,
                  new FunctionSignature(arguments, row[4], kind, SignatureCompleteness.PARTIAL))));
            }
            return List.copyOf(result);
         }
      } catch (IOException | IllegalArgumentException malformedPack) {
         return List.of();
      }
   }

   private static Map<String, List<Descriptor>> starRocksByName() {
      var grouped = new java.util.LinkedHashMap<String, List<Descriptor>>();
      for (Descriptor descriptor : STARROCKS)
         grouped.computeIfAbsent(descriptor.name(), ignored -> new ArrayList<>()).add(descriptor);
      grouped.replaceAll((name, overloads) -> List.copyOf(overloads));
      return Map.copyOf(grouped);
   }

   private static CompletionCache.Loaded load(DBCExecutionContext context, Lookup key) throws Exception {
      return MetadataSuggestions.recovering(context, () -> loadOnce(context, key)); // #99: reconnect after a lost connection
   }

   private static CompletionCache.Loaded loadOnce(DBCExecutionContext context, Lookup key) throws Exception {
      if (!context.isConnected()) throw new SQLException("not connected");
      var id = key.identity();
      long opening = System.nanoTime();
      try (var session = context.openSession(new VoidProgressMonitor(), DBCExecutionPurpose.META, "SQL Ghost function catalog")) {
         if (!(session instanceof JDBCSession jdbc)) return new CompletionCache.Loaded(List.of(), false);
         var timing = CompletionCache.timing();
         long querying = System.nanoTime();
         if (timing != null) timing.sessionNanos += querying - opening;
         var rows = new LinkedHashSet<String>();
         boolean visible = false;
         try {
            visible = nativeFunctions(jdbc, key, rows);
         } catch (SQLException | UnsupportedOperationException denied) {
            // A missing or restricted catalog is not evidence that a function is unsupported.
         }
         if (rows.isEmpty()) {
            try {
               var metadata = jdbc.getMetaData();
               for (String group : List.of(nullToEmpty(metadata.getStringFunctions()), nullToEmpty(metadata.getNumericFunctions()),
                     nullToEmpty(metadata.getTimeDateFunctions()), nullToEmpty(metadata.getSystemFunctions()))) {
                  for (String name : group.split(",")) add(rows, key, name.strip(), "", Kind.UNKNOWN, "?", "Unknown", Source.JDBC);
               }
            } catch (SQLException | UnsupportedOperationException unsupported) {
               // Driver-provided lists are optional.
            }
         }
         if (timing != null) timing.queryNanos += System.nanoTime() - querying;
         return new CompletionCache.Loaded(List.copyOf(rows), visible && rows.size() < CompletionCache.MAX_NAMES);
      }
   }

   private static boolean nativeFunctions(Connection jdbc, Lookup key, Collection<String> rows) throws SQLException {
      var id = key.identity();
      // StarRocks behind a MySQL driver reports "MySQL" 5.1.0; its own catalog statement tells the two apart.
      if (id.databaseProduct().equals("mysql") && id.databaseVersion() != null && id.databaseVersion().startsWith("5.1.0")) {
         try {
            return nativeFunctions(jdbc, new Lookup(new DatabaseIdentity(id.connectionId(), "starrocks", id.databaseVersion(),
               id.dialectId(), id.driverId(), id.catalog(), id.schema()), key.contextId(), key.bucket()), rows);
         } catch (SQLException realMySql) {
            // A genuine MySQL 5.1.0 rejects the statement: read its routines below.
         }
      }
      String sql = switch (key.identity().databaseProduct()) {
         case "postgresql" -> """
            SELECT n.nspname, p.proname, pg_get_function_identity_arguments(p.oid), pg_get_function_result(p.oid), p.prokind,
                   ARRAY(SELECT format_type(CASE WHEN p.provariadic <> 0 AND a.pos = p.pronargs
                                                 THEN p.provariadic ELSE a.type_oid END, NULL)
                         FROM unnest(p.proargtypes) WITH ORDINALITY a(type_oid, pos) ORDER BY a.pos),
                   ARRAY(SELECT coalesce(p.proargnames[a.pos], '')
                         FROM unnest(coalesce(p.proallargtypes, p.proargtypes::oid[]))
                              WITH ORDINALITY a(type_oid, pos)
                         WHERE p.proargmodes IS NULL OR p.proargmodes[a.pos] IN ('i','b','v') ORDER BY a.pos),
                   p.pronargdefaults, p.provariadic <> 0, p.proretset
            FROM pg_catalog.pg_proc p JOIN pg_catalog.pg_namespace n ON n.oid = p.pronamespace
            WHERE pg_function_is_visible(p.oid) AND has_function_privilege(p.oid, 'EXECUTE')
              AND left(lower(p.proname), 2) = ?
            """;
         case "mysql" -> """
            SELECT ROUTINE_SCHEMA, ROUTINE_NAME, DTD_IDENTIFIER
            FROM INFORMATION_SCHEMA.ROUTINES
            WHERE ROUTINE_TYPE = 'FUNCTION' AND ROUTINE_SCHEMA = DATABASE() AND LEFT(LOWER(ROUTINE_NAME), 2) = ?
            """;
         case "starrocks" -> "SHOW FULL BUILTIN FUNCTIONS";
         case "sqlite" -> "PRAGMA function_list";
         default -> "";
      };
      if (sql.isEmpty()) return false;
      if (key.identity().databaseProduct().equals("starrocks")) return starRocksBucket(jdbc, key, sql, rows);
      var jdbcArguments = "mysql".equals(key.identity().databaseProduct())
         ? jdbcArguments(jdbc, key.bucket()) : Map.<String, List<Argument>>of();
      try (var statement = jdbc.prepareStatement(sql)) {
         statement.setQueryTimeout(2);
         statement.setMaxRows(4096);
         if (sql.contains("?")) statement.setString(1, key.bucket());
         // StarRocks and pg_proc list one row per overload (max_by has hundreds): read all, then keep every name under the cap.
         Collection<String> found = overloadRows(key.identity().databaseProduct()) ? new LinkedHashSet<>() : rows;
         try (var result = statement.executeQuery()) {
            int scanned = 0;
            while (scanned < 4096 && (found != rows || rows.size() < CompletionCache.MAX_NAMES) && result.next()) {
               scanned++;
               readNative(result, key, found, jdbcArguments);
            }
            boolean everyName = found == rows || spreadOverloads(found, rows);
            return everyName && scanned < 4096 && rows.size() < CompletionCache.MAX_NAMES;
         }
      }
   }

   /** One dump of every builtin function per connection context: the server cannot filter, so each two-letter bucket reuses it. */
   private record Dump(long at, List<String> rows, boolean complete) {}
   private static final java.util.Map<String, Dump> DUMPS = new java.util.concurrent.ConcurrentHashMap<>();
   private static final java.util.Map<String, Object> LOCKS = new java.util.concurrent.ConcurrentHashMap<>();
   private static final long DUMP_NANOS = java.util.concurrent.TimeUnit.MINUTES.toNanos(10);

   private static boolean starRocksBucket(Connection jdbc, Lookup key, String sql, Collection<String> rows) throws SQLException {
      String id = key.identity().connectionId() + "|" + key.contextId();
      // Buckets are asked for in parallel (two words typed quickly): the second waits for the first dump, never asks again.
      Dump dump;
      synchronized (key.contextId() < 0 ? new Object() : LOCKS.computeIfAbsent(id, ignored -> new Object())) {
         dump = key.contextId() < 0 ? null : DUMPS.get(id); // -1: a test without a context, nothing to share
         if (dump == null || System.nanoTime() - dump.at() > DUMP_NANOS) {
            var everything = new Lookup(key.identity(), key.contextId(), "");
            var raw = new LinkedHashSet<String>();
            int scanned = 0;
            try (var statement = jdbc.prepareStatement(sql)) {
               statement.setQueryTimeout(2);
               statement.setMaxRows(4096);
               try (var result = statement.executeQuery()) {
                  while (scanned < 4096 && result.next()) {
                     scanned++;
                     readNative(result, everything, raw, Map.of());
                  }
               }
            }
            dump = new Dump(System.nanoTime(), List.copyOf(raw), scanned < 4096);
            if (key.contextId() >= 0) {
               if (DUMPS.size() > 16) DUMPS.clear();
               DUMPS.put(id, dump);
            }
         }
      }
      var mine = new LinkedHashSet<String>();
      for (String row : dump.rows()) if (matches(key.bucket(), row.substring(0, row.indexOf('\t')))) mine.add(row);
      boolean everyName = spreadOverloads(mine, rows);
      return everyName && dump.complete() && rows.size() < CompletionCache.MAX_NAMES;
   }

   private static boolean overloadRows(String product) {
      return product.equals("starrocks") || product.equals("postgresql");
   }

   /** One overload of every name first, then second overloads and so on, below the cache's cap; false if a name was cut. */
   private static boolean spreadOverloads(Collection<String> found, Collection<String> rows) {
      var byName = new java.util.LinkedHashMap<String, java.util.ArrayDeque<String>>();
      for (String row : found)
         byName.computeIfAbsent(row.substring(0, row.indexOf('\t')), name -> new java.util.ArrayDeque<>()).add(row);
      boolean everyName = byName.size() < CompletionCache.MAX_NAMES;
      while (!byName.isEmpty() && rows.size() < CompletionCache.MAX_NAMES - 1) {
         for (var overloads = byName.values().iterator(); overloads.hasNext() && rows.size() < CompletionCache.MAX_NAMES - 1;) {
            var next = overloads.next();
            rows.add(next.removeFirst());
            if (next.isEmpty()) overloads.remove();
         }
      }
      return everyName;
   }

   static boolean nativeFunctions(Connection jdbc, String product, String catalog, String schema, String prefix,
         Collection<String> rows) throws SQLException {
      return nativeFunctions(jdbc, product, "", catalog, schema, prefix, rows);
   }

   static boolean nativeFunctions(Connection jdbc, String product, String version, String catalog, String schema, String prefix,
         Collection<String> rows) throws SQLException {
      return nativeFunctions(jdbc, product, version, -1, catalog, schema, prefix, rows);
   }

   static boolean nativeFunctions(Connection jdbc, String product, String version, long context, String catalog, String schema,
         String prefix, Collection<String> rows) throws SQLException {
      var identity = new DatabaseIdentity("jdbc-test", product.toLowerCase(Locale.ROOT), version, "", "", catalog, schema);
      return nativeFunctions(jdbc, new Lookup(identity, context, prefix.substring(0, Math.min(2, prefix.length())).toLowerCase(Locale.ROOT)), rows);
   }

   private static Map<String, List<Argument>> jdbcArguments(Connection jdbc, String bucket) {
      var arguments = new java.util.HashMap<String, List<Argument>>();
      try {
         var metadata = jdbc.getMetaData();
         String prefix = JdbcNames.literalPattern(bucket, metadata.getSearchStringEscape());
         if (prefix == null) return Map.of();
         try (var columns = metadata.getFunctionColumns(jdbc.getCatalog(), null, prefix + "%", "%")) {
            int scanned = 0;
            while (columns.next()) {
               if (++scanned > 4096) return Map.of();
               String id = columns.getString("FUNCTION_CAT") + "." + columns.getString("FUNCTION_NAME");
               var args = arguments.computeIfAbsent(id, ignored -> new ArrayList<>());
               int mode = columns.getInt("COLUMN_TYPE");
               if (mode == java.sql.DatabaseMetaData.functionColumnIn || mode == java.sql.DatabaseMetaData.functionColumnInOut)
                  args.add(new Argument(nullToEmpty(columns.getString("COLUMN_NAME")), nullToEmpty(columns.getString("TYPE_NAME")),
                     columns.getInt("ORDINAL_POSITION"), false, false));
            }
         }
      } catch (SQLException | UnsupportedOperationException unsupported) {
         return Map.of();
      }
      arguments.values().forEach(args -> args.sort(java.util.Comparator.comparingInt(Argument::position)));
      return arguments;
   }

   private static Object[] array(ResultSet row, int column) throws SQLException {
      var value = row.getArray(column);
      try { return (Object[]) value.getArray(); }
      finally { value.free(); }
   }

   private static List<Argument> postgresArguments(ResultSet row) throws SQLException {
      var types = array(row, 6);
      var names = array(row, 7);
      var args = new ArrayList<Argument>();
      boolean variadic = row.getBoolean(9);
      int firstOptional = types.length - row.getInt(8);
      for (int i = 0; i < types.length; i++) {
         args.add(new Argument(i < names.length ? names[i].toString() : "", types[i].toString(), i + 1,
            i >= firstOptional, variadic && i == types.length - 1));
      }
      return args;
   }

   private static void readNative(ResultSet row, Lookup key, Collection<String> rows,
         Map<String, List<Argument>> jdbcArguments) throws SQLException {
      switch (key.identity().databaseProduct()) {
         case "postgresql" -> {
            String result = row.getString(4);
            var args = postgresArguments(row);
            // #184: SQL cannot call a function with an internal argument or result, nor a trigger function.
            if (result != null && UNCALLABLE_RESULTS.contains(result)
               || args.stream().anyMatch(arg -> arg.type().equals("internal"))) return;
            add(rows, key, row.getString(2), row.getString(1), switch (row.getString(5)) {
               case "f" -> row.getBoolean(10) ? Kind.TABLE_FUNCTION : Kind.SCALAR_FUNCTION;
               case "a" -> Kind.AGGREGATE_FUNCTION;
               case "w" -> Kind.WINDOW_FUNCTION;
               case "p" -> Kind.PROCEDURE;
               default -> Kind.UNKNOWN;
            }, row.getString(3), result, Source.NATIVE, args, SignatureCompleteness.COMPLETE);
         }
         case "mysql" -> {
            String name = row.getString(2), schema = row.getString(1);
            var args = jdbcArguments.get(schema + "." + name);
            String display = args == null ? "?" : args.stream().map(arg -> (arg.name() + " " + arg.type()).strip())
               .collect(java.util.stream.Collectors.joining(", "));
            add(rows, key, name, schema, Kind.SCALAR_FUNCTION, display, row.getString(3), Source.NATIVE,
               args, SignatureCompleteness.PARTIAL);
         }
         case "sqlite" -> add(rows, key, row.getString("name"), "", "s".equals(row.getString("type"))
            ? Kind.SCALAR_FUNCTION : Kind.UNKNOWN, row.getString("narg") + " arguments", "Unknown", Source.NATIVE);
         case "starrocks" -> {
            String signature = row.getString(1);
            int open = signature.indexOf('(');
            if (open < 1 || !signature.endsWith(")")) return;
            Kind kind = switch (row.getString(3).toLowerCase(Locale.ROOT)) {
               case "scalar" -> Kind.SCALAR_FUNCTION;
               case "aggregate" -> Kind.AGGREGATE_FUNCTION;
               case "table" -> Kind.TABLE_FUNCTION;
               default -> Kind.UNKNOWN;
            };
            add(rows, key, signature.substring(0, open), "", kind, signature.substring(open + 1, signature.length() - 1),
               row.getString(2), Source.NATIVE);
         }
         default -> {}
      }
   }

   private static void add(Collection<String> rows, Lookup key, String name, String schema, Kind kind, String args, String returns, Source source) {
      add(rows, key, name, schema, kind, args, returns, source, null, SignatureCompleteness.UNKNOWN);
   }

   private static void add(Collection<String> rows, Lookup key, String name, String schema, Kind kind, String args,
         String returns, Source source, List<Argument> structured, SignatureCompleteness completeness) {
      int limit = source == Source.NATIVE && overloadRows(key.identity().databaseProduct()) ? 4096 : CompletionCache.MAX_NAMES;
      if (rows.size() >= limit || name == null || !NAME.matcher(name).matches() || !matches(key.bucket(), name)) return;
      if (key.identity().databaseProduct().equals("postgresql") && !name.equals(name.toLowerCase(Locale.ROOT))) return;
      var encoded = new StringBuilder(String.join("\t", name, safe(schema), kind.name(), safe(args), safe(returns), source.name()));
      if (structured != null) {
         encoded.append("\t").append(completeness);
         for (var argument : structured) {
            encoded.append("\t").append(safe(argument.name())).append("\t").append(safe(argument.type()))
               .append("\t").append(argument.position()).append("\t").append(argument.optional())
               .append("\t").append(argument.variadic());
         }
      }
      rows.add(encoded.toString());
   }

   static Descriptor decode(String row) {
      String[] fields = row.split("\t", -1);
      Source source = Source.valueOf(fields[5]);
      if (fields.length > 6) {
         var args = new ArrayList<Argument>();
         for (int i = 7; i < fields.length; i += 5)
            args.add(new Argument(fields[i], fields[i + 1], Integer.parseInt(fields[i + 2]),
               Boolean.parseBoolean(fields[i + 3]), Boolean.parseBoolean(fields[i + 4])));
         return new Descriptor(fields[1] + "." + fields[0] + "(" + fields[3] + ")", fields[0], fields[1],
            Kind.valueOf(fields[2]), fields[3], fields[4], source, Verification.VERIFIED, "",
            new FunctionSignature(args, fields[4], Kind.valueOf(fields[2]), SignatureCompleteness.valueOf(fields[6])));
      }
      return new Descriptor(fields[1] + "." + fields[0] + "(" + fields[3] + ")", fields[0], fields[1],
         Kind.valueOf(fields[2]), fields[3], fields[4], source,
         source == Source.NATIVE ? Verification.VERIFIED : Verification.UNKNOWN, "");
   }

   private static String nullToEmpty(String value) { return value == null ? "" : value; }

   private static String safe(String value) {
      if (value == null) return "";
      return value.substring(0, Math.min(256, value.length())).replaceAll("[\\p{Cntrl}]", " ");
   }
}
