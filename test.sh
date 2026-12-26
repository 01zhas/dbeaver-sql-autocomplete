#!/usr/bin/env bash
set -euo pipefail
mode=${1:-legacy}
if [[ $# -gt 0 ]]; then shift; fi
cd "$(dirname "$0")"
case "$mode" in
  release) exec "${QA_PYTHON:-python3}" qa/release-gate.py "$@" ;;
  memory|soak) exec bash qa/benchmark.sh "$mode" "$@" ;;
  mutation) exec "${QA_PYTHON:-python3}" qa/mutation.py "$@" ;;
  fast|smoke|legacy|standard|acceptance|integration|performance|public-quality|editor|corpus|audit) ;;
  *) printf 'Unknown test suite %s\n' "$mode" >&2; exit 2 ;;
esac
plugins=${DBEAVER_PLUGIN_DIR:-${DBEAVER_DIR:+$DBEAVER_DIR/plugins}}
: "${plugins:?Set DBEAVER_PLUGIN_DIR or DBEAVER_DIR}"
if [[ ! "$mode" =~ ^(editor|fast|corpus|audit)$ ]]; then : "${SQLITE_JAR:?Set SQLITE_JAR}"; fi
if [[ "$mode" == integration ]]; then
  if [[ "${1:-}" == --containers ]]; then
    shift
    exec "${QA_MAVEN:-mvn}" --batch-mode --no-transfer-progress -f tests/integration/pom.xml test "$@"
  fi
  for variable in POSTGRES_URL POSTGRES_JAR MYSQL_URL MYSQL_JDBC_JAR STARROCKS_URL STARROCKS_JDBC_JAR; do
    if [[ "${QA_INTEGRATION_SCOPE:-full}" == scheduled && "$variable" == STARROCKS_* ]]; then
      continue
    fi
    if [[ -z "${!variable:-}" ]]; then
      printf 'BLOCKED: integration requires %s\n' "$variable" >&2
      exit 2
    fi
  done
fi
output=$(mktemp -d)
trap '"${QA_PYTHON:-python3}" -c "import shutil,sys; shutil.rmtree(sys.argv[1])" "$output"' EXIT
if [[ "$mode" == audit && -z "${QA_JAR:-}${QA_ARTIFACT:-}" ]]; then
  printf '%s\n' 'audit runs a frozen candidate: set QA_JAR or QA_ARTIFACT (qa/4.0/AUDITOR.md)' >&2; exit 2
fi
bundle=build/sql-ghost-text-experimental.jar
dependencies=build/dependencies
if [[ -n "${QA_CLASSES:-}" ]]; then
  [[ -d "$QA_CLASSES" ]] || { printf 'Missing compiled classes: %s\n' "$QA_CLASSES" >&2; exit 2; }
  bundle="$QA_CLASSES"
elif [[ -n "${QA_JAR:-}" ]]; then
  [[ -f "$QA_JAR" ]] || { printf 'Missing plugin JAR: %s\n' "$QA_JAR" >&2; exit 2; }
  bundle="$QA_JAR"
elif [[ -n "${QA_ARTIFACT:-}" ]]; then
  bundle="$output/candidate.jar"
  "${QA_PYTHON:-python3}" - "$QA_ARTIFACT" "$bundle" <<'PY'
import re, sys
from pathlib import Path
from zipfile import ZipFile
with ZipFile(sys.argv[1]) as site:
    candidates = [p for p in site.namelist() if re.fullmatch(r"plugins/dev[.]sqlghost[.]dbeaver_[^/]+[.]jar", p)]
    if len(candidates) != 1:
        raise SystemExit("Expected one SQL Ghost Text bundle in QA_ARTIFACT")
    Path(sys.argv[2]).write_bytes(site.read(candidates[0]))
PY
  dependencies="$output/lib"
  mkdir -p "$dependencies"
  unzip -jq "$bundle" 'lib/*.jar' -d "$dependencies"
else
  ./build.sh
fi
classpath=$(find "$plugins" "$dependencies" -maxdepth 1 -name '*.jar' -print | paste -s -d : -)
classpath="$bundle:$classpath:${SQLITE_JAR:-}"
if [[ -n "${POSTGRES_JAR:-}" ]]; then classpath="$classpath:$POSTGRES_JAR"; fi
if [[ -n "${MYSQL_URL:-}" ]]; then
  : "${MYSQL_JDBC_JAR:?Set MYSQL_JDBC_JAR when MYSQL_URL is set}"
  classpath="$classpath:$MYSQL_JDBC_JAR"
