#!/usr/bin/env python3
"""Run fixed SQL-specific mutations against isolated, locally compiled classes."""

import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile


ROOT = Path(__file__).resolve().parent.parent
SOURCES = ROOT / "src/dev/sqlghost"
TESTS = ROOT / "tests/dev/sqlghost"

GOLDEN = ("JUnitOracle", "GoldenScenarioAcceptanceTest")

# An absent oracle is a release blocker even when the mutation can be compiled.
MUTATIONS = {
    "MUT-01": ("Remove scope validation", "PredictionEngine",
               [("case ALIAS -> context.visibleAliases().contains(candidate.token());", "case ALIAS -> true;")],
               [("PredictionEngineTest",), ("MutationContractTest", "scope")]),
    "MUT-02": ("Mix connection histories", "HistoryIndex",
               [("var index = connection == null ? null : connections.get(connection);",
                 "var index = connection == null ? null : connections.values().stream().findFirst().orElse(null);")],
               [("PredictionEngineTest",)]),
    "MUT-03": ("Always return EMPTY", "PredictionEngine",
               [("return generated.isEmpty() ? Result.EMPTY : new Result(insertion, probability, List.copyOf(generated));",
                 "return Result.EMPTY;")],
               [("PredictionEngineTest",)]),
    "MUT-04": ("Ignore SQL case folding", "PredictionEngine",
               [("candidate.regionMatches(true, 0, prefix, 0, prefix.length())",
                 "candidate.regionMatches(false, 0, prefix, 0, prefix.length())")],
               [("MutationContractTest", "ignore-case")]),
    "MUT-05": ("Lowercase quoted identifiers", "HistoryIndex",
               [('? token : token.toUpperCase(Locale.ROOT);', '? token.toLowerCase(Locale.ROOT) : token.toUpperCase(Locale.ROOT);'),
                ('else if (matcher.group("quoted") == null) token = key(token);', "else token = key(token);")],
               [("PredictionEngineTest",)]),
    "MUT-06": ("Ignore statement boundaries", "SqlCompletionContext",
               [("if (symbol == ';') {", "if (false) {")],
               [("ContextTest",), ("TypingFlowTest",), ("MutationContractTest", "boundary")]),
    "MUT-07": ("Leak historical literals", "HistoryIndex",
               [('token = "STRING";', "token = matcher.group();")],
               [("PredictionEngineTest",), ("MutationContractTest", "literal")]),
    "MUT-08": ("Duplicate existing right text", "PredictionEngine",
               [("int overlap = Math.min(proposed.size(), right.size())", "int overlap = 0")],
               [("PredictionEngineTest",)]),
    "MUT-09": ("Accept stale predictions", "PredictionEngine",
               [("request == latest && snapshot.equals(live) && !snapshot.equals(dismissed)",
                 "!snapshot.equals(dismissed)")],
               [("PredictionEngineTest",)]),
    "MUT-10": ("Disable cache invalidation", "CompletionCache",
               [("cached.keySet().removeIf(matches);", "// do not invalidate cached lookups"),
                ("if (!matches.test(entry.getKey())) return false;", "if (true) return false;")],
               [("MutationContractTest", "invalidate")]),
    "MUT-11": ("Remove history limit", "PredictionHistoryFile",
               [("if (counts.merge(entry.connection(), 1, Integer::sum) > RankingConfig.MAX_HISTORY_PER_CONNECTION) {",
                 "if (counts.merge(entry.connection(), 1, Integer::sum) > Integer.MAX_VALUE) {"),
                ("if (entries.size() > RankingConfig.MAX_HISTORY_STATEMENTS)", "if (entries.size() > Integer.MAX_VALUE)")],
               [("MutationContractTest", "history-cap")]),
    "MUT-12": ("Remove queue limit", "CompletionCache",
               [("new ArrayBlockingQueue<>(queueSize)", "new java.util.concurrent.LinkedBlockingQueue<>()")],
               [("MutationContractTest", "queue-cap"), ("CompletionCacheTest",)]),
    "MUT-13": ("Retain closed editors", "GhostTextAddIn",
               [("this.widget.removeModifyListener(this.onModify);", "// keep editor modify listener attached"),
                ("GhostPreferences.STORE.removePropertyChangeListener(preferencesChanged);",
                 "// keep closed editor reachable from preferences")],
               []),
    "MUT-14": ("Block UI Thread with JDBC", "CompletionCache",
               [("worker.execute(task);", "task.run();")],
               [("CompletionCacheTest",)]),
    "MUT-15": ("Ignore metadata errors", "CompletionCache",
               [("// Keep the last successful result and retry later.", "names = List.of();\n         complete = true;")],
               [("CompletionCacheTest",)]),
    "MUT-16": ("Disable cancellation", "GhostTextAddIn",
               [("if (prediction != null) prediction.cancel(true);", "// leave prediction running")],
               []),
    "MUT-17": ("Double-count observations", "HistoryIndex",
               [("double increment = type.weight - previous;", "double increment = type.weight;")],
               [("PredictionEngineTest",)]),
    "MUT-18": ("Break composite Foreign Key", "JoinSuggestions",
               [('String.join(" AND ", conditions)', "conditions.getFirst()")],
               [("JoinTest",)]),
    "MUT-19": ("Disable learned alias provider", "AliasSuggestions",
               [("return suggest(scoped, aliases).stream()\n         .filter(candidate -> aliases.stream().anyMatch(alias -> alias.equalsIgnoreCase(candidate))).toList();",
                 "return List.of();")],
               [("MutationContractTest", "learned-alias")]),
    "MUT-20": ("Require history for verified database function", "DatabaseCapabilities",
               [("var matches = matching(context, deadline, true);",
                 "var matches = matching(context, deadline, true).stream().filter(match -> !match.verified()).toList();")],
               [("MutationContractTest", "cold-function")]),
    "MUT-21": ("Ignore database product identity", "DatabaseCapabilities",
               [("String actual = identify(product);", "String actual = identify(dialect);")],
               [("MutationContractTest", "database-product")]),
    "MUT-22": ("Ignore function version constraints", "DatabaseCapabilities",
               [(r'return version != null && version.matches("3\\.5\\.8(?:[-+].*)?");', "return true;")],
               [("MutationContractTest", "function-version")]),
    "MUT-23": ("Mix function catalogs between connections", "DatabaseCapabilities",
               [("var key = new Lookup(id, context.getContextId(), bucket);",
                 'var key = new Lookup(new DatabaseIdentity("", product, id.databaseVersion(), dialect, driverId, id.catalog(), id.schema()), 0, bucket);')],
               [("MutationContractTest", "isolated-function-cache")]),
    "MUT-24": ("Accept all on Right Arrow", "GhostKeyAcceptance",
               [("case SWT.ARROW_RIGHT -> Action.ACCEPT_NEXT_TOKEN;", "case SWT.ARROW_RIGHT -> Action.ACCEPT_ALL;")],
               [("MutationContractTest", "ghost-keys")]),
    "MUT-25": ("Accept one token on Tab", "GhostKeyAcceptance",
               [("case SWT.TAB -> Action.ACCEPT_ALL;", "case SWT.TAB -> Action.ACCEPT_NEXT_TOKEN;")],
               [("MutationContractTest", "ghost-keys")]),
    "MUT-26": ("Split a quoted identifier at whitespace", "GhostKeyAcceptance",
               [('return suffix.substring(0, matcher.end() - boundary);', 'return suffix.split("\\\\s", 2)[0];')],
               [("MutationContractTest", "quoted-token")]),
    "MUT-27": ("Ignore historical replay scope", "PredictionEngine",
               [("return java.util.Objects.equals(catalog, match.catalog()) && java.util.Objects.equals(schema, match.schema());",
                 "return true;")],
               [("MutationContractTest", "replay-scope")]),
    "MUT-28": ("Return EMPTY for all ambiguous contexts", "PredictionEngine",
               [("var ranked = rank.apply(current);", "var ranked = rank.apply(current);\n         if (ranked.size() > 1) return Result.EMPTY;")],
               [("PredictionEngineTest",)]),
    "MUT-29": ("Disable capability cache bounds", "DatabaseCapabilities",
               [("new CompletionCache<>(64, 4, System::nanoTime)", "new CompletionCache<>(Integer.MAX_VALUE, 4, System::nanoTime)")],
               [("MutationContractTest", "bounded-function-cache")]),
    "MUT-30": ("Ignore partial-token UTF-16 boundaries", "GhostKeyAcceptance",
               [(" || Character.isLowSurrogate(suffix.charAt(0))", "")],
               [("MutationContractTest", "utf16-token")]),
    # 3.0 semantic mutations; oracles include the golden, property, stateful and learning JUnit suites.
    "MUT-31": ("Ignore logical blank-line boundaries", "SqlCompletionContext",
               [("            if (newline) return i + 1;", "            if (false) return i + 1;")],
               [("MultilinePredictionContractTest",), GOLDEN]),
    "MUT-32": ("Resolve a qualifier in the wrong binding", "SqlCompletionContext",
               [(": (SqlCompletionContext.Binding)var14.get(var20.key());",
                 ": (SqlCompletionContext.Binding)var14.values().stream().findFirst().orElse(null);")],
               [GOLDEN, ("ContextTest",)]),
    "MUT-33": ("Bind a column after a dot that follows no identifier", "SqlCompletionContext",
               [("} else if (var19 >= 0 && ((SqlCompletionContext.Token)var8.get(var19)).is(\".\")) {",
                 "} else if (var6 < 0 && var19 >= 0 && ((SqlCompletionContext.Token)var8.get(var19)).is(\".\")) {")],
               [GOLDEN]),
    "MUT-34": ("Drop pending editor acceptances", "FeedbackCollector",
               [("void finish(String editorId) { enqueue(() -> commit(pending.remove(editorId)), MAX_QUEUED + CONTROL_RESERVE); }",
                 "void finish(String editorId) { enqueue(() -> pending.remove(editorId), MAX_QUEUED + CONTROL_RESERVE); }")],
               [("JUnitOracle", "LearningPipelineTest")]),
    "MUT-35": ("Accept ambiguous distributions", "PredictionMath",
               [("&& ranked[0] - (ranked.length > 1 ? ranked[1] : 0) >= MIN_MARGIN\n         && entropy(ranked) <= MAX_NORMALIZED_ENTROPY;",
                 ";")],
               [("PredictionEngineTest",), ("JUnitOracle", "LearningPipelineTest"), GOLDEN]),
    "MUT-36": ("Learn literal values from credential statements", "LiteralValues",
               [("return SECRET.matcher(sql).find() || ACCOUNT.matcher(sql).find();", "return false;")],
               [("LiteralValuesTest",), ("JUnitOracle", "LearningPipelineTest")]),
    "MUT-37": ("Select function overloads regardless of argument count", "DatabaseCapabilities",
               [("|| call.argumentIndex() == 0 && args.isEmpty();", "|| true;")],
               [("ParameterInfoTest",)]),
    "MUT-38": ("Learn from sample-preview queries", "HistoryCapture",
               [("if (var2 == DBCExecutionPurpose.USER || var2 == DBCExecutionPurpose.USER_SCRIPT) {", "if (true) {")],
               [("JUnitOracle", "LearningPipelineTest")]),
    "MUT-39": ("Unbounded learned values per site", "HistoryIndex",
               [("MAX_VALUE_SITES = 4096, MAX_VALUES_PER_SITE = 64;", "MAX_VALUE_SITES = 4096, MAX_VALUES_PER_SITE = Integer.MAX_VALUE;")],
               [("LiteralValuesTest",)]),
    "MUT-40": ("Prefer the oldest exact history", "HistoryIndex",
               [("comparingLong(record -> record.counter().latest()).reversed()", "comparingLong(record -> record.counter().latest())")],
               [GOLDEN, ("JUnitOracle", "LearningPipelineTest"), ("PredictionEngineTest",)]),
    "MUT-41": ("Offer rule choices without insertion validation", "PredictionPipeline",
               [("String insertion = PredictionEngine.validatedInsertion(context, choice.suffix());",
                 "String insertion = choice.suffix();")],
               [GOLDEN]),
    "MUT-42": ("Replay history from every catalog and schema", "PredictionPipeline",
               [("engine.latestExact(context, replayCandidates, deadline, true, catalog, schema, request.now())",
                 "engine.latestExact(context, replayCandidates, deadline, true, null, null, request.now())"),
                ("exact = engine.predictTemplate(context, replayCandidates, deadline, catalog, schema, request.now());",
                 "exact = engine.predictTemplate(context, replayCandidates, deadline, null, null, request.now());")],
               [GOLDEN, ("JUnitOracle", "PipelineProperties")]),
    "MUT-43": ("Treat unloaded metadata as complete", "PredictionPipeline",
               [("boolean metadataComplete = sameTarget && request.completeMetadata();", "boolean metadataComplete = sameTarget;")],
               [GOLDEN, ("JUnitOracle", "PipelineProperties")]),
    "MUT-44": ("Resolve statements without masking line comments", "PredictionPipeline",
               [("String masked = org.jkiss.dbeaver.model.sql.SQLUtils.maskDialectLineComments(dialect, window);",
                 "String masked = window;")],
               [GOLDEN, ("JUnitOracle", "PipelineProperties")]),
    "MUT-45": ("Learn values from unterminated strings", "LiteralValues",
               [("if (!literal(tokens.get(i)) || unterminated(sql, tokens.get(i))) continue;",
                 "if (!literal(tokens.get(i))) continue;")],
               [("LiteralValuesTest",)]),
    "MUT-46": ("Predict inside a line comment at the caret", "PredictionPipeline",
               [("int lineStart = Math.max(window.lastIndexOf('\\n', cursor - 1), window.lastIndexOf('\\r', cursor - 1)) + 1;\n"
                 "      if (!masked.regionMatches(lineStart, window, lineStart, cursor - lineStart)) return null;",
                 "int lineStart = Math.max(window.lastIndexOf('\\n', cursor - 1), window.lastIndexOf('\\r', cursor - 1)) + 1;")],
               [GOLDEN]),
    # Issue #5 replay reach and scope rules (2026-12-03).
    "MUT-48": ("Replay an unqualified column without verified metadata", "PredictionEngine",
               [("&& candidate.metadataVerified() && HistoryIndex.key(candidate.token()).equals(expected) && semanticValid(probe, candidate))",
                 "&& HistoryIndex.key(candidate.token()).equals(expected))")],
               [GOLDEN]),
    "MUT-49": ("Replay a qualifier that is not bound in the active scope", "PredictionEngine",
               [("String name = SqlCompletionContext.visibleQualifier(state.statement(), state.cursorOffset(), expected);\n"
                 "      if (name == null || lexicalScore(state.partialToken(), name) == 0) return null;",
                 "String name = SqlCompletionContext.visibleQualifier(state.statement(), state.cursorOffset(), expected);\n"
                 "      if (name == null) name = expected.toLowerCase(java.util.Locale.ROOT);\n"
                 "      if (lexicalScore(state.partialToken(), name) == 0) return null;")],
               [GOLDEN, ("JUnitOracle", "PipelineProperties")]),
    "MUT-50": ("Treat an open string literal as closed at the caret", "SqlCompletionContext",
               [("return token.length() >= 2 && token.charAt(0) == '\\'' && CLOSED_STRING.matcher(token).matches();",
                 "return token.length() >= 2 && token.charAt(0) == '\\'';")],
               [GOLDEN, ("JUnitOracle", "PipelineProperties")]),
    "MUT-51": ("Share aliases across set-operation branches", "SqlCompletionContext",
               [("} else if (var11 && SET_OPERATIONS.contains(var23.keyword())) {", "} else if (false) {")],
               [GOLDEN]),
    "MUT-52": ("Replay any keyword the user typed as structural", "PredictionEngine",
               [("if (!castType && !STRUCTURAL_KEYWORDS.contains(expected)) return null;", "")],
               [GOLDEN, ("JUnitOracle", "PipelineProperties")]),
    # MUT-48 and MUT-49 are equivalent: replay offers only metadata-verified columns, and an unbound qualifier
    # never parses to a column target. MUT-53/54 remove the whole safety layer instead.
    "MUT-53": ("Replay an unqualified column without any verification", "PredictionEngine",
               [("      if (matches.size() != 1) return null;\n      var column = matches.getFirst();\n      String head",
                 "      if (matches.size() != 1) return replayToken(spelling, spelling.substring(typed.length()), TokenType.COLUMN);\n"
                 "      var column = matches.getFirst();\n      String head")],
               [GOLDEN]),
    "MUT-54": ("Replay any historical qualifier without scope binding", "PredictionEngine",
               [("      String name = SqlCompletionContext.visibleQualifier(state.statement(), state.cursorOffset(), expected);\n"
                 "      if (name == null || lexicalScore(state.partialToken(), name) == 0) return null;",
                 "      String name = expected.toLowerCase(java.util.Locale.ROOT);\n"
                 "      if (lexicalScore(state.partialToken(), name) == 0) return null;"),
                ("      if (probe == null || probe.parser().target() == null || probe.parser().target().tableSearch()) return null;\n"
                 "      return replayToken(name, suffix, TokenType.ALIAS_REFERENCE);",
                 "      if (probe == null) return null;\n      return replayToken(name, suffix, TokenType.ALIAS_REFERENCE);")],
               [GOLDEN, ("JUnitOracle", "PipelineProperties")]),
    # MUT-27 is equivalent: HistoryIndex already keys exact and template replay by (dialect, catalog, schema).
    "MUT-47": ("Ignore default scope in statistical n-grams", "HistoryIndex",
               [("new NGram(dialect, catalog, schema, site, List.copyOf(", "new NGram(dialect, null, null, site, List.copyOf("),
                ("index.ngrams.get(new NGram(dialect, catalog, schema, site, prefix))", "index.ngrams.get(new NGram(dialect, null, null, site, prefix))")],
               [GOLDEN, ("JUnitOracle", "PipelineProperties"), ("JUnitOracle", "StatefulEditingAcceptanceTest")]),
    # #152 QA contract section C (2026-12-08): production-path faults of the 4.0 recommendation engine. An empty oracle
    # list is reported BLOCKED: the fault lives in the SWT editor and has only an installed oracle.
    "MUT-55": ("Suppress ghost text beside an open list", "RecommendationOrchestrator",
               [("if (inline == null && rules.typedName()) inline = SurfaceSelector.besideList(rows);", "")],
               [("OrchestratorSurfacesTest",)]),
    "MUT-56": ("List provider output without the common ranker", "RecommendationOrchestrator",
               [("var rows = rules.list() ? SurfaceSelector.dropdown(snapshot, context, rules.limit()) : List.<Recommendation>of();",
                 "var rows = rules.list() ? batches.values().stream().flatMap(batch -> batch.candidates().stream()).limit(rules.limit()).toList()\n"
                 "         : List.<Recommendation>of();")],
               [("OrchestratorSurfacesTest",)]),
    "MUT-57": ("Drop learned structures from the pool", "RecommendationOrchestrator",
               [("if (in.sequence != null) result.add(in.sequence);", "")],
               [("OrchestratorSurfacesTest",)]),
    "MUT-58": ("Return before executed knowledge is published", "KnowledgeEngine",
               [("published().get(PUBLISH_WAIT_MILLIS, TimeUnit.MILLISECONDS);", "published().get(0, TimeUnit.MILLISECONDS);")],
               [("KnowledgeEngineTest",)]),
    "MUT-59": ("Clear session knowledge on every statement", "KnowledgeEngine",
               [("lines.remember(connection, sql,", "feedback.clear(connection);\n      lines.clear(connection);\n      lines.remember(connection, sql,")],
               [("KnowledgeEngineTest",), ("LearningMatrixTest",), ("SessionKnowledgeTest",)]),
    "MUT-60": ("Disable cross-prefix reuse of known names", "CompletionCache",
               [("if (matches.test(name) && names.add(name)", "if (false && matches.test(name) && names.add(name)")],
               [("CompletionCacheTest",), ("MetadataEngineTest",), ("CaseSensitiveNamesTest",)]),
    "MUT-61": ("Run the metadata load on the requesting thread", "CompletionCache",
               [("target.worker().execute(task);\n               if (speculative", "task.run();\n               if (speculative")],
               [("RequestThreadTest",)]),
    "MUT-62": ("Send a duplicate request for a pending lookup", "CompletionCache",
               [("if (waiting != null) {", "if (waiting != null && queue == null) {")],
               [("CompletionCacheTest",), ("MetadataEngineTest",)]),
    "MUT-63": ("Show a snapshot of another revision or scope", "SurfaceSelector",
               [("return snapshot.revision() != context.revision() || snapshot.scopeEpoch() != context.scopeEpoch();", "return false;")],
               [("OrchestratorSurfacesTest",), ("SharedRankerTest",)]),
    "MUT-64": ("Reuse known names across schemas", "MetadataSuggestions",
               [("&& java.util.Objects.equals(key.catalog(), scope.catalog()) && java.util.Objects.equals(key.schema(), scope.schema())",
                 "&& java.util.Objects.equals(key.catalog(), scope.catalog())")],
               [("MetadataEngineTest",), ("ScopeIsolationTest",), ("MetadataSavedIsolationTest",)]),
    "MUT-65": ("Rank a function above a queried column", "SharedRanker",
               [("if (candidate.type() == Recommendation.Type.FUNCTION) score = Math.min(score, lowestColumn - 1e-9);", "")],
               [("OrchestratorSurfacesTest",)]),
    "MUT-66": ("Lose the Tab acceptance event", "GhostKeyAcceptance",
               [("case SWT.TAB -> Action.ACCEPT_ALL;", "case SWT.TAB -> Action.PASS_THROUGH;")],
               [("GhostKeyPolicyTest",)]),
    "MUT-67": ("Editor drops Up/Down for the open list", "GhostTextAddIn",
               [("if (picker.moveSelection(key == SWT.ARROW_DOWN ? 1 : -1)) {", "if (false) {")],
               []),
    "MUT-68": ("Editor draws no ghost text while a list is shown", "GhostTextAddIn",
               [("render(context, modelOffset, top == null ? null : RecommendationOrchestrator.choice(top), rows, loading);",
                 "render(context, modelOffset, top == null || list ? null : RecommendationOrchestrator.choice(top), rows, loading);")],
               []),
    "MUT-69": ("Editor renders a result of an older revision", "GhostTextAddIn",
               [("return enabled && widget != null && !widget.isDisposed() && generation == predictionGeneration\n"
                 "         && PredictionEngine.current(generation, predictionGeneration, context, currentContext(), dismissed);",
                 "return enabled && widget != null && !widget.isDisposed();")],
               []),
}


