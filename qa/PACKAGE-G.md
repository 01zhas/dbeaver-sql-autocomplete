# Package G — installed DBeaver validation

Baseline `dcc8c38bb714b8ccdfec5cb82ad1d50900667051`. Production source frozen. Installed P2 ZIP SHA-256 `3f4418e8d591427705a8da30fb237f35e6de05c4c7a99f3717aca744299bcffa`, bundle `2.0.0.preview`. Alias WIP excluded. Local raw evidence under `build/qa-evidence/package-g`.

## 014A · Lifecycle

Commit `12f51df`. On Linux ARM64/Xvfb with DBeaver CE 26.2.4 and Temurin 21.0.13, both fresh workspaces completed 100 open/edit/save/close cycles. Post-GC SQLEditor counts after 1, 10 and 100 were 1, 10 and 100 in both installations. MAT confirmed the toolbar-renderer root in the clean run. At 100 closes the installed add-ins retained 1,096 bytes each in MAT samples. The JDI audit checked all 100 add-ins for document/viewer and widget paths, popup, pending prediction, per-editor metadata callback and preference listener. No prediction worker remained. The no-datasource cycle saw no completion-cache entry or pending cache load in its checkpoints. Database cache and delayed callback checks are reported separately below. **CT-138 FAIL.** [Unpublished upstream report](CT-138-UPSTREAM.md)

## 014B · Installed editor acceptance

Linux ARM64/Xvfb, DBeaver CE 26.2.4, Java 21.0.13, SQLite sample database. The working copy used the frozen ZIP above.

| Check | Result |
|---|---|
| Tab, Undo, Redo | `SEL → SELECT → SEL → SELECT` with Tab, Ctrl+Z and Ctrl+Shift+Z. Compared saved document after each action. |
| Right Arrow, Esc | Preview ` * FROM ` on `SELECT`. Right Arrow inserted only ` *`. Esc cleared visible `ECT` from `SEL` and preserved the document. |
| Learning off/on (LEARN-007) | Successful SELECT returned AC/DC with OSGi workspace `recordHistory=false`. In-memory history revision remained 0. Enabled control advanced revision 0 → 4 after two executions and persisted both exact observations. The headless OSGi-only JUnit test stays skipped. |
| Learned alias, exact and L2 | Two successful SQLite executions learned `ghost_g`. On qualified trained SQL, both `ghost_g.Ar` and renamed `x.Ar` suggested `tistId =`. |
| Metadata delay | JDI suspended the actual metadata loader thread for 3,101 ms. Typed and saved `SELECT * FROM zqMore` in 162 ms, then Esc and editor close completed while the worker was suspended. This injects delay before JDBC. |
| FR-04 / UF-13 | SQLite card shows `ArtistId`, INTEGER, NOT NULL and PK. Full column identity and SQL alias `x` are missing. FAIL for the checked presentation, with remaining fixture cases open. Owner decision on presentation remains open. |
| StarRocks cold function and argument popup | BLOCKED in SWT. JDBC and headless provider coverage recorded separately. |

| UI path | P50/P95/P99, ms | N |
|---|---:|---:|
| Key event → Ghost Text preview state | 5.324 / 11.223 / 18.218 | 1,000 |
| Ctrl+Alt+G → popup controls initialized, loading false | 13.446 / 39.802 / 80.945 | 1,000 |

Twenty warmups per sample series. JDI polls live SWT state, with short SQL and the sample schema. The release PERF-01 fixture requires 100 KB and 200 tables of 30 columns. Final paint and the full warm-cache workload remain open. Earlier popup runs stopped on reset failures and are retained separately.

User flows exercised in part: UF-01, UF-06–08, UF-10, UF-13, UF-18, UF-23, UF-24, UF-28, UF-29. UF-02 depends on the migration source and UF-03 on Windows. UF-04/05, UF-09, UF-11/12, UF-14–17, UF-19–22, UF-25–27 and UF-30 require further scenarios. Full platform coverage is open.

## 014C · Compatibility and migration

| Installed host | PostgreSQL | MySQL | SQLite | StarRocks |
|---|---|---|---|---|
| Linux ARM64 CE 26.2.4 / Java 21 | BLOCKED SWT | BLOCKED SWT | PARTIAL, real editor, p2 and two restarts | BLOCKED SWT |
| Linux x86_64 CE 26.2.4 | BLOCKED | BLOCKED | BLOCKED | BLOCKED |
| macOS ARM64 CE 26.2.4 / Java 21 | BLOCKED SWT | BLOCKED SWT | BLOCKED SWT | BLOCKED SWT |
| Windows 11 CE 26.2.4 | BLOCKED | BLOCKED | BLOCKED | BLOCKED |

