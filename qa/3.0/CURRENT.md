# Current checkpoint

- Branch `dev/3.0.0`; verify with `git rev-parse HEAD` and `git ls-remote origin refs/heads/dev/3.0.0`.
- **Owner order 2026-12-04 (latest):** continuous beta releases (AGENTS.md "Continuous beta releases"): process issues, publish verified packages as beta.N without asking, close completed issues, never stable without approval, never the owner's DBeaver. #19 billing deferred. Every unresolved defect becomes a GitHub Issue (AGENTS.md).
- **Published:** 3.0.0 Beta 2 (`3.0.0.v202612040440-beta2`, `main` `63aee19`, tag `v3.0.0-beta.2`, tested tree `a07e0e6`), ZIP SHA-256 `0783d9dc…db38`, plug-in JAR `b344a009…bc78`, beta channel `gh-pages` `ec659d8`; closed #10, #13, #16. Earlier: 3.0.0 Beta 1 (`3.0.0.v202612031830-beta1`, `main` `f4f5c5b`, tag `v3.0.0-beta.1`), ZIP SHA-256 `4afaece2…c0b4`, plug-in JAR `0a90e37b…a38d`; beta site `https://01zhas.github.io/dbeaver-sql-autocomplete/update/beta/` (`gh-pages` `a4b2ead`). Immutable; never rebuild or replace.
- **After Beta 2 (not released, PR #39):** #36 ungrouped SELECT expressions at GROUP BY (`27c30dc`); #37 JOIN row-multiplication note (`0c4b90c`).
- **Gates:** 12 engine PASS headless (JMH `ba4eaa2`, worst P95 4.82 ms), installed latency NOT RUN (#27). STANDARD on the Beta 2 ZIP (`a07e0e6`): JUnit 481/0 failed, golden 380 / 0 hallucinations, editor tier BLOCKED (#21).
- **Next:** #33 remainder (ambiguous columns, empty slot, measurements), #30 remainder (day range, SQLite storage, Docker verification), #34 remainder; Docker/GUI items when unblocked.
- **Blockers:** Docker engine returns HTTP 500 while the screen is locked (Desktop backend up, engine not); GUI checks need the screen unlocked; GitHub Actions billing lock (#19); independent holdout, audit and five users need external people.
- Gates: [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md). Queue: [QUEUE.md](QUEUE.md). Release procedure: [RELEASING.md](../../RELEASING.md).
- Toolchain: CLAUDE.md. `./build.sh`; `QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast X`; `QA_ARTIFACT=<zip> ./test.sh standard`; `DBEAVER_DIR=/Applications/DBeaver.app/Contents/Eclipse ./qa/benchmark.sh performance` (read-only plugins).
