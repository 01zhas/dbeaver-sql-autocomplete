# Package I — internal release candidate

Package H source baseline `873239f5931abe602b6b180df7f1b6d9e7479ed7`. Package G comparison revision `6971bd46f23f0c13d4f8094cd077f71e8025aa53`.

## 016A · Performance diagnosis

The existing JMH 1.37 workload ran on one Apple M3 Pro ARM64 with Microsoft OpenJDK 21.0.7, `-Xms256m -Xmx1024m`, one thread and two one-second warmups. Each workload and mode used three independent forks per build in paired G/H, H/G, G/H order. SWT was stopped or paused. The 100 KB document used a 25-second sampling window. The rows pool each build's sample histograms for percentiles and sample-weighted means. Throughput and B/op are fork medians. Useful responses are the benchmark's original iteration counters.

| Workload and version | P50 / P95 / P99, ms | Mean, ms | ops/s | B/op | Samples | Useful responses |
|---|---:|---:|---:|---:|---:|---:|
| Exact replay G | 0.027808 / 0.031040 / 0.033408 | 0.028497 | 35,104 | 52,073 | 264,231 | 528,458/528,458 |
| Exact replay H | 0.027808 / 0.030944 / 0.033344 | 0.028626 | 35,667 | 52,393 | 263,589 | 527,289/527,290 |
| Function completion G | 0.006536 / 0.007744 / 0.009040 | 0.006933 | 148,942 | 18,952 | 277,207 | 2,216,481/2,216,481 |
| Function completion H | 0.006536 / 0.007832 / 0.009200 | 0.007089 | 147,817 | 18,969 | 275,951 | 2,205,987/2,205,987 |
| 100 KB document G | 4.415488 / 4.497408 / 4.636672 | 4.432419 | 224.25 | 224,201 | 16,910 | 16,910/16,910 |
| 100 KB document H | 4.440064 / 4.521984 / 4.710400 | 4.459843 | 225.98 | 224,631 | 16,806 | 16,805/16,806 |

Exact replay throughput changed +1.6%. Function throughput changed −0.8% and varied in direction between pairs. The 100 KB coverage difference was −0.006 percentage points, with one empty response across 16,806 timed H requests. The measurements did not reproduce the size of Package H's throughput and coverage differences. The source and bytecode comparison found identical PredictionEngine, HistoryIndex, DatabaseCapabilities, IdentifierIndex, MetadataSuggestions, CompletionCache and RankingConfig classes. SqlCompletionContext gained a popup column alias field populated from an already-resolved binding. JMH calls the providers directly and does not exercise SWT popup acceptance. The cause of the original timing differences is unproven.

The independent replay probe used the existing Album/Title fixture. Both versions returned `Title =` without a deadline restriction. A JDI breakpoint stopped the replay thread after the first fragment had passed validation and let the deadline expire. On resume, both returned `Title`, the last validated prefix. This reproduces the deadline mechanism seen in Package H without changing the benchmark's full-continuation assertion or its useful-response counter.

JFR sampled `SqlCompletionContext.activeStatement` in 230/230 and 224/227 plugin CPU samples for the long document on G and H. Its maximum GC pauses were 5.976 and 5.955 ms. Exact replay samples were concentrated in tokenization and scope resolution. Function completion sampled tokenization on both builds. The profiles show the same hot paths and do not establish a new production bottleneck.

## 016B · Frozen internal candidate

| Item | Value |
|---|---|
| Frozen commit | `8a0c814a4f6227f200c77e2b57964964e498aeb1` |
| OSGi Bundle-Version | `2.0.0` |
| JAR SHA-256 | `24bad0340ac935f2acb7f86ebf58e69479fa41d4009de922871188496bfd6d8c` |
| ZIP SHA-256 | `b2c484031bea6e98a3733347ebbbb179b90cd2d12ffcc400664ce9c3381abd13` |
| Build | macOS 26.6 ARM64, Microsoft OpenJDK/javac 21.0.7, Python 3.9.6 |
| Runtime libraries | Commons Collections 4.5.0, fastutil 8.5.16, JGraphT 1.5.2 |
| Test tooling | JMH 1.37, Maven 3.10.2 and locked JUnit/jqwik/JDBC dependencies |

Built with `./build.sh` and `packaging/package.py` from the clean detached candidate commit. The packaged JAR payload differs from Package H only in the manifest. The alias patch remains in the original worktree outside the artifact. Exact dependency locks and build environment are in the evidence archive.

### Candidate headless performance

