# Current checkpoint

- Branch `dev/3.0.0`; verify with `git rev-parse HEAD` and `git ls-remote origin refs/heads/dev/3.0.0`.
- **3.0.0 Beta 1** (`Bundle-Version 3.0.0.v202612031830-beta1`): release ZIP SHA-256 `4afaece2849eb121177f223fc9e29cc5e6172df8847d5d1ddf7449f41273c0b4`; built at `675dafc`, code unchanged since. Evidence: PROGRESS 2026-12-03 "3.0.0 Beta 1 release candidate".
- Update site: `https://01zhas.github.io/dbeaver-sql-autocomplete/update/beta/` (stable channel appears with stable 3.0.0). Release procedure: [RELEASING.md](../../RELEASING.md); `packaging/release.py`.
- STANDARD on the exact ZIP: pass (JUnit 481/1 skipped/0; golden 380, 219/221). Lightweight editor BLOCKED on macOS (focus).
- Disposable DBeaver UI: update 3.0 → beta → test beta 2, 2.0 → beta via Install New Software, uninstall, rollback to 2.0; data preserved.
- Published 2026-12-03: pre-release `v3.0.0-beta.1` (main `f4f5c5b`), beta site on `gh-pages` `a4b2ead`; hosted JAR = ZIP plug-in (`0a90e37b…a38d`). Fresh install from the public URL verified headless (director); GUI fresh install pending (screen was locked).
- Owner install pending: owner's DBeaver still running (has `3.0.0.dev20261203d`). Guarded script `~/sqlghost-backups/install-3.0.0-beta.1.sh` (refuses while DBeaver runs; backup, update from site, verify), tested on a disposable copy.
- GitHub Actions blocked by an account billing lock; publish locally with `release.py site`.
- Feature freeze: corrections to existing contracts only. Issues #2, #4, #5, #6, #9, #10 stay open until owner acceptance; #3, #7, #8, #11 deferred.
- **Stop after Phase 4** (owner install of the beta) until the owner approves the beta. Phase 5 (Docker, JDBC, Linux mutations, JMH gate 12, memory, soak, holdout, audit) starts only after approval: [QUEUE.md](QUEUE.md).
- Known limitations: RELEASE-NOTES 3.0.0-beta.1. JMH gate 12 NOT RUN (aborted run, `AssertionError: Title`).
- Toolchain: CLAUDE.md. `./build.sh`; `QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast X`; `QA_ARTIFACT=<zip> ./test.sh standard`.
