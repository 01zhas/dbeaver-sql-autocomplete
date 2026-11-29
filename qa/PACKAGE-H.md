# Package H — final defects and release readiness

Baseline `6971bd46f23f0c13d4f8094cd077f71e8025aa53`.

## 015B · Alias work in progress

The original worktree patch is archived at `build/qa-evidence/package-h/alias-wip.patch` with SHA-256 `1931a2331249e66205c59c7808e7f58a8b45b0f319a957ed05ade068640e6ba0`. It matches the Package G backup.

The `GhostTextAddIn` hunk compares a quoted catalog case-insensitively. Quoted catalogs can differ by case, so this relaxes scope validation without a reproduced defect. The `HistoryIndex` hunks collect separate alias weights and add an unused `preferredAlias()` method. The runtime still uses `SqlHistory.learnedAliases()`. The extra map would accumulate alias entries independently of history eviction. Both hunks stay outside the tested candidate.

## 015A and 015C · Installed SWT

| Task | Commit | Verified change |
|---|---|---|
| 015A | `ed398dbb39409e18d90cf19fbe31fa584f876790` | Show the JDBC-qualified column name and alias from the selected SQL binding. Keep the alias outside the shared metadata key and make long descriptions horizontally scrollable. |
| 015B | `ce67d8c887c8de0f651926d890388e39e874dab3` | Archive alias work in progress outside the candidate. |
| 015C | `72cb0466cac7cf61c564acf7be08a5cb9ca9f119` | Restore Enter insertion after GTK closes the popup. Verify active editor, revision, connection and caret context before editing. |
| 015D | This report's commit | Update measured coverage and audit the release blockers. The installed code matches 015C. |

Tested preview ZIP SHA-256 `3cd2fee417172674254efd5fbf9c30f46f4b8d99d7becd4b750d9250e2e34477`. Linux ARM64 ran DBeaver CE 26.2.4 with Java 21 and GTK/Xvfb. P2 checked the exact installed bytes. One separate attempt to replace the 015A ZIP in its existing same-version profile reused stale P2 bytes and failed the exact-byte check. Final execution used fresh installations.

- PostgreSQL showed `postgres.public.h_left.id` with alias `l`, type, NOT NULL, default 7, PK, FK target and the full description. Verified the tail text by scrolling and by searching. `h_right.id` used alias `r`, a different type and no invented description. Renaming `l` to `y` over warm metadata updated the card. Cold JDBC inspection exposed the loading state and then filled the card. Verified name, type and description filtering, empty results and Up/Down navigation. Enter inserted only the selected column in the middle of the SQL and preserved the entire surrounding document. UF-13 passed on this fixture. FR-04 retains the remaining automatic-popup and schema-switch checks.
- The same Enter oracle failed on the 015A ZIP. JDI found the popup callback's editor context absent after the shell closed and before widget focus returned. The final ZIP accepted the same selected column with the original context validation. The card and navigation evidence is in `card-final.log`. The cold-card breakpoint evidence was collected on 015A. The column inspector and card callback match the final source.
- StarRocks 3.5.8, Connector/J 1.1.2. With history revision 0, `SELECT get_json_s` offered `tring(` and Tab produced the complete expected document. The actual popup displayed two native overloads, `JSON,VARCHAR` and `VARCHAR,VARCHAR`. It tracked argument 1 and argument 2 after a nested call containing a quoted comma. JDBC reported the MySQL-protocol version `8.0.33`. The signature correctly showed PARTIAL metadata. Typed argument ranking against this native source remains open.
- The same query and table name across StarRocks → PostgreSQL → StarRocks showed only the expected datasource's column in the actual popup choices. StarRocks's function was absent in both PostgreSQL Ghost Text and popup. Linux UI covered these three databases. MySQL SWT, Linux x86_64 and Windows 11 remain open. macOS Accessibility automation was unavailable in this session. Package G's macOS P2 result applies to its prior ZIP.
- CT-138 remains FAIL. The clean DBeaver toolbar GC root established in Package G still applies. This package changed presentation and popup acceptance. [Upstream reproduction and MAT evidence](CT-138-UPSTREAM.md)

### Installed UI latency

100,002-byte document with 5,000 short independent statements and a positive active statement. SQLite catalog held 200 tables of 30 columns each. Twenty warmups per path.

| Path | P50, ms | P95, ms | P99, ms | N | P95 limit |
|---|---:|---:|---:|---:|---:|
| Key event → useful Ghost Text preview | 18.804 | 40.032 | 63.152 | 1,000 | 100 ms |
| Warm column popup → loaded SWT controls | 15.931 | 71.842 | 166.196 | 1,000 | 200 ms |

