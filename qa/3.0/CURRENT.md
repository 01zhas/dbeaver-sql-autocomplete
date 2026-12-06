# Current checkpoint

<<<<<<< HEAD
- Branch `dev/3.0.0` (to be renamed `develop` by the owner's branch-governance order, after 3.2.5 publication and the running benchmark); verify with `git rev-parse HEAD` and `git ls-remote origin refs/heads/dev/3.0.0`.
=======
- Branches: `main` (stable), `develop` (renamed from `dev/3.0.0` on 2026-12-05), `gh-pages`; temporary issue branches only (AGENTS.md "Branches"). Verify with `git rev-parse HEAD` and `git ls-remote origin refs/heads/develop`.
>>>>>>> work
- **Stable: SQL Ghost Text 3.2.5** (2026-12-05, owner-authorized publication before the extended performance research). Bundle `3.2.5.v202612050555`, P2 and portable ZIP SHA-256 `930be7d9…ab58`, JAR `95bf06a6…181e0f`. Evidence: [release-3.2.5.md](evidence/release-3.2.5.md). Previous stable 3.1.1 (`3.1.1.v202612041344`).
- **Backlog = GitHub milestones** ([ROADMAP.md](../../ROADMAP.md)). Releases: betas `X.Y.Z-beta.N`, UTC qualifiers, STANDARD on the exact ZIP, offline-check + provider-crash-check on the exact ZIP. Every stable needs owner approval.
- **Baseline numbers (3.2.5):** STANDARD JUnit 492/0 (1 skipped), golden 0/254 incorrect, recall 218/219, useful 1496; Gate 10 not met (#23).
- **3.2.5 content:** #89 exclusive provider, #88 welcome/preferences, #91 portable offline ZIP (`release.py` writes it; standalone archives discontinued, #94 closed), #92 in-memory suppression, #93 override notice, #99 recovery after a lost connection, 3.2.0 context (#8 #30 #38 #55 #68), experimental index (#83 #85 #86, off by default).
- **Owner checklist** [MANUAL-ACCEPTANCE-3.2.5.md](MANUAL-ACCEPTANCE-3.2.5.md) VA-00..06 + PV-01..07 on the released 3.2.5 (pending; #88 #89 and the 3.2.0 issues stay open until results).
- **Running / next:**
<<<<<<< HEAD
  - Benchmark Run A (PostgreSQL 10k, 8 profiles, 5 reps = screening only) in `build/slowdb/bench/sqlghost_scale_10k`; do not edit `qa/slowdb/*`, `qa/isolated/isolated.sh`, `inside.sh` or the probe while it runs.
  - Then two-stage benchmarks (#27 #85 #87): screening (1k/100k/1M, StarRocks; 2 reps) → repeated runs (100k slow profile, 10 restarts; 5 s responsiveness ×10; drop-check ×3). bench.sh needs `BENCH_OUT` and an iteration tag first. No P95/P99 claims from 5 repetitions.
  - Branch governance: inventory, preserve, delete redundant branches, rename `dev/3.0.0` → `develop`, settings, AGENTS/CLAUDE/CONTRIBUTING.
=======
  - Run A (PostgreSQL 10k, 8 profiles) done: screening only, [run-a-scale-10k-screening.md](evidence/bench/run-a-scale-10k-screening.md); found and fixed probe defects (`0edb988`), #103 request volume.
  - Stage 2 screening done (PostgreSQL 1k/100k/1M; StarRocks blocked #104): [stage2-screening.md](evidence/bench/stage2-screening.md).
  - Stage 2 repeated runs running: `build/slowdb/bench/stage2-repeat/sqlghost_scale_100k` (slow ×10, critical ×10 passes, then drop-check ×3; log `$S/stage2-repeat.log`). Keep the machine otherwise idle; do not edit `qa/slowdb/*`, `qa/isolated/*` or the probe. No P95 from < 20 samples.
  - #103 fix on develop (3543727): installed check with `tests/ui/MetadataCallTrace.java` after the runs.
  - Release asset contract (#100): `release.py` Standard + Portable + SHA256SUMS from the next release; Standard channel-update check in a networked container after Run A.
>>>>>>> work
  - Download history: `packaging/download_stats.py`, `packaging/update-download-stats.sh` (local, while #19 blocks Actions), `.github/workflows/download-stats.yml`; data in gh-pages `stats/`.
- **Open defects:** #101 intermittent provider probe under load; #72 `-clean`; #65; #21 macOS focus.
- **Slow-database environment:** `qa/slowdb/slowdb.sh` (Toxiproxy + metaproxy + PostgreSQL/StarRocks, profiles local…unavailable), `bench.sh`, `report.py`, `drop-check.sh`; catalogs `sqlghost_scale_{1k,10k,100k,1m}`.
- **Blockers:** owner desktop/DBeaver off-limits (isolated Docker instances are authorized, AGENTS.md); Actions billing (#19, deferred); independent holdout/audit/five users need external people.
- Gates: [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md). Queue: [QUEUE.md](QUEUE.md). Release procedure: [RELEASING.md](../../RELEASING.md).
- Toolchain: CLAUDE.md. `./build.sh`; `QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast X`; `QA_ARTIFACT=<zip> POSTGRES_URL=jdbc:postgresql://…/acceptance?user=agent ./test.sh standard`; `./test.sh editor`.
