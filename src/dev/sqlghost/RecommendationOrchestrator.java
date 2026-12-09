package dev.sqlghost;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import dev.sqlghost.CompletionChoices.Choice;
import dev.sqlghost.Recommendation.Freshness;
import dev.sqlghost.Recommendation.Source;
import dev.sqlghost.Recommendation.Type;
import dev.sqlghost.Recommendation.Verification;

/** Runs every provider for one request and publishes the one ranked snapshot both surfaces filter (#152). No SWT, no JDBC. */
final class RecommendationOrchestrator {
   /** Providers whose edits may be drawn inline; every other row is for the list. */
   private static final Set<String> INLINE = Set.of("sequence", "continuations", "rule", "owned");
   private final List<Recommendation.Provider> providers;

   RecommendationOrchestrator(List<Recommendation.Provider> providers) {
      this.providers = List.copyOf(providers);
   }

   /**
    * @param list a list is shown for this revision, with at most {@code limit} rows
    * @param endsLine inline text is drawn only at the end of a line
    * @param typedName part of a name stands before the caret, so the first row may be completed inline beside the list
    * @param function the only function matching the typed name, or empty
    */
   record Rules(boolean list, int limit, boolean endsLine, boolean typedName, String function) {}

   /** Which way one request goes; the editor only applies it. */
   enum Path { REMAINDER, VALUES, CLOSE_VALUES, OPENING, NO_STATEMENT, SUPPRESSED, NAMES }

   /**
    * @param list a list is shown
    * @param opens typing opens the compact list now
    * @param resetContinuation the pending-list continuation of the previous revision is forgotten
    * @param owned rows that own the caret (see {@link Inputs#owned}), or null
    * @param analysis for {@link Path#NAMES}, the analysis the providers are asked with
    */
   record Route(Path path, boolean list, boolean opens, boolean resetContinuation, List<Choice> owned, Type ownedType,
         SqlCompletionContext.Analysis analysis) {
      private static Route of(Path path, boolean list, boolean reset) {
         return new Route(path, list, false, reset, null, Type.KEYWORD, null);
      }

      private static Route owned(Path path, boolean list, boolean reset, List<Choice> rows, Type type) {
         return new Route(path, list, false, reset, rows, type, null);
      }
   }

   /** The unaccepted rest of a partially accepted suggestion and the context it was verified for. */
   record Remainder(GhostTextAddIn.Context context, Choice choice) {}

   /** Sources of caret-owning rows, each asked only when the earlier ones leave the caret free. */
   interface OwnedSources {
      /** Null without a partial acceptance. */
      Remainder remainder();

      List<LiteralValues.Suggestion> learnedValues();

      /** Current date or instant for a temporal comparison; may start a column type lookup. */
      List<Choice> temporal();

      /** The statement-opening rows, or null where this caret does not open a statement. */
      List<Choice> opening();
   }

   /**
    * After a partial acceptance the rest of the suggestion was verified for exactly this context, so a refresh
    * keeps it instead of letting a shorter rule (for example the alias after WHERE) replace it.
    */
   static boolean keepsRemainder(GhostTextAddIn.Context remainder, GhostTextAddIn.Context current, boolean explicit) {
      return !explicit && remainder != null && remainder.equals(current);
   }

   /** Precedence of one request: accepted remainder, values, statement opening, then the common candidate pool. */
   static Route route(RequestContext request, SurfaceSelector.ListState state, OwnedSources sources) {
      var context = request.caret();
      var statement = request.statement();
      var analysis = request.analysis();
      boolean requested = request.requested();
      var remainder = sources.remainder();
      // As a value it is not re-checked against the caret site, which may now lie inside a literal.
      if (remainder != null && keepsRemainder(remainder.context(), context, requested))
         return Route.owned(Path.REMAINDER, false, false, List.of(remainder.choice()), Type.VALUE);
      if (statement != null && !state.nativeAssist() && !(requested && state.automatic() && !state.values())) {
         var values = sources.learnedValues();
         var offered = new ArrayList<Choice>();
         for (var value : values) offered.add(new Choice(value.insertion(), value.value() + "  ·  Value", null, false));
         for (var temporal : sources.temporal())
            if (offered.stream().noneMatch(choice -> choice.suffix().equalsIgnoreCase(temporal.suffix()))) offered.add(temporal);
         if (!offered.isEmpty()) {
            // One learned value is Ghost Text at the end of a line; anything else is the compact list.
            boolean list = !(offered.size() == 1 && values.size() == 1 && !requested && context.endsLine());
            return Route.owned(Path.VALUES, list, list, offered, Type.VALUE);
         }
         if (state.values()) return Route.of(Path.CLOSE_VALUES, false, false);
      }
      var opening = sources.opening();
      if (opening != null)
         return Route.owned(Path.OPENING, requested, true, requested ? opening : statement == null ? List.of()
            : PredictionPipeline.rule(statement.sql(), statement.cursor(), opening), Type.KEYWORD);
      if (statement == null || analysis == null) return Route.of(Path.NO_STATEMENT, requested, true);

      boolean continuing = SurfaceSelector.continuesNames(request, state);
      boolean opens = SurfaceSelector.opensList(request, state, continuing);
      if (opens) {
         var resolved = SqlCompletionContext.analyzeStatement(statement.sql(), statement.cursor(), true, request.caret().dialect());
         if (resolved != null) analysis = resolved;
      }
      boolean list = requested || opens;
      return new Route(!list && !context.endsLine() ? Path.SUPPRESSED : Path.NAMES, list, opens, requested || !continuing,
         null, Type.KEYWORD, analysis);
   }