- **Linux ARM64:** p2 install/uninstall/reinstall checked exact ZIP bytes. Two isolated runtime restarts reported one ACTIVE bundle each. Journal and preferences kept their original checksums. Learned alias `ghost_g` reappeared in the running editor after restart.
- **macOS ARM64:** clean 26.2.4 copy passed p2 install/uninstall/reinstall with exact ZIP bytes. A copied, previously installed same-version profile failed the byte-for-byte check and is kept as a separate failure. macOS editor acceptance remains open. Official DMG SHA-256 `a1a10b2655d149f42a96874c7e769cec170fc92632d04dc793baa39825c0e8d3`. [DBeaver archive](https://dbeaver.io/files/26.2.4/)
- **26.2.5 regression:** Linux ARM64 Java 21 installed exact ZIP, reported ACTIVE and accepted `SEL → SELECT` with Tab in SWT. Runtime tarball SHA-256 `75b2fc11732ccb1a6cf8666e749567774df0b922f9c08b5a28313160280c715a`. [DBeaver archive](https://dbeaver.io/files/26.2.5/)
- **JDBC integration:** `./test.sh integration --containers` passed with the full database scope. This coverage is separate from the SWT platform matrix.
- **Migration 1.1.0 BLOCKED.** GitHub Releases, tags, available Actions artifacts and bundle version history supplied no original archive or source mapped to it. Upgrade from 1.1.0 and Windows old-p2-profile checks remain open.
- **GitHub Actions BLOCKED.** PR regression runs report that the account is locked due to billing and jobs never started. Local checks produced separate evidence. [QA check](https://github.com/01zhas/dbeaver-sql-autocomplete/actions/runs/46233399195/job/141254000655)

## 014D · Installed plugin memory

Matched clean/installed workspaces, each with the same number of SQLite tables and editor tabs. Candidate loaded synthetic journal entries into the running OSGi bundle. MAT used one retained-set union across live add-in, journal, history index, feedback, metadata cache, graph, inspector and picker roots, followed by a dominator tree for each dump. This counts shared objects once. JVM heap rows are context for the clean comparison.

| Checkpoint | SMALL open → closed | MEDIUM open → closed |
|---|---:|---:|
| SQLite tables / open tabs at first dump | 1,000 / 1 | 10,000 / 5 |
| Journal entries / index records | 1,000 / 2,000 | 10,000 / 20,000 |
| Cache entries / pending metadata loads | 3 / 0 | 3 / 0 |
| Graph table nodes / weighted edges | 96 / 0 | 96 / 0 |
| Clean JVM post-GC KiB | 56,301 → 53,364 | 55,451 → 54,187 |
| Installed JVM post-GC KiB | 61,397 → 58,689 | 78,454 → 76,672 |
| MAT installed plug-in retained union bytes | 2,016,088 → 2,016,904 | 19,659,000 → 19,661,000 |
| Installed GC P50/P95/P99 ms (N) | 100.489 / 186.461 / 186.461 (5) | 5.575 / 79.842 / 167.294 (35) |
| Clean GC P50/P95/P99 ms (N) | 116.255 / 181.114 / 181.114 (4) | 78.078 / 186.354 / 186.354 (5) |

JFR includes diagnostic full GCs and heap dumps. After tab closure both installed workspaces had four shared plug-in threads and no prediction worker. Retained shells persist through the CT-138 host root. No pending metadata load was visible at the checkpoints. Queue peaks under interactive contention remain unmeasured. **SMALL and MEDIUM PARTIAL**. One live SQLite connection warmed a bounded prefix cache. MEDIUM opened five tabs but used one bound connection; 5,000 journal entries belonged to a modeled second connection. The retained union measures selected installed roots. Full-profile release budgets remain open. **LARGE BLOCKED** until the installed 100,000-object/20-editor workload can be reproduced.

### Additional SWT checks

Switching the editor to no datasource dismissed the learned preview. Switching back and confirming the real **Clear SQL Ghost Text History** command removed the SQLite observations from both persistent stores. Independent isolation of two live datasources is open.

## Final regression and performance

Measured source revision `26538747d8c03fb21630a0926419ccc65b15ab11`. Tasks 014A–D landed as `12f51df`, `ffd6a22`, `8889dc9`, and `2653874`. Production source and the release manifest match the Package F baseline. The original alias changes in `GhostTextAddIn.java` and `HistoryIndex.java` remain unvalidated local WIP.

- `standard` and `acceptance` passed with 129 JUnit/jqwik PASS, 0 FAIL, 1 SKIP each. Python had 28 PASS. Legacy checks passed.
- `mutation` passed 30/30. The runner recompiled and matched the frozen control and mutant ZIP bytes. MUT-13/16 use the installed SWT outcomes from Package F for those exact artifacts.
- Public replay passed on the open synthetic corpus. Candidate open-test at two executions gave precision and useful coverage 100%, 0 divergent suggestions and 93.00% keystroke savings. Sealed holdout stays BLOCKED.
- Full-scope container integration passed for SQLite, PostgreSQL, MySQL and StarRocks JDBC paths.

JMH 1.37, Apple M3 Pro arm64, Java 21.0.7, 1 fork, 2 warmups, `-Xms256m -Xmx1024m`. Package G SWT stands were stopped and the pre-existing keyboard test container was paused during JMH, then resumed. The table compares the archived Package F candidate with this run. Performance differences describe the runs. Production code is identical at the measured prediction entry points.

| Workload | Cache / outcome | P50/P95/P99/mean ms F → G | Δ P99 ms (%) | ops/s F → G | B/op F → G | Samples F → G | Useful % F → G |
|---|---|---:|---:|---:|---:|---:|---:|
| Autocomplete (1k) | warm | 0.06278/0.1375/0.3113/0.07893 → 0.04365/0.0496/0.05619/0.04529 | -0.2551 (-81.9%) | 15,479 → 23,140 (+49.5%) | 122,994 → 122,818 (-0.1%) | 63,283 → 55,788 | 100.0000 → 100.0000 |
| Metadata (100k) | warm | 0.06189/0.08486/0.1792/0.06841 → 0.04243/0.04794/0.0537/0.04429 | -0.1255 (-70.0%) | 15,155 → 22,566 (+48.9%) | 122,726 → 122,786 (+0.0%) | 87,701 → 68,598 | 100.0000 → 100.0000 |
| Exact replay | warm | 0.02694/0.03098/0.0592/0.02911 → 0.01878/0.02198/0.03021/0.02019 | -0.02899 (-49.0%) | 36,644 → 51,681 (+41.0%) | 52,155 → 52,433 (+0.5%) | 104,956 → 148,899 | 100.0000 → 100.0000 |
| L2 templates | warm | 0.06835/0.07821/0.1475/0.07225 → 0.04813/0.05453/0.0608/0.04989 | -0.08666 (-58.8%) | 13,308 → 20,132 (+51.3%) | 79,798 → 78,978 (-1.0%) | 82,961 → 60,810 | 100.0000 → 100.0000 |
| Functions | warm | 0.006456/0.007952/0.01424/0.007828 → 0.004496/0.005328/0.00604/0.004763 | -0.0082 (-57.6%) | 148,221 → 210,737 (+42.2%) | 19,024 → 19,056 (+0.2%) | 107,809 → 160,646 | 100.0000 → 100.0000 |
| Cold metadata | cold/safe | 0.008528/0.01042/0.01754/0.009352 → 0.00604/0.006664/0.007912/0.006235 | -0.009628 (-54.9%) | 115,425 → 161,644 (+40.0%) | 10,897 → 10,896 (-0.0%) | 162,987 → 121,174 | 0.0000 → 0.0000 |
| Документ 100 КБ | warm | 4.555/5.997/9.274/4.839 → 3.125/3.31/3.49/3.159 | -5.784 (-62.4%) | 193 → 319 (+65.3%) | 224,662 → 224,440 (-0.1%) | 3,097 → 4,749 | 99.9031 → 99.9789 |
| Statement 100 КБ | cold/safe | 4.1e-05/4.2e-05/0.000125/4.43e-05 → 0/4.2e-05/4.2e-05/1.858e-05 | -8.3e-05 (-66.4%) | 224,209,649 → 324,723,742 (+44.8%) | 0 → 0 (-70.5%) | 580,379 → 483,001 | 0.0000 → 0.0000 |
| Statement 1 МБ | cold/safe | 4.1e-05/4.2e-05/4.2e-05/2.536e-05 → 0/4.2e-05/4.2e-05/1.643e-05 | +0 (+0.0%) | 221,720,982 → 330,316,565 (+49.0%) | 0 → 0 (-39.7%) | 657,654 → 474,394 | 0.0000 → 0.0000 |

All workloads met 10/30/50 ms headless budgets with more than 1,000 samples each. The warm 100 KB document produced 4,748 useful responses out of 4,749. Package F's separate low-load document repeat measured P99 3.475 ms and 4,765/4,765 useful responses. Cold metadata and long active statements measure safe refusal. Autocomplete coverage for long active statements remains open.

## Release blockers

**48 PASS, 46 PARTIAL, 125 BLOCKED, 1 FAIL out of the 220 contract catalog.** CT-138 still fails in the clean and installed runtime. FR-04/UF-13 lack the required full column identity and alias on the SQLite card. Windows 11, Linux x86_64, macOS SWT, remaining datasource UI, original 1.1.0 artifact, full PERF and installed heap profiles, sealed holdout, five-user acceptance and release soak remain open. No 8-hour soak or stable publication was performed.

The local evidence index is `build/qa-evidence/package-g/SHA256SUMS`. It covers the exact tested P2 ZIP, JUnit/mutations, JMH, SWT observations, dumps, JFR and MAT archives.
