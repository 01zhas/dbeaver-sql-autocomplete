# 4.0 checkpoint

Branch `feat/4.0-recommendation-engine` (from `integration/3.3.1`, PR #141). Owner brief: coherent recommendation
system, measured against `BASELINE.md`; no stable release without approval; unreviewed work is not merged.
Private workload SQL is never committed: use the synthetic fixture.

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
Owner contract (#152): all modules and the editor wiring merged at 5b8edc1; ghost and list filter one snapshot; FAST passes.
Verifying now: isolated STANDARD, installed VA set and VA-WL/VA-HO replays against 1e29b94 (arm w2).
Risks to check installed: learned rows topping automatic lists (Enter), lists after a background hop, ghost cleared when
replay misses 20 ms, multi-value automatic list closing (unfiled). Editor still owns list opening and the exclusive
value/opening/remainder rows. Ranker weights untuned (inline floor .25). Knowledge gaps #166.
Then: delayed/unavailable DB with request counts (#162), update ARCHITECTURE.md with real boundaries and UML, 4.0 PR.
Open PRs awaiting review: #137 #138 #141 #144 #150 #151.