fi
if [[ -n "${STARROCKS_URL:-}" ]]; then
  : "${STARROCKS_JDBC_JAR:?Set STARROCKS_JDBC_JAR to the MySQL JDBC driver when STARROCKS_URL is set}"
  classpath="$classpath:$STARROCKS_JDBC_JAR"
fi
run_junit() {
  local result=0
  bash qa/junit.sh "$output" "$classpath" "$@" || result=$?
  "${QA_PYTHON:-python3}" qa/junit-report.py "$output/junit-reports" "${QA_RESULTS_DIR:-test-results}"
  return "$result"
}
if [[ "$mode" == acceptance ]]; then
  run_junit "$@"
  exit
fi
run_editor() {
  if [[ "$(uname -s)" == Darwin ]]; then
    # Cocoa SWT from the plugin classpath loads its own natives; it must own the main thread.
    find "$plugins" -maxdepth 1 -name 'org.eclipse.swt.cocoa.macosx.*.jar' | grep -q . || { printf '%s\n' 'Missing Cocoa SWT runtime jar' >&2; exit 2; }
    javac --release 21 -cp "$classpath" -d "$output" tests/ui/LightweightEditorTest.java
    java -XstartOnFirstThread -cp "$output:$classpath" dev.sqlghost.LightweightEditorTest
    javac --release 21 -cp "$classpath" -d "$output" tests/ui/PickerMetadataProbe.java
    java -XstartOnFirstThread -Dsqlghost.qa.samples="${QA_PICKER_SAMPLES:-4}" -cp "$output:$classpath" dev.sqlghost.PickerMetadataProbe
    # 3.1.1: the production GhostTextAddIn driven by key events, with real SQLite metadata.
    javac --release 21 -nowarn -cp "$classpath" -d "$output" tests/ui/DiscoveryEditorTest.java
    java -XstartOnFirstThread -cp "$output:$classpath" dev.sqlghost.DiscoveryEditorTest
    # Multi-schema PostgreSQL (qa/acceptance/postgres-fixture.sql), when a server and the PostgreSQL JDBC jar are given.
    if [[ -n "${QA_POSTGRES_URL:-}" ]]; then
      java -XstartOnFirstThread -Ddiscovery.postgres="$QA_POSTGRES_URL" -cp "$output:$classpath:${QA_POSTGRES_JAR:?Set QA_POSTGRES_JAR}" dev.sqlghost.DiscoveryEditorTest
    fi
    return
  fi
  : "${DISPLAY:?Set DISPLAY to an X11 display (or use Xvfb)}"
  swt=$(find "$plugins" -maxdepth 1 -name 'org.eclipse.swt.gtk.linux.*.jar' -print -quit)
  [[ -n "$swt" ]] || { printf '%s\n' 'Missing GTK SWT runtime jar' >&2; exit 2; }
  mkdir -p "$output/swt"
  unzip -jq "$swt" '*.so' -d "$output/swt"
  javac --release 21 -cp "$classpath" -d "$output" tests/ui/LightweightEditorTest.java
  java -Dorg.eclipse.swt.library.path="$output/swt" -cp "$output:$classpath" dev.sqlghost.LightweightEditorTest
  javac --release 21 -cp "$classpath" -d "$output" tests/ui/PickerMetadataProbe.java
  java -Dorg.eclipse.swt.library.path="$output/swt" -Dsqlghost.qa.samples="${QA_PICKER_SAMPLES:-4}" -cp "$output:$classpath" dev.sqlghost.PickerMetadataProbe
}
if [[ "$mode" == editor ]]; then
  run_editor
  exit
