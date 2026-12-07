# 4.0 checkpoint

Branch `feat/4.0-recommendation-engine` (from `integration/3.3.1`, PR #141). Owner brief: coherent recommendation
system, measured against `BASELINE.md`; no stable release without approval; unreviewed work is not merged.
Private workload SQL is never committed: use the synthetic fixture.

Merged into this branch: replay and baseline; #154 known names (+ review fixes); grammar/function suggestions without
history (feat/4.0-cold); StarRocks persisted metadata and per-session identity (#157, feat/4.0-persist-starrocks);
growth and learning measurements. FAST unit suites pass on the merge; STANDARD and installed replay not yet run on it.
Ready, not merged: feat/4.0-ranking (needs 4 call-site lines in GhostTextAddIn, after feat/4.0-parens).
Active agents (resumed after a usage limit): feat/4.0-parens, feat/4.0-learning (#155 #156), security review of 9ad70f8.
Lead next: integrate, VA-WL, STANDARD; then common candidate model and shared ranking, slow-database profiles,
restart check, native comparison, #157 installed acceptance.
Open PRs awaiting review: #137 #138 #141 #144 #150 #151. STANDARD not yet run on `b0240ba` (#147).
