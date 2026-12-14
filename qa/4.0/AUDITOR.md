# Auditor run (#152)

Runs a frozen candidate against fixtures the owner holds. It prints aggregates, the candidate SHA-256 and a fixture
manifest hash; no fixture text, identifier, file name, path or per-query line, also on failure. The public corpora
(`tests/eval/CORPORA.md`) are not a sealed holdout; this is the mechanism for one. It does not replace
`qa/3.0/HOLDOUT-PROTOCOL.md` (golden positions, targets) or the installed-DBeaver gates.

## Command

From a checkout of the candidate's commit, with `JAVA_HOME` and `DBEAVER_PLUGIN_DIR` set:

```bash
./build.sh                                   # once, for build/dependencies
QA_JAR=/path/to/frozen-candidate.jar ./test.sh audit /path/outside/any/checkout/fixtures
# or QA_ARTIFACT=/path/to/candidate-p2.zip
```

Without `QA_JAR` or `QA_ARTIFACT` the command refuses to run. A fixture directory inside this repository, or inside
another checkout of it, is refused. Exit code 0 on a result, 1 on failure; a failure names only the stage (`directory`,
`load`, `replay`, `report`) and the exception class. `javac` output, before the run, concerns harness sources only.

Record before the run: commit, candidate SHA-256, harness commit (`git rev-parse HEAD`). Share only the printed output.
The harness compiles against the candidate and mirrors `GhostTextAddIn`; a change to either needs a new harness commit,
so review that commit's `tests/dev/sqlghost/` diff before trusting a run: it reads the fixtures.

## Fixtures

Every `*.sql` file below the directory (UTF-8), read in path order. Format, as in `tests/eval/dev.sql`:

```text
# comment
== group_name                          one console session on one database; names unique across files
table schema.table col_a col_b         one schema per group; use tabs after "table " and between fields if names have spaces
fk child.col=parent.col                table names without the schema
SELECT col_a                           a statement, any number of lines
FROM schema.table
;                                      alone on its line: ends the statement; order is chronological
?ONE_OF col_a|col_b SELECT col        probe: any of these names is a right completion of the text
?ABSTAIN SELECT col_a AS               probe: nothing should be offered inline
```

A SQL line must not start with `#`, `== ` or `?`, or consist of `;` only. Use synthetic or public SQL: no credentials or
customer data.

## What is measured

- Positions: every token start and two characters into every word of four or more letters (a fixed typing trace), each
  asked once as Ctrl+Space and once as typing. This is not character-by-character replay.
- `executions=N`: the statement measured after N successful executions of itself (0, 1, 2, 5, 10), on top of 10
  executions of everything before it in the group.
- `candRecall`: expected edit generated. `g:*`: ranking given that it was generated. `r@1`, `r@5`, `MRR`: end to end.
- `inlineOK`, `inlineWrong`, `abstainOK`; `saved/opp` and `keysSaved%` (characters saved by accepting correct inline
  text, accept key deducted, over characters in the statements; positions between trace points can save nothing more).
  "Right" means it equals what the statement says next; another valid completion counts as wrong.
- Latency P50/P95/P99 of one engine request: headless, synthetic warm metadata, no UI, no JDBC, includes JVM warm-up.
- JDBC requests: NOT MEASURED.
