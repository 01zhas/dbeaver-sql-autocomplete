# 4.0 requirement reconciliation (Epic #152, roadmap Phase 0)

Task: reconcile all 293 rows of `qa/requirements-traceability.json` against the current head of
`feat/4.0-recommendation-engine`, plus the open and closed-not-planned issues and the earlier one-time waivers.
The machine-readable result is in `qa/requirements-traceability.json`: every row keeps its historical
`coverageEvidence` and gains `historicalStatus` and a `reconciliation` object (`sha`, `status`, `evidenceLevel`,
`evidence`, `acceptanceOwner`, `roadmapPhase`, `productAcceptance`). `qa/release-gate.py` reads only
`requirementId`, `required`, `testIds` and the catalog hashes; the 20 release-gate unit tests still pass.

Rules applied: a closed issue, a published beta or a passing unit test is not product acceptance. Nothing was
promoted without a named check that ran on the pinned SHA. Unverified stays unverified. The historical status is
shown next to the current one. No sealed holdout was read or created.

## 1. Pin

| Item | Value |
|---|---|
| Reconciled head | `origin/feat/4.0-recommendation-engine`. Product source `ea497bad14083a600b326c559525ae817894db3d`; the branch head moved to `3827091` (release evidence file only) while this ran, so the source is unchanged. Branch `docs/4.0-reconciliation` is cut from `ea497ba`; HEAD of this branch: ea497bad14083a600b326c559525ae817894db3d (before the final docs commit) |
| Published | `v4.0.0-beta.5` (pre-release, tag `ec20487`, 2026-12-09T04:04Z; `ea497ba` differs from it only by two documentation commits), `v4.0.0-beta.4` (`6ff6783`), stable `v3.3.0` (`8d0fe23`, Latest). Nothing merged to `main` for 4.0. PR #171 open |
| Artifact tested installed | `sql-ghost-text-4.0.0.v202612090745-beta5-p2.zip`, built here from `ea497ba` with `./build.sh` and `packaging/package.py`, sha256 `ee113fffa6e33b06d3b90d122697c9fe2764bb183d025d5cbab66a23ac224d7b`. It is not byte-identical to the published portable ZIP (`e0d64c90...`); the product tree is the same |
| Stock host | DBeaver CE 26.2.4, Linux aarch64 (tarball), inside the `sqlghost-isolated:1` image with Xvfb; Java 21 (container JDK) |
| Mac host | Darwin 25.6 arm64, Homebrew `openjdk@21`, DBeaver.app plugins read-only as build input. Shared with other agents running Docker at the same time: **no timing here is performance evidence** |
| Databases | PostgreSQL 16 (`postgres:16-alpine`, fixture `qa/acceptance/postgres-fixture.sql`, 16.16 for the partition-key check), StarRocks `allin1-ubuntu:3.3-latest` (shared `sqlghost-iso-starrocks`, workload `qa/acceptance/workload-starrocks.sql`, read-only for the installed runs), MySQL 8.4, SQLite JDBC 3.49.1.0; drivers PostgreSQL 42.7.14 and MySQL Connector/J 9.1.0 |
| Workload and seed | fixed synthetic fixtures in the repository; VA-WL is 3 rounds x 24 opportunities; no randomness beyond the harness |
| Containers created | only `sqlghost-iso-recon*` (instances, PostgreSQL, MySQL) and the harness-named `sqlghost-iso-reconrole`/`sqlghost-iso-reconfl*`/`sqlghost-iso-wlrecon`; all removed. The shared `sqlghost-iso-starrocks` was not stopped |
| Not touched | owner's DBeaver and desktop, sealed holdout, `src/`, other agents' files |
| Raw logs | session scratchpad only (not committed); the numbers below are copied from them |


## 2. Result of the reconciliation (293 rows)

Status vocabulary (kept strict; nothing is promoted without a named executed check on the pinned SHA):

- `PASS`: an executed installed probe or real-JDBC test on this SHA covers the contract as written. Only `PASS` at level `installed` is counted as product acceptance (`productAcceptance: true`); even those are single-run, Linux aarch64 only, no independent review.
- `PASS_HEADLESS`: the named automated test passed on this SHA, but it is a unit/headless check and is **not product acceptance**.
- `PARTIAL`: some executed evidence, the contract is wider than it.
- `UNVERIFIED`: no executed check on this SHA (historical evidence, if any, is quoted and was not re-run). Not a failure, not a pass.
- `FAIL`: a recorded failure or no possible pass today (ALGO-2.0, SOURCE-160).

| Group | PASS | PASS_HEADLESS | PARTIAL | UNVERIFIED | FAIL | Total |
|---|---|---|---|---|---|---|
| CT | 11 | 15 | 30 | 104 | 0 | 160 |
| AUTO | 0 | 10 | 6 | 4 | 0 | 20 |
| DBK | 2 | 7 | 14 | 2 | 0 | 25 |
| KEY | 3 | 7 | 4 | 1 | 0 | 15 |
| FR | 0 | 1 | 7 | 6 | 0 | 14 |
| PE | 0 | 11 | 9 | 0 | 0 | 20 |
| PERF | 0 | 0 | 1 | 4 | 0 | 5 |
| UF | 0 | 0 | 10 | 20 | 0 | 30 |
| UX | 0 | 0 | 1 | 1 | 0 | 2 |
| ALGO | 0 | 0 | 0 | 0 | 1 | 1 |
| SOURCE | 0 | 0 | 0 | 0 | 1 | 1 |
| **All** | **16** | **51** | **82** | **142** | **2** | **293** |

Evidence level: installed 40, real JDBC 16, unit-headless 93, none 144. Rows counted as product acceptance: 9 of 293. Historical statuses (unchanged in `coverageEvidence` and `historicalStatus`): BLOCKED 119, NONE 67, PASS 56, PARTIAL 50, FAIL 1.

Movements against the historical status (historical -> now): BLOCKED -> UNVERIFIED: 86; PASS -> PASS_HEADLESS: 38; NONE -> UNVERIFIED: 29; PARTIAL -> PARTIAL: 26; NONE -> PARTIAL: 24; BLOCKED -> PARTIAL: 23; PARTIAL -> UNVERIFIED: 18; NONE -> PASS_HEADLESS: 12; PASS -> PARTIAL: 9; BLOCKED -> PASS: 9; PASS -> UNVERIFIED: 8; PARTIAL -> PASS: 6; NONE -> FAIL: 2; PASS -> PASS: 1; BLOCKED -> PASS_HEADLESS: 1; FAIL -> UNVERIFIED: 1.

Notes on the movements:

- 8 historical `PASS` rows became `UNVERIFIED` and 9 `PARTIAL` (plus 18 historical `PARTIAL` rows became `UNVERIFIED`): their evidence was an installed run on the 2.0.0 preview build or on 3.x packages (`qa/PACKAGE-E/F/G/H.md`, `SwtLifecycleProbe`, `PredictionMemoryProbe`), which this task did not re-run. Those records are not wrong, they are stale for 4.0. Re-running them needs the matching probes against the current artifact (Phase 5).
- 9 historical `BLOCKED` rows became `PASS` (FK contracts, DBK-005, KEY-013, CT-069) because a real-JDBC test or an installed probe that now exists executed them. 86 `BLOCKED` rows stay `UNVERIFIED`: the manual scenarios of `qa/contracts-160.md` and `qa/contracts-automation-database-knowledge.md` have no run behind them.
- `learn007` (history recording off) is skipped in STANDARD and has no installed counterpart: #187. Historical rows never counted it as passed.
- Two historical records contradict each other and are kept as a finding, not resolved: the JSON marks FR-04/UF-13 `PASS` (SwtLifecycleProbe popupDetails on SQLite/PostgreSQL, 2.0 preview) while `qa/PACKAGE-G.md` records a FAIL for the SQLite card (full column identity and alias missing; owner presentation decision open). Both rows are `PARTIAL` here.
- SOURCE-160 stays blocked by the release gate rule (all 160 CT rows must pass); here 26 of 160 CT rows are `PASS`/`PASS_HEADLESS` and 30 `PARTIAL`.

## 3. What was executed (all on the pinned SHA, in disposable resources)