SWT_ORACLES = {
    "MUT-13": ("SWT editor closed and released its preferences listener",
               "Closed editor still owns a registered preferences listener"),
    "MUT-16": ("SWT edit cancelled and interrupted the previous production prediction",
               "Superseded prediction FutureTask was not interrupted"),
}


def run(command, log, timeout=90):
    with log.open("w", encoding="utf-8") as out:
        try:
            completed = subprocess.run(command, cwd=ROOT, stdout=out, stderr=subprocess.STDOUT,
                                       timeout=timeout, check=False)
        except (OSError, subprocess.TimeoutExpired) as exc:
            print(exc, file=out)
            return None
    return completed.returncode


def class_contents(bundle):
    with zipfile.ZipFile(bundle) as jar:
        return {name: jar.read(name) for name in jar.namelist() if name.startswith("dev/sqlghost/") and name.endswith(".class")}


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def validate_artifact(artifact, control_classes):
    with zipfile.ZipFile(artifact) as archive:
        plugin = [name for name in archive.namelist() if re.fullmatch(r"plugins/dev\.sqlghost\.dbeaver_[\w.]+\.jar", name)]
        if len(plugin) != 1 or class_contents(io.BytesIO(archive.read(plugin[0]))) != control_classes:
            raise ValueError("Artifact plugin classes do not match the compiled build")
    return digest(artifact)


