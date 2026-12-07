# 4.0 checkpoint

Branch `feat/4.0-recommendation-engine` (from `integration/3.3.1`, PR #141). Owner brief: coherent recommendation
system, measured against `BASELINE.md`; no stable release without approval; unreviewed work is not merged.
Private workload SQL is never committed: use the synthetic fixture.

Done: stateful replay and baseline.
Next: (1) known names across cache buckets, (2) list while typing a qualified name, (3) re-measure VA-WL,
(4) cold functions/keywords, (5) persistent metadata for StarRocks, (6) shared ranking, (7) learning, growth, slow DB.
Not started: modules beyond the table in `ARCHITECTURE.md`, slow profiles, document growth, restart persistence,
native comparison.
Open PRs awaiting review: #137 #138 #141 #144 #150 #151. STANDARD not yet run on `b0240ba` (#147).