   /** What both surfaces show: {@code inline} (may be null) and {@code rows} are elements of {@code snapshot.ranked()}. */
   record Offer(Recommendation.Snapshot snapshot, Recommendation inline, List<Recommendation> rows, Set<String> inlineEdits) {}

   /** Local only: providers do not block, so asynchronous results arrive through a later call for the same revision. */
   Recommendation.Snapshot recommend(Recommendation.Context context) {
      return SharedRanker.rank(context, collect(context));
   }

   Offer offer(Recommendation.Context context, Rules rules) {
      var batches = collect(context);
      var snapshot = SharedRanker.rank(context, batches);
      var rows = rules.list() ? SurfaceSelector.dropdown(snapshot, context, rules.limit()) : List.<Recommendation>of();
      var allowed = new HashSet<String>();
      batches.forEach((name, batch) -> {
         if (INLINE.contains(name)) for (var candidate : batch.candidates()) allowed.add(CandidatePool.edit(candidate, context.prefix()));
      });
      var inline = rules.endsLine() ? inline(snapshot, context, rules, rows, allowed) : null;
      return new Offer(snapshot, inline, rows, allowed);
   }

   /** The inline gate over one snapshot; {@code allowed} are the edits that may be drawn inline. */
   static Recommendation inline(Recommendation.Snapshot snapshot, Recommendation.Context context, Rules rules,
         List<Recommendation> rows, Set<String> allowed) {
      var eligible = snapshot.ranked().stream().filter(candidate -> allowed.contains(CandidatePool.edit(candidate, context.prefix()))
         && (!onlyFunction(candidate) || candidate.insertion().equals(rules.function()))).toList();
      // #18: a single foreign key speaks inline only where history has nothing to continue with.
      if (eligible.stream().anyMatch(RecommendationOrchestrator::replayed))
         eligible = eligible.stream().filter(candidate -> candidate.type() != Type.JOIN || replayed(candidate)).toList();
      var inline = SurfaceSelector.inline(snapshot, context, eligible).orElse(null);
      return inline == null && rules.typedName() ? SurfaceSelector.besideList(rows) : inline;
   }

   private static boolean replayed(Recommendation candidate) {
      return candidate.sources().contains(Source.EXACT_HISTORY) || candidate.sources().contains(Source.TEMPLATE_HISTORY);
   }

   /** A function known only from the catalog: neither history nor grammar nor the model supports it. */
   private static boolean onlyFunction(Recommendation candidate) {
      return candidate.sources().equals(Set.of(Source.FUNCTION_CATALOG));
   }

   private Map<String, Recommendation.Batch> collect(Recommendation.Context context) {
      var batches = new LinkedHashMap<String, Recommendation.Batch>();
      for (var provider : providers) {
         try {
            batches.put(provider.name(), provider.provide(context));
         } catch (RuntimeException e) {
            // One broken provider must not remove the others' suggestions; the class name only, never SQL.
            System.getLogger("dev.sqlghost").log(System.Logger.Level.WARNING,
               "Candidate provider " + provider.name() + " failed: " + e.getClass().getName());
         }
      }
      return batches;
   }

   /** The row a surface renders for a candidate: its own presentation when it carries the same edit. */
   static Choice choice(Recommendation candidate) {
      return choice(candidate, "");
   }

   /** {@code prefix} is the typed part of the word, so history and model rows read as the word they produce (#167). */
   static Choice choice(Recommendation candidate, String prefix) {
      var choice = candidate.choice();
      if (choice != null && choice.suffix().equals(candidate.insertion()) && choice.replace() == candidate.replaced()) return choice;
      if (choice != null) return new Choice(candidate.insertion(), choice.label(), choice.learned(), choice.identifier(),
         choice.column(), choice.cursorBack(), choice.function(), choice.columnAlias(), candidate.replaced());
      String typed = prefix.substring(0, Math.max(0, prefix.length() - candidate.replaced()));
      String text = (typed + candidate.insertion()).replace('\n', ' ').strip();
      return new Choice(candidate.insertion(), (typed.isEmpty() ? "…" : "") + text + (replayed(candidate) ? "  ·  History" : "  ·  Suggestion"), null, false,
         null, 0, null, null, candidate.replaced());
   }