| Workload | Cache | P50 / P95 / P99, ms | Mean, ms | ops/s | B/op | Samples | Useful |
|---|---|---:|---:|---:|---:|---:|---:|
| Autocomplete (1k) | warm | 0.064896 / 0.073216 / 0.081536 | 0.0659491 | 14,820.80 | 123,060.481 | 75,852 | 75,852/75,852 |
| Metadata (100k) | warm | 0.065344 / 0.07168 / 0.079104 | 0.0662614 | 14,829.46 | 122,779.374 | 75,486 | 75,486/75,486 |
| Exact replay | warm | 0.02752 / 0.0304 / 0.032416 | 0.0281443 | 35,692.88 | 52,081.147 | 89,219 | 178,452/178,452 |
| L2 template | warm | 0.069632 / 0.076416 / 0.080128 | 0.0707664 | 14,140.45 | 79,842.439 | 70,637 | 70,637/70,637 |
| Function completion | warm | 0.006496 / 0.00804 / 0.009152 | 0.00696363 | 143,006.65 | 18,944.268 | 92,001 | 735,759/735,759 |
| Cold metadata | cold/safe refusal | 0.008912 / 0.01016 / 0.010944 | 0.00918639 | 112,607.58 | 10,888.465 | 137,078 | 0/548,276 |
| 100 KB document | warm | 4.39091 / 4.46464 / 4.59538 | 4.40628 | 225.09 | 224,588.424 | 6,803 | 6,803/6,803 |
| 100 KB active statement | cold/safe refusal | 4.1e-05 / 4.2e-05 / 4.2e-05 | 2.51381e-05 | 225,876,408.34 | 0.000 | 188,025 | 0/770,134,165 |
| 1 MB active statement | cold/safe refusal | 4.1e-05 / 4.2e-05 / 4.2e-05 | 4.00805e-05 | 227,327,190.89 | 0.000 | 186,204 | 0/762,622,622 |

All nine workloads met the headless percentile budgets and the P99 sample minimum. Cold metadata and the oversized active statements exercised safe refusal.

### Installed SWT and public replay

The exact ZIP passed install, uninstall and reinstall under Linux ARM64 and macOS ARM64 p2. The SWT run used DBeaver CE 26.2.4, Java 21, GTK/Xvfb and SQLite. It measured editor state on the 100 KB document and 200-table catalog.

| Path | P50 / P95 / P99, ms | Samples |
|---|---:|---:|
| Keystroke → useful Ghost Text | 24.278 / 33.689 / 47.629 | 1,000 |
| Warm metadata popup → ready controls | 12.948 / 15.964 / 20.011 | 1,000 |

The first popup control did not find the expected column after the Ghost Text run. A fresh install of the same ZIP with the saved long query reproduced the correct cold column and completed the warm timing. The control and failed attempt are archived. A 3,103 ms suspension before JDBC let the editor type and save in 99 ms and close during the hold. Final painted pixels and blocked in-flight JDBC remain unverified.

MAT measured 10,960 B in the selected plug-in retained union after closing one SQLite editor. The JDI audit saw one closed add-in with editor resources released. One SQLEditor remained after GC, so CT-138 still fails. Installed JFR GC P50/P95/P99/max were 2.871/8.241/38.376/38.376 ms across 68 pauses. This is a targeted installed diagnostic. Full installed LARGE and the other retained-heap profiles remain open. [Upstream root-cause evidence](CT-138-UPSTREAM.md)

`smoke`, `standard` including acceptance and property tests, and container integration passed on the exact ZIP. JUnit/jqwik reported 129 PASS and one headless OSGi SKIP. Standard ran 28 passing Python tests. SQLite, PostgreSQL, MySQL and StarRocks JDBC passed. All 30 critical mutations were detected, including MUT-13 and MUT-16 on freshly installed exact control and mutant ZIPs.

Public replay scored 1,200 synthetic typing cases. At two executions, the candidate's open-test precision, coverage and useful coverage were 100%. Offline keystroke savings were 93.00%. The independent sealed holdout remains BLOCKED.

### Install for internal testing

1. Use a disposable DBeaver CE 26.2.4 workspace with Java 21 and test datasource credentials. Keep a backup if using a copy of an existing profile.
2. Verify the ZIP checksum above. In **Help → Install New Software**, choose **Add → Archive** and select `candidate.zip`. Select the SQL Ghost Text feature and restart.
3. Under **Help → About → Installation Details**, verify bundle `dev.sqlghost.dbeaver` at `2.0.0`. Remove an older preview from the disposable profile first if p2 reports stale or conflicting installation metadata.
4. Record OS, Java, DBeaver and driver versions with the exact ZIP SHA-256 on every test report.

Use small synthetic editor fixtures for beta testing and report the open CT-138 issue if closed SQL editors accumulate. The approved platform matrix, migration from 1.1.0 and full installed memory profiles are open. StarRocks native function signatures can be partial. A timed long-document or normalized-history request can produce a safe refusal or a shorter validated prefix.

