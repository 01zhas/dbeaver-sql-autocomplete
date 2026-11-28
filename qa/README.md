# Release evidence

Use Java 21, Python 3.9+ and the DBeaver installation as DBEAVER_DIR. Set SQLITE_JAR for the Java suites. The existing test.sh with no arguments still runs legacy checks.

- `./test.sh smoke` runs typing, context and gate tests.
- `./test.sh standard` adds legacy regression, JUnit acceptance and jqwik properties. `./test.sh acceptance` runs just the latter two.
- `QA_ARTIFACT=/path/candidate.zip ./test.sh acceptance` checks classes and bundled dependencies extracted from that p2 ZIP. It does not launch the p2/SWT product.
- `./test.sh integration` requires isolated PostgreSQL, MySQL and StarRocks test databases and their configured drivers. SQLite is always tested. `./test.sh integration --containers` uses Maven and Docker to provision PostgreSQL and MySQL, then runs the same JDBC tests. Set QA_INTEGRATION_SCOPE=full and provide STARROCKS_URL and STARROCKS_JDBC_JAR for all four databases. The default container run is a partial suite.
- `./test.sh performance`, `./test.sh memory`, `./test.sh mutation`, and `./test.sh soak` run separate diagnostics. Set SQL_GHOST_SOAK_SECONDS to 1800 or 7200 for the shorter profiles. The default RC soak duration is 28800 seconds.
- `python3 qa/record-preview.py --artifact /path/candidate.zip` runs open checks on the provided ZIP and writes candidate-bound evidence to test-results. Use `--diagnostics /path/results.json` to attach supporting metrics by report key. Diagnostics cannot promote a blocked check to PASS.
- `./test.sh release --artifact /path/candidate.zip --evidence /path/evidence.json` writes the gate decision and reports. It reuses archived evidence for the same commit and checksum. It exits 0 for READY, 1 for valid but incomplete/failed evidence, and 2 for invalid, missing or mismatched input.

Evidence is a JSON object with schemaVersion (1), targetRelease, commit (full Git hash), artifactSha256, tests, suites, invariants and reports. All test and suite entries use the ID and a row with status, evidence source and optional detail. Reports embed observed metrics or nested result rows under compatibility, performance, memory, quality, mutation, holdout, migration, soak, userAcceptance and defects. See the runnable complete fixture in [test_release_gate.py](../tests/unit/test_release_gate.py) and the policy in [release-manifest.json](release-manifest.json). The fixture's inputs are fictional and used only to exercise the READY branch.

A release run requires an independently reviewed evidence file from trusted QA. Evidence producers keep complete logs and mark missing results BLOCKED. The gate checks the current clean commit, archive checksum and its actual Bundle-Version. It does not authenticate a person who writes an evidence JSON file. The preview bundle version always blocks publication as 2.0.0.

The compatibility settings deliberately require all 12 OS/database combinations, with exact DBeaver and Java versions. For manual runs, record OS, scaling, theme, schema fixtures, driver version, entire SQL and caret result, and capture a sanitized log or recording per test ID. Collect only anonymized participant identifiers. A hosted CI p2 smoke check does not imply UI, migration, or user acceptance. Review limitations in [BASELINE.md](BASELINE.md).
