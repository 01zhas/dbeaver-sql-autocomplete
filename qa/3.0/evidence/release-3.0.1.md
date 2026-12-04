# Release evidence — SQL Ghost Text 3.0.1 (prepared, not published)

| Item | Value |
|---|---|
| Label | `3.0.1` (stable) |
| Bundle-Version | `3.0.1.v202612041024` |
| Tested tree | `6aca424` on `dev/3.0.0`; `git diff v3.0.1-beta.1 6aca424 -- src` is empty |
| ZIP | `sql-ghost-text-3.0.1-p2.zip`, SHA-256 `d244bebc16a47609ab91169f63bd42cb54edf20d572bad119ae742e40b437201` |
| Installed plug-in JAR | SHA-256 prefix `28eae22ae9f07497` (equals the JAR in the ZIP) |

## Owner acceptance

The owner accepted 3.0.1 Beta 1 as a whole and asked to prepare the stable release ([DECISIONS.md](../DECISIONS.md)). Individual MB-01..MB-05 results were not returned. **Publication (merge to `main`, tag `v3.0.1`, GitHub release, `update/stable/`) awaits the owner's explicit approval of this version.**

## Verification (macOS arm64, JDK 21, DBeaver CE 26.2.5 plug-ins)

- STANDARD on the exact ZIP: run 1 exited 1 when only the lightweight editor tier timed out on its first preview while other jobs were running (registered as #61; JUnit 481/0 and golden 0/258 passed in that run). Run 2 with no concurrent load: exit 0; JUnit 481/0; golden 0/258 incorrect, recall 220/221; editor tier and picker probe passed.
- Headless P2 in a disposable DBeaver copy (uninstall + install form): 3.0.1 Beta 1 → 3.0.1, rollback to 3.0.0, 3.0.0 → 3.0.1; each rc=0 with exactly one `dev.sqlghost.dbeaver` bundle.
- Data compatibility: history, journal and preference code unchanged since `v3.0.0`.

## Not verified

Owner per-check results, installed F2 timings (#7), CT-138 memory checkpoints (#24), installed latency (#27), real JDBC beyond SQLite, Windows and Linux, CI (#19).
