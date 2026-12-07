# 4.0 checkpoint

Branch `feat/4.0-recommendation-engine` (from `integration/3.3.1`, PR #141). Owner brief: coherent recommendation
system, measured against `BASELINE.md`; no stable release without approval; unreviewed work is not merged.
Private workload SQL is never committed: use the synthetic fixture.

Done: stateful replay and baseline; #154 (known names answer table lookups) - VA-WL misses 33 -> 22 of 72.
Active subagents (own branch each; lead integrates after verifying): feat/4.0-parens (GhostTextAddIn: `lower(r.` miss),
feat/4.0-cold (grammar/functions without history), feat/4.0-ranking (document-aware rank), feat/4.0-persist-starrocks,
feat/4.0-measure (document growth, learning, restart), plus a read-only review of #154.
Lead next: integrate, re-measure VA-WL, then orchestration/common candidate model, slow-database profiles, native
comparison, restart persistence, STANDARD on the integrated head.
Open PRs awaiting review: #137 #138 #141 #144 #150 #151. STANDARD not yet run on `b0240ba` (#147).
