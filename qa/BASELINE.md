# Acceptance baseline and release blockers

The acceptance baseline is commit ae58807e9b2da61964232d7fe938eb8ab651fdf2, tagged v2.0.0.preview. The original p2 ZIP has SHA-256 2823a8555fe404abc4166c0126b7ba3c5b9897507a061eb378ba116592188523. The pinned quality comparator is the original 1.6.3 plugin JAR. Its source commit is unavailable in this repository.

## Baseline results

- Legacy regression passed on macOS with Java 21, DBeaver CE 26.2.5 and SQLite JDBC 3.54.1.0. StarRocks and MySQL were absent in this run.
- The small public replay offered 6/10 suggestions, all six correct, and saved 24/30 keystrokes for both versions. P95 was 0.054 ms for 1.6.3 and 0.293 ms for preview. The replay has ten held-out cases and does not establish release quality or UI latency.
- JUnit Platform found 44 test entries. 43 passed and ADM-PERSIST-UTF8 failed against the verified original preview archive. Reproduction appends an incomplete UTF-8 byte after an intact history row. The observed exception is java.io.UncheckedIOException caused by java.nio.charset.MalformedInputException.
- Recompiling the history-recovery candidate with the actual CE 26.2.4 distribution exposed an additional compatibility failure in AstConfirmation. Its SQLSyntaxManager constructor taking DBPPreferenceStore existed in CE 26.2.5 only. The common no-argument constructor and init method restore compilation on both DBeaver versions.
- Randomized public properties cover SQL scopes, quoted identifiers and UTF-16 document boundaries. These cases are not the independent closed holdout.
- Headless JMH large/long metadata probe measured P50/P95/P99 8.634/9.247/9.821 ms across 1,151 samples. This is a diagnostic run on preview. It also reported about 6.78 MiB allocated per operation.
- Headless JFR smoke on three profiles observed total post-GC JVM heap of about 15.7/31.6/52.8 MiB. It did not isolate retained plugin heap from the JVM and workload. The initial 32/128/256 MiB thresholds remain provisional pending retained-heap baseline review.

## Follow-up results on the repaired preview

- CE 26.2.4 and 26.2.5 passed standard regression including all 44 acceptance/property entries with fresh jqwik seeds. The corrupt-history case now passes.
- The exact repaired candidate ZIP passed p2 install, uninstall and reinstall on macOS and Linux under CE 26.2.4. Both checks verified the registered bundle bytes against the ZIP. A full SWT run remains separate.
- The exact repaired candidate ZIP passed the SQLite, PostgreSQL 16, MySQL 8.2 and StarRocks 3.5.8 JDBC suites. The full local command is QA_INTEGRATION_SCOPE=full ./test.sh integration --containers.
- The targeted JMH run measured 8.700/9.765/14.461 ms P50/P95/P99 over 1,792 headless samples. Two critical domain mutants require a real editor oracle. The other 16 were detected. PIT killed 63 of 77 mutations in the separate PredictionMath run.

## Sources and unresolved acceptance

The repository, local Git refs and the supplied specification contain no authoritative enumeration of the 160 contracts. Generated randomized examples and parameterized boundary cases do not stand in for that catalog.

FR-04 and UF-13 require full name and alias on the selected column card. Current product documentation describes omitting the duplicate table and alias from the card. Keep FR-04 and UF-13 blocked pending a product decision and a recorded SWT result. Preserve both specifications.

Release evidence still requires the full runtime matrix, 1.1.0 migration, SWT responsiveness and keyboard behavior, retained heap and queue bounds under long soak, sealed holdout, per-context baseline coverage, and a five-person observed study. Manual steps and expected results are in [USERFLOW-TEST-PLAN.md](../docs/history/USERFLOW-TEST-PLAN.md), with the full-document and caret Undo/Redo requirement applied to each insertion.

JUnit 5 and jqwik 1.9.3 run only in test classpaths. JMH diagnostics and mutation builds are also test-only. Changes to the thresholds, required tests, test oracle, or approved exclusions require separate review.