   /**
    * Everything one request needs, already in memory. The editor fills it; {@link #providers} decides which providers
    * answer. An empty field means the source does not apply at this caret.
    */
   static final class Inputs {
      /**
       * Rows that own this caret (accepted remainder, learned or temporal values, statement opening), best first: when
       * set, no other provider applies.
       */
      List<Choice> owned;
      Type ownedType = Type.KEYWORD;
      List<String> names = List.of(), fragments = List.of(), saved = List.of(), schemas = List.of();
      boolean namesComplete, namesPending, fragmentsPending, schemasPending, joinsPending, sourcesPending, knowledgePending;
      SqlCompletionContext.Sources sources;
      List<List<String>> sourceNames = List.of();
      List<String> visibleAliases = List.of(), learnedAliases = List.of();
      AliasSuggestions.Site declaration;
      List<String> joins = List.of();
      String leftExpression;
      List<String> statementKeywords = List.of(), dialectMatches = List.of();
      Map<String, Integer> statementStarts = Map.of();
      DatabaseCapabilities.Snapshot capabilities;
      IdentifierProvider.Arguments arguments = IdentifierProvider.Arguments.NONE;
      /** Recent lines continuing this one, newest first. */
      List<SqlHistory.Suggestion> continuations = List.of();
      /** Inline rules of the caret: single predicate alias or verified learned alias, single foreign key, dialect template. */
      List<Choice> aliasRule = List.of(), joinRule = List.of(), templateRule = List.of();
      SequenceProvider sequence;
      boolean snippets;
      /** #172: a name lookup is capped, unfinished or depends on the exact text, so a longer word must ask again. */
      boolean partial;
   }

   static List<Recommendation.Provider> providers(Inputs in) {
      var result = new ArrayList<Recommendation.Provider>();
      if (in.knowledgePending) result.add(new IdentifierProvider("knowledge", true, context -> List.of()));
      if (in.owned != null) {
         result.add(ordered(in.owned, in.ownedType));
         return result;
      }
      result.add(IdentifierProvider.names(in.names, in.fragments, in.saved, in.arguments, in.namesPending || in.fragmentsPending));
      if (in.sources != null)
         result.add(IdentifierProvider.sourceColumns(in.sources, in.sourceNames, in.arguments, in.sourcesPending));
      result.add(IdentifierProvider.schemas(in.schemas, in.schemasPending));
      result.add(IdentifierProvider.aliases(in.visibleAliases, in.declaration, in.learnedAliases));
      result.add(IdentifierProvider.joins(in.joins, in.leftExpression, in.joinsPending));
      String version = in.capabilities == null ? "" : in.capabilities.version();
      result.add(IdentifierProvider.syntax(in.statementKeywords, in.dialectMatches, in.statementStarts, version));
      if (in.capabilities != null) result.add(IdentifierProvider.functions(in.capabilities));
      if (in.snippets) result.add(IdentifierProvider.snippets(version));
      if (!in.continuations.isEmpty()) result.add(continuations(in.continuations));
      if (!in.aliasRule.isEmpty() || !in.joinRule.isEmpty() || !in.templateRule.isEmpty()) result.add(rules(in));
      if (in.sequence != null) result.add(in.sequence);
      return result;
   }

   /** Rows whose given order is their relevance: equal signals, the position as the only difference. */
   private static Recommendation.Provider ordered(List<Choice> choices, Type type) {
      return new IdentifierProvider("owned", false, context -> {
         var result = new ArrayList<Recommendation>();
         for (int i = 0; i < choices.size(); i++)
            result.add(row(choices.get(i), type, Source.DOCUMENT, Verification.SYNTACTIC, 1, 1 - i * .001, 0));
         return result;
      });
   }

   private static Recommendation.Provider continuations(List<SqlHistory.Suggestion> lines) {
      return new IdentifierProvider("continuations", false, context -> {
         var result = new ArrayList<Recommendation>();
         for (int i = 0; i < lines.size(); i++) {
            var line = lines.get(i);
            result.add(row(new Choice(line.suffix(), "…" + line.suffix() + "  ·  History", line, false), Type.SEQUENCE,
               Source.LINE_HISTORY, Verification.SYNTACTIC, context.prefix().isEmpty() ? 0 : .9, 1 - i * .001, line.suffix().length()));
         }
         return result;
      });
   }

   private static Recommendation.Provider rules(Inputs in) {
      return new IdentifierProvider("rule", false, context -> {
         var result = new ArrayList<Recommendation>();
         for (var choice : in.aliasRule)
            result.add(row(choice, Type.ALIAS, Source.DOCUMENT, Verification.SYNTACTIC, 0, 0, choice.suffix().length()));
         for (var choice : in.joinRule)
            result.add(row(choice, Type.JOIN, Source.FOREIGN_KEY, Verification.VERIFIED, 0, 0, choice.suffix().length()));
         for (var choice : in.templateRule)
            result.add(row(choice, Type.SNIPPET, Source.GRAMMAR, Verification.SYNTACTIC, 0, 0, choice.suffix().length()));
         return result;
      });
   }

   private static Recommendation row(Choice choice, Type type, Source source, Verification verification, double lexical,
         double executed, int utility) {
      return new Recommendation(Recommendation.identity(type, "", choice.replace(), choice.suffix()), choice.suffix(),
         choice.replace(), type, "", java.util.Collections.unmodifiableSet(EnumSet.of(source)), verification, Freshness.CURRENT,
         new Recommendation.Signals(lexical, 1, 0, 0, executed, 0, 0, utility), choice);
   }
}