fi
if [[ "$mode" == corpus || "$mode" == audit ]]; then
  [[ $# -gt 0 ]] || { printf 'Usage: ./test.sh %s DIRECTORY\n' "$mode" >&2; exit 2; }
  javac --release 21 -nowarn -sourcepath tests -cp "$classpath" -d "$output" tests/dev/sqlghost/CorpusEval.java
  # Anything a run writes goes to the temporary directory; a crash report must not hold fixture text.
  java -XX:-CreateCoredumpOnCrash -XX:ErrorFile=/dev/null -XX:-HeapDumpOnOutOfMemoryError -Duser.home="$output" \
    -Djava.io.tmpdir="$output" -cp "$output:$classpath" dev.sqlghost.CorpusEval "$mode" "$@"
  exit
fi
if [[ "$mode" == fast ]]; then
  [[ $# -gt 0 ]] || { printf '%s\n' 'Usage: ./test.sh fast TestClass [TestClass ...]' >&2; exit 2; }
  sources=()
  for test in "$@"; do
    [[ "$test" =~ ^[A-Za-z][A-Za-z0-9_]*$ && -f "tests/dev/sqlghost/$test.java" ]] || {
      printf 'Invalid or missing test class: %s\n' "$test" >&2; exit 2;
    }
    sources+=("tests/dev/sqlghost/$test.java")
  done
  if [[ -n "${ECJ_JAR:-}" ]]; then
    java -jar "$ECJ_JAR" -21 -nowarn -sourcepath tests -cp "$classpath" -d "$output" "${sources[@]}"
  else
    javac --release 21 -sourcepath tests -cp "$classpath" -d "$output" "${sources[@]}"
  fi
  for test in "$@"; do java -cp "$output:$classpath" "dev.sqlghost.$test"; done
  exit
fi
if [[ -n "${ECJ_JAR:-}" ]]; then
  java -jar "$ECJ_JAR" -21 -nowarn -cp "$classpath" -d "$output" tests/dev/sqlghost/*.java
else
  javac --release 21 -cp "$classpath" -d "$output" tests/dev/sqlghost/*.java
fi
if [[ "$mode" == smoke ]]; then
  java -cp "$output:$classpath" dev.sqlghost.ContextTest
  java -cp "$output:$classpath" dev.sqlghost.TypingFlowTest
  "${QA_PYTHON:-python3}" -m unittest discover -s tests/unit -p 'test_release_gate.py'
  exit
fi
if [[ "$mode" == performance ]]; then
  java -cp "$output:$classpath" dev.sqlghost.ContextBoundaryPerformance candidate
  java -cp "$output:$classpath" dev.sqlghost.PerformanceTest
  bash qa/benchmark.sh performance "$@"
  exit
fi
if [[ "$mode" == public-quality ]]; then
  baseline="${SQL_GHOST_BASELINE_JAR:-build/baseline-1.6.3/sql-ghost-text.jar}"
  preview="${SQL_GHOST_PREVIEW_ZIP:-build/sql-ghost-text-2.0.0.preview-p2.zip}"
  "${QA_PYTHON:-python3}" - "$baseline" "$preview" "$output/preview.jar" <<'PY'
import hashlib, json, sys, zipfile
from pathlib import Path
baseline, preview, jar = map(Path, sys.argv[1:])
policy = json.loads(Path("qa/release-manifest.json").read_text())
if hashlib.sha256(baseline.read_bytes()).hexdigest() != policy["qualityBaseline"]["jarSha256"]:
    raise SystemExit("The original 1.6.3 baseline JAR checksum differs")
if hashlib.sha256(preview.read_bytes()).hexdigest() != policy["previewBaseline"]["artifactSha256"]:
    raise SystemExit("The original published preview ZIP checksum differs")
with zipfile.ZipFile(preview) as site:
    jar.write_bytes(site.read("plugins/dev.sqlghost.dbeaver_2.0.0.preview.jar"))
PY
  runtimeClasspath="${classpath#*:}"
  java -cp "$output:$baseline:$runtimeClasspath" dev.sqlghost.PublicAutomationReplay 1.6.3
  java -cp "$output:$output/preview.jar:$runtimeClasspath" dev.sqlghost.PublicAutomationReplay preview
  java -cp "$output:$classpath" dev.sqlghost.PublicAutomationReplay candidate
  exit
fi
java -cp "$classpath:$output" dev.sqlghost.SearchEverywhereTest regression
for test in WindowPartitionTest PostgresPartitionsTest GhostKeyPolicyTest ScriptPositionRegressionTest MultilinePredictionContractTest RightContextTest ScopeIsolationTest AutomaticColumnPickerTest LiteralValuesTest PickerRowTest ParameterInfoTest EditorPredictionEligibilityTest ContextTest StorageTest RankingTest CompletionCacheTest LookupCacheTest HistoryCompletionTest AliasSuggestionsTest SyntaxDialectTest TypingFlowTest PredictionMathTest PredictionEngineTest DatabaseCapabilitiesJdbcTest OutputAliasTest TemporalExpressionsTest GroupingExpressionsTest SearchRankTest AutomaticTraceSetTest ContestedReplayTest SchemaQualifiedColumnTest MetadataIndexControlTest MetadataStoreTest MetadataBudgetTest MetadataIndexTest PermanentHintDifferentialTest MetadataSavedIsolationTest IdentifierCaseTest GrammarFactTest FamiliarityTest CaseSensitiveNamesTest LearningMatrixTest CandidatePoolTest SharedRankerTest SequenceProviderTest IdentifierProviderTest KnowledgeEngineTest MetadataEngineTest OrchestratorSurfacesTest ListRoutingTest CompletionSessionTest NoOpRowsTest EvaluationTest HabitRetentionTest HistoryMemoryTest FullJournalTest SessionKnowledgeTest RequestThreadTest PrincipalIsolationTest OpenQuotedNameTest NativeTableCacheTest UndeclaredSourcesTest StarRocksDialectTest PostgresDialectTest OracleDialectTest ShapeTransferTest SqlStructuresTest InsertValueHintsTest; do
  java -cp "$output:$classpath" "dev.sqlghost.$test"
done
if [[ -n "${POSTGRES_URL:-}" ]]; then
  java -cp "$output:$classpath" dev.sqlghost.ColumnInspectorTest
  java -cp "$output:$classpath" dev.sqlghost.JoinTest
  java -cp "$output:$classpath" dev.sqlghost.ColumnInspectorTest "$POSTGRES_URL"
  java -cp "$output:$classpath" dev.sqlghost.JoinTest "$POSTGRES_URL"
  java -cp "$output:$classpath" dev.sqlghost.VirtualKeysTest "$POSTGRES_URL"
  java -cp "$output:$classpath" dev.sqlghost.TempRelationsTest "$POSTGRES_URL"
  java -cp "$output:$classpath" dev.sqlghost.TemporalExpressionsTest "$POSTGRES_URL"
  java -cp "$output:$classpath" dev.sqlghost.PostgresSchemaDiscoveryTest "$POSTGRES_URL"
else
  java -cp "$output:$classpath" dev.sqlghost.ColumnInspectorTest
  java -cp "$output:$classpath" dev.sqlghost.JoinTest
  java -cp "$output:$classpath" dev.sqlghost.VirtualKeysTest
  java -cp "$output:$classpath" dev.sqlghost.TempRelationsTest
fi

if [[ -n "${STARROCKS_URL:-}" ]]; then
  java -cp "$output:$classpath" dev.sqlghost.StarRocksTest
else
  printf '%s\n' 'StarRocks integration skipped (set STARROCKS_URL and STARROCKS_JDBC_JAR)'
fi

if [[ -n "${MYSQL_URL:-}" ]]; then
  java -cp "$output:$classpath" dev.sqlghost.MySqlTest
else
  printf '%s\n' 'MySQL integration skipped (set MYSQL_URL and MYSQL_JDBC_JAR)'
fi

if [[ "${SQL_GHOST_PERF:-0}" == 1 ]]; then
  java -cp "$output:$classpath" dev.sqlghost.PerformanceTest
fi


if [[ "${SQL_GHOST_QUALITY:-0}" == 1 ]]; then
  baseline="${SQL_GHOST_BASELINE_JAR:-build/baseline-1.6.3/sql-ghost-text.jar}"
  [[ -f "$baseline" ]] || { printf '%s\n' 'Set SQL_GHOST_BASELINE_JAR to the original 1.6.3 plugin JAR' >&2; exit 1; }
  java -cp "$output:$baseline:$classpath" dev.sqlghost.BaselineQualityTest
  java -cp "$output:$classpath" dev.sqlghost.PredictionQualityTest
fi

if [[ "${SQL_GHOST_SCALE:-0}" == 1 ]]; then
  java -cp "$output:$classpath" dev.sqlghost.AdaptiveScaleBenchmark
fi

if [[ "$mode" == standard ]]; then
  "${QA_PYTHON:-python3}" -m unittest discover -s tests/unit -p 'test_*.py'
  run_junit "$@"
  # The GUI editor tier takes keyboard focus; hosts that must not run it on a desktop set QA_SKIP_EDITOR=1 (#109).
  if [[ "${QA_SKIP_EDITOR:-0}" == 1 ]]; then
    printf '%s\n' 'EDITOR TIER: SKIPPED (QA_SKIP_EDITOR=1); not verified on this run'
    exit 3
  fi
  run_editor
fi
