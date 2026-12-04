# Current checkpoint

- Branch `dev/3.0.0`; verify with `git rev-parse HEAD` and `git ls-remote origin refs/heads/dev/3.0.0`.
- **Stable baseline: SQL Ghost Text 3.1.0** (published 2026-12-04 on owner authorization). Bundle `3.1.0.v202612041202`, ZIP SHA-256 `dd36c8f7…e8214`, JAR `6301f038…`. Evidence: [release-3.1.0.md](evidence/release-3.1.0.md). Regression comparisons use this artifact. 3.0.1 (`d244bebc…7201`, [evidence](evidence/release-3.0.1.md)), 3.0.0 and all betas stay immutable; 3.1.0 Beta 2 was never published.
- **Backlog = GitHub milestones** ([ROADMAP.md](../../ROADMAP.md)): 3.0.1 (#43 → #17 → #7 → #24), 3.1.0 (#6, #23, #33, #34, #50, #54), 3.2.0 (#8, #30, #32, #38, #55), 3.3.0 (#44, #28), Continuous QA (#21, #22, #27; #19 deferred).
- **Releases:** betas `3.0.1-beta.N`, `3.1.0-beta.N`, … (no more 3.0.0 betas), UTC qualifiers, STANDARD on the exact ZIP. Every stable needs a new owner approval. One batched owner GUI checklist per milestone candidate (`qa/acceptance/setup-acceptance.sh`, update its candidate constants).
- **3.1.0 baseline numbers:** STANDARD JUnit 490/0, golden 0/254 incorrect, recall 218/219, useful 1496; public-v1 identical to Beta 4; analytical frozen S 0.1505 (G 0.088), values-on S 0.1438 (G 0.092, separate); Gate 10 not met (#23).
- **3.1.0 content:** #54, #34, #33, #50 (value replay, default on, Preferences switch), #64 (CT-044 revised: contested replay stops at the shared part). Owner checklist [MANUAL-ACCEPTANCE-3.1.0.md](MANUAL-ACCEPTANCE-3.1.0.md) MC-01..05 pending on stable 3.1.0. #7, #24, #61, #65 stay open.
- **Active:** milestone 3.2.0: #55 implemented (40fc0fb, owner check MC-01 in [MANUAL-ACCEPTANCE-3.2.0.md](MANUAL-ACCEPTANCE-3.2.0.md)); next #30, #32 (#8, #38 blocked); then 3.3.0 → 4.0.0 per ROADMAP.
- **Blockers:** owner runs all GUI checks (never request screen control); Docker engine hangs (#21, gate 14); Actions billing (#19, deferred); independent holdout/audit/five users need external people.
- Gates: [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md). Queue: [QUEUE.md](QUEUE.md). Release procedure: [RELEASING.md](../../RELEASING.md).
- Toolchain: CLAUDE.md. `./build.sh`; `QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast X`; `QA_ARTIFACT=<zip> ./test.sh standard`; `./test.sh editor`.
