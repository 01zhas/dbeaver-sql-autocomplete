# Current checkpoint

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
