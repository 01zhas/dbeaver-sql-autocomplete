# 4.0 checkpoint

Branch `feat/4.0-recommendation-engine` (from `integration/3.3.1`, PR #141). Owner brief: coherent recommendation
system, measured against `BASELINE.md`; no stable release without approval; unreviewed work is not merged.
Private workload SQL is never committed: use the synthetic fixture.

**Current (2026-12-11).** Merged since beta.6 (5342d10): analytical snippets (#138 port), dialect gaps (#181-#183, partly
open), SUM ranking (#195), recording opt-out checks (#187). STANDARD 494/0; installed pass 19/19 plus VA-187 alone
(it needs its own instance), replay 69/72, VA-152D, VA-158; flicker one "Tab inserts exactly the painted ghost" in 1 of 3
runs (#188, recheck before the next beta). Running: Workstream H personalization (feat/4.0-personalization). Open: #194.

**Earlier (2026-12-10).** 4.0.0-beta.6 published as a pre-release at 839c6db (evidence/release-4.0.0-beta.6.md);
#148, #189, #186 closed. Next, owner priority order: dialect intelligence, smart snippets (port PR #138),
personalization, recommendation-engine optimization (Epic #152 closure roadmap). Open follow-ups: #185, #188, #190,
#191, #192. Oracle server testing still needs the owner's licence approval. No stable release without approval.

**Earlier (2026-12-09).** 4.0.0-beta.4 published as a pre-release at 6ff6783 (evidence/release-4.0.0-beta.4.md). Earlier: 4.0.0-beta.3 published as a pre-release at 4ee3fbf (evidence/release-4.0.0-beta.3.md); 3.3.0
stays latest; nothing merged to main. Next phase: PHASE2.md (workstreams A-H).
Since beta.3 on this branch: StarRocks dialect step (#181, #182 remain), #170 role gaps (installed role check 10/10;
uncertain role stores and shows nothing; SQL Server REVERT open), #172 limits measured and kept (differential test),
#179 cut replay marked unfinished (inferred cause, not reproduced). STANDARD 493/0, flicker 84/0 on the latest commit;
VA 14/14 before the #179 change.
PostgreSQL words integrated (window functions stay behind OVER, QA-DBK-007..009); one earlier flicker run had a single
extra generation in `rapid` (#179), three later runs 84/0. Workstream G: licences and frozen partition in
qa/research/pretraining-sources.md and tests/eval/partition*; nothing trained.
Pretrained dialect prior (PostgreSQL, StarRocks) integrated: reorders keyword/function candidates only, held-out top-1
+3-4 points, ghosts unchanged (qa/research/pretrained-prior/RESULT.md); STANDARD 493/0, flicker 84/0, VA 14/14.
Next: measure whether DBeaver's real keyword lists cause the #183 false positives; Oracle (#182); structural patterns
(G); then H. These dialect and prior gains are headless, not installed. Blocked: Codex review of #171, auditor's
sealed holdout.

After beta.4: #158 shape transfer integrated (two-execution rule kept; headless only; STANDARD 493/0); #164 measured:
plug-in per-key cost is flat to 30k lines, the stall is DBeaver's (MEASUREMENTS.md). Possible later: Familiarity off the
UI thread (about 1 ms per refresh).

Execution index since 2026-12-09: Epic #152 "Final 4.0.0 closure roadmap"; phase table at the end of PHASE2.md.
beta.5 artifact built from ec2048795cfef9f757fa1e7dc62c5684d7eb5c57; next action: installed gates, then publish.

State 2026-12-10 01:00 (+05): beta.5 published (ec20487). Local/pushed head of feat/4.0-recommendation-engine includes Oracle, structural
precision, session scope, #186 selection fixes, #170 race fix and the #148 fix. Next beta is blocked on #148 (dismissal latency),
#186 (370f89a local on the agent's worktree: probe waits for the popup to be shown and active; 11 of 20 fresh runs, rest pending) and
#189 (d6c7bc8, 873b1dc on origin: owner review asks for ownership-aware bounded cleanup, 10k/30k/100k matrix). The #148 and #189
agents stopped on the account's 5-hour rate limit (reset 05:30 Asia/Almaty); resume them with SendMessage after that. The #189
agent's two installed VA-189 probes (g189d, r189d) still run and hold the installed-run lock (lock-installed in the scratchpad).
Next action: after the limit resets, resume #148 and #189 agents, let the #186 agent finish its 20 of 20, then verify the integrated
candidate (FAST, STANDARD, 12 fresh installed passes, 3 strict flicker runs, role isolation, replay, install/upgrade/rollback).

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