| # | Check | Command / harness | Result on `ea497ba` | Level |
|---|---|---|---|---|
| 1 | STANDARD | `qa/isolated/standard.sh HEAD` (container, Xvfb, no network) | exit 0. 493 JUnit tests passed, 0 failed, 1 skipped (`learn007`, see #187); golden 380 scenarios, mandatory recall 218/219 (WIN-004 false abstention, known gap, #22), required abstentions 82/82, 0 incorrect offers of 255, deterministic 380/380; jqwik 18 properties; editor tier (`LightweightEditorTest`) passed. "Metadata index identity on PostgreSQL/StarRocks" printed BLOCKED (no URL given in this tier) | unit-headless |
| 2 | FAST, whole list | all `tests/dev/sqlghost/*Test.java` compiled against the built JAR and run one by one | 72 of 75 classes exit 0 without servers; `MySqlTest`, `StarRocksTest`, `PostgresSchemaDiscoveryTest` need a server and passed in run 3 | unit-headless |
| 3 | Real JDBC | own PostgreSQL 16 and MySQL 8.4 containers, shared StarRocks 3.3 | `ColumnInspectorTest`, `JoinTest`, `VirtualKeysTest`, `TempRelationsTest`, `TemporalExpressionsTest`, `PostgresSchemaDiscoveryTest`, `PartitionKeyJdbcChecks` on PostgreSQL 16: pass. `DatabaseCapabilitiesJdbcTest` (PostgreSQL, MySQL, StarRocks), `MySqlTest`, `StarRocksTest`: pass. SQLite runs inside the tests. Oracle and SQL Server: not available | real JDBC |
| 4 | Installed acceptance, PostgreSQL | `isolated.sh probe ... IsolatedAcceptanceProbe VA-xx` on a fresh instance with the beta.5 ZIP | VA-01, 02, 03, 04, 05, 139, 140, 143, 176, 142, 142H, 142D: PASS. VA-120: PASS in 3 of 3 fresh runs (one earlier FAIL was my ordering error: it needs `sg_rows` from VA-139 first). **VA-152C: FAIL in 4 of 10 runs** (#186). VA-182 (PostgreSQL dialect offers): 24/24. VA-183 (forbidden words): 12/13, `filter` after `lower(status)` is still offered (known, #183) | installed |
| 5 | Provider exclusivity | `probe provider ghost`, `choose native`, `probe provider native`, `override`, `choose ghost`, `sqlite` | ghost 6/6 and native 6/6 (automatic after a dot, Ctrl+Space, Ctrl+Alt+G, typing, toggle comment and Undo, no native session while Ghost active); connection override, provider switch and bundled SQLite pass. Two earlier failures were harness preconditions (probe run in the instance VA-142D had emptied, and `provider native` before `choose native`) | installed |
| 6 | Role isolation | `qa/acceptance/role-isolation.sh` (copy with unique container names) | 10 of 10: login vs `SET ROLE`, `RESET ROLE`, `SET LOCAL ROLE` in a transaction, `set_config('role', ...)`, rollback; separate metadata connection | installed |
| 7 | Flicker and recomputation | `qa/isolated/flicker.sh` (StarRocks behind the metadata proxy) | 84 checks, 0 RED (cases rapid, type-then-backspace, quoted-column, long-name, internal-fragment, multiline-ghost, select-consume, slow-jdbc-warm, disconnected-warm, late metadata does not overwrite a newer revision) | installed |
| 8 | Stateful workload | `VA-WL`, 3 rounds, StarRocks | 69 of 72 useful, 68 with ghost or list rank <= 10; median 5 ms, max 364 ms, ghost shown 47 (shared host, one run, no percentiles). Reference from `qa/4.0/BASELINE.md`: 3.3.0 39/72; not re-run | installed |
| 9 | Learning after execution | `VA-158`, StarRocks | PASS (0, 1, 2, 5 executions; replay of WHERE, column and GROUP BY in one console); restart arm not run | installed |
| 10 | Reinstall and restart | `isolated.sh reinstall` (P2 director uninstall and install of the same ZIP), then `restart` | VA-04 PASS after each; exactly one `dev.sqlghost.dbeaver` bundle asserted by the harness | installed |

Not run on this SHA (needed for the rows marked `UNVERIFIED`): installed Windows/macOS, Oracle, SQL Server; mutation
(`qa/mutation.py`, MUT-13/16/42/27/48/49 blocked or unproven: #21, #132, #149); soak and memory (`PredictionMemoryProbe`,
MAT); latency percentiles and the matched native/3.3.0/beta comparison; upgrade from 1.1.0, 3.3.0 and betas (beta.5
evidence records upgrade from beta.4 and 3.3.0, with #185 failing once); preferences, welcome, per-connection clear and
sample UI probes; the 10,000-line document; slow (300 ms, 1 s, 3 s) and unavailable databases; the sealed holdout
(auditor only); independent Codex review of PR #171 (#128).


## 4. Requirement-to-evidence matrix

Columns: id; historical status; current status; level (I installed, J real JDBC, U unit-headless, - none); roadmap phase; evidence. Acceptance owner is `claude (isolated installed + headless); codex (independent review of PR #171)` for every row unless the cell says otherwise: `ALGO-2.0` and PERF-01/02 add the auditor (sealed holdout, matched benchmark), UF-03/UF-26/PERF-05/UX-DESIGN add the owner (macOS/Windows desktop, themes, DPI, monitors). The JSON holds the exact `acceptanceOwner`, `roadmapPhase`, `evidenceLevel` and the full evidence per row.

Legend: [STD] = STANDARD isolated on ea497ba (493 JUnit pass, 0 fail, 1 skipped); [IPG] = installed probe, isolated DBeaver 26.2.4 Linux/Xvfb, beta.5 ZIP sha256 ee113fff.., PostgreSQL 16; [ISR] = the same with StarRocks 3.3; [WL] = VA-WL 69/72 on StarRocks (one run); dev/X = tests/dev/sqlghost/X; "vs" = against a real server.

| Id | Hist | Now | Lvl | Phase | Evidence |
|---|---|---|---|---|---|
| ALGO-2.0 | NONE | FAIL | - | 5 | no evidence; gate 10 (analytical-v1) G=0.135 vs G>=0.25 was accepted as a limitation on 2026-12-07 but the Epic roadmap Phase 0 says G>=0.25 remains: owner decision needed; 5x miss reduction not shown (holdouts 1.4x and 1.3x); sealed holdout not run |
| AUTO-001 | PASS | PASS_HEADLESS | U | 2 | JUnit twoExecutionsAutomaticallyReplayAliasDeclaration pass in [STD] |
| AUTO-002 | PASS | PASS_HEADLESS | U | 2 | JUnit twoExecutionsAutomaticallyReplayAliasDeclaration pass in [STD] |
| AUTO-003 | BLOCKED | PARTIAL | U | 2 | JUnit learn009_restartRestoresExactHistoryAndNormalizedTemplates, compatibleRowsSurviveCorruptRowsAndProcessRestart pass; installed restart learning only via VA-158/VA-WL restart arm (not run on this SHA) |
| AUTO-004 | PASS | PASS_HEADLESS | U | 2 | JUnit exactReplayHonorsConnectionAndMetadataInventory pass in [STD] |
| AUTO-005 | PASS | PASS_HEADLESS | U | 2 | JUnit exactReplayDoesNotRedeclareAnOccupiedAlias pass in [STD] |
| AUTO-006 | PASS | PARTIAL | I | 2 | probe VA-158 PASS on StarRocks ([ISR]): after 2 and 5 executions the WHERE predicate and column replay as ghost without the literal; JUnit replayReturnsWhereAndColumnWithoutCopyingLiteral; one run, one engine |
| AUTO-007 | PASS | PARTIAL | I | 2 | probe VA-158 PASS on StarRocks: table, alias, WHERE, column and GROUP BY replayed in one console after executions; JUnit replayMovesAcrossProviderTargets; one run, one engine |
| AUTO-008 | PASS | PASS_HEADLESS | U | 2 | JUnit replayReturnsWhereAndColumnWithoutCopyingLiteral pass in [STD] |
| AUTO-009 | BLOCKED | UNVERIFIED | - | 2 | history with different letter case: JUnit exactReplayPreservesIdentifierSpellingAcrossKeywordCase exists but is not mapped to this requirement historically; #155 open (keyword/function case rewritten by replay) |
| AUTO-010 | BLOCKED | PARTIAL | U | 2 | JUnit learn002_repeatedIndependentExecutionIncreasesFrequency and LearningMatrixTest pass; installed 10-round replay not run on this SHA |
| AUTO-011 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| AUTO-012 | PASS | PASS_HEADLESS | U | 2 | JUnit replayReturnsWhereAndColumnWithoutCopyingLiteral pass in [STD] |
| AUTO-013 | PASS | PASS_HEADLESS | U | 2 | JUnit exactReplayHonorsConnectionAndMetadataInventory pass in [STD] |
| AUTO-014 | PASS | PASS_HEADLESS | U | 2 | JUnit exactReplayHonorsConnectionAndMetadataInventory pass in [STD] |
| AUTO-015 | PASS | PASS_HEADLESS | U | 2 | JUnit replayMovesAcrossProviderTargets pass in [STD] |
| AUTO-016 | PASS | PASS_HEADLESS | U | 2 | JUnit twoExecutionsAutomaticallyReplayAliasDeclaration pass in [STD] |
| AUTO-017 | BLOCKED | PARTIAL | I | 2 | [WL]: statements executed in the console are replayed in later rounds without restart; VA-158 results below |
| AUTO-018 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| AUTO-019 | BLOCKED | PARTIAL | U | 2 | JUnit learn010_clearRemovesOnlySelectedConnection pass; installed clearing not run on this SHA |
| AUTO-020 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-001 | PASS | PASS | I | 5 | [WL]: step r1.select (SEL -> ghost ECT, no history); plus JUnit openingKeepsTypedCaseAndStagesSelect |
| CT-002 | PASS | PASS_HEADLESS | U | 5 | JUnit openingKeepsTypedCaseAndStagesSelect pass in [STD] |
| CT-003 | PASS | PASS_HEADLESS | U | 5 | JUnit openingKeepsTypedCaseAndStagesSelect pass in [STD] |
| CT-004 | PASS | PASS_HEADLESS | U | 5 | JUnit openingKeepsTypedCaseAndStagesSelect pass in [STD] |
| CT-005 | BLOCKED | PARTIAL | I | 5 | [WL]: steps r1.schema, r1.tables-of-schema, r1.table-prefix (rank 61), r1.fragment; one engine, one workload; JOIN position not covered |
| CT-006 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-007 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-008 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-009 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-010 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-011 | BLOCKED | PARTIAL | I | 5 | [WL]: r1.function get_json_string, r1.curdate; StarRocks only; plus real-JDBC DatabaseCapabilitiesJdbcTest |
| CT-012 | BLOCKED | UNVERIFIED | - | 5 | no executed test of window-function candidates in an installed or JDBC run on this SHA (PostgresDialectTest checks window functions stay behind OVER headless; VA-182 row_number rank 1 on PostgreSQL covers only the name) |
| CT-013 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-014 | PASS | UNVERIFIED | - | 2 | JUnit result not PASS on head: {'quotedPrefixKeepsCaseAndUtf16Offsets': 'MISSING'} |
| CT-015 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-016 | BLOCKED | PARTIAL | I | 2 | [WL]: r1.alias-columns (one alias, rank 1); also probe VA-120 s. columns; no multi-alias case |
| CT-017 | BLOCKED | PARTIAL | J | 2 | dev/JoinTest pass vs SQLite and PostgreSQL 16 (two aliases per pair, chain of three); no installed multi-alias list check |
| CT-018 | PASS | PARTIAL | I | 2 | probe VA-04 PASS ([IPG]): schema.table. lists full_name, and no column of another schema; the historical SwtLifecycleProbe evidence (h_left.id/h_right.id) was not re-run |
| CT-019 | BLOCKED | PARTIAL | I | 2 | probe VA-04 PASS ([IPG]): table name is not an alias once an alias is declared (list empty); plus JUnit hiddenOrUnknownQualifiersOfferNothing |
| CT-020 | PASS | UNVERIFIED | - | 2 | JUnit result not PASS on head: {'generatedScopesDoNotInheritSiblingOrPriorStatementAliases': 'MISSING'} |
| CT-021 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-022 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-023 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-024 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-025 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-026 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-027 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-028 | PASS | UNVERIFIED | - | 2 | historical evidence only (tests/ui/SwtLifecycleProbe.java popupDetails and acceptColumn for PostgreSQL h_left.id and h_right.id); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-029 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-030 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-031 | PASS | UNVERIFIED | - | 2 | JUnit result not PASS on head: {'commentsAndUtf16BeforeCaretDoNotChangeTheBinding': 'MISSING'} |
| CT-032 | PASS | UNVERIFIED | - | 2 | JUnit result not PASS on head: {'commentsAndUtf16BeforeCaretDoNotChangeTheBinding': 'MISSING'} |
| CT-033 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-034 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-035 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-036 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-037 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-038 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-039 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-040 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-041 | PARTIAL | PARTIAL | U | 2 | JUnit confirmedHistoryImprovesCompletionAndStaysInItsConnection, ScopeIsolationTest, PrincipalIsolationTest pass; installed role probe passes (login vs SET ROLE, PostgreSQL); datasource-to-datasource installed case not run on this SHA |
| CT-042 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-043 | BLOCKED | PARTIAL | I | 2 | [WL]: rounds 2-3 replay the repeated statements as ghost (r2.from-keyword ghost spans the statement); StarRocks only |
| CT-044 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-045 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-046 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-047 | PARTIAL | PARTIAL | U | 2 | JUnit learnedReplayDoesNotDuplicateExistingTokenOrRecoverLiteral pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| CT-048 | PASS | PASS_HEADLESS | U | 2 | JUnit confirmedHistoryImprovesCompletionAndStaysInItsConnection pass in [STD] |
| CT-049 | BLOCKED | UNVERIFIED | - | 2 | no executed test or probe maps to this requirement on this SHA |
| CT-050 | PARTIAL | PARTIAL | U | 2 | JUnit confirmedHistoryImprovesCompletionAndStaysInItsConnection pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| CT-051 | BLOCKED | UNVERIFIED | - | 4 | no executed test or probe maps to this requirement on this SHA |
| CT-052 | BLOCKED | UNVERIFIED | - | 4 | no executed test or probe maps to this requirement on this SHA |
| CT-053 | PASS | PASS_HEADLESS | U | 4 | JUnit ambiguousOrUnavailableObjectsAreNotInvented pass in [STD] |
| CT-054 | PASS | PASS_HEADLESS | U | 4 | JUnit ambiguousOrUnavailableObjectsAreNotInvented pass in [STD] |
| CT-055 | BLOCKED | UNVERIFIED | - | 4 | no executed test or probe maps to this requirement on this SHA |
| CT-056 | BLOCKED | UNVERIFIED | - | 4 | no executed test or probe maps to this requirement on this SHA |
| CT-057 | BLOCKED | UNVERIFIED | - | 4 | no executed test or probe maps to this requirement on this SHA |
| CT-058 | PASS | PASS_HEADLESS | U | 4 | JUnit confirmedHistoryImprovesCompletionAndStaysInItsConnection pass in [STD] |
| CT-059 | BLOCKED | UNVERIFIED | - | 4 | no executed test or probe maps to this requirement on this SHA |
| CT-060 | PASS | PASS_HEADLESS | U | 4 | JUnit ambiguousOrUnavailableObjectsAreNotInvented pass in [STD] |
| CT-061 | BLOCKED | UNVERIFIED | - | 4 | no executed test or probe maps to this requirement on this SHA |
| CT-062 | PARTIAL | UNVERIFIED | - | 4 | historical evidence only (tests/ui/SwtLifecycleProbe.java measureMetadataDelay types, saves and closes during a 3.1 s metadata worker suspension); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-063 | BLOCKED | UNVERIFIED | - | 4 | no executed test or probe maps to this requirement on this SHA |
| CT-064 | PASS | UNVERIFIED | - | 4 | historical evidence only (tests/ui/SwtLifecycleProbe.java popupColumns across StarRocks → PostgreSQL → StarRocks with same table, disjoint columns); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-065 | BLOCKED | UNVERIFIED | - | 4 | no executed test or probe maps to this requirement on this SHA |
| CT-066 | BLOCKED | PARTIAL | I | 4 | probe VA-176 PASS ([IPG]): created table offered after DDL in the editor; TempRelationsTest on PostgreSQL 16 (temporary tables); external DDL from another session not covered here |
| CT-067 | BLOCKED | PARTIAL | I | 4 | probe VA-176 PASS ([IPG]): dropped table no longer offered; external DROP from another session not covered |
| CT-068 | BLOCKED | PARTIAL | I | 4 | probe VA-176 PASS ([IPG]): renamed column replaced and changed type shown after ALTER in the editor; #176 (type labels stale after DDL) remains open for other paths |
| CT-069 | BLOCKED | PASS | I | 4 | FlickerProbe check "late metadata does not overwrite a newer revision" GREEN, run reconfl: 84 checks, 0 RED ([ISR], via metadata proxy) |
| CT-070 | BLOCKED | UNVERIFIED | - | 4 | no executed test or probe maps to this requirement on this SHA |
| CT-071 | BLOCKED | PASS | J | 1 | dev/JoinTest pass vs SQLite and PostgreSQL 16; probe VA-01 PASS ([IPG]) (declared FK and DBeaver virtual FK predicates, key and index notes) |
| CT-072 | BLOCKED | PASS | I | 1 | probe VA-01 PASS ([IPG]): predicate o.customer_id = c.customer_id uses the written aliases; JoinTest composes aliases |
| CT-073 | BLOCKED | UNVERIFIED | - | 1 | reverse-direction FK not identifiable as a separate JoinTest assertion; not claimed |
| CT-074 | BLOCKED | PASS | J | 1 | dev/JoinTest pass vs SQLite and PostgreSQL 16: composite foreign key offered as one predicate; truncation refused |
| CT-075 | BLOCKED | PASS | J | 1 | dev/JoinTest pass vs SQLite and PostgreSQL 16: self JOIN uses both aliases; ambiguous self join abstains |
| CT-076 | BLOCKED | UNVERIFIED | - | 1 | incompatible column types: no executed assertion identified on this SHA; not claimed |
| CT-077 | BLOCKED | PASS | J | 1 | dev/JoinTest pass vs SQLite and PostgreSQL 16: name similarity alone abstains (heuristic rows only with type evidence) |
| CT-078 | BLOCKED | PARTIAL | J | 1 | dev/JoinTest pass vs SQLite and PostgreSQL 16: right side after a typed left column; no installed check |
| CT-079 | BLOCKED | PARTIAL | J | 1 | dev/JoinTest pass vs SQLite and PostgreSQL 16: completed condition does not suggest another equality; no installed check |
| CT-080 | BLOCKED | PASS | J | 1 | dev/JoinTest pass vs SQLite and PostgreSQL 16: two role keys to one parent stay separate alternatives and abstain inline |
| CT-081 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-082 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-083 | PARTIAL | PARTIAL | U | 1 | JUnit learnedReplayDoesNotDuplicateExistingTokenOrRecoverLiteral pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| CT-084 | BLOCKED | PARTIAL | I | 1 | FlickerProbe cases rapid, long-name, internal-fragment, quoted-column: no blank frame, zero redundant full provider generations; StarRocks only; correctness of each offer is checked by VA-WL, not by this probe |
| CT-085 | BLOCKED | PARTIAL | I | 1 | FlickerProbe case type-then-backspace: no blank frame, zero redundant full provider generations; StarRocks only |
| CT-086 | PARTIAL | PARTIAL | I | 1 | probe VA-04 PASS ([IPG]) and VA-120 (Tab accepts the full ghost text, PostgreSQL); the SEL -> SELECT case is WL r1.select (ghost shown, acceptance not keyed there) |
| CT-087 | PARTIAL | PASS | I | 1 | probe VA-120 PASS ([IPG]) (fresh instance): Right inserts the next token(s) of the ghost; JUnit rightArrowAcceptsOneSqlToken |
| CT-088 | BLOCKED | UNVERIFIED | - | 1 | Ctrl+Right native behavior: no executed check on this SHA |
| CT-089 | PARTIAL | PASS | I | 1 | probe VA-120 PASS ([IPG]): Escape closes the list and keeps the document (VA-152C, a different check, fails 4 of 10 runs: #186) |
| CT-090 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-091 | PARTIAL | PARTIAL | U | 1 | JUnit obsoleteSnapshotsAndDismissedSuggestionsCannotBeAccepted pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| CT-092 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-093 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-094 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-095 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-096 | PASS | PASS_HEADLESS | U | 5 | JUnit boundarySizedDocumentsProduceOnlyAnInScopeResultOrASafeRefusal pass in [STD] |
| CT-097 | PARTIAL | UNVERIFIED | - | 5 | JUnit result not PASS on head: {'malformedInputsFailSafely': 'MISSING'} |
| CT-098 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-099 | BLOCKED | PARTIAL | I | 5 | [WL] (one growing console, 72 steps) and FlickerProbe rapid typing; 10,000-line installed run is the historical VA 17 vs 39 of 48 (#164 open) |
| CT-100 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-101 | PASS | PASS_HEADLESS | U | 1 | JUnit openingKeepsTypedCaseAndStagesSelect pass in [STD] |
| CT-102 | PASS | PASS_HEADLESS | U | 1 | JUnit openingKeepsTypedCaseAndStagesSelect pass in [STD] |
| CT-103 | PASS | PASS_HEADLESS | U | 1 | JUnit openingKeepsTypedCaseAndStagesSelect pass in [STD] |
| CT-104 | BLOCKED | UNVERIFIED | - | 1 | mixed-case keywords and identifiers: only VA-139 single case; #139 is open (mixed casing in dropdown); not claimed |
| CT-105 | BLOCKED | PARTIAL | I | 1 | probe VA-139 PASS ([IPG]): upper-case prefix of a lower-case column yields one upper-case token; no mixed-case-style matrix |
| CT-106 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-107 | PARTIAL | UNVERIFIED | - | 1 | JUnit result not PASS on head: {'quotedPrefixKeepsCaseAndUtf16Offsets': 'MISSING'} |
| CT-108 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-109 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-110 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-111 | BLOCKED | PASS_HEADLESS | U | 1 | JUnit unicodeOffsetsDoNotSplitSurrogatePairs and quotedPrefixKeepsCaseAndUtf16Offsets pass in STANDARD on ea497ba; no installed check |
| CT-112 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-113 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-114 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-115 | PASS | UNVERIFIED | - | 1 | JUnit result not PASS on head: {'openingKeepsTypedCaseAndStagesSelect': 'PASS', 'validBindingIsIndependentOfDefaultLocale': 'MISSING'} |
| CT-116 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-117 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-118 | PASS | PASS_HEADLESS | U | 5 | JUnit boundarySizedDocumentsProduceOnlyAnInScopeResultOrASafeRefusal pass in [STD] |
| CT-119 | PARTIAL | UNVERIFIED | - | 5 | historical evidence only (tests/ui/SwtLifecycleProbe.java measureLatency delivers a useful suffix after 5,000 semicolon-terminated statements); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-120 | PARTIAL | UNVERIFIED | - | 5 | JUnit result not PASS on head: {'longJoinInAndNestedExpressionRemainSafe': 'MISSING'} |
| CT-121 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-122 | PARTIAL | UNVERIFIED | - | 5 | JUnit result not PASS on head: {'longJoinInAndNestedExpressionRemainSafe': 'MISSING'} |
| CT-123 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-124 | PARTIAL | UNVERIFIED | - | 5 | JUnit result not PASS on head: {'longJoinInAndNestedExpressionRemainSafe': 'MISSING'} |
| CT-125 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-126 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-127 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-128 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-129 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-130 | BLOCKED | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| CT-131 | PARTIAL | UNVERIFIED | - | 5 | historical evidence only (qa/PACKAGE-G.md Installed DBeaver acceptance and MAT evidence; tests/memory/PredictionMemoryProbe.java main); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-132 | PARTIAL | UNVERIFIED | - | 5 | historical evidence only (qa/PACKAGE-G.md Installed DBeaver acceptance and MAT evidence; qa/PACKAGE-H.md Installed LARGE before/after snapshots; tests/memory/PredictionMemoryProbe.java main); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-133 | PARTIAL | UNVERIFIED | - | 5 | historical evidence only (tests/memory/PredictionMemoryProbe.java main); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-134 | PARTIAL | UNVERIFIED | - | 5 | historical evidence only (tests/memory/PredictionMemoryProbe.java main); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-135 | PARTIAL | PARTIAL | U | 5 | JUnit graphReleasesOldCatalogsDuringDatasourceChurn pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| CT-136 | PARTIAL | UNVERIFIED | - | 5 | historical evidence only (qa/PACKAGE-F.md SQLite disconnect and reconnect diagnostics; qa/PACKAGE-H.md Installed LARGE before/after snapshots; dev/CompletionCacheTest.java main); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-137 | PARTIAL | PARTIAL | U | 5 | JUnit collectorBoundsTheQueueAndPreservesEveryAdmittedExecution pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| CT-138 | FAIL | UNVERIFIED | - | 5 | historical FAIL (closed editors retained via ToolBarManagerRenderer). Reproduces in stock DBeaver without the plug-in (#24, owner accepted as upstream limitation 2026-12-07); not re-measured on this SHA |
| CT-139 | PARTIAL | UNVERIFIED | - | 5 | historical evidence only (qa/PACKAGE-E.md Switch to None, disconnect SQLite, inspect live histogram; qa/PACKAGE-F.md SQLite disconnect, reconnect and bundle stop with open SQL editor); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-140 | PARTIAL | PARTIAL | U | 5 | JUnit learn010_clearRemovesOnlySelectedConnection pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| CT-141 | PARTIAL | PARTIAL | U | 5 | JUnit evictedObservationIsRemovedFromTheIndex pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| CT-142 | PARTIAL | PARTIAL | U | 5 | JUnit evictedObservationIsRemovedFromTheIndex pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| CT-143 | PARTIAL | UNVERIFIED | - | 5 | historical evidence only (tests/ui/SwtLifecycleProbe.java closeEditor); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-144 | PARTIAL | PARTIAL | U | 5 | JUnit compatibleRowsSurviveCorruptRowsAndProcessRestart pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| CT-145 | PARTIAL | UNVERIFIED | - | 5 | historical evidence only (qa/PACKAGE-G.md Installed DBeaver acceptance and MAT evidence; qa/PACKAGE-H.md Installed LARGE before/after snapshots; tests/memory/PredictionMemoryProbe.java main); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-146 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-147 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-148 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-149 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-150 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-151 | PARTIAL | PASS | I | 1 | probe VA-04 PASS ([IPG]): Tab acceptance then one Undo restores the typed text; VA-120 repeats this for both surfaces |
| CT-152 | PARTIAL | UNVERIFIED | - | 1 | historical evidence only (qa/PACKAGE-G.md Installed DBeaver acceptance and MAT evidence); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| CT-153 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-154 | BLOCKED | PARTIAL | I | 1 | FlickerProbe cases rapid and type-then-backspace GREEN; StarRocks only; PostgreSQL not covered |
| CT-155 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-156 | BLOCKED | UNVERIFIED | - | 1 | reconnect after network failure: only FlickerProbe disconnected-warm case (GREEN) is related; reconnect itself not executed on this SHA (#157 follow-up in Phase 1) |
| CT-157 | BLOCKED | UNVERIFIED | - | 1 | no executed test or probe maps to this requirement on this SHA |
| CT-158 | PASS | PASS_HEADLESS | U | 5 | JUnit compatibleRowsSurviveCorruptRowsAndProcessRestart, truncatedUtf8AtEndDoesNotPreventRecoveryOfValidRows pass in [STD] |
| CT-159 | BLOCKED | UNVERIFIED | - | 5 | history migration after update: not re-run on this SHA (beta.4 release evidence reports upgrade from beta.3 and 3.3.0 passing on 6ff6783) |
| CT-160 | BLOCKED | PARTIAL | I | 5 | isolated.sh reinstall (P2 director uninstall then install of the same beta.5 ZIP, restart) then probe VA-04 PASS; then DBeaver restart and VA-04 PASS ([IPG]); unload/disable/re-enable of the bundle itself and the crash/uninstall restoration of native auto-activation (#92) not run |
| DBK-001 | PASS | PARTIAL | U | 3 | JUnit starRocksFunctionWithoutHistory pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-002 | PASS | PARTIAL | U | 3 | JUnit starRocksFunctionWithoutHistory pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-003 | PASS | PARTIAL | U | 3 | JUnit structuredPackOverloads pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-004 | PARTIAL | PARTIAL | U | 3 | JUnit structuredPackOverloads pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-005 | BLOCKED | PASS | J | 3 | dev/DatabaseCapabilitiesJdbcTest pass vs PostgreSQL 16: structured defaults, optional argument marked (user function with defaults) |
| DBK-006 | PARTIAL | PASS | J | 3 | dev/DatabaseCapabilitiesJdbcTest pass vs PostgreSQL 16: variadic marker on the first argument |
| DBK-007 | PARTIAL | PARTIAL | U | 3 | JUnit filtersFunctionKindsInPopupAndAutomaticSuggestions pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-008 | PARTIAL | PARTIAL | U | 3 | JUnit filtersFunctionKindsInPopupAndAutomaticSuggestions pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-009 | PARTIAL | PARTIAL | U | 3 | JUnit filtersFunctionKindsInPopupAndAutomaticSuggestions pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-010 | BLOCKED | PARTIAL | J | 3 | dev/DatabaseCapabilitiesJdbcTest pass vs PostgreSQL 16: user-defined PostgreSQL functions with two overloads listed; MySQL/StarRocks user functions not covered |
| DBK-011 | PASS | PASS_HEADLESS | U | 3 | JUnit separatesStarRocksAndMySql pass in [STD] |
| DBK-012 | PASS | PASS_HEADLESS | U | 3 | JUnit separatesStarRocksAndMySql pass in [STD] |
| DBK-013 | PASS | PASS_HEADLESS | U | 3 | JUnit capabilityCacheIdentityIncludesDatabaseScope pass in [STD] |
| DBK-014 | PASS | PASS_HEADLESS | U | 3 | JUnit capabilityCacheIdentityIncludesDatabaseScope pass in [STD] |
| DBK-015 | PASS | PASS_HEADLESS | U | 3 | JUnit completesUppercaseFunction pass in [STD] |
| DBK-016 | PARTIAL | PARTIAL | U | 3 | JUnit matchesOnlyConfirmedArgumentTypes pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-017 | PARTIAL | PARTIAL | U | 3 | JUnit matchesOnlyConfirmedArgumentTypes pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-018 | PARTIAL | PARTIAL | U | 3 | JUnit matchesOnlyConfirmedArgumentTypes pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-019 | PASS | PARTIAL | U | 3 | JUnit detectsArgumentWithExistingSqlTokens pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-020 | PASS | PARTIAL | U | 3 | JUnit detectsArgumentWithExistingSqlTokens pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| DBK-021 | PASS | PASS_HEADLESS | U | 3 | JUnit preservesExistingFunctionCallRightSide pass in [STD] |
| DBK-022 | PASS | PASS_HEADLESS | U | 3 | JUnit functionProviderRespectsExpressionContext pass in [STD] |
| DBK-023 | BLOCKED | UNVERIFIED | - | 3 | system catalog unavailable: no executed test identified on this SHA |
| DBK-024 | PASS | UNVERIFIED | - | 3 | historical evidence only (tests/ui/SwtLifecycleProbe.java popupColumns after datasource switches and no get_json_string in PostgreSQL); not re-run on this SHA: installed/probe evidence was recorded on the 2.0/3.x builds |
| DBK-025 | PARTIAL | PARTIAL | U | 3 | JUnit completesVerifiedSyntax pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| FR-01 | NONE | PARTIAL | I | 1/5 | VA-176/VA-05 show the explicit list answering and completing with metadata on PostgreSQL; filter and selection kept across background enrichment (#175/#177/#178) not shown on this SHA; UF-10 3 s case historical only |
| FR-02 | NONE | PARTIAL | U | 1/5 | CompletionCacheTest (merge identical requests, per-connection keys, eviction ends waiting) passes; installed card refresh not run |
| FR-03 | NONE | UNVERIFIED | - | 1/5 | diagnostics instruction page and P2 install: P2 install executed (isolated director install, restart OK) but the diagnostics instruction was not opened |
| FR-04 | PARTIAL | PARTIAL | J | 1/5 | dev/ColumnInspectorTest pass vs PostgreSQL 16 and SQLite (names, types, description, PK, FK targets, index notes); installed: VA-140 row labels with types (partitioned table, PostgreSQL), VA-176 type after ALTER; PACKAGE-G.md recorded a FAIL on card identity/alias presentation (SQLite) that has no later run |
| FR-05 | NONE | PARTIAL | J | 1/5 | dev/ColumnInspectorTest pass vs PostgreSQL 16 and SQLite (examples limited, case classes, NULL-only, cancellation); installed Shift+Tab sample UI not run on this SHA |
| FR-06 | NONE | PARTIAL | J | 1/5 | dev/JoinTest pass vs SQLite and PostgreSQL 16 (composite, several FK with constraint names, chain of three, self JOIN); probe VA-01 PASS ([IPG]) (single FK and virtual FK) |
| FR-07 | NONE | PARTIAL | J | 1/5 | dev/JoinTest pass vs SQLite and PostgreSQL 16 (name/type heuristic rows, same-name id alone abstains); no installed check of the evidence label |
| FR-08 | NONE | PARTIAL | I | 1/5 | installed VA-182 (PostgreSQL 24/24 dialect offers), VA-WL (StarRocks); StarRocksDialectTest, PostgresDialectTest, SyntaxDialectTest pass; SQLite/MySQL/generic and SQL Server installed not run |
| FR-09 | NONE | PASS_HEADLESS | U | 1/5 | JUnit likeTemplateKeepsRightTextAndPlacesCaretBetweenWildcards pass; installed: VA-WL r1.like offers LIKE (cursor placement not asserted installed) |
| FR-10 | NONE | UNVERIFIED | - | 1/5 | upgrade from 1.1.0: not run (the 1.1.0 artifact was not re-downloaded; downloads need owner permission) |
| FR-11 | NONE | UNVERIFIED | - | 1/5 | Preferences page layout: no executed check on this SHA (installed prefs probe exists only for the metadata-index opt-in page, not run here) |
| FR-12 | NONE | UNVERIFIED | - | 1/5 | limit validation, Cancel, Restore Defaults: no executed check on this SHA |
| FR-13 | NONE | UNVERIFIED | - | 1/5 | first-run welcome: no executed check on this SHA |
| FR-14 | NONE | UNVERIFIED | - | 1/5 | upgrade keeps settings and welcome by request: no executed check on this SHA |
| KEY-001 | PARTIAL | PASS | I | 1 | probe VA-120 PASS ([IPG]) and probe VA-04 PASS ([IPG]): Tab accepts the whole visible text; JUnit tabAcceptsAllOfTheVisiblePreview |
| KEY-002 | PARTIAL | PASS | I | 1 | probe VA-120 PASS ([IPG]): Right accepts the next token; JUnit rightArrowAcceptsOneSqlToken |
| KEY-003 | PASS | PASS_HEADLESS | U | 1 | JUnit partiallyTypedIdentifierKeepsItsPrefix pass in [STD] |
| KEY-004 | PARTIAL | PARTIAL | U | 1 | JUnit repeatedRightArrowLeavesTheRestOfThePreview pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| KEY-005 | PASS | PASS_HEADLESS | U | 1 | JUnit clauseKeywordsAndUnderscoresFollowSqlBoundaries pass in [STD] |
| KEY-006 | PASS | PASS_HEADLESS | U | 1 | JUnit clauseKeywordsAndUnderscoresFollowSqlBoundaries pass in [STD] |
| KEY-007 | PASS | PASS_HEADLESS | U | 1 | JUnit quotedIdentifiersIncludeSpacesAndEscapes pass in [STD] |
| KEY-008 | PASS | PASS_HEADLESS | U | 1 | JUnit multiCharacterOperatorsAreAtomic pass in [STD] |
| KEY-009 | PASS | PASS_HEADLESS | U | 1 | JUnit unicodeOffsetsDoNotSplitSurrogatePairs pass in [STD] |
| KEY-010 | PASS | PASS_HEADLESS | U | 1 | JUnit whitespaceBelongsToFollowingSqlToken pass in [STD] |
| KEY-011 | PARTIAL | PARTIAL | U | 1 | JUnit editorReceivesNormalKeysWhenGhostCannotBeAccepted pass; installed: probe provider native/ghost editing keys (toggle comment, Undo) see results |
| KEY-012 | PARTIAL | PARTIAL | U | 1 | JUnit stalePreviewCannotBeAccepted pass in [STD]; historical status was PARTIAL (contract also needs installed/manual evidence that was not re-run) |
| KEY-013 | BLOCKED | PASS | I | 1 | probe VA-04 PASS ([IPG]): one Undo after full Tab acceptance restores the typed text |
| KEY-014 | BLOCKED | UNVERIFIED | - | 1 | Undo after partial (Right) acceptance: VA-120 undoes after Right in the same helper only for the full sequence; not isolated, not claimed |
| KEY-015 | BLOCKED | PARTIAL | I | 1 | probe provider ghost (6/6 incl. Ctrl+Space, Ctrl+Alt+G, typing, no native session) and, after choose native, probe provider native (see RECONCILIATION.md for counts); [IPG]; exclusivity only, no simultaneous-provider case |
| PE-01 | NONE | PASS_HEADLESS | U | 2/5 | JUnit aliasesDoNotCrossStatementOrNestedScopeBoundaries, generatedScopesDoNotInheritSiblingOrPriorStatementAliases, property tests PROP-DOCUMENT-BOUNDARIES/PROP-SCOPED-BINDINGS pass in STANDARD; jqwik 18 properties, 0 failures |
| PE-02 | NONE | PARTIAL | I | 2/5 | installed role probe PASS on this SHA (PostgreSQL: login and SET ROLE/RESET ROLE isolation, separate metadata connection); JUnit ScopeIsolationTest, PrincipalIsolationTest, MetadataSavedIsolationTest, StarRocks/MySQL JDBC tests pass; unknown-identity fail-closed matrix and #157/#169/#170 residuals are Phase 1 |
| PE-03 | NONE | PASS_HEADLESS | U | 2/5 | JUnit aliasesDoNotCrossStatementOrNestedScopeBoundaries, cteNestedAndSetOperationContextsResolveCurrentBinding, otherScopesDoNotLeak pass |
| PE-04 | NONE | PARTIAL | U | 2/5 | JUnit IdentifierCaseTest, CaseSensitiveNamesTest and openingKeepsTypedCaseAndStagesSelect pass; #139 (mixed casing) fixed headless and VA-139 installed on this SHA; dialect folding on real MySQL/StarRocks not shown |
| PE-05 | NONE | PASS_HEADLESS | U | 2/5 | JUnit quotedIdentifiersRetainExactSpelling, quotedPrefixKeepsCaseAndUtf16Offsets pass; installed quoted-column FlickerProbe GREEN (StarRocks backtick); #174 (SQL Server brackets) open |
| PE-06 | NONE | PASS_HEADLESS | U | 2/5 | JUnit replayReturnsWhereAndColumnWithoutCopyingLiteral, learn012_sensitiveLiteralIsAbsentFromPredictionJournal, credentialLiteralIsAbsentEvenWhileLearningValues pass; LiteralValuesTest passes |
| PE-07 | NONE | PASS_HEADLESS | U | 2/5 | JUnit confirmedHistoryImprovesCompletionAndStaysInItsConnection, productionRankingAgainstFrequencyRecencyBaseline pass |
| PE-08 | NONE | PASS_HEADLESS | U | 2/5 | JUnit learn006_dismissalAndIgnoredSuggestionDoNotTrainSqlModel pass; the recording-off case (learn007) is skipped: #187 |
| PE-09 | NONE | PARTIAL | U | 2/5 | JUnit changedHabitOvertakesOlderOneButSimultaneousConflictAbstains and personalization curves pass; no installed or long-run decay check |
| PE-10 | NONE | PASS_HEADLESS | U | 2/5 | JUnit ambiguousOrUnavailableObjectsAreNotInvented, golden required abstentions 82/82 pass |
| PE-11 | NONE | PARTIAL | U | 2/5 | golden mandatory recall 218/219 on this SHA (one false abstention; the criterion requires 100%): not met |
| PE-12 | NONE | PARTIAL | U | 2/5 | JUnit longConfidentSequenceKeepsItsVerifiedTokens pass; gate 10 length criterion is a separate open question (see DECISIONS conflict in RECONCILIATION.md) |
| PE-13 | NONE | PASS_HEADLESS | U | 2/5 | JUnit rightContextIsNotDuplicated and exactReplayDoesNotDuplicateRightTextOrBorrowAnotherTablesColumns pass; RightContextTest passes |
| PE-14 | NONE | PASS_HEADLESS | U | 2/5 | JUnit stalePredictionsAreRejected, obsoleteSnapshotsAndDismissedSuggestionsCannotBeAccepted pass; installed: FlickerProbe late-metadata check GREEN |
| PE-15 | NONE | PASS_HEADLESS | U | 2/5 | JUnit predictionsInventNothing, ambiguousOrUnavailableObjectsAreNotInvented pass; golden 0 incorrect offers of 255 |
| PE-16 | NONE | PARTIAL | U | 2/5 | JUnit learn010_clearRemovesOnlySelectedConnection pass; installed clear and #157 disk clearing not run |
| PE-17 | NONE | PARTIAL | U | 2/5 | JUnit compatibleRowsSurviveCorruptRowsAndProcessRestart, learn009 pass; installed restart learning not run on this SHA |
| PE-18 | NONE | PARTIAL | U | 2/5 | JUnit historyEvictsOldestAcrossIndividualAndGlobalLimits, collectorBoundsTheQueueAndPreservesEveryAdmittedExecution, CompletionCacheTest pass; historical PredictionMemoryProbe soak not re-run |
| PE-19 | NONE | PASS_HEADLESS | U | 2/5 | JUnit RequestThreadTest, CompletionCacheTest ("Initial lookup should not block"), deadlineReturnsLastValidatedPrefix pass; installed counts: FlickerProbe only-metadata-lookups checks GREEN |
| PE-20 | NONE | PARTIAL | U | 2/5 | RequestThreadTest passes; installed UI-thread blocking measured only through FlickerProbe rendering checks and VA-WL timings |
| PERF-01 | PARTIAL | UNVERIFIED | - | 5 | historical installed numbers are for the 2.0 preview build (Package H); not re-run here. Timings on the shared host while other agents ran are not performance evidence |
| PERF-02 | PARTIAL | UNVERIFIED | - | 5 | as PERF-01 |
| PERF-03 | PARTIAL | PARTIAL | I | 5 | VA-WL on StarRocks through the 300 ms delay proxy was measured on beta.4/earlier SHAs (CHECKPOINT: 68/72); not re-run here; 3 s and unavailable cases open (#162/#164) |
| PERF-04 | NONE | UNVERIFIED | - | 5 | not run |
| PERF-05 | NONE | UNVERIFIED | - | 5 | not run (needs HiDPI and 150% scale) |
| SOURCE-160 | NONE | FAIL | - | 5 | derived row: the release gate itself reports it BLOCKED unless all 160 CT rows pass; most CT rows are unverified (see counts in RECONCILIATION.md) |
| UF-01 | NONE | PARTIAL | I | 5 | clean profile, P2 install of the beta.5 ZIP, DBeaver restart and Ghost list/ghost via probes executed in disposable instances on Linux; Ctrl+Alt+G key itself and macOS/Windows not run |
| UF-02 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-03 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-04 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-05 | NONE | UNVERIFIED | - | 5 | Automatic / Only when requested / Off, Apply/Cancel/Defaults, hotkey remap: not run on this SHA (installed choose probe only switches provider) |
| UF-06 | NONE | PARTIAL | I | 5 | [WL]: r1.select (SEL, no history) ghost ECT; SEL/Tab acceptance in VA-04/VA-120 on PostgreSQL; uppercase SEL and learned long SELECT not separately measured |
| UF-07 | NONE | PARTIAL | I | 5 | probe provider ghost and provider native (fresh instances) check exclusivity; Tab/Enter/Esc with the native list on are not both run, see results |
| UF-08 | NONE | PARTIAL | I | 5 | probe VA-120 PASS ([IPG]) (s.am, s.d: list, Down, Tab/Return/Right) and probe VA-04 PASS ([IPG]) |
| UF-09 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-10 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-11 | PARTIAL | PARTIAL | U | 5 | PickerRowTest, AutomaticColumnPickerTest pass headless; historical installed popupDetails not re-run |
| UF-12 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-13 | PASS | PARTIAL | J | 5 | dev/ColumnInspectorTest pass vs PostgreSQL 16 and SQLite; historical SwtLifecycleProbe popupDetails PASS not re-run; PACKAGE-G.md records a FAIL for the SQLite card (identity/alias) with no later run: the two historical records contradict each other |
| UF-14 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-15 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-16 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-17 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-18 | NONE | PARTIAL | I | 5 | [WL] rounds 1-3 (learned table/alias continuation in one console); VA-158 results below; restart and occupied-alias arms not run |
| UF-19 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-20 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-21 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-22 | NONE | PARTIAL | U | 5 | JUnit commentsDoNotCreateBoundaries, commentsAndUtf16BeforeCaretDoNotChangeTheBinding, malformedInputsFailSafely; ContextTest passes; no installed matrix (quotes, comments, CTE together) |
| UF-23 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-24 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-25 | NONE | PARTIAL | I | 5 | probe VA-176 PASS ([IPG]): ALTER in the editor reflected; the explicit "Refresh column details" action is not exercised |
| UF-26 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-27 | NONE | UNVERIFIED | - | 5 | no executed test or probe maps to this requirement on this SHA |
| UF-28 | NONE | UNVERIFIED | - | 5 | two editors with two connections and fast tab switching: not run on this SHA (headless ScopeIsolationTest only) |
| UF-29 | NONE | UNVERIFIED | - | 5 | disable learning, execute, accept, restart, clear one connection: JUnit learn007 (recording off) is @Disabled and skipped in STANDARD, no installed probe: issue #187 |
| UF-30 | NONE | PARTIAL | U | 5 | JUnit quotedIdentifiersRetainExactSpelling, unicodeOffsetsDoNotSplitSurrogatePairs; Cyrillic/CJK names not run installed |
| UX-DESIGN | NONE | UNVERIFIED | - | 5 | theme, viewport, keyboard-only, privacy acceptance: not run |
| UX-UNDO-REDO | NONE | PARTIAL | I | 5 | Undo covered by VA-04, VA-120, VA-142/142H/142D on this SHA; Redo and caret position not run on this SHA (historical CT-152 Redo installed evidence) |

## 5. Open issues (44): delivery and evidence

Delivery classes: **shipped-beta** (in a published 4.0 pre-release), **shipped-stable** (3.3.0), **branch-only** (committed on the 4.0 branch after beta.5, or on another branch or open PR), **unit-only** (named headless tests only), **unverified** (no executed check found). "Installed" means a probe of this task on `ea497ba` unless a release file is named. A closed or fixed-looking issue is not accepted by this table; closing needs the issue's own acceptance criteria and a published release, per AGENTS.md.

| # | Delivery | Evidence on `ea497ba` | Remaining |
|---|---|---|---|
| 21 | n/a (infra) | editor tier runs in STANDARD under Xvfb and passed; MUT-13/16 not executed | mutations blocked |
| 22 | n/a (review) | golden WIN-004 is the only failing mandatory case (false abstention) | independent semantic review |
| 104 | n/a (infra) | StarRocks driver loads in the isolated harness when the jar is named (`flicker.sh`): VA-WL, VA-158 and flicker ran on StarRocks | decide whether #104 can be closed with the harness note |
| 128 | n/a (review) | none | 3.3.0 and PR #171 have no independent review |
| 130 | branch-only (PR #144) | `TempRelationsTest` passes on PostgreSQL 16, but the differential test is unmerged | merge or fold into the 4.0 branch |
| 132 | branch-only (PR #151) | not run | equivalent-mutant proof or test |
| 139 | shipped-beta (beta.4) | unit `IdentifierCaseTest`; installed VA-139 PASS (PostgreSQL) | mixed-case and quoted matrix, other engines |
| 140 | shipped-beta | installed VA-140 (typed rows) PASS; `PartitionKeyJdbcChecks` PASS on PostgreSQL 16; F2 details and Shift+Tab samples not run | datatype icons and details UI, sample UI |
| 142 | shipped-beta | installed VA-142, 142H, 142D PASS | redo and caret not run |
| 143 | shipped-beta | installed VA-143 PASS | other engines |
| 145 | unverified (no commit names it) | installed VA-120 (both surfaces, keys) PASS in 3 of 3 fresh runs | decide closure with VA-120 evidence |
| 146 | shipped-beta | installed VA-120 PASS | as 145 |
| 148 | shipped-beta | unit; VA-120 exercises Return on a list row, not the "name already typed in full" case | add installed check |
| 149 | branch (repaired patch in `qa/mutation.py`, PR #150 open) | mutation not run here | run MUT-42 |
| 152 | epic | see sections 2 and 4 | open by design |
| 153 | unverified (no commit names it) | VA-WL steps r1.fragment, r1.alias-columns, r1.column found on StarRocks | decide closure |
| 154 | shipped-beta | unit; flicker "no repeated metadata lookup" GREEN | catalog-size runs |
| 155 | shipped-beta | unit; VA-158 ghost replays `GROUP BY` | keyword and function case matrix |
| 156 | shipped-beta (partial) | VA-158 multiline replay passes | wider constructs |
| 157 | shipped-beta | role probe 10/10 on PostgreSQL; StarRocks persistence is opt-in | unknown-identity matrix, disk clearing |
| 158 | shipped-beta + branch (shape transfer unit-only) | VA-158 PASS | checklist items, one-execution transfer |
| 159, 160, 161, 163, 166, 167 | shipped-beta | unit; WL on StarRocks for 159/160 | 163 and 166 unit-only, 167 ranker h167 logs earlier |
| 162 | shipped-beta (partial) | not re-measured here (CHECKPOINT: slow table list 1.08 s vs 1.0 s) | slow and unavailable matrix |
| 164 | upstream | measured by the lead (MEASUREMENTS.md); upstream report in branch `docs/4.0-164-upstream` | upstream bug report |
| 168 | shipped-beta (not reproduced) | VA-120 3 of 3 fresh PASS | cause unknown |
| 169 | shipped-beta (beta.5), unit-only | release notes say unit tests only | installed check |
| 170 | shipped-beta (partial) | role probe 10/10 | SQL Server REVERT, procedures |
| 172 | shipped-beta (partial) | flicker 84/0 | Phase 4 items |
| 174, 180 | unit-only / limitation | no SQL Server run | installed SQL Server |
| 176 | unit-only (beta.5 notes) | installed VA-176 PASS for DDL in the editor (PostgreSQL); external DDL not covered | external DDL path |
| 177 | shipped-beta | flicker GREEN | navigator refresh case |
| 178 | open investigation | not re-measured | verify the ~20-table request count |
| 179 | shipped-beta (mitigation) | flicker 84/0 in this run (1 more clean sample) | flake not reproduced |
| 181, 182, 184 | shipped-beta (partial) | VA-182 24/24 on PostgreSQL; VA-152D is the StarRocks check (not re-run) | Oracle and remaining gaps |
| 183 | shipped-beta (partial) | VA-183 12/13: `filter` after a scalar call | function-kind check |
| 185 | open | not reproduced here (no in-place upgrade run) | repeat upgrade-then-first-probe |
| 186, 187 | new (this task) | see section 8 | |

## 6. Closed as not planned (31): status

Closed-not-planned is not fixed. Where the roadmap reopens the subject the row says so; this document does not reopen any issue.

| # | Why closed | Evidence now | Roadmap relation |
|---|---|---|---|
| 7 | lazy metadata benchmark deferred | installed F2 timings never measured | Phase 4 (#175/#177/#178 family) |
| 19 | GitHub billing, deferred | not investigated (owner rule) | postponed |
| 23 | Gate 10 +50% infeasible; G >= 0.25 retired 2026-12-07 | historical G = 0.135 | **conflict, section 8** |
| 24 | upstream retention (CT-138) | reproduces in stock DBeaver (owner accepted); not re-measured | Phase 5 host-vs-plug-in disclosure |
| 27 | installed vs native latency comparison not run | none | Phase 5 matched scoring |
| 56 | selective wildcard expansion cancelled (owner 2026-12-07) | none | Phase 3 lists it "only if useful": owner decision |
| 57, 58 | JOIN USING, UNION ALL ordinal | none | Phase 3 reactivates both |
| 61, 70, 101 | editor-tier and probe flakes under load | STANDARD editor tier passed once; no reproduction | roadmap says re-test; #186 is a new probe flake |
| 65 | duplicate bundle after director swap, not reproduced | `reinstall` asserts exactly one bundle: passed | Phase 5 re-check |
| 72 | `-clean` removes P2 plug-in (upstream, accepted) | not re-tested | Phase 5 disclosure |
| 74 | cold first automatic list, not reproduced | VA-WL r1 cold steps pass | re-test |
| 81 | explicit list ~17 ms slower than native | not re-measured | Phase 4 |
| 82, 87 | persistent metadata epic and 4-arm measurement | opt-in index in beta; installed slice 1 only | Phase 4 (#82/#87) |
| 94 | Windows/macOS portable archives, no environment | not tested | Phase 5 |
| 96 | wrongly reported: PostgreSQL partitioned parents are offered | `PostgresPartitionsTest` and `PartitionKeyJdbcChecks` pass; installed `FROM sg_r` offers the partitioned `sg_rows` | Phase 1 asks for exactly this test; evidence supports the closure |
| 105, 110, 115, 117, 136 | cloud and CI infrastructure, deferred | not touched | postponed by the roadmap |
| 113 | native parameter highlighting audit | static audit only | Phase 4 |
| 123, 124, 125 | templates, deferred | not on the 4.0 branch (only `SqlSnippets`); PRs #126/#138 open and unmerged | Phase 3 reactivates |
| 129 | final-SHA nightly and benchmark not completed (3.3.0) | none | Phase 5 NIGHTLY and benchmark |
| 131 | savepoint rollback limitation | not re-tested | Phase 1 validation |
| 133 | 3.3.0 desktop acceptance not run | none | Phase 5 platforms |

## 7. Earlier one-time waivers and acceptances (none extends)

Source: `qa/3.0/DECISIONS.md`, `AGENTS.md`, release evidence files. None of these is a passed gate, none carries to 4.0.0.

| Date | Decision | Scope | Status for 4.0.0 |
|---|---|---|---|
| 2026-12-04 | Gate 10: "+50% warm length" replaced by analytical-v1 criteria (precision >= .99, 0 hallucinated, 0 lost, 0 forbidden, coverage not below 2.0, gap closure G >= 0.25) | gate definition, owner decision #23 | the Epic says G >= .25 remains; DECISIONS says retired: **section 8** |
| 2026-12-04 | Overall acceptance of candidate 3.0.0 (`accept1`); MA-xx lines never returned; stable 3.0.0 authorized | 3.0.0 only; "not evidence that every technical gate passed" | no carry-over |
| 2026-12-04 | Acceptance of 3.0.1 Beta 1 as a whole; MB-01..05 not returned (CT-138 memory unmeasured); stable 3.0.1 authorized | 3.0.1 only | no carry-over |
| 2026-12-04 | 3.1.0: CT-044 contract revised (recent-minority replay rule), mandatory recall denominator 221 -> 219 | contract change, not a waiver | the 218/219 here uses the revised denominator; the original contract text for CT-044 differs |
| 2026-12-07 | Historical limitations accepted: #23 (G = 0.135), #24, #72, StarRocks benchmark coverage; manual acceptance of 3.2.0, 3.2.5 and earlier waived | historical releases | no carry-over |
| 2026-12-07 | **3.3.0 stable published without Codex acceptance on the final SHA, without the final-SHA nightly and benchmark (#129), without desktop acceptance (#133)** | explicitly "one-time owner decision for 3.3.0" | none extends: 4.0.0 needs review (#128 pattern repeats on PR #171), nightly, desktop evidence |
| 2026-12-04 and later | "Temporary 3.0 development exception": skip intermediate P2 packaging and installation during development | development only; final RC gates mandatory | no release effect |
| 2026-12-04 | Continuous betas pre-authorized (AGENTS.md); 4.0 betas carry reduced gates (no mutation, soak, percentiles, other platforms, review) | pre-releases only | stable 4.0.0 needs owner approval and full gates |

## 8. Findings, conflicts and owner decisions

1. **Gate 10 conflict (owner decision needed).** Epic Phase 0 says the actual gap-closure `G >= .25` remains and must be re-run. `qa/3.0/DECISIONS.md` (2026-12-07) and the closing comment of #23 say the owner retired the G >= 0.25 obligation after G = 0.135. These cannot both hold. Not decided here; no re-run was done (analytical-v1 harness exists in `qa/3.0/evidence/analytical-v1-*`).
2. **5x target is unmet and is not redefined here.** Recorded holdouts gave 1.4x and 1.3x fewer misses; both are spent. Row ALGO-2.0 is `FAIL`/no evidence. A fresh sealed holdout of at least 1000 positions is the auditor's.
3. **Golden mandatory recall is 218/219 against a 100% criterion (gate 9).** One known gap (WIN-004), tracked in #22.
4. **VA-152C flaky, 4 of 10 fresh runs: #186.** First real product-or-probe defect found by this reconciliation; beta.5 evidence shows it passing once.
5. **Opt-out test never executes: #187.** `learn007` is skipped in STANDARD and no installed check turns recording off.
6. **Contradictory historical records** for FR-04/UF-13 (JSON PASS vs `PACKAGE-G.md` FAIL). Both stay `PARTIAL`; an installed card check on this SHA would settle it.
7. **Closed-not-planned vs roadmap:** #56, #57, #58, #123, #124, #125 are closed not-planned but the roadmap re-activates them (Phase 3). They need a new or reopened issue by the lead.
8. **Only Linux aarch64 installed evidence exists.** All `PASS` at level installed are one engine (PostgreSQL or StarRocks), one platform, single run.
9. Call graph: not produced here; `qa/4.0/ARCHITECTURE.md` and `STATUS-2026-12-08.md` contain the AS-IS and current diagrams, which were not re-verified against the code.

## 9. Next actions (Phase 0 remainder)

Re-run the historical installed probes against the current artifact for the stale historical `PASS` and `PARTIAL` rows listed as `UNVERIFIED` in section 2 (SwtLifecycleProbe, PredictionMemoryProbe, Package E/F/G/H cases); run an installed card/Shift+Tab check to resolve FR-04/UF-13; run upgrade paths from 1.1.0, 3.3.0 and betas; run the holdout through the auditor only; owner decision on item 1 and on item 7; fix or explain #186.
