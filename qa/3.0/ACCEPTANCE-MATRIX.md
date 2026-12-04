# 3.0.0 acceptance matrix

Status per gate of the 3.0 release contract (owner brief "Feature Freeze, Advanced QA, Acceptance and Release", 2026-12-03) and the inherited 2.0 contracts. Values: PASS, FAIL, BLOCKED, NOT RUN, PARTIAL (evidence exists but does not meet the stated scope). A gate is PASS only when its stated scope and target are met on the stated dataset. Owner acceptance of the UX on installed `3.0.0.dev20261203c`/`d` (macOS arm64) is recorded as manual acceptance of that UX on that platform only; it does not pass any automated, platform, database or user-acceptance gate.

Reconciled at commit `0f60bca` (feature freeze start). Update the row and its evidence when a gate changes.

| # | Gate | Target | Status | Evidence / blocker |
|---|---|---|---|---|
| 1 | Owner UX acceptance | Owner accepts current UI | PASS (macOS arm64, owner only) | Owner accepted candidate `3.0.0.v202612041500-accept1` (MANUAL-ACCEPTANCE.md) as the final 3.0.0 release, 2026-12-04, as a whole; individual MA results not returned (DECISIONS.md) |
| 2 | Requirements reconciliation | Every 2.0/3.0 contract has an honest status | PARTIAL | This file; 2.0 traceability below is unchanged, not re-run |
| 3 | Independent prediction runner | Production pipeline, fixture format with MUST/ONE_OF/MAY/MUST_NOT/ABSTAIN | PASS (scope in GOLDEN.md) | `GoldenScenarioAcceptanceTest` calls `PredictionPipeline` (extracted unchanged from the editor worker); rules outside it listed as not covered |
| 4 | Golden dataset | 300–500 meaningful scenarios across the listed categories | PASS (dataset) | 380 scenarios in 20 categories, `tests/golden`; owner regressions in `00-owner.golden` |
| 5 | Property testing | ≥10,000 generated variants, reproducible seeds | PASS | `PipelineProperties` adds 9,800 fixed-seed variants through `PredictionPipeline` (independent positions, line breaks, comments, invented identifiers/literals, scope isolation, right context, stale revisions, token acceptance); about 12,500 per run with existing properties |
| 6 | Stateful sequences | ≥100 meaningful typing/learning sequences | PASS (headless) / PARTIAL (editor) | `StatefulEditingAcceptanceTest`: 160 seeded sequences, 3,320 actions, 125 accepted offers, 72 restarts against one persistent production state; real-editor focus, popup lifecycle and asynchronous cancellation need the lightweight editor (BLOCKED on macOS) or installed DBeaver |
| 7 | Semantic mutations | 30–50 plausible defects, 100% critical detection | PASS (headless) / BLOCKED (2 editor) | 54 mutations in `qa/mutation.py` against `7ef9f4e`: 49 killed; equivalent MUT-27, MUT-48, MUT-49 (a second guard enforces the same rule; MUT-47, MUT-53, MUT-54 remove the whole layer and are killed); MUT-13/16 BLOCKED (real editor lifecycle oracle; needs a disposable Linux/GTK display) |
| 8 | Independent holdout | ≥1,000 sealed positions controlled by auditor | BLOCKED | Protocol in HOLDOUT-PROTOCOL.md; requires an independent auditor; open replay and golden are development data |
| 9 | Quality metrics on control datasets | Mandatory recall 100%, precision 100%, 0 invalid/hallucination/leakage, determinism 100% | FAIL (recall 219/221) | Golden: 380 scenarios, recall 219/221, incorrect offers 0/258, required abstentions 82/82, hallucinations 0, determinism 380/380. Remaining WIN-003/WIN-004 need independent semantic review (PROGRESS) |
| 10 | Frozen 2.0 vs 3.0 | Same hardware/JVM/workload. public-v1: +50% useful coverage, half the unjustified abstentions. Length (owner decision 2026-12-04, DECISIONS): on analytical-v1 precision ≥ 0.99 and ≥ 2.0, 0 hallucinated identifiers, 0 lost positions, 0 forbidden offers, coverage ≥ 2.0, warm gap closure G ≥ 0.25 | FAIL (analytical-v1 G only) / PASS (public-v1 cold coverage, abstentions; analytical-v1 criteria 1–5) | public-v1 at `c507fee`: cold correct 300→510 (+70%), unjustified abstentions 390→180 (−54%), warm 540→690 (+28%, corpus ceiling); the old +50% length target was infeasible there (ceiling +9.9%). analytical-v1 (`AnalyticalReplay`, open-test, 2.0 → candidate with #43 and #50): cold precision 0.500→1.000, warm (exec 1, 2) precision 0.750→1.000, hallucinated identifiers 0/0, forbidden offers 0/0, warm coverage 0.391→0.739, lost 0, shared chars equal; savings S 0.0571→0.1268, G = 0.074 (FAIL, < 0.25). Prediction vs rendering (PREDICTED line, engine chained across line breaks, engine characters only): warm predicted S 0.183 (G 0.134) with 0 wrong further lines; a perfect engine shown one line at a time reaches S 0.285, G 0.242 — criterion 6 needs multiline display (#44) and longer verifiable engine continuations. Exec ≥ 3 precision 0.950: a sibling column after a changed SELECT (#43). Evidence `analytical-v1-*`. **Re-evaluated 2026-12-04 on 3.1.0 dev `84117c1` (target unchanged):** warm S 0.1401, G 0.088 (default); multiline flag S 0.1842, G 0.135; experimental value replay S 0.1438, G 0.092 (reported separately); engine-predicted S 0.2113, G 0.164; precision 1.000, 0 hallucinations, 0 forbidden offers, warm coverage 0.826. Criterion 6 still FAIL (#23). |
| 11 | Personalization curves | 0,1,2,5,10,50,100 observations, listed signals | PASS (headless, synthetic) | `PersonalizationCurveAcceptanceTest`, 10 signals; no wrong offer at any point, no cross-connection leakage, no Ghost Text literal copies, exact index does not grow with repeats, identical after restart. Found and fixed: statistical continuation skipped a learned alias (`bum WHERE`); HIS-031..034. Acceptances alone stay flat by design (only executed/typed statements replay). Synthetic repetition, not real-user quality |
| 12 | Performance | Engine P95 ≤30 ms, P99 ≤50 ms; installed Ghost P95 ≤50 ms, popup P95 ≤100 ms; 1k/100k catalogs; 100 KB/1 MB documents | PARTIAL: engine PASS (headless) / installed NOT RUN | JMH 1.37 full matrix at `ba4eaa2` (after the #25 workload fix), M3 Pro, JDK 21.0.13, 2 forks × 5 iterations, SampleTime, idle machine: 84 results, worst P95 4.82 ms (`metadataPrediction`, 100k catalog, long document), worst P99 4.94 ms (`exactReplay`); 1 MB/100 KB active statements refused safely in <0.001 ms. Evidence `evidence/jmh-3.0-ba4eaa2.tsv` (raw JSON SHA-256 `cd546f6d…7b32`, outside the repository). Installed Ghost/popup latency needs a disposable installed DBeaver (#27) |
| 13 | Memory and soak | 100k observations, 100k objects, ≥20 contexts, 2–8 h, bounded resources | NOT RUN (3.0) | `PredictionMemoryProbe`; CT-138 FAIL (upstream ToolBarManagerRenderer) |
| 14 | Real JDBC | SQLite, PostgreSQL, MySQL, StarRocks | PARTIAL | SQLite PASS (`ColumnInspectorTest`, `JoinTest`, `DatabaseCapabilitiesJdbcTest`); others BLOCKED: Docker daemon not running on this machine, no URLs |
| 15 | Platform and installation | macOS/Windows/Linux, fresh, upgrade from 2.0, migration, rollback, OSGi, themes, HiDPI, monitors | PARTIAL | macOS arm64: owner acceptance session (fresh install, Beta 6 upgrade, rollback, uninstall, themes) accepted overall; headless P2 install of the 3.0.0 ZIP and Beta 6 → 3.0.0 update; Beta 6 ↔ 3.0.0 history files byte-identical. Windows and Linux NOT RUN |
| 16 | Five independent users | 5 genuine external users | BLOCKED | No external testers available to the agent |
| 17 | Release Candidate | Frozen commit, unique P2, checksums, gates on exact artifact | OWNER-APPROVED RELEASE (gates incomplete) | 3.0.0 published on explicit owner approval; STANDARD on the exact ZIP; gates 8, 10 (criterion 6), 12 (installed), 13, 14, 16, 18 remain FAIL/BLOCKED/NOT RUN and are not claimed |
| 18 | Independent audit | Separate agent in fresh context | BLOCKED | Implementation agent cannot audit itself |
| 19 | Publication package | README, CHANGELOG, notes, PR | PASS | 3.0.0 README, INSTALL, CHANGELOG, RELEASE-NOTES, tracking PR, GitHub release and stable channel (evidence/release-3.0.0.md) |

## GitHub issues (owner triage 2026-12-03)

| Issue | Scope | Status | Evidence |
|---|---|---|---|
| #2 Shift+Tab / F5 hint | 3.0 defect | Fixed headless (`e3f1718`); installed check open | `PickerRowTest`, `KeyboardAcceptanceTest` |
| #4 FK JOIN with aggregate/comment/quoted projection | 3.0 defect | Fixed headless (`6f2ff92`); CTE shadowing, duplicate-role FKs, installed check open | `JoinTest` |
| #5 Historical continuation through GROUP/ORDER BY | 3.0 recall gate | 15 of 17 gaps fixed (`d704a50`, `d8b960d`, `7ef9f4e`); 2 for semantic review | Golden, gate 9 |
| #6 Scoped personalization | 3.0 benchmark | Reconciled with gate 11 (comment); baseline comparison post-freeze | `PersonalizationCurveAcceptanceTest` |
| #9 Keyboard precedence | Installed acceptance | Manual scenarios K-1..K-12 in INSTALLED-ACCEPTANCE.md; owner run pending | gate 15 |
| #10 Clear learned values | Agreed 3.0 item | Implemented headless (`01f282d`); installed check F-3/F-4 pending | `LearningPipelineTest` |
| #3, #7, #8, #11 | Deferred to next version | #7 measured in performance package only | — |

## In-scope functionality still open

| Item | Status | Note |
|---|---|---|
| Learned-value acceptance feedback and ranking | PASS (headless) | `LearningPipelineTest.acceptedValuesRankHigherAndAreLearnedComplete`; installed check requested from owner on dev20261203d |
| Values-only history reset | PASS (headless) | Preferences → History → Clear learned values… (`01f282d`, issue #10); installed check pending |
| Scoped history migration | PARTIAL | Pre-2.0 rows (null scope) are kept and not used for scoped prediction; no migration of unknown scope by design |
| Owner short-script regression | PASS (owner, installed dev20261203c) | Guard `ScriptPositionRegressionTest.ownerShortScript` |
| Conflicting-history confidence | PASS (headless, intended) | Changed habit offered; equally recent mixed habits below 5:1 abstain (PROGRESS) |
| Advanced SQL and dialect coverage | PARTIAL | Parser/acceptance contracts for CTE, set operations, nesting; real-database coverage blocked for 3 of 4 dialects |

## Inherited 2.0 traceability (`qa/requirements-traceability.json`)

293 requirements as last recorded by the 2.0 gate: 56 PASS, 50 PARTIAL, 119 BLOCKED, 1 FAIL (CT-138), 67 without a coverage record (FR, PE, UF, PERF-04/05, UX, SOURCE-160, ALGO-2.0). Most BLOCKED rows are `LIVE-CT-*` manual scenarios in an installed DBeaver; the agent may not run them in the owner's DBeaver, and a disposable installed environment on this macOS session cannot take UI focus. These statuses are carried unchanged until each is re-executed against the 3.0 candidate; none is reinterpreted as PASS from headless evidence.

## Standing installed performance and UX acceptance

From 3.2.0 onward, benchmark three matched configurations for major milestones:
stock unmodified DBeaver, the same DBeaver with the exact latest stable SQL Ghost
Text ZIP, and the same DBeaver with the exact candidate ZIP. Use identical
hardware, JVM, database snapshot, metadata readiness, typing traces and
fixtures. Separate automatic and manual mode and compare the same delivery
endpoint. Report absolute results and paired deltas against both baselines.
Headless timing stays a separate engine result.

Catalog scalability is a permanent release requirement. Vary schemas, tables,
views and columns independently across 100, 1k, 10k, 50k and 100k objects, plus
1M where practical. Use real PostgreSQL and StarRocks fixtures with cold,
partially warmed and fully warmed metadata. Track input-to-useful-paint
P50/P95/P99, complete useful list time, filtering and initialization, cache
hits, JDBC calls and bytes, CPU, heap, allocations, UI stalls, coverage and
accuracy. Count missing, late and stale delivery. Show curves and flag better,
comparable and worse scenarios, using margins defined before the run.
Preserve warm dropdown P95 <100 ms and engine P95 <30 ms. Do not count a gain
from omitted relevant candidates as an improvement.

Reuse the installed reporter and [#27](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/27).
The [3.2.0 audit](../audit/3.2.0.md) records the verification matrix and the
currently unmeasured installed endpoints. Historical gate outcomes above
retain their original artifact scope.
