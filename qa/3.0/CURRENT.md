# Current checkpoint

- Branch `dev/3.0.0`; verify with `git rev-parse HEAD` and `git ls-remote origin refs/heads/dev/3.0.0`.
- **Owner order 2026-12-04:** autonomous engineering loop (brief "Autonomous Engineering and Technical Debt Resolution Loop"). Do not install anything into the owner's DBeaver, do not wait for manual acceptance, do not publish a new beta or stable without authorization. Every unresolved defect becomes a GitHub Issue (AGENTS.md).
- **Published:** 3.0.0 Beta 1 (`3.0.0.v202612031830-beta1`, `main` `f4f5c5b`, tag `v3.0.0-beta.1`), ZIP SHA-256 `4afaece2…c0b4`, plug-in JAR `0a90e37b…a38d`; beta site `https://01zhas.github.io/dbeaver-sql-autocomplete/update/beta/` (`gh-pages` `a4b2ead`). Immutable; never rebuild or replace.
- **In development after Beta 1 (not released):** #13 remainder kept after → (`ba4eaa2`); #14 `⌘⌥П` binding (`151a9d9`); #33 automatic list at typed table/column names (`ce7faac`); #34 ORDER BY output aliases (`cfaef8c`); JOIN role/CTE and value tests (`71bbe71`). Installed checks pending for #13, #14, #33.
- **Gates:** 12 engine PASS headless (JMH `ba4eaa2`, worst P95 4.82 ms), installed latency NOT RUN (#27). STANDARD at `71bbe71`: JUnit 481/0 failed, golden pass, editor tier BLOCKED (#21).
- **Next:** #30 temporal values, #33 remainder (ambiguous columns, empty slot, measurements), #16, #11, #3; Docker/GUI items when unblocked.
- **Blockers:** Docker engine returns HTTP 500 while the screen is locked (Desktop backend up, engine not); GUI checks need the screen unlocked; GitHub Actions billing lock (#19); independent holdout, audit and five users need external people.
- Gates: [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md). Queue: [QUEUE.md](QUEUE.md). Release procedure: [RELEASING.md](../../RELEASING.md).
- Toolchain: CLAUDE.md. `./build.sh`; `QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast X`; `QA_ARTIFACT=<zip> ./test.sh standard`; `DBEAVER_DIR=/Applications/DBeaver.app/Contents/Eclipse ./qa/benchmark.sh performance` (read-only plugins).
