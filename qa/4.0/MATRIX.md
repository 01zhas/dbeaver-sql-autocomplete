# 4.0 acceptance matrix (#152 QA contract A-D, section 7, #158)

Product source: `d00c75d` (this branch adds tests and tooling only; head at mutation runs `eb731d8`/`bd70d13`).
PASS means evidence checked while writing this file. Installed rows rest on local raw logs (session scratchpad, not
committed) that do **not embed a source SHA or artifact checksum**; their SHA is the one the checkpoint or measurements
record, and none is the frozen exact candidate. No row has independent review.

Since `ef6c603` the first line of every `isolated.sh probe` log names the artifact's SHA-256 and the harness commit.
The rows below predate it, and the artifact's own source commit is still not embedded.

RED = the requirement observed failing on an old build or a broken copy. "none" = no such observation checked.

## A. Oracle and corpus

| Requirement | Test | RED | Candidate result | SHA | Status |
|---|---|---|---|---|---|
| Expectations frozen before running | VA-WL, VA-HO, VA-H2, `tests/eval` | none | VA-HO/VA-H2 were run once unseen, then used for fixes; eval corpus agent-written | `0d3e7b4` | PARTIAL |
| Fresh independent holdout for final acceptance | none | - | both holdouts spent | - | NOT RUN |
| Denominators for missed/late/incorrect, both surfaces | `score.py`, golden corpus | v3.3.0.log scores 42/72 today (BASELINE.md records 39) | w5.log 69/72 (68 at rank <= 10); standard.log 0 incorrect of 255; no late/incorrect count for installed runs | `093a065` | PARTIAL |

## B. Installed stateful scenarios (planned coverage by `IsolatedAcceptanceProbe`, rows not run for this file)

