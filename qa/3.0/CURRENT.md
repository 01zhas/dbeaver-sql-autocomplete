# Current checkpoint

- Branch `dev/3.0.0`; verify with `git rev-parse HEAD` and `git ls-remote origin refs/heads/dev/3.0.0`.
- **Stable baseline: SQL Ghost Text 3.0.0** (released 2026-12-04 on owner approval). Bundle `3.0.0.v202612040808`, tag `v3.0.0` → `main` `aabee89`, tested tree `1de9c26`, ZIP SHA-256 `5951ec0e…6e60`, JAR `7d22b18d…0464`, `gh-pages` `346c052`. Evidence: [release-3.0.0.md](evidence/release-3.0.0.md). Immutable; all regression comparisons use this artifact. Betas 1–6 are immutable too (see PROGRESS).
- **Backlog = GitHub milestones** ([ROADMAP.md](../../ROADMAP.md)): 3.0.1 (#43 → #17 → #7 → #24), 3.1.0 (#6, #23, #33, #34, #50, #54), 3.2.0 (#8, #30, #32, #38, #55), 3.3.0 (#44, #28), Continuous QA (#21, #22, #27; #19 deferred).
- **Releases:** betas `3.0.1-beta.N`, `3.1.0-beta.N`, … (no more 3.0.0 betas), UTC qualifiers, STANDARD on the exact ZIP. Every stable needs a new owner approval. One batched owner GUI checklist per milestone candidate (`qa/acceptance/setup-acceptance.sh`, update its candidate constants).
- **3.0.0 baseline numbers:** STANDARD JUnit 481/0, golden 0/258 incorrect, recall 220/221, editor tier passed; public-v1 open-test identical to Beta 4; analytical warm coverage 0.826, S 0.140, G 0.083 (multiline flag: S 0.184, G 0.135), precision 1.000, exec ≥3 precision 0.95 (#43 R2).
- **3.0.1 progress:** #43 R2 fixed `1ebec1e` (analytical precision 1.000 at exec 0–100); #17 abstentions defined and tested `ba855cd`; #7 obsolete metadata requests skipped `1d2e069` (picker UI probe in editor tier); #24 needs an owner step (`qa/acceptance/ct138-heap.sh`), Docker hung. **Next:** 3.0.1-beta.1 candidate + batched checklist.
- **Blockers:** owner runs all GUI checks (never request screen control); Docker engine hangs (#21, gate 14); Actions billing (#19, deferred); independent holdout/audit/five users need external people.
- Gates: [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md). Queue: [QUEUE.md](QUEUE.md). Release procedure: [RELEASING.md](../../RELEASING.md).
- Toolchain: CLAUDE.md. `./build.sh`; `QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast X`; `QA_ARTIFACT=<zip> ./test.sh standard`; `./test.sh editor`.