JDI observed SWT state and a positive warm popup column control. Final compositor paint timing remains open. A breakpoint held the metadata worker for 3,103 ms before JDBC. Typing and saving the long document took 97 ms and the editor closed while the worker was held. An in-flight JDBC and network recovery case remains open.

## 015D · Independent quality and audit

[All 220 contracts](PACKAGE-H-CONTRACT-AUDIT.md) lists 55 PASS, 45 PARTIAL, 119 BLOCKED and 1 FAIL. The [traceability matrix](requirements-traceability.json) records the scope of final ZIP tests. The release manifest is unchanged.

Assign an independent reviewer and keep the corpus outside the checkout. Collect at least 1,000 typing positions and group variants by SQL template family. The evaluator uses chronological family splits of 70/15/15 and rejects overlapping timestamps. The reviewer records allowed continuations from an independent semantic oracle and replays only earlier history at counts 0, 1, 2, 3, 5 and 10. Compare the pinned 1.6.3 JAR, pinned preview ZIP and frozen candidate ZIP using the same case IDs and observations. Preserve private corpus checksum, capture traces, artifact hashes and the candidate SHA. Review per-context floors, paired 95% cluster bootstrap intervals and provenance before attesting holdout evidence. [Evaluator inputs and commands](README.md#independent-replay)

The public replay scored 1,200 synthetic cases across 200 template families. The table uses the open test portion at two executions except cold-start recall, which uses zero. Savings use the offline Tab model.

| Metric | 1.6.3 | Published preview | Package H |
|---|---:|---:|---:|
| Precision | 100% | 100% | 100% |
| Coverage | 80% | 40% | 100% |
| Useful coverage | 80% | 40% | 100% |
| Top-1 accuracy | 80% | 40% | 100% |
| MRR | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Next-token accuracy | NOT MEASURED | NOT MEASURED | NOT MEASURED |
| Keystroke savings | 85.99% | 13.45% | 93.00% |
| Invalid suggestion rate | 0% | 0% | 0% |
| Learned alias recall | 100% | 0% | 100% |
| Historical replay coverage | 100% | 50% | 100% |
| Cold-start function recall | 0% | 0% | 100% |

Independent holdout remains BLOCKED. Public replay does not establish improvement on the sealed corpus.

### Regression

- `standard` and `acceptance` passed against the exact ZIP. Each reported 129 JUnit/jqwik PASS, 0 FAIL and 1 SKIP. Legacy checks and 28 Python tests passed. The headless OSGi-only learning test was skipped. Package G verified this preference in the installed SQLite runtime.
- `integration --containers` passed, including the existing SQLite, PostgreSQL, MySQL and StarRocks JDBC scenarios.
- `mutation` detected 30 critical mutations, 0 survived, 0 blocked. MUT-13 and MUT-16 failed their production oracles on newly compiled and installed mutant ZIPs. The same oracles passed on the final control ZIP.
- `public-quality` passed on the public corpus. Six evaluator unit tests and 20 gate unit tests passed in targeted audit reruns.

### Owner and infrastructure blockers

| Blocker | Required action |
|---|---|
| Windows 11 / Linux x86_64 / macOS SWT | Provide Windows 11 and Linux x86_64 DBeaver stands and a macOS session with GUI automation access. Run the remaining datasource matrix and Windows legacy P2-profile migration. |
| Migration 1.1.0 | Supply the original bundle/ZIP and provenance or a reproducible original tagged source with provenance. Test history and preferences migration from it. |
| GitHub Actions | Restore billing/account access and rerun the PR jobs. GitHub returned a billing-lock annotation and allocated no runner. [PR regression job](https://github.com/01zhas/dbeaver-sql-autocomplete/actions/runs/46285093243/job/141415800822) |
| CT-138 | Review the upstream report, coordinate the DBeaver/Eclipse fix and verify closed editors become collectible. |
| Independent holdout | Assign an independent reviewer with a sealed 1,000+ case corpus and oracle. Keep it unavailable to development. |
| Five-user acceptance | Recruit five independent participants and capture scenario results against the frozen candidate. |
| Retained heap | Verify full continuously fed installed profiles using JFR and MAT. Package G SMALL/MEDIUM measurements belong to its artifact. |
| Release soak | Freeze the final RC and run the required eight hours on a dedicated stand. |

### Installed LARGE retained heap

Matched Linux ARM64 workspaces used a SQLite catalog with 100,000 tables and opened 20 SQL editors each. The installed workspace had 100,000 incoming journal rows at startup. MAT computed a retained-set union over selected plug-in roots so shared objects counted once. Separate clean and installed dominator trees and JFR recordings are available.

| Checkpoint | Open | After tab closure |
|---|---:|---:|
| Clean JVM post-GC heap, KiB | 64,944 | 56,069 |
| Installed JVM post-GC heap, KiB | 86,929 | 78,103 |
| MAT retained union, bytes | 19,651,192 | 19,672,056 |
| In-memory journal entries / exact and template records | 10,000 / 20,000 | 10,000 / 20,000 |
| Completion cache entries / pending metadata loads | 0 / 2 | 2 / 0 |
| Graph nodes / edges | 0 / 0 | 96 / 0 |
| Plug-in threads | 5 | 4 |
| SQLEditor instances, clean / installed | 20 / 20 | 20 / 20 |

The installed retained union was 18.74 → 18.76 MiB against a 256 MiB LARGE budget. The installed GC P50/P95/P99/max were 10.512/151.211/401.091/401.091 ms (49 events). The matching clean values were 5.877/245.692/320.194/320.194 ms (24 events). These include diagnostic full collections. The sampled metadata workers were blocked in SQLite on the open checkpoint and idle after closure. The prediction worker exited. CT-138 still reproduced in the retained editor counts.

**LARGE PARTIAL.** Startup journal loading exercised the incoming-data bound. One bound editor exercised the live SQLite catalog and the rest held open SQL documents. Continuous ingest across 20 bound editors and peak queue depth remain unverified. SMALL/MEDIUM remain PARTIAL using Package G's measurements as historical evidence.

### JMH on the same host

Apple M3 Pro ARM64, Java 21.0.7, JMH 1.37. Both artifacts used the same workloads and JVM options, `-Xms256m -Xmx1024m`. Fresh forks had two one-second warmups. SWT processes were stopped and the separate keyboard test fixture was paused for measurement, then resumed. The long-document sample window was extended to 45 seconds on both builds after the first Package G run returned 956 samples. Each final series exceeds 1,000 samples. Cold metadata and oversized active statements measure safe refusal.

The baseline is Package G at `6971bd46f23f0c13d4f8094cd077f71e8025aa53`, ZIP SHA-256 `3f4418e8d591427705a8da30fb237f35e6de05c4c7a99f3717aca744299bcffa`. Values are G → H with absolute and relative deltas in parentheses. Relative change is omitted where the baseline is zero.

| Workload | Cache | P50 ms | P95 ms | P99 ms | Mean ms | ops/s | B/op | Samples | Useful % |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Autocomplete (1k) | warm | 0.28467 → 0.12122 (-0.1635, -57.4%) | 0.4352 → 0.18428 (-0.2509, -57.7%) | 0.48998 → 0.41318 (-0.0768, -15.7%) | 0.31097 → 0.14675 (-0.1642, -52.8%) | 2778.8 → 8860.6 (+6082, +218.9%) | 1.2491e+05 → 1.2304e+05 (-1875, -1.5%) | 16049 → 34062 (+1.801e+04, +112.2%) | 100 → 99.994 (-0.005872, -0.0%) |
| Metadata (100k) | warm | 0.29594 → 0.0576 (-0.2383, -80.5%) | 0.4137 → 0.10662 (-0.3071, -74.2%) | 0.49971 → 0.14259 (-0.3571, -71.5%) | 0.30833 → 0.066853 (-0.2415, -78.3%) | 3313.3 → 14772 (+1.146e+04, +345.9%) | 1.2482e+05 → 1.2309e+05 (-1727, -1.4%) | 19426 → 89560 (+7.013e+04, +361.0%) | 100 → 100 (+0, +0.0%) |
| Exact replay | warm | 0.12147 → 0.032832 (-0.08864, -73.0%) | 0.17818 → 0.064256 (-0.1139, -63.9%) | 0.23066 → 0.11455 (-0.1161, -50.3%) | 0.12438 → 0.039208 (-0.08517, -68.5%) | 52636 → 33559 (-1.908e+04, -36.2%) | 52863 → 52139 (-724.7, -1.4%) | 48173 → 78409 (+3.024e+04, +62.8%) | 100 → 100 (+0, +0.0%) |
| L2 templates | warm | 0.24064 → 0.06592 (-0.1747, -72.6%) | 0.33536 → 0.13517 (-0.2002, -59.7%) | 0.39066 → 0.17562 (-0.215, -55.0%) | 0.25948 → 0.082176 (-0.1773, -68.3%) | 4248.6 → 14536 (+1.029e+04, +242.1%) | 79358 → 80108 (+750.1, +0.9%) | 23086 → 72993 (+4.991e+04, +216.2%) | 100 → 99.999 (-0.00137, -0.0%) |
| Functions | warm | 0.023872 → 0.00616 (-0.01771, -74.2%) | 0.047104 → 0.009328 (-0.03778, -80.2%) | 0.053888 → 0.010912 (-0.04298, -79.8%) | 0.028031 → 0.0070213 (-0.02101, -75.0%) | 2.0879e+05 → 1.577e+05 (-5.11e+04, -24.5%) | 19060 → 19064 (+3.871, +0.0%) | 1.0741e+05 → 1.097e+05 (+2289, +2.1%) | 100 → 100 (+0, +0.0%) |
| Cold metadata | cold / refusal | 0.028768 → 0.008208 (-0.02056, -71.5%) | 0.036672 → 0.011664 (-0.02501, -68.2%) | 0.051968 → 0.012368 (-0.0396, -76.2%) | 0.031064 → 0.008665 (-0.0224, -72.1%) | 1.5931e+05 → 89657 (-6.965e+04, -43.7%) | 10920 → 10936 (+16.63, +0.2%) | 96542 → 1.7348e+05 (+7.694e+04, +79.7%) | 0 → 0 (+0) |
| Document 100 KB | warm | 5.4067 → 4.137 (-1.27, -23.5%) | 8.6671 → 7.2581 (-1.409, -16.3%) | 9.257 → 9.8506 (+0.5936, +6.4%) | 5.7421 → 4.6008 (-1.141, -19.9%) | 57.821 → 183.26 (+125.4, +216.9%) | 2.2418e+05 → 2.242e+05 (+13.73, +0.0%) | 7831 → 9776 (+1945, +24.8%) | 100 → 99.908 (-0.09206, -0.1%) |
| Active statement 100 KB | cold / refusal | 8.3e-05 → 4.1e-05 (-4.2e-05, -50.6%) | 8.4e-05 → 4.2e-05 (-4.2e-05, -50.0%) | 0.000125 → 4.2e-05 (-8.3e-05, -66.4%) | 7.4623e-05 → 2.1451e-05 (-5.317e-05, -71.3%) | 2.692e+08 → 2.5618e+08 (-1.303e+07, -4.8%) | 0.00031755 → 5.6903e-05 (-0.0002607, -82.1%) | 3.7253e+05 → 6.8595e+05 (+3.134e+05, +84.1%) | 0 → 0 (+0) |
| Active statement 1 MB | cold / refusal | 8.3e-05 → 4.1e-05 (-4.2e-05, -50.6%) | 8.4e-05 → 4.2e-05 (-4.2e-05, -50.0%) | 0.000166 → 4.2e-05 (-0.000124, -74.7%) | 8.6894e-05 → 2.2308e-05 (-6.459e-05, -74.3%) | 1.964e+08 → 2.4503e+08 (+4.864e+07, +24.8%) | 0.00036056 → 7.7309e-05 (-0.0002833, -78.6%) | 3.6765e+05 → 6.6851e+05 (+3.009e+05, +81.8%) | 0 → 0 (+0) |

All nine headless measurements met the 10/30/50 ms percentile limits. The warm 100 KB workload returned 9,767 useful responses out of 9,776 versus 7,831 of 7,831, a 0.092 percentage-point decrease. Its P99 rose 6.4%. Exact replay and function-completion throughput measured 36.2% and 24.5% below the corresponding baseline runs. Other metrics moved in both directions. The measurements do not isolate a production cause. The timed normalized replay initially returned a shorter `Title` continuation and the benchmark's `Title =` assertion aborted that run. The isolated rerun passed with the existing assertion and deadlines. Both results are preserved.

### Evidence

The tested bundle JAR SHA-256 is `54203ad7a6f6ddf43122f5b3dbec22ef9fe6e447e89cb90609b8d860450d0a30`. Exact ZIP, JMH JSON and logs, public replay, JDBC and mutation reports, SWT screenshots and latency samples, JFR, MAT and the upstream lifecycle comparison are indexed at `build/qa-evidence/package-h/SHA256SUMS`. The Package H mutation report's worktree flag includes concurrent QA document edits. The runner matched all production classes against the pinned control ZIP and matched the SWT mutant ZIP classes to their compiled mutants.

All 367 files verified against the evidence index. Its SHA-256 is `55bf6cba4a38f19789c1c1d586787bdc99c63b26107c55e515ac42d335b6c0bf`.

**NOT READY.** Independent holdout, installed platform coverage, migration, user acceptance, full retained-heap validation and release soak are open. CT-138 remains FAIL. This audit used a preview-version test artifact.
