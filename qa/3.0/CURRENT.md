# Current checkpoint (2026-12-07)

- Branches: `main` (stable), `develop`, `gh-pages`; temporary issue branches only (AGENTS.md "Branches"). PR #126 (`feat/123-analytical-templates`, Codex) is open and untouched.
- **Stable: SQL Ghost Text 3.3.0** (tag `v3.3.0`, main `3eb74a4`, Bundle `3.3.0.v202612062009`): https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.3.0. Assets: Standard ZIP, Portable ZIP, `SHA256SUMS.txt` (hashes in [release-3.3.0.md](evidence/release-3.3.0.md)). Stable P2 channel lists 3.3.0.
- **3.3.0 was published on the owner's one-time exception** ([DECISIONS.md](DECISIONS.md) 2026-12-07): no Codex review of the final candidate (#128), no final-SHA nightly or benchmark rerun (#129), no desktop acceptance (#133). Permanent gates are unchanged for later releases.
- **Merging now:** `qa/agents/merge-gate.sh` needs Codex acceptance; Codex review quota is exhausted (#128). GitHub Actions works again. Open PRs, labelled `review: codex`, none merged:
  - #141 `integration/3.3.1`: #139 casing, #140 type icons and partition keys, #142 snippet Undo, #143 list before FROM. STANDARD on `e23dc77`; installed VA-139/140/142/143 on PostgreSQL, MySQL, SQLite, and StarRocks through the MySQL driver (native StarRocks provider not verified, #104).
  - #138 `feat/123-templates-on-3.3.0`: templates execute on four engines; installed VA-125 passes merged with #141 (CASE template only). Needs the #142 fix (merge/rebase after #141).
  - #137 `chore/136-ci-efficiency`: duplicate acceptance run removed (regression job 2m45s, was 4m21s to 4m55s); JUnit jars cached and retried after Maven 429.
- **Running:** nightly on `v3.3.0`, run 47769328491 (#129).
- **Next:** independent review (#128), nightly result, #130, #129 benchmark on a quiet host, #104 native StarRocks driver. `develop` requires the `regression` check: checkpoints go through a PR (currently #137).
- **Open follow-ups from 3.3.0:** #128 independent review, #129 final-SHA nightly and benchmark, #130 differential test of the permanent-hint registry, #131 savepoint-aware rollback, #132 equivalent mutants MUT-27/48/49, #133 desktop acceptance, #136 CI efficiency.
- **Still open from earlier milestones:** #7 (lazy metadata details benchmark), #87 and #82 (installed four-arm benchmark, StarRocks #104), #113 (slow native parameter highlighting investigation), CI/QA infrastructure (#19 #21 #22 #27 #61 #65 #70 #74 #81 #101 #104 #105 #110 #115 #117).
- **Accepted limitations (owner, 2026-12-07):** #23 Gate 10 G=0.135, #24 upstream editor retention, #72 `-clean`, StarRocks coverage; historical manual acceptance waived.
- **Benchmark evidence validity:** the 100k-table report ([benchmark-3.3.0-scale100k.md](evidence/benchmark-3.3.0-scale100k.md)) is for ZIPs built from `c4d0e94`; any change under `src/` that touches metadata, completion or snippet paths invalidates it for release use.
- **Release procedure:** [RELEASING.md](../../RELEASING.md), including the main-into-develop sync (`merge -s ours`, merge commit) before the release PR.
- Toolchain: CLAUDE.md. `./build.sh`; `QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast X`. Gates: [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md); queue: [QUEUE.md](QUEUE.md).
