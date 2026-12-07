# 4.0 checkpoint

Branch `feat/4.0-recommendation-engine` (from `integration/3.3.1`, PR #141). Owner brief: coherent recommendation
system, measured against `BASELINE.md`; no stable release without approval; unreviewed work is not merged.
Private workload SQL is never committed: use the synthetic fixture.

Merged into this branch: replay and baseline; #154 (known names, case-keeping drivers); grammar/function suggestions;
StarRocks persisted metadata (#157); parentheses/linked-mode edits; familiarity ranking; learning (#155, #156 partial);
inline continuation beside an open automatic list (#120).
Evidence (single local StarRocks run each, synthetic replay, `score.py <logdir>`): v3.3.0 39/72 useful, 4.0 head 69/72
(68 with list rank <= 10); the 3 misses are values inside a string literal. Warm ~0-50 ms, cold ~240 ms; no percentiles.
FAST passes; STANDARD running on the head.
Lead next: installed checks (VA-139/140/142/143/120, #157), restart persistence, slow-database profiles, document
growth installed, holdout workload, percentiles, native comparison, common candidate model and shared ranking,
orchestrator extraction, diagnostics, TO-BE UML and report.
Open PRs awaiting review: #137 #138 #141 #144 #150 #151.
