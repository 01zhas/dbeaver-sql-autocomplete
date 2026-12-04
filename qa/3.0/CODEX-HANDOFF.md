# Codex engineering handoff to Claude Code

December 4, 2026 (Asia/Almaty). The owner transferred implementation, acceptance,
integration and release responsibility to Claude Code. The four PRs are draft
checkpoints. The evidence supports targeted results and architecture decisions.
Installed editor and performance gates remain open.

## Verified repository state

| Draft PR | Issue | Branch | Remote head |
| --- | --- | --- | --- |
| [#46](https://github.com/01zhas/dbeaver-sql-autocomplete/pull/46) | #44 | `spike/multiline-ghost` | `aba4222d2d378750b3c218957d28edce9235842e` |
| [#47](https://github.com/01zhas/dbeaver-sql-autocomplete/pull/47) | #28 | `experiment/sql-snippets` | `6f817ffb5ca5d3df33506013206eb9c269cb3700` |
| [#48](https://github.com/01zhas/dbeaver-sql-autocomplete/pull/48) | #27 | `qa/installed-completion-benchmark` | `e5219c487987606d390baade85bf35c8cd3adf08` |
| [#49](https://github.com/01zhas/dbeaver-sql-autocomplete/pull/49) | #7 | `qa/lazy-metadata-performance` | `46693552d3f20b67e38be93cb09c4db1b9aa37cc` |

Development head was `cb588e252518df32a73455ad55709b4ca56b1441` and main was
`927e79552099a33cd2b902187493fd6513679749`. Each draft merged cleanly in a
non-mutating merge-tree check against the recorded development head. This was a
conflict check only. The older Codex product worktree has zero local commits
outside dev. All four package worktrees were clean and matched GitHub.
The handoff commit can be obtained with
`git log -1 --format=%H -- qa/3.0/CODEX-HANDOFF.md`.

Complete #49, then #46, then #48, then #47. Use separate worktrees and integrate
one verified package at a time. Before each integration, refresh dev and compare
production changes in the affected files. #46 touches HistoryIndex and
PredictionEngine, which also carry #42/#43/#50 changes, and shares the editor
lifecycle with other Ghost Text work. #49 changes the picker's metadata path
used by #33/#35 and by F2 and Shift+Tab. #48 and #47 currently affect only QA
files. #48 needs an installed native baseline and a matched plugin configuration.
Coordinate CPU-intensive comparison runs. Owner installation and private
workspaces are outside the test environment.

## Shared environment and commands

Use a full JDK 21, Python 3, Bash, Git, DBeaver CE 26.2.4 plugin JARs and SQLite
JDBC 3.49.1.0. Linux editor testing requires GTK and a working X11 display or
Xvfb. The official archives, checksums, toolchain and frozen 2.0 recovery commands
are in [HANDOFF.md](HANDOFF.md). JUnit/jqwik and compile dependencies use the
existing lockfiles. Use RTK explicitly where available and retain evidence of
failures. Temporary copies, JARs, caches, screenshots of the startup wizard and
raw installation logs are disposable. The findings and comparative data are
preserved here and in the linked issues and draft branches.

```bash
git clone https://github.com/01zhas/dbeaver-sql-autocomplete.git
cd dbeaver-sql-autocomplete
git fetch origin dev/3.0.0
# Substitute the remote head from the table.
git switch --detach <package-sha>
export DBEAVER_PLUGIN_DIR=/absolute/path/to/disposable/dbeaver/plugins
export SQLITE_JAR=/absolute/path/to/sqlite-jdbc-3.49.1.0.jar
./build.sh
export QA_JAR="$PWD/build/sql-ghost-text-experimental.jar"
# Run the applicable FAST command below, then STANDARD when resuming acceptance.
xvfb-run -a ./test.sh standard
```

For installed tests, use a separate DBeaver copy, a fresh configuration and an
empty home/workspace with synthetic SQLite fixtures. In a disposable build
checkout set a distinct local Bundle-Version in the manifest before building.
Run `./build.sh && python3 packaging/package.py`, record the generated ZIP and
JAR SHA-256, and install the ZIP through Help → Install New Software → Add →
Archive. Confirm the installed bundle resolves that exact build. Supply the JVM
flag for #46 below in the disposable copy only. See
[INSTALL.md](../../INSTALL.md) and [INSTALLED-ACCEPTANCE.md](INSTALLED-ACCEPTANCE.md).

## PR #49 — Lazy metadata performance

Head `46693552d3f20b67e38be93cb09c4db1b9aa37cc`.
The picker uses cached metadata for rows and requests live details for its
selection only while the details pane is open. Opening F2 triggers that request.
Shift+Tab can suspend sample loading until the selected details arrive.
The change removes the speculative chain instead of adding an executor and
retains the existing bounded worker, cache, duplicate coalescing and revision
guards. Stale UI callbacks are discarded. An already running JDBC operation can
still occupy the worker. Uncached descriptions and type labels no longer arrive
automatically.

```bash
./test.sh fast MetadataQueueProbe ColumnInspectorTest SearchRankTest
```

FAST passed at the transferred head. The earlier STANDARD on the #7 code at
`16efe1d` passed 481 headless tests, with one skipped and zero failed, then
hit the OSGi preferences blocker below. The quantitative probe uses 20 paired
SQLite proxy observations for each list size, alternating order. Both policies
incur the same 30 ms per metadata session. The baseline starts one speculative
request before the explicit request. For one candidate they coalesce. For 10
and 100, the explicit request targets the final column. This measures callbacks
during the explicit request window and is not an installed picker benchmark.

```text
1 candidates, baseline, n=20, cold ms P50=31.374 P95=33.032 P99=34.385, warm ms P50=0.051 P95=0.086 P99=0.123, sessions 20
1 candidates, on-demand, n=20, cold ms P50=31.549 P95=32.536 P99=33.897, warm ms P50=0.039 P95=0.066 P99=0.088, sessions 20
10 candidates, baseline, n=20, cold ms P50=63.325 P95=64.900 P99=65.450, warm ms P50=0.040 P95=0.056 P99=0.059, sessions 40
10 candidates, on-demand, n=20, cold ms P50=31.883 P95=33.084 P99=42.795, warm ms P50=0.041 P95=0.052 P99=1.193, sessions 20
100 candidates, baseline, n=20, cold ms P50=131.256 P95=146.819 P99=148.582, warm ms P50=0.038 P95=0.094 P99=0.120, sessions 40
100 candidates, on-demand, n=20, cold ms P50=64.931 P95=70.156 P99=73.076, warm ms P50=0.036 P95=0.062 P99=0.612, sessions 20
```

Next, check that cold labels and description lookup remain usable in installed
DBeaver. Run matched cold/warm F2 traces with 1/10/100 candidates, rapid selection,
dialog dismissal and editor/connection switching. Track first visible list,
first useful details paint, pending depth, obsolete operations, samples and
cache hits. Measure UI P50/P95/P99 separately from callbacks. Confirm exact
selection, focus and accepted SQL, and check Shift+Tab's delayed path before
marking ready. [Evidence in #49](https://github.com/01zhas/dbeaver-sql-autocomplete/pull/49#issuecomment-7403976746)

## PR #46 — Multiline Ghost Text

Head `aba4222d2d378750b3c218957d28edce9235842e`.
Opt-in JVM property `-Dsqlghost.spike.multiline=true`. History replay preserves
bounded horizontal indentation and removes comments and literal values during
sanitization. The engine retains semantic checks at token boundaries. Preview
uses the existing paint path and reserves space above the next document line
through SWT vertical indent where supported. It verifies geometry and restores the
original indent on cancellation. Wrap and host-managed LineGetStyle fall back
to a single line. Existing insertion uses a compound edit. The focused token
test verifies that Right Arrow accepts a token with the intervening newline
and indentation.

```bash
./test.sh fast PredictionEngineTest MultilineGhostAcceptanceTest
JAVA_TOOL_OPTIONS=-Dsqlghost.spike.multiline=true ./test.sh fast PredictionEngineTest MultilineGhostAcceptanceTest
xvfb-run -a ./test.sh editor
```

Both FAST variants passed on `ab12c72` before the integration-only merge of
release metadata and documentation. STANDARD there had 481 passing headless
tests, one skipped, and zero failed. The focused StyledText spacing and
restoration test passed, then the editor suite hit #21. The disposable Linux
DBeaver reached the workbench. No installed SQL-editor pass, rendering benchmark
or single-line regression bound was recorded.

Next, verify whether the installed SQL editor owns line style and forces the
fallback. If needed, investigate JFace line-header mining with lifecycle
ownership, which could reserve space in wrapped or styled text. Exercise SQL
below the caret, wrapping, folding, scrolling, focus, zoom, resizing, Tab, Right
Arrow, compound Undo and closing the editor in installed DBeaver. Verify
geometry restoration and measure single-line baseline, render/update P95, and
analytical precision with displayed output separate from engine prediction.
Use [DECISIONS.md on the branch](https://github.com/01zhas/dbeaver-sql-autocomplete/blob/aba4222d2d378750b3c218957d28edce9235842e/qa/3.0/DECISIONS.md)
for design tradeoffs. Keep the JVM flag opt-in during the integration review.

## PR #48 — Installed completion benchmark

Head `e5219c487987606d390baade85bf35c8cd3adf08`.
The Python reporter accepts paired JSONL and computes useful paint percentiles,
coverage denominators, Top-1 counts, keystrokes, timeout/cancellation counts,
and paired latency deltas for attempts where both providers were useful.
It rejects incomplete pairs. Synthetic smoke covered a useful native result,
a Ghost timeout, and rejection of unpaired input. No installed timing has
been captured.

```bash
python3 qa/installed-completion-report.py <<'JSONL'
{"trigger":"auto","endpoint":"list","metadata":"warm","catalog":1000,"document":100000,"case":"column","repeat":1,"provider":"native","outcome":"useful","input_ns":100,"useful_paint_ns":10000100,"top1":true,"keystrokes_saved":5}
{"trigger":"auto","endpoint":"list","metadata":"warm","catalog":1000,"document":100000,"case":"column","repeat":1,"provider":"ghost","outcome":"timeout"}
JSONL
```

Next, supply real revision-correlated SWT input and first useful paint events
for both providers with the same monotonic clock. Stock profile has the add-in
disabled. Match trigger and delivery endpoint, pin debounce, catalog/document
sizes and cache state, alternate run order on an idle host, and retain all
attempts. Keep native popup, plugin list and inline as distinct rows where
comparable. Create a controlled holdout for usefulness and Top-1 labels.
The output format and methodology are resumable from
[issue #27](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/27).

## PR #47 — Native linked-editing snippets

Head `6f817ffb5ca5d3df33506013206eb9c269cb3700`.
Two import-only fixtures for searched CASE and ROW_NUMBER. They use native SQL
template linkage, remain opt-in by manual import, and stay outside the plugin
artifact. The baseline DBeaver JAR exposed five built-in SQL templates, with
neither requested expression. XML parsing and expected names/context attributes
passed. No installed Tab, Shift+Tab, Escape, Undo or keystroke comparison was run.

```bash
python3 - <<'PY'
import xml.etree.ElementTree as ET
root = ET.parse('qa/experiments/sql-snippets.xml').getroot()
assert [t.get('name') for t in root] == ['sgcase', 'sgrow']
assert all(t.get('autoinsert') == 'false' and t.get('context') == 'sql' for t in root)
PY
```

In a disposable, empty-history DBeaver workspace, import
`qa/experiments/sql-snippets.xml` via SQL Editor → Templates in Preferences.
Explicitly complete `sgcase` or `sgrow` inside a SELECT expression. Follow the
paired baseline procedure in `qa/experiments/sql-snippets.md` on the branch.
Next, connect linked positions to verified in-scope column candidates,
enforce dialect/site and right-context guards, and test cancellation and
single-step Undo. The current templates are editable labels and supply no
automatic metadata choices. Keep the catalog at two patterns during verification.

## Semantic and infrastructure findings

- **#22:** WIN-003 has no active binding for `t`. A structural prefix or safe
  abstention is justified. Require the identifier continuation only in a
  positive fixture with a verified binding. #50 may support a full verified
  continuation that introduces a binding. WIN-004 has `FROM Invoice i` to the
  right and both InvoiceDate and InvoiceId match. The synthetic SQLite test
  produced different running sums, so neither completion should be mandatory.
  Permit both explicit candidates and inline abstention. Codex participated in
  triage, so this semantic assessment is not an independent audit.
  [Evidence and proposed expectations](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/22#issuecomment-7403831554)
- **#21:** Xvfb and SWT initialize. The standalone fixture reaches
  `compactPicker`, then `GhostPreferences → ScopedPreferenceStore →
  ConfigurationScope.getLocation()` fails with a null OSGi Location.
  Use a genuinely initialized Eclipse runtime for that tier or decouple the
  fixture's preference store. Installed DBeaver acceptance can proceed separately.
  [Infrastructure issue](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/21)