### Remaining owner actions

1. Coordinate a DBeaver/Eclipse fix for CT-138 and retest editor collection. Use the existing upstream reproduction when filing or following up on the issue.
2. Restore GitHub Actions billing and schedule the required Windows 11, Linux x86_64, macOS SWT and remaining datasource runs. CI currently allocates no runner. [Failed regression job](https://github.com/01zhas/dbeaver-sql-autocomplete/actions/runs/46290070481/job/141431437210)
3. Supply the original 1.1.0 bundle with provenance. Verify the prescribed history and workspace migration.
4. Assign an independent sealed-holdout reviewer and recruit five users for the mandatory acceptance tasks.
5. Provide a dedicated powered installed stand. Review the memory baseline separately and run the full installed profiles, delayed JDBC and eight-hour soak on the same frozen ZIP.

### Soak checkpoint

**PARTIAL.** The owner stopped the 28,800-second LARGE headless continuous-ingest run after approximately 4,255 seconds of JVM uptime (1 h 11 min). The harness used 100,000 incoming observations, 100,000 metadata objects and 20 modeled editor contexts. The live bundle contents matched the frozen ZIP. After warmup, explicit full-GC samples ranged from 60 to 62 MiB of JVM heap. Across 18,683 recorded GC pauses, P50/P95/P99/max were 3.932/4.846/8.671/351.750 ms. The live JFR and GC ledger were saved. The existing harness emits prediction counts, useful coverage, allocation rate, queue peaks and final index, graph and cache sizes only at normal completion. Those final counters and retained-heap conclusions are unavailable for this interrupted run.

## 016C · Release Gate

Ran the existing gate from the clean frozen candidate checkout with its exact ZIP and candidate-bound evidence.

```text
SQL Ghost Text 2.0.0

STATUS: NOT READY
Exit code: 1
```

The gate evaluated 293 requirements, with 54 PASS, 238 BLOCKED and 1 FAIL. Of the 220 catalog contracts, 48 passed, 171 were blocked and CT-138 failed. These counts use candidate-bound gate evidence. Package H's separate audit remains historical reference. Full blocker details are in `rc/gate/release-status.json` and `rc/gate/requirements-coverage.json`. The owner approved ending development and preparing the candidate for controlled preview testing.

### Evidence and preview handoff

The local evidence directory is `build/qa-evidence/package-i`. Use `rc/candidate.zip` and `rc/artifacts.sha256` for frozen preview testing, and `PREVIEW-RELEASE-NOTES.md` for scope. The directory holds the JMH JSON, JFR, retained-set report, JUnit, mutation and JDBC results, GC ledger, interrupted soak recording, gate input and raw gate output. Candidate and evidence checksums are recorded in `SHA256SUMS`.

### Local delivery

Installed the exact internal candidate in the user's **DBeaver Extensions.app** on macOS ARM64. The previous P2 profile listed both the preview feature and the standalone preview bundle. The first install hit a singleton conflict and restored the backed-up application. The retry removed both previous roots in one P2 operation and installed the frozen ZIP. Equinox reported bundle `dev.sqlghost.dbeaver_2.0.0` **ACTIVE** in a disposable workspace in that same application. The JAR resolved by the running configuration matched SHA-256 `24bad0340ac935f2acb7f86ebf58e69479fa41d4009de922871188496bfd6d8c` after startup.

The user's `workspace6` compared byte-for-byte with its backup. The rollback copy of the previous application and workspace is in `build/qa-rollbacks/package-i`. The original working bundle was `2.0.0.preview`, SHA-256 `3d2dab579822a27531297ec1fe5e46cb0d73c4dabc73071ef8de63ce5e92d35c`. Local activation used the installed DBeaver 26.2.5.2 with its bundled Java 25. The release matrix still requires DBeaver CE 26.2.4 and Java 21.

Manual checks for preview testers on a disposable workspace

- Open the popup on a qualified PostgreSQL or SQLite column. Check the full name, SQL alias and column details. Accept with Enter and verify the surrounding SQL.
- Accept several Ghost Text tokens with Right Arrow, then use Tab and Undo. Confirm that Esc dismisses the preview and Ctrl+Right still navigates.
- Try `SELECT get_json_s` on the StarRocks fixture with empty history and inspect both function overloads.
- Train an alias twice on a test connection, switch datasource, then return. Confirm that the learned alias stays with the original connection.

The verified evidence index contains 340 files. Index SHA-256 `52d081563ae754752c761f28ddacd679f0e13385c13dd6b5450de51eba837896`.
