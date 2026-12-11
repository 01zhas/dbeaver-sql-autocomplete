# Current checkpoint (2026-12-07)

- Branches: `main` (stable), `develop`, `gh-pages`; temporary issue branches only (AGENTS.md "Branches"). PR #126 (`feat/123-analytical-templates`, Codex) is open and untouched.
- **Stable: SQL Ghost Text 3.3.0** (tag `v3.3.0`, main `3eb74a4`, Bundle `3.3.0.v202612062009`): https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.3.0. Assets: Standard ZIP, Portable ZIP, `SHA256SUMS.txt` (hashes in [release-3.3.0.md](evidence/release-3.3.0.md)). Stable P2 channel lists 3.3.0.
- **3.3.0 was published on the owner's one-time exception** ([DECISIONS.md](DECISIONS.md) 2026-12-07): no Codex review of the final candidate (#128), no final-SHA nightly or benchmark rerun (#129), no desktop acceptance (#133). Permanent gates are unchanged for later releases.
- **Merging now:** `qa/agents/merge-gate.sh` needs Codex acceptance; Codex review quota is exhausted (#128). GitHub Actions works again. Open PRs, labelled `review: codex`, none merged:
  - #141 `integration/3.3.1` (`e532050`): #139 #140 #142 #143, plus #146 inline text beside the automatic list and #148 swallowed Enter. STANDARD on `49354fb`; installed VA-139/140/142/142H/142D/143/120 on PostgreSQL; earlier four checks also on MySQL, SQLite, StarRocks via the MySQL driver (#104).
  - #138 `feat/123-templates-on-3.3.0`: stacked on #141 (merged in); every PostgreSQL template (12) verified installed, linked repeats and one Undo included (#125).
  - #137 `chore/136-ci-efficiency`: regression job median 174 s (6 runs) vs 265 s (50 runs); same 492 tests, once.
  - #144 `test/130-hint-differential`: permanent-hint differential test, no violation on SQLite, PostgreSQL, MySQL.
  - #150 `fix/mutation-42`: MUT-42 applies and is killed again (#149).
- **Nightly on `v3.3.0`** (47769328491) finished: only the mutation step failed (#132 survivors, #149). Soaks, memory, integration, PIT passed.
- **Next:** independent review (#128), #104 native StarRocks driver, #129 benchmark on a quiet host, #147 ranking, #132. `develop` requires the `regression` check: checkpoints go through a PR (currently #137).
- **Open follow-ups from 3.3.0:** #128 independent review, #129 final-SHA nightly and benchmark, #130 differential test of the permanent-hint registry, #131 savepoint-aware rollback, #132 equivalent mutants MUT-27/48/49, #133 desktop acceptance, #136 CI efficiency.
- **Still open from earlier milestones:** #7 (lazy metadata details benchmark), #87 and #82 (installed four-arm benchmark, StarRocks #104), #113 (slow native parameter highlighting investigation), CI/QA infrastructure (#19 #21 #22 #27 #61 #65 #70 #74 #81 #101 #104 #105 #110 #115 #117).
- **Accepted limitations (owner, 2026-12-07):** #23 Gate 10 G=0.135, #24 upstream editor retention, #72 `-clean`, StarRocks coverage; historical manual acceptance waived.
- **Benchmark evidence validity:** the 100k-table report ([benchmark-3.3.0-scale100k.md](evidence/benchmark-3.3.0-scale100k.md)) is for ZIPs built from `c4d0e94`; any change under `src/` that touches metadata, completion or snippet paths invalidates it for release use.
- **Release procedure:** [RELEASING.md](../../RELEASING.md), including the main-into-develop sync (`merge -s ours`, merge commit) before the release PR.
- Toolchain: CLAUDE.md. `./build.sh`; `QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast X`. Gates: [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md); queue: [QUEUE.md](QUEUE.md).