def record(status, detail, source=""):
    return {"status": status, "detail": detail, "source": source}


def swt_result(key, description, source, evidence, logs, output, expected_classes):
    try:
        control, mutant = SWT_ORACLES[key]
        control_log = source.parent / evidence["controlLog"]
        mutant_log = source.parent / evidence["mutantLog"]
        artifact_sha = validate_artifact(source.parent / evidence["mutantArtifact"], expected_classes)
        if evidence["controlExit"] != 0 or control not in control_log.read_text().splitlines():
            return record("BLOCKED", f"{description}: SWT control did not pass")
        shutil.copyfile(control_log, logs / f"{key}-swt-control.log")
        destination = logs / f"{key}-swt-mutant.log"
        shutil.copyfile(mutant_log, destination)
        if evidence["mutantExit"] == 0:
            return record("FAIL", f"{description}: survived the SWT oracle", str(destination.relative_to(output)))
        expected_error = 'Exception in thread "main" java.lang.AssertionError: ' + mutant
        if evidence["mutantExit"] != 1 or expected_error not in destination.read_text().splitlines():
            return record("INFRASTRUCTURE_ERROR", f"{description}: unexpected SWT process failure",
                          str(destination.relative_to(output)))
        return {**record("PASS", f"{description}: killed by the installed SWT oracle",
                         str(destination.relative_to(output))), "mutantArtifactSha256": artifact_sha}
    except (KeyError, OSError, ValueError, zipfile.BadZipFile) as failure:
        return record("INFRASTRUCTURE_ERROR", f"{description}: invalid SWT evidence ({failure})")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db", type=Path, default=os.environ.get("DBEAVER_DIR"))
    parser.add_argument("--sqlite", type=Path, default=os.environ.get("SQLITE_JAR"))
    parser.add_argument("--artifact", type=Path)
    parser.add_argument("--swt-evidence", type=Path, help="Recorded real editor controls and mutant probes")
    parser.add_argument("--output", type=Path, default=ROOT / "test-results")
    parser.add_argument("--only", action="append", choices=MUTATIONS)
    args = parser.parse_args()
    if args.swt_evidence and not args.artifact:
        parser.error("--swt-evidence requires an exact control --artifact")
    if args.db is None or args.sqlite is None:
        parser.error("Set DBEAVER_DIR and SQLITE_JAR or pass --db and --sqlite")
    db, sqlite = args.db.resolve(), args.sqlite.resolve()
    if not (db / "plugins").is_dir() or not sqlite.is_file():
        parser.error("DBeaver plugins and SQLite JDBC JAR must exist")

    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    output = args.output.resolve()
    logs = output / "failures" / "mutation"
    logs.mkdir(parents=True, exist_ok=True)
    dependency_log = logs / "dependencies.log"
    if run(["bash", "packaging/fetch-dependencies.sh"], dependency_log, timeout=300) != 0:
        raise SystemExit(f"Could not verify production dependencies (see {dependency_log})")
    # Compile the control and mutants outside generated package paths.
    classpath = os.pathsep.join((str(sqlite), str(db / "plugins/*"), str(ROOT / "build/dependencies/*"), str(ROOT / "resources")))
    required = json.loads((ROOT / "qa/release-manifest.json").read_text())["requiredMutationIds"]
    results = {key: record("BLOCKED", "Mutation omitted by --only" if key in MUTATIONS
                           else "No executable mutation and oracle for this contract") for key in required}

    with tempfile.TemporaryDirectory(prefix="sqlghost-mutation-") as directory:
        temporary = Path(directory)
        clean, compiled_tests = temporary / "control", temporary / "tests"
        clean.mkdir()
        compiled_tests.mkdir()
        control_log = logs / "compile-control.log"
        code = run(["javac", "--release", "21", "-cp", classpath, "-d", str(clean),
                    *map(str, sorted(SOURCES.glob("*.java")))], control_log)
        if code != 0:
            raise SystemExit(f"Could not compile control (see {control_log})")
        control_classes = {item.relative_to(clean).as_posix(): item.read_bytes() for item in clean.rglob("*.class")}
        artifact_hash = validate_artifact(args.artifact.resolve(), control_classes) if args.artifact else None
        swt_rows = {}
        if args.swt_evidence:
            swt = json.loads(args.swt_evidence.read_text(encoding="utf-8"))
            if swt["commit"] != commit or swt["artifactSha256"] != artifact_hash:
                raise SystemExit("SWT evidence commit or control artifact checksum does not match")
            swt_rows = swt["mutations"]
        test_classpath = os.pathsep.join((str(compiled_tests), str(clean), classpath))
        test_log = logs / "compile-tests.log"
        junit = sorted(str(path) for path in (ROOT / "build/qa-dependencies").glob("*.jar"))
        if not junit:
            raise SystemExit("Run ./test.sh acceptance once to fetch the pinned JUnit and jqwik dependencies")
        test_classpath = os.pathsep.join((test_classpath, *junit))
        junit_sources = [str(path) for folder in ("acceptance", "property", "generators", "oracle")
                         for path in sorted((ROOT / "tests" / folder).rglob("*.java"))]
        code = run(["javac", "--release", "21", "-cp", test_classpath, "-d", str(compiled_tests),
                    *map(str, sorted(TESTS.glob("*.java"))), *junit_sources,
                    str(ROOT / "tests/mutation/MutationContractTest.java"), str(ROOT / "tests/mutation/JUnitOracle.java")],
                   test_log, timeout=300)
        if code != 0:
            raise SystemExit(f"Could not compile tests (see {test_log})")

        controls = {}
        for mutation_id in args.only or MUTATIONS:
            description, class_name, patches, tests = MUTATIONS[mutation_id]
            mutation_log = logs / f"{mutation_id}-compile.log"
            original = (SOURCES / f"{class_name}.java").read_text()
            changed = original
            for old, new in patches:
                if old not in changed:
                    results[mutation_id] = record("INFRASTRUCTURE_ERROR", f"{description}: patch no longer applies")
                    break
                changed = changed.replace(old, new)
            else:
                variant = temporary / mutation_id
                variant.mkdir()
                source = variant / f"{class_name}.java"
                source.write_text(changed)
                code = run(["javac", "--release", "21", "-cp", test_classpath, "-d", str(variant), str(source)], mutation_log)
                if code != 0:
                    results[mutation_id] = record("INFRASTRUCTURE_ERROR", f"{description}: could not compile",
                                                  str(mutation_log.relative_to(output)))
                elif mutation_id in swt_rows and mutation_id in SWT_ORACLES:
                    mutated_classes = {**control_classes, **{
                        item.relative_to(variant).as_posix(): item.read_bytes() for item in variant.rglob("*.class")
                    }}
                    results[mutation_id] = swt_result(mutation_id, description, args.swt_evidence,
                                                     swt_rows[mutation_id], logs, output, mutated_classes)
                elif not tests:
                    results[mutation_id] = record("BLOCKED", f"{description}: real editor lifecycle oracle missing",
                                                  str(mutation_log.relative_to(output)))
                else:
                    saw_infrastructure_error = False
                    valid_controls = 0
                    for test, *parameters in tests:
                        label = "-".join([test, *parameters])
                        control = logs / f"control-{label}.log"
                        cache_key = (test, *parameters)
                        java = f"dev.sqlghost.{test}"
                        if cache_key not in controls:
                            controls[cache_key] = run(["java", "-cp", test_classpath, java, *parameters], control,
                                                      timeout=600 if test == "JUnitOracle" else 90)
                        if controls[cache_key] != 0:
                            continue
                        valid_controls += 1
                        observed = logs / f"{mutation_id}-{label}.log"
                        code = run(["java", "-cp", os.pathsep.join((str(variant), test_classpath)), java, *parameters], observed,
                                   timeout=600 if test == "JUnitOracle" else 30)
                        if code == 1 and re.search(r"^Exception in thread \"main\" java\.lang\.AssertionError:",
                                                   observed.read_text(), re.M):
                            results[mutation_id] = record("PASS", f"{description}: killed by {label}", str(observed.relative_to(output)))
                            break
                        if code != 0:
                            saw_infrastructure_error = True
                    else:
                        status = "BLOCKED" if not valid_controls else "INFRASTRUCTURE_ERROR" if saw_infrastructure_error else "FAIL"
                        reason = {"BLOCKED": "no passing control", "INFRASTRUCTURE_ERROR": "unexpected process failure",
                                  "FAIL": "survived existing oracles"}[status]
                        results[mutation_id] = record(status, f"{description}: {reason}")
            print(mutation_id, results[mutation_id]["status"], results[mutation_id]["detail"])

    status = "PASS" if all(entry["status"] == "PASS" for entry in results.values()) else "FAIL" if any(
        entry["status"] == "FAIL" for entry in results.values()) else "BLOCKED"
    report = {
        "schemaVersion": 1, "commit": commit, "artifactSha256": artifact_hash,
        "workingTreeClean": subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT, text=True) == "",
        "status": status, "mutations": results,
    }
    (output / "mutation-report.json").write_text(json.dumps(report, indent=2) + "\n")
    if status != "PASS":
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