| Scenario | Covered by | RED | Candidate result | SHA | Status |
|---|---|---|---|---|---|
| One growing console, character typing, execute, next query | VA-WL | v3.3.0.log 42/72 | w5.log 69/72, one run, StarRocks | `093a065` | PARTIAL |
| Execute once, two lines down, related query; 0/1/2/5; restart | **VA-158** (new, compiles, never run) | none | none | - | NOT RUN |
| 10 executions | VA-WL with `-Dsqlghost.rounds=10` | v3.3.0 154/240 (MEASUREMENTS) | 230/240 | `bc5d49a` | PARTIAL |
| Edit earlier statement, select-and-execute, paste, caret switch, incomplete SQL | missing | - | - | - | NOT RUN |
| Delete/retype a prefix | VA-WL fragment steps | v3.3.0 misses (BASELINE) | hit in w5.log | `093a065` | PARTIAL |
| Undo/redo, one logical undo, inserted text | VA-139, VA-142, VA-120, VA-04 | va-v4.log 1 fail of VA-142 set | va4.log 12/12, PostgreSQL | per CHECKPOINT | PARTIAL |
| Joins, CTEs, window, JSON/date, multiline across dialects | VA-HO, VA-H2 (StarRocks), VA-01, VA-03 | v3.3.0 44/54 (ho-v3.3.0.log) | ho-w4.log 53/54 (spent holdout) | `dafb346`+ | PARTIAL |
| Quoted names, right-side text, auto-closed brackets, native linked mode, name collisions | VA-143 and unit tests only | none | installed matrix missing | - | NOT RUN |
| Ghost and list coexist, keys | VA-120 | none checked | va120-w4.log pass | per CHECKPOINT | PASS (PostgreSQL, 1 run) |
| Cold, warm, restart | VA-WL + `isolated.sh restart` | none | one run, learning persists | CHECKPOINT | PARTIAL |
| Session sizes 1..500, 1k/5k/10k lines | `DocumentGrowthTest` headless; `-Dsqlghost.keep` 10k installed | v3.3.0 17/48 | 39/48; first round slow (#164) | `ff23e7b` | PARTIAL |
| Slow (300 ms) | VA-WL via latency proxy | slow-v3.3.0.log 41/72 | slow5-w5.log 68/72 | `093a065` | PARTIAL |
| Stalled after warm-up | VA-WL, proxy held | v3.3.0 16/24 (MEASUREMENTS) | 23/24, raw log not checked | `dabd341` | PARTIAL |
| Dropped, unavailable from start, reconnect | missing | - | - | - | NOT RUN |
| Transaction/DDL, permission, scope isolation | VA-02; probe `staleness`, `override` | none | VA-02 in va4.log; role switch not run | - | PARTIAL |
| JDBC call counts incl. retries and identity | StarRocks audit log | v3.3.0 169 SHOW | 130 SHOW; includes DBeaver's own; retries not separated | `2a2fc77` | PARTIAL |

Missing probe scenarios in value order: VA-158 run (plus other dialects), edit-earlier/select-execute/paste, unavailable
from start, quoted/right-side/bracket matrix, role switch.

## C. Mutations (`qa/mutation.py`)

`/usr/bin/python3 qa/mutation.py --db /Applications/DBeaver.app/Contents/Eclipse --sqlite $SQLITE_JAR --only MUT-nn ...`
(JDK 21). Killed = AssertionError in the named oracle with a passing control.

| Fault | Mutant | RED of the old suite | Result | Status |
|---|---|---|---|---|
| Ghost suppressed beside list (orchestrator) | MUT-55 | - | killed, OrchestratorSurfacesTest | PASS |
| Ghost suppressed beside list (editor) | MUT-68 | - | blocked: no headless oracle (installed VA-120 not run against it) | BLOCKED |
| Common ranker bypassed for the list | MUT-56 | - | killed, OrchestratorSurfacesTest | PASS |
| Learned structures dropped | MUT-57 | - | killed, OrchestratorSurfacesTest | PASS |
| Knowledge publication not awaited | MUT-58 | - | killed, KnowledgeEngineTest | PASS |
| Session knowledge cleared per statement | MUT-59 | survived | killed, new SessionKnowledgeTest | PASS |
| Cross-prefix reuse disabled | MUT-60 | - | killed, CompletionCacheTest | PASS |
| Local results blocked on JDBC | MUT-14 (patch repaired) | patch no longer applied | killed, new RequestThreadTest (cache level only) | PASS |
| Duplicate requests | MUT-62 | - | killed, CompletionCacheTest | PASS |
| Revision/scope ignored (selector; names across schemas) | MUT-63, MUT-64 | - | killed, SharedRankerTest, MetadataEngineTest | PASS |
| Revision ignored (editor render) | MUT-69 | - | blocked | BLOCKED |
| Queried column misranked | MUT-65 | - | killed, OrchestratorSurfacesTest | PASS |
| Key events lost (policy / editor Up-Down) | MUT-66 / MUT-67 | - | killed, GhostKeyPolicyTest / blocked | PARTIAL |
| Existing MUT-12 queue limit (patch repaired) | MUT-12 | survived after repair | killed, RequestThreadTest | PASS |
| Existing MUT-42 (#149) | MUT-42 (patch repaired) | not applicable before | killed, golden corpus | PASS |
| Existing MUT-13 (SWT, patch repaired) | MUT-13 | patch no longer applied | compiles; needs SWT evidence | BLOCKED |
| All other existing mutants | MUT-01..54 | - | patches apply; not run on this head | NOT RUN |

No equivalent mutants among the new ones. MUT-55..69 are not in `requiredMutationIds` of the release manifest.

## D. Gates and metrics

| Requirement | Evidence | Status |
|---|---|---|
| FAST | 12 recommendation, knowledge and metadata classes pass on `eb731d8`; not the whole list | PARTIAL |
| STANDARD | standard.log: 492 tests, 0 incorrect of 255, editor tier passed; SHA from CHECKPOINT, not this head | PARTIAL |
| RELEASE on exact candidate, sealed holdout, native comparison | none | NOT RUN |
| NIGHTLY, soak, large catalogs, concurrency | none | NOT RUN |
| Metrics: recall, Top-1/5, MRR, keystrokes saved, redundant JDBC, P50/95/99 all opportunities | Top-1/10 and MRR once; latencies conditional on a hit; no keystrokes installed | PARTIAL |
| Exact artifact SHA traceable from raw logs | probe logs carry none | FAIL |

## #152 section 7

| Requirement | Test | RED | Candidate result | Status |
|---|---|---|---|---|
| Both surfaces use one snapshot; provider permutation, dedup | OrchestratorSurfacesTest, SharedRankerTest, CandidatePoolTest, MUT-56 | MUT-56 killed | pass; no production trace; editor still owns some rows (ARCHITECTURE) | PARTIAL |
| Metadata vs learned continuation each can win; unsafe never; installed | OrchestratorSurfacesTest | MUT-57, MUT-65 | headless pass; installed competition not isolated | PARTIAL |
| 300 ms/1 s/3 s and unavailable; counts, queue, cancel, stale, recovery; #162, #164 | MetadataEngineTest, RequestThreadTest, slow replay | MUT-12, MUT-14, MUT-62 | 300 ms only; 1 s, 3 s, unavailable missing; #164 open | PARTIAL |
| Execute once, two lines down, dialects, restart, privacy | LearningMatrixTest headless; VA-158 | none | headless pass; installed not run | PARTIAL |
| New untouched holdout and frozen baseline, 5x | VA-HO, VA-H2 | v3.3.0 | 1.4x, 1.3x fewer misses; no new holdout | FAIL |
| Architecture/CHECKPOINT diagrams; installed, review, release gates | ARCHITECTURE.md | - | diagrams exist; review and gates not run | PARTIAL |

## #158

| Criterion | Test | Result | Status |
|---|---|---|---|
| One console, execute once, related query | VA-158; VA-WL rounds 2-3 indirectly | VA-158 never run | NOT RUN |
| 0/1/2/5 executions: recall, keystrokes saved | LearningReplayMeasurementTest (headless, recorded), VA-158 | installed not run | PARTIAL |
| Warm knowledge, slow/unavailable metadata, fragment lookup | MetadataEngineTest; stalled replay | no unavailable-from-start | PARTIAL |
| Restart, interrupted writes, recording off, clearing | KnowledgeEngineTest, LearningMatrixTest | pass headless on `eb731d8` | PASS (headless) |
| PostgreSQL, StarRocks, MySQL, SQLite, generic learning | LearningMatrixTest | pass headless; engine metadata authorization installed not run | PARTIAL |
| Datasource/role switch, separate sessions, DDL, rollback (#157) | ScopeIsolationTest, MetadataSavedIsolationTest, TempRelationsTest | not rerun installed | PARTIAL |
| Visibility latency, first useful, durable-write lag, coverage | none | - | NOT RUN |
