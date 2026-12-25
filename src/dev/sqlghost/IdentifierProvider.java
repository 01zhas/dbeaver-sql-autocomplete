package dev.sqlghost;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import dev.sqlghost.CompletionChoices.Choice;
import dev.sqlghost.Recommendation.Freshness;
import dev.sqlghost.Recommendation.Source;
import dev.sqlghost.Recommendation.Type;
import dev.sqlghost.Recommendation.Verification;

/**
 * #152: the identifier, grammar, function, alias, join and snippet rows of the editor as {@link Recommendation}s. Every
 * input is already in memory; nothing here reads JDBC or disk, and the order of a batch means nothing.
 */
record IdentifierProvider(String name, boolean pending, Function<Recommendation.Context, List<Recommendation>> source)
      implements Recommendation.Provider {
   /** Bound per rule, as the explicit list had; familiar names are kept first when it cuts. */
   private static final int BOUND = 96;

   @Override
   public Recommendation.Batch provide(Recommendation.Context context) {
      return new Recommendation.Batch(source.apply(context), pending);
   }

   /** A function call around the caret and the column types already cached (null when unknown). */
   record Arguments(DatabaseCapabilities.FunctionInfo signature, Function<ColumnInspector.Ref, String> cachedType) {
      static final Arguments NONE = new Arguments(null, ref -> null);
   }

   /**
    * Tables or columns for the caret's target: prefix, quoted, fragment, exact and saved matches.
    * {@code fragments} and {@code saved} apply to a table search only.
    */
   static IdentifierProvider names(List<String> names, List<String> fragments, List<String> saved, Arguments arguments, boolean pending) {
      return new IdentifierProvider("names", pending, context -> {
         var analysis = context.analysis();
         var target = analysis == null ? null : analysis.target();
         if (target == null || !SqlCompletionContext.quotesNames(target.prefix(), context.dialect())) return List.of();
         boolean tables = target.tableSearch();
         String typed = target.prefix(), kind = tables ? "Table" : "Column";
         Function<String, ColumnInspector.Ref> ref = name -> tables ? table(target.schema(), name, false)
            : target.relation() == null || target.parts() != null ? null : new ColumnInspector.Ref(target.relation(), name);
         var prefixed = CompletionChoices.combine(CompletionChoices.familiarSuffixes(names, typed, null, BOUND, context.familiarity()),
               typed, kind, List.of(), BOUND).stream()
            .map(choice -> annotate(choice, target, analysis.columnAlias())).toList();
         var rows = new ArrayList<>(CompletionChoices.consistentCase(prefixed, typed, names, context.dialect()));
         if (target.localColumns() == null)
            rows.addAll(CompletionChoices.quotedNames(names, typed, kind,
               name -> tables ? table(target.schema(), name, true) : ref.apply(name), analysis.columnAlias(), BOUND));
         if (tables)
            rows.addAll(CompletionChoices.relationFragments(fragments, typed, target.schema(), BOUND, context.familiarity()));
         else if (target.relation() != null)
            rows.addAll(CompletionChoices.columnFragments(names, typed, target.relation(), analysis.columnAlias(), BOUND,
               context.familiarity()));
         rows.addAll(CompletionChoices.exactFirst(List.of(), names, typed, kind, ref, 1));
         Type type = tables ? Type.TABLE : Type.COLUMN;
         String scope = tables ? key(target.schema()) : key(target.relation());
         boolean local = target.localColumns() != null;
         var result = new ArrayList<Recommendation>();
         for (var row : rows) result.add(identifier(context, compatible(context, row, arguments), type, scope,
            local ? Source.DOCUMENT : Source.METADATA, local ? Verification.SYNTACTIC : Verification.VERIFIED, Freshness.CURRENT));
         if (tables && target.schema() == null)
            for (var row : ctes(context, typed))
               result.add(identifier(context, row, type, "", Source.DOCUMENT, Verification.SYNTACTIC, Freshness.CURRENT));
         if (tables) {
            var live = new ArrayList<>(names);
            live.addAll(fragments);
            for (var row : CompletionChoices.savedNames(saved, live, typed, target.schema(), 8, context.dialect()))
               result.add(identifier(context, row, type, scope, Source.SAVED_METADATA, Verification.UNKNOWN, Freshness.SAVED));
         } else if (!local && target.relation() != null) {
            // Columns saved by an earlier session, until the server's answer replaces them (a dropped column goes then).
            var shown = new java.util.HashSet<String>();
            for (String name : names) shown.add(name.toLowerCase(java.util.Locale.ROOT));
            int offered = 0;
            for (String name : saved) {
               if (offered >= 8 || shown.contains(name.toLowerCase(java.util.Locale.ROOT)) || !name.matches("[A-Za-z_][A-Za-z0-9_$]*")
                  || name.length() <= typed.length() || !name.regionMatches(true, 0, typed, 0, typed.length())) continue;
               offered++;
               result.add(identifier(context, new Choice(name.substring(typed.length()), name + "  ·  " + CompletionChoices.SAVED, null, false),
                  type, scope, Source.SAVED_METADATA, Verification.UNKNOWN, Freshness.SAVED));
            }
         }
         return result;
      });
   }

   /** CTEs whose definition is closed before the caret, spelled as written; quoted ones are left to the user. */
   private static List<Choice> ctes(Recommendation.Context context, String typed) {
      String left = context.sql().substring(0, context.cursor() - typed.length());
      var result = new ArrayList<Choice>();
      for (String key : SqlCompletionContext.visibleCtes(left, left.length())) {
         var written = Pattern.compile("(?i)(?<![\\w\"`\\[])" + Pattern.quote(key) + "(?![\\w\"`\\]])").matcher(left);
         if (!written.find()) continue;
         String name = written.group();
         if (name.length() > typed.length() && name.regionMatches(true, 0, typed, 0, typed.length()))
            result.add(new Choice(name.substring(typed.length()), name + "  ·  CTE", null, false));
      }
      return result;
   }

   /** Columns of several visible relations (#33); {@code names} holds one verified list per source, in order. */
   static IdentifierProvider sourceColumns(SqlCompletionContext.Sources sources, List<List<String>> names, Arguments arguments,
         boolean pending) {
      return new IdentifierProvider("source-columns", pending, context -> {
         if (sources != null && !SqlCompletionContext.quotesNames(sources.prefix(), context.dialect())) return List.of();
         var all = names.stream().flatMap(List::stream).toList();
         var rows = CompletionChoices.consistentCase(CompletionChoices.sourceColumns(sources, names, BOUND, context.familiarity()),
            sources == null ? "" : sources.prefix(), all, context.dialect());
         return rows.stream().map(row -> identifier(context, compatible(context, row, arguments), Type.COLUMN,
            key(row.column().relation()), Source.METADATA, Verification.VERIFIED, Freshness.CURRENT)).toList();
      });
   }

   static IdentifierProvider schemas(List<String> names, boolean pending) {
      return new IdentifierProvider("schemas", pending, context -> {
         var target = context.analysis() == null ? null : context.analysis().target();
         if (target == null || !target.tableSearch() || target.schema() != null) return List.of();
         return CompletionChoices.schemas(names, target.prefix(), BOUND).stream()
            // Behind tables that match as well.
            .map(row -> build(context, row, Type.SCHEMA, "", Source.METADATA, Verification.VERIFIED, Freshness.CURRENT, 0.5, 0, 0)).toList();
      });
   }

   /**
    * Qualifiers for a predicate, SELECT output aliases, and alias declarations after a table. {@code visible} are the
    * statement's aliases (already narrowed by the semantic scope); {@code declaration} may be null.
    */
   static IdentifierProvider aliases(List<String> visible, AliasSuggestions.Site declaration, List<String> learned) {
      return new IdentifierProvider("aliases", false, context -> {
         var result = new ArrayList<Recommendation>();
         var analysis = context.analysis();
         if (analysis != null)
            for (var row : CompletionChoices.predicateAliases(
                  new SqlCompletionContext.Analysis(analysis.target(), analysis.syntax(), visible)))
               result.add(candidate(context, row, Type.ALIAS, "", Source.DOCUMENT, Verification.SYNTACTIC, 1, 0, 0));
         var target = analysis == null ? null : analysis.target();
         var site = analysis == null ? null : analysis.syntax();
         // #156: a qualifier of a relation already written, outside the predicate positions handled above.
         if (context.explicit() && site != null && site.slot() == SqlSyntax.Slot.EXPRESSION && analysis.visibleAliases().isEmpty()
               && (target == null || !target.tableSearch()) && (!site.prefix().isEmpty() || SqlSyntax.following(
                  context.sql().substring(0, context.cursor())).isEmpty()))
            for (var row : CompletionChoices.aliases(SqlCompletionContext.qualifiers(context.sql(), context.cursor()),
                  site.prefix(), ""))
               result.add(candidate(context, row, Type.ALIAS, "", Source.DOCUMENT, Verification.SYNTACTIC, 0.5, 0, 0));
         String typed = target != null ? target.prefix() : site != null ? site.prefix() : null;
         if (typed != null && (target == null || !target.tableSearch()))
            for (var row : CompletionChoices.outputAliases(
                  SqlCompletionContext.outputAliases(context.sql(), context.cursor(), context.dialect()), typed))
               result.add(candidate(context, row, Type.ALIAS, "", Source.DOCUMENT, Verification.SYNTACTIC, 1, 0, 0));
         if (declaration != null)
            for (String alias : AliasSuggestions.suggest(declaration, learned)) {
               boolean used = learned.stream().anyMatch(alias::equalsIgnoreCase);
               var row = new Choice(alias.substring(declaration.prefix().length()), alias + "  ·  Alias", null, false);
               result.add(candidate(context, row, Type.ALIAS, declaration.relation(), used ? Source.EXACT_HISTORY : Source.GRAMMAR,
                  Verification.SYNTACTIC, 1, 0, used ? 1 : 0));
            }
         return result;
      });
   }

   /** Join predicates as loaded by the metadata lookup ({@code F:} foreign key, otherwise similar columns). */
   static IdentifierProvider joins(List<String> loaded, String leftExpression, boolean pending) {
      return new IdentifierProvider("joins", pending, context -> {
         var result = new ArrayList<Recommendation>();
         for (String condition : loaded) {
            boolean key = condition.startsWith("F:");
            String[] parts = condition.substring(2).split("\t", -1);
            String text = JoinSuggestions.rightSide(parts[0], leftExpression);
            if (text == null) continue;
            String note = key && parts.length >= 5 ? JoinSuggestions.multiplicationNote(JoinSuggestions.Cardinality.valueOf(parts[2]),
               parts[3], parts[4], context.sql()) : "";
            String indexed = key && parts.length >= 6 ? parts[5] : "";
            boolean virtual = key && parts.length >= 7 && parts[6].equals("virtual");
            String label = key ? (virtual ? "  ·  Virtual foreign key" : "  ·  Foreign key") + (parts.length > 1 ? " " + parts[1] : "")
                  + (note.isEmpty() ? "" : "  ·  " + note) + (indexed.isEmpty() ? "" : "  ·  " + indexed)
               : "  ·  Similar columns (check)";
            result.add(candidate(context, new Choice(text, text + label, null, false), Type.JOIN, "",
               key ? Source.FOREIGN_KEY : Source.METADATA, key ? Verification.VERIFIED : Verification.UNKNOWN, 1, 0, 0));
         }
         return result;
      });
   }

   static IdentifierProvider syntax(List<String> statementKeywords, List<String> dialectMatches, Map<String, Integer> statementStarts) {
      return syntax(statementKeywords, dialectMatches, statementStarts, "");
   }

   static IdentifierProvider snippets() {
      return snippets("");
   }

   /** Keywords, grammar templates and ungrouped SELECT expressions. {@code statementStarts}: executed first words. */
   static IdentifierProvider syntax(List<String> statementKeywords, List<String> dialectMatches, Map<String, Integer> statementStarts,
         String version) {
      return new IdentifierProvider("syntax", false, context -> {
         var site = context.analysis() == null ? null : context.analysis().syntax();
         String before = context.sql().substring(0, context.cursor());
         var result = new ArrayList<Recommendation>();
         int most = statementStarts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
         for (var row : SqlSyntax.choices(site, List.of(), context.explicit(), before, context.dialect(), statementKeywords,
               dialectMatches, version)) {
            boolean template = row.label().endsWith("SQL template");
            double used = most == 0 || site.slot() != SqlSyntax.Slot.START ? 0
               : statementStarts.getOrDefault(SqlHistory.firstToken(site.prefix() + row.suffix()).toUpperCase(Locale.ROOT), 0)
                  / (double) most;
            result.add(candidate(context, row, template ? Type.SNIPPET : Type.KEYWORD, "", Source.GRAMMAR, Verification.SYNTACTIC,
               0.5, 0, used));
         }
         // #152: constructs already under way; relation and statement-start slots keep their own rows.
         if (site != null && site.slot() != SqlSyntax.Slot.RELATION)
            for (var offer : SqlStructures.offers(before, site.prefix(), context.dialect())) {
               String suffix = offer.text().substring(site.prefix().length());
               var row = new Choice(suffix, offer.text() + (offer.skeleton() ? "  ·  Upsert" : "  ·  SQL"), null, false);
               result.add(candidate(context, row, offer.skeleton() ? Type.SNIPPET : Type.KEYWORD, "", Source.GRAMMAR,
                  Verification.SYNTACTIC,
                  offer.certain() ? 1 : offer.skeleton() || offer.text().split(" ").length < 3 ? 0.5 : 0.25, 0, 0));
            }
         var like = SqlSyntax.likeTemplate(site, before);
         if (like != null) result.add(candidate(context, like, Type.SNIPPET, "", Source.GRAMMAR, Verification.SYNTACTIC, 0.5, 0, 0));
         var dialect = SqlSyntax.dialectTemplate(engineContext(context));
         if (dialect != null) result.add(candidate(context, dialect, Type.SNIPPET, "", Source.GRAMMAR, Verification.SYNTACTIC, 1, 0, 0));
         var target = context.analysis() == null ? null : context.analysis().target();
         if (target == null || target.prefix().isEmpty())
            for (var row : CompletionChoices.groupingExpressions(
                  SqlCompletionContext.ungroupedExpressions(context.sql(), context.cursor())))
               result.add(candidate(context, row, Type.SEQUENCE, "", Source.DOCUMENT, Verification.SYNTACTIC, 1, 1, 0));
         return result;
      });
   }

   static IdentifierProvider functions(DatabaseCapabilities.Snapshot capabilities) {
      return new IdentifierProvider("functions", !capabilities.complete(), context -> {
         var site = context.analysis() == null ? null : context.analysis().syntax();
         if (site == null || site.prefix().length() < 2) return List.of();
         return capabilities.popup(engineContext(context), context.deadlineNanos()).stream()
            .map(row -> candidate(context, row, Type.FUNCTION, "", Source.FUNCTION_CATALOG,
               row.function().overloads().getFirst().verified() ? Verification.VERIFIED : Verification.SYNTACTIC, 1, 0, 0))
            .toList();
      });
   }

   /** #28: snippets exist only in an explicitly requested list. */
   static IdentifierProvider snippets(String version) {
      return new IdentifierProvider("snippets", false, context -> {
         var site = context.analysis() == null ? null : context.analysis().syntax();
         if (!context.explicit() || site == null) return List.of();
         var rows = SqlSnippets.at(site, context.dialect(), version, context.sql(), context.cursor());
         var result = new ArrayList<Recommendation>();
         // The template order is the preference; without it the ranker puts the shorter CAST above CASE.
         for (int i = 0; i < rows.size(); i++) result.add(candidate(context, rows.get(i), Type.SNIPPET, "", Source.GRAMMAR,
            Verification.SYNTACTIC,
            // #195: a template that wraps an aggregate stays behind the plain function of that name.
            rows.get(i).suffix().regionMatches(true, 0, "SUM(", 0, 4) ? 0 : 0.5 - i * 0.0001, 0, 0));
         return result;
      });
   }

   private static PredictionEngine.SQLContext engineContext(Recommendation.Context context) {
      return PredictionEngine.context(context.connection(), context.dialect(), context.schema(), context.sql(), context.cursor(), "");
   }

   /** The relation behind a prefix match, for details (F2) and argument types. */
   private static Choice annotate(Choice choice, SqlCompletionContext.Target target, String columnAlias) {
      boolean column = target.relation() != null && target.localColumns() == null && target.parts() == null;
      if (!column && !target.tableSearch()) return choice;
      String name = target.prefix() + choice.suffix();
      char quote = SqlCompletionContext.openQuote(name);
      char end = SqlCompletionContext.closing(quote);
      boolean quoted = quote != 0 && name.length() > 1 && name.charAt(name.length() - 1) == end;
      if (quoted) name = name.substring(1, name.length() - 1).replace("" + end + end, "" + end);
      if (!column && (name.isEmpty() || name.indexOf('.') >= 0)) return choice;
      return new Choice(choice.suffix(), choice.label(), null, true,
         column ? new ColumnInspector.Ref(target.relation(), name) : table(target.schema(), name, quoted), 0, null,
         column ? columnAlias : null);
   }

   private static ColumnInspector.Ref table(SqlCompletionContext.Name schema, String name, boolean quoted) {
      return new ColumnInspector.Ref(new SqlCompletionContext.Relation(null, schema, new SqlCompletionContext.Name(name, quoted)), null);
   }

   /** A column whose cached type fits the argument at the caret says so; unknown types change nothing. */
   private static Choice compatible(Recommendation.Context context, Choice choice, Arguments arguments) {
      if (arguments.signature() == null || choice.column() == null || choice.column().table()) return choice;
      String type = arguments.cachedType().apply(choice.column());
      if (type == null || arguments.signature().compatibility(type) != DatabaseCapabilities.Compatibility.COMPATIBLE
            || !PredictionEngine.validInsertion(engineContext(context), choice.suffix())) return choice;
      return new Choice(choice.suffix(), choice.label() + "  ·  Compatible argument", null, true, choice.column(), 0,
         arguments.signature(), choice.columnAlias(), choice.replace());
   }

   private static String key(SqlCompletionContext.Name name) {
      return name == null ? "" : name.key();
   }

   private static String key(SqlCompletionContext.Relation relation) {
      return relation == null ? "" : key(relation.catalog()) + "." + key(relation.schema()) + "." + key(relation.table());
   }

   private static Recommendation identifier(Recommendation.Context context, Choice choice, Type type, String scope, Source source,
         Verification verification, Freshness freshness) {
      return build(context, choice, type, scope, source, verification, freshness, choice.function() == null ? 0.8 : 1, 0, 0);
   }

   private static Recommendation candidate(Recommendation.Context context, Choice choice, Type type, String scope, Source source,
         Verification verification, double syntax, double document, double executed) {
      return build(context, choice, type, scope, source, verification, Freshness.CURRENT, syntax, document, executed);
   }

   private static Recommendation build(Recommendation.Context context, Choice choice, Type type, String scope, Source source,
         Verification verification, Freshness freshness, double syntax, double document, double executed) {
      // The name this row stands for: the label up to its detail.
      int detail = choice.label().indexOf("  ·  ");
      String word = SqlCompletionContext.unquoted(detail < 0 ? choice.label() : choice.label().substring(0, detail));
      if (word.endsWith(".")) word = word.substring(0, word.length() - 1);
      var target = context.analysis() == null ? null : context.analysis().target();
      String typed = SqlCompletionContext.unquoted(target != null ? target.prefix() : context.prefix());
      int rank = typed.isEmpty() ? -1 : CompletionChoices.searchRank(typed, word, null);
      double lexical = rank < 0 ? 0 : new double[] {1, 0.9, 0.6, 0.4, 0.2}[rank];
      if (choice.identifier()) {
         int familiar = context.familiarity().rank(word);
         if (familiar == 0) document = 1;
         if (familiar == 1) executed = 1;
      }
      return new Recommendation(Recommendation.identity(type, scope, choice.replace(), choice.suffix()), choice.suffix(),
         choice.replace(), type, scope, Set.of(source), verification, freshness,
         new Recommendation.Signals(lexical, syntax, document, 0, executed, 0, 0,
            Math.max(0, choice.suffix().length() - choice.replace())), choice);
   }
}
