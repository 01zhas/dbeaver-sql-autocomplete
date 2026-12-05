# Contributing

Thanks for helping improve SQL Ghost Text.

## Reporting

Open an issue with the [bug](.github/ISSUE_TEMPLATE/bug_report.yml) or [feature](.github/ISSUE_TEMPLATE/feature_request.yml) template. A good report has the plugin and DBeaver versions, the SQL before the caret (marked with `|`), the keys pressed, and what you expected. Use synthetic names and values; never attach credentials, private SQL, learned history or workspace files.

## Build and test

Requirements: JDK 21, Python 3, a DBeaver CE 26.2 installation used read-only as build input, and the SQLite JDBC JAR for integration tests.

```bash
export DBEAVER_PLUGIN_DIR=/path/to/dbeaver/plugins SQLITE_JAR=/path/to/sqlite-jdbc.jar
./build.sh
```

```bash
QA_JAR=build/sql-ghost-text-experimental.jar ./test.sh fast ContextTest JoinTest
```

```bash
./test.sh standard
```

```bash
python3 packaging/package.py
```

- **FAST** runs the named test classes against the built JAR. Run it after each change.
- **STANDARD** runs all suites, the golden scenarios and the property tests. Run it before a pull request. It needs a display for the lightweight editor test.
- The P2 archive is written to `build/`.

Prediction changes must keep the golden expectations in `tests/golden` (format: [GOLDEN.md](qa/3.0/GOLDEN.md)). Add a scenario for every fixed defect. Do not relax an expectation, a threshold or a semantic check to make a test pass.

## Pull requests

**Branches.** `main` holds stable releases, `develop` is where development and pre-releases happen, `gh-pages` serves the website and update sites. Open pull requests against `develop` from a short-lived branch named after its issue: `feat/`, `fix/`, `perf/`, `docs/`, `audit/`, `test/`, `refactor/` or `chore/` + `<issue>-<description>` (for example `fix/101-provider-probe-window`). Keep each pull request focused; merged branches are deleted automatically. Research, audits and decisions belong in `qa/research/`, `qa/audit/` and `qa/architecture/`, not in long-lived branches.

**Review.** Link the issue (`Closes #N`), list its acceptance criteria with evidence, and expect an independent review: pull requests merge only after tests and an independent acceptance on the latest commit ([AGENTS.md](AGENTS.md) "Roles and review"; agents use [qa/agents](qa/agents/README.md)).

Describe the expected and observed behavior and include the test evidence. Keep changes small and use the existing DBeaver, Eclipse and JFace APIs. The plug-in must stay local-only: no network services, no telemetry and no runtime language model.

More: [QA evidence](qa/README.md) · [design](DESIGN.md) · [agent and delivery rules](AGENTS.md)
