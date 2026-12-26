# Current checkpoint (2026-12-26)

- 2026-12-26 learned-history cost and habits (refs #234): one-pass statement scan, newest-first load, rebuild once per 500 displaced rows, line history 5000 entries, habits at `SELECT |` and `SELECT p.`, fastutil removed. Fast tests, JUnit, Python and editor tiers passed locally; Windows and StarRocks not checked.
- 2026-12-17 cache latency follow-up (refs #214). Build 4.0.1.v202612170928. STANDARD passed. Installed CE 26.2.4 on Linux with SQLite restored saved hints before remote validation after restart. Windows field verification remains open. See DIAGNOSTICS-WINDOWS.md for slowMs.
- 2026-12-17 lookup persistence (#214 follow-up). Closing a context keeps shared and disk hints. Preload on editor and context open. MetadataEngineTest passed on 4.0.1.v202612170901. Both standalone and Platypus P2 installed on disposable CE 26.2.4. Windows field verification pending.
- Branches: `main` (stable), `develop` (renamed from `dev/3.0.0` on 2026-12-05), `gh-pages`; temporary issue branches only (AGENTS.md "Branches"). Verify with `git rev-parse HEAD` and `git ls-remote origin refs/heads/develop`.
- **Stable: SQL Ghost Text 4.0.0** (2026-12-11, tag on `main` 10b5f42, owner one-time exception from Codex review, [evidence](evidence/release-4.0.0.md)). Not included: PR #198 (shipped only in 4.0.0-beta.6.1; needed before the next stable to avoid losing the keyword case setting). Older entries below are history.
- **2026-12-14 Search Everywhere (#209) + catalog snapshot (#208):** inside SGT, flat classes `Search*.java`, snapshots in `<state>/catalog/`. Root cause of "metadata not kept across restarts": persistence only for PostgreSQL, table names admitted by use (see #208). Completion on the snapshot for other dialects is open under #158. Checked in DBeaver 26.2.4/SQLite under Xvfb; STANDARD not run yet.
- **Backlog = GitHub milestones** ([ROADMAP.md](../../ROADMAP.md)). Releases: betas `X.Y.Z-beta.N`, UTC qualifiers, STANDARD on the exact ZIP, offline-check + provider-crash-check on the exact ZIP. Every stable needs owner approval.
- **Baseline numbers (3.2.5):** STANDARD JUnit 492/0 (1 skipped), golden 0/254 incorrect, recall 218/219, useful 1496; Gate 10 not met (#23).
- **3.2.5 content:** #89 exclusive provider, #88 welcome/preferences, #91 portable offline ZIP (`release.py` writes it; standalone archives discontinued, #94 closed), #92 in-memory suppression, #93 override notice, #99 recovery after a lost connection, 3.2.0 context (#8 #30 #38 #55 #68), experimental index (#83 #85 #86, off by default).
- **Owner checklist** [MANUAL-ACCEPTANCE-3.2.5.md](MANUAL-ACCEPTANCE-3.2.5.md) VA-00..06 + PV-01..07 on the released 3.2.5 (pending; #88 #89 and the 3.2.0 issues stay open until results).
- **3.3.0 consolidation (owner order 2026-12-07, tracking #121):** one branch `integration/3.3.0` (develop + issue branches #73 #112 #68 #44 #28 #72 #86 #85 #103 #106 #70 #109 + #120, #87 report fix, CI Xvfb fix, docs #114) and ONE acceptance PR; #116 archived (`archive/fix/115-execution-leases`). Pending: isolated STANDARD (`qa/isolated/standard.sh <ref>`), benchmark recovery (stage2-repeat interrupted at ~17/20 slow/critical passes, rerun only missing), installed checks, Codex acceptance, beta. Not run on the owner's Mac: GUI tiers.
- **Running / next:**
  - Run A (PostgreSQL 10k, 8 profiles) done: screening only, [run-a-scale-10k-screening.md](evidence/bench/run-a-scale-10k-screening.md); found and fixed probe defects (`0edb988`), #103 request volume.
  - Stage 2 screening done (PostgreSQL 1k/100k/1M; StarRocks blocked #104): [stage2-screening.md](evidence/bench/stage2-screening.md).
  - Stage 2 repeated runs were killed externally mid-run (`build/slowdb/bench/stage2-repeat/sqlghost_scale_100k`); recover valid passes with the fixed `report.py` (#87), rerun only the missing. No P95 from < 20 samples.
  - #103 fix on develop (3543727): installed check with `tests/ui/MetadataCallTrace.java` after the runs.
  - Release asset contract (#100): `release.py` Standard + Portable + SHA256SUMS from the next release; Standard channel-update check in a networked container after Run A.
  - Download history: `packaging/download_stats.py`, `packaging/update-download-stats.sh` (local, while #19 blocks Actions), `.github/workflows/download-stats.yml`; data in gh-pages `stats/`.
- **Open defects:** #101 intermittent provider probe under load; #72 `-clean`; #65; #21 macOS focus.
- **Slow-database environment:** `qa/slowdb/slowdb.sh` (Toxiproxy + metaproxy + PostgreSQL/StarRocks, profiles local…unavailable), `bench.sh`, `report.py`, `drop-check.sh`; catalogs `sqlghost_scale_{1k,10k,100k,1m}`.
- **Blockers:** owner desktop/DBeaver off-limits (isolated Docker instances are authorized, AGENTS.md); Actions billing (#19, deferred); independent holdout/audit/five users need external people.
- Gates: [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md). Queue: [QUEUE.md](QUEUE.md). Release procedure: [RELEASING.md](../../RELEASING.md).
- Toolchain: CLAUDE.md. `./build.sh`; `QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast X`; `QA_ARTIFACT=<zip> POSTGRES_URL=jdbc:postgresql://…/acceptance?user=agent ./test.sh standard`; `./test.sh editor`.

## Implementation first, verification last (owner order 2026-12-06)
- Cloud/orchestration work suspended (#115, #117; PR #116 open, unmerged). Gate fallback proposal awaits the owner on #110. Cloud branches archived as `archive/ccr-a75fe473-*` tags.
- **Implemented, awaiting final verification** (issue branches, merged without conflicts on `integration/3.3.0`; no PR gate yet): #85 queue bound (PR #118), #103 facts retry (PR #119), #73 quoted names (`feat/73-…`), #112 created tables (`feat/112-…`), #68 deliberate schema discovery (`feat/68-…`), #44 multiline preference default on (`feat/44-…`), #28 SQL snippets (`feat/28-…`), #72 cache-install warning (`fix/72-…`), #86 saved names in automatic lists (`feat/86-…`), test fixes #106/#70/#109 (PRs #107 #108 #111).
- **Not implemented yet:** #113 (investigation, needs the slow profile), #85 rest (TTL adaptation, StarRocks fixtures), #23 gate 10 (re-measure with multiline on), #87 (benchmark = verification).
- **Verified so far:** fast targeted tests only. Final phase (after `bfb3dt7gu` repeated benchmark ends; machine must stay quiet): STANDARD in the Linux/Xvfb container (never the Mac GUI tier), installed checks per issue, benchmark reports, mutation, soak, Codex audit, then 3.3.0 beta.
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

- Release review #222 follow-up on fix/208-release-validation. See qa/3.0/evidence/release-4.0.2.md for the replacement candidate and regression scope.

- Search Everywhere update for #208 and #222. Native templates, active datasource ranking, lexical DDL indexing and bracket labels. See release-4.0.2.md.
