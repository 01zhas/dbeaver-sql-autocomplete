# 4.0 checkpoint

Branch `feat/4.0-recommendation-engine` (from `integration/3.3.1`, PR #141). Owner brief: coherent recommendation
system, measured against `BASELINE.md`; no stable release without approval; unreviewed work is not merged.
Private workload SQL is never committed: use the synthetic fixture.

**Current (2026-12-08).** 4.0.0-beta.2 published as a pre-release at fa38d0b (evidence/release-4.0.0-beta.2.md); not on
update channels, not merged to main. Owner ruling: new metadata lookups are fine, repeated ones are not (#175).
After beta.2 on this branch (unreleased): #173 open quoted names; #175 repeated table queries (DBeaver's table cache
is filled once while native completion is off; FAST, STANDARD 493/0, flicker 84/0, VA 12/12 on StarRocks/PostgreSQL;
other engines, very large schemas and Refresh not run, #177). Next: #172 remaining limits (partial pools recompute,
re-sort per key, metadata timer postponed); #170; #168; StarRocks name saving; VA-158 discrimination; cold-start recall
and ranking; mutation gate; Codex review of PR #171.
Also integrated: #178 (list rows read only the table type; repeats 29 -> 3 in the installed run; intermittent flicker
precondition #179), #176 (column details dropped after DDL; unit-tested only). Closed as already released: #165, #147.
Later: cold-start columns before FROM (VA-152C) and #174 SQL Server brackets (unit-tested only, limit #180); branch
build passed STANDARD 493/0, flicker 84/0, VA 13/13. Replay, VA-158, role isolation and 3.3.0 upgrade/rollback passed
before #174; upgrade from beta.2 needs a version bump first.
beta.3 candidate is not published: waiting for the owner to say whether it ships as a pre-release only, like beta.1/2.

History below is chronological and partly superseded.

Merged into this branch: replay and baseline; #154 (known names, case-keeping drivers); grammar/function suggestions;
StarRocks persisted metadata (#157); parentheses/linked-mode edits; familiarity ranking; learning (#155, #156 partial);
inline continuation beside an open automatic list (#120).
Evidence (single local StarRocks run each, synthetic replay, `score.py <logdir>`): v3.3.0 39/72 useful, 4.0 head 69/72
(68 with list rank <= 10); the 3 misses are values inside a string literal. Warm ~0-50 ms, cold ~240 ms; no percentiles.
FAST and STANDARD (b4105c5) pass. Installed on that build, PostgreSQL: VA-01..05, 120, 139, 140, 142, 142H, 142D (run
last), 143 pass.
Holdout (VA-HO, `qa/acceptance/holdout-starrocks.sql`, one run, no tuning against it): v3.3.0 44/54, 4.0 47/54.
Misses 10 -> 7, so the 5x target is NOT shown outside the tuned replay. All 7 are first-round, no-history cases (#160).
#160 clause keywords and ORDER BY aliases added: VA-HO then 53/54 (no longer a holdout, since the fix followed it);
VA-WL stays 69/72. FAST and STANDARD (dafb346) pass: 492 tests, 0 incorrect offers of 255.
#161 fixed (FAST). Restart (VA-WL, one round before and after `isolated.sh restart`): learning persists (table-prefix
rank 61 -> 1, ghosts 13 -> 15, 23/24 both). The saved metadata index is opt-in and was NOT exercised (#157).
10-round replay and percentiles in MEASUREMENTS.md: 154 -> 230 of 240 (tuned replay). STANDARD passes on ee14ab1 (492 tests, 0 incorrect offers of 255).
Slow database (300 ms): schema and column cold cases match v3.3.0; the first table list after `schema.` takes 2.9 s
against 1.0 s (#162, open).

Unresponsive database after warm-up: 4.0 keeps 23 of 24 useful, max 55 ms (MEASUREMENTS.md).
Second holdout VA-H2: 33 -> 37 of 51 (1.3x). Holdouts do not support 5x.
#159 capitalized fragment added after VA-H2 (then 40 of 51, no longer a holdout); VA-WL stays 69. FAST passes.
#163 CTE output column added (VA-H2 then 43 of 51, not a holdout). FAST passes.
10,000-line script installed: 17 vs 39 of 48; slow first round after opening in both versions (open issue).
#165 (deleted saved names served from memory) fixed. Learning matrix and saved-name isolation tests added.
Owner contract (#152): wired; #162, #167, consultation findings 1 and 3 and the evaluation harness merged (6b82373, FAST).
Installed on 093a065: STANDARD, VA 12/12, replay 69/72, slow 68/72 with the table list at 1.08 s.
Decisions: CONSULTATION-DECISIONS.md. Evaluation: tests/eval, `EvalHarness run dev|compare` (not an independent holdout).
Merged: cold-start candidates and #166. At 35b249d: FAST, STANDARD (493, 0 incorrect offers of 255), installed VA 12/12.
A keyword glued to a column (introduced by the cold-start merge) is fixed with REG-GLUED-KEYWORD.
VA-158 installed passes on StarRocks (35b249d; 1, 2, 5 executions; restart arm not run). Its earlier failures were a
probe line-break bug and a run against PostgreSQL, which lacks the table. Replay 69/72 was measured before the fix.
Public corpora runner merged (tests/eval/CORPORA.md, qa/4.0/AUDITOR.md). Evaluation split, run once, candidate recall
after 0 executions: Spider .721, SParC .673, BIRD .613; after 1: .93-.94 (exact repetition, not transfer).
f4dec38: row order is kept while navigating (#168 stays open, never reproduced); STANDARD 493/0, installed VA 12/12.
Cold-start misses on public development BIRD analysed (CORPORA.md): no provider change justified.
Open: #168, #164, #156, #158 checklist, #157 installed, unavailable-from-startup, native comparison, 4.0 PR, review, gates.
Open PRs awaiting review: #137 #138 #141 #144 #150 #151.
