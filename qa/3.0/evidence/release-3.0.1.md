# Release evidence — SQL Ghost Text 3.0.1 (stable, published 2026-12-04)

| Item | Value |
|---|---|
| Label | `3.0.1` (stable) |
| Bundle-Version | `3.0.1.v202612041024` |
| Tested tree | `6aca424` on `dev/3.0.0`; `git diff v3.0.1-beta.1 6aca424 -- src` is empty |
| ZIP | `sql-ghost-text-3.0.1-p2.zip`, SHA-256 `d244bebc16a47609ab91169f63bd42cb54edf20d572bad119ae742e40b437201` |
| Installed plug-in JAR | SHA-256 prefix `28eae22ae9f07497` (equals the JAR in the ZIP) |

## Owner acceptance

The owner accepted 3.0.1 Beta 1 as a whole and asked to prepare the stable release ([DECISIONS.md](../DECISIONS.md)). Individual MB-01..MB-05 results were not returned. The owner explicitly authorized publication of stable 3.0.1 on 2026-12-04 ([DECISIONS.md](../DECISIONS.md)).

## Verification (macOS arm64, JDK 21, DBeaver CE 26.2.5 plug-ins)

- STANDARD on the exact ZIP: run 1 exited 1 when only the lightweight editor tier timed out on its first preview while other jobs were running (registered as #61; JUnit 481/0 and golden 0/258 passed in that run). Run 2 with no concurrent load: exit 0; JUnit 481/0; golden 0/258 incorrect, recall 220/221; editor tier and picker probe passed.
- Headless P2 in a disposable DBeaver copy (uninstall + install form): 3.0.1 Beta 1 → 3.0.1, rollback to 3.0.0, 3.0.0 → 3.0.1; each rc=0 with exactly one `dev.sqlghost.dbeaver` bundle.
- Data compatibility: history, journal and preference code unchanged since `v3.0.0`.

## Not verified

Owner per-check results, installed F2 timings (#7), CT-138 memory checkpoints (#24), installed latency (#27), real JDBC beyond SQLite, Windows and Linux, CI (#19).

## Publication

- Annotated tag `v3.0.1` on `6aca424` (an ancestor of `main`); GitHub release `v3.0.1`, not a pre-release, marked Latest, with the exact ZIP and `SHA256SUMS.txt` from `build/release/3.0.1/` (no rebuild). Downloaded assets: `shasum -c` OK.
- `gh-pages` `368fc34`: `update/releases/3.0.1/` added; `update/stable/` = 3.0.0, 3.0.1; `update/beta/` = every release including 3.1.0-beta.1. No existing release directory changed.
- No 3.1.0 code is in the tag or the artifact: `git diff v3.0.1-beta.1 v3.0.1 -- src` is empty.

## Post-publication channel verification (public URLs, disposable DBeaver copy, P2 director uninstall + install form)

- `update/stable/` lists exactly 3.0.0.v202612040808 and 3.0.1.v202612041024 (no pre-releases). `update/beta/` lists every release; 3.0.1.v202612041024 sorts above 3.0.1.v202612041014-beta1 and below 3.1.0.v202612041042-beta1.
- 3.1.0-beta1 → stable channel: 3.0.1 (rc=0). 3.0.1 → 3.0.0 rollback (rc=0). 3.0.0 → stable channel: 3.0.1 (rc=0). 3.0.1 → beta channel: 3.1.0-beta1 (rc=0). Each with exactly one `dev.sqlghost.dbeaver` bundle.
- Installed 3.0.1 JAR SHA-256 `28eae22ae9f07497…dc2a` = hosted JAR = JAR in the released ZIP.
