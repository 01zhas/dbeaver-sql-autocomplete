# Release evidence — SQL Ghost Text 3.0.1 Beta 1

| Item | Value |
|---|---|
| Tag / label | `v3.0.1-beta.1` / `3.0.1-beta.1` (pre-release) |
| Bundle-Version | `3.0.1.v202612041014-beta1` |
| Tested tree | `f58453b` on `dev/3.0.0`; later commits up to `371434f` change only the QA checklist and setup script |
| Main / tag | tracking PR #60 merged as `f5c0170` (tree equals `dev/3.0.0`); annotated tag `v3.0.1-beta.1` → `f5c0170` |
| ZIP | `sql-ghost-text-3.0.1-beta.1-p2.zip`, SHA-256 `219a7c7c6d76e2c64b7fb96fe8570d253c502ba3e31ac4bb0327642587b96f2b` |
| Plug-in JAR | SHA-256 `766cbb4d5fc8126136ae76806862a6389ae0af0b5f9e0c07dea5239c878a154a` |
| Update site | `gh-pages` `b626746`: `update/releases/3.0.1-beta.1/`, listed on `update/beta/`; `update/stable/` still lists only 3.0.0 (timestamp change only) |

## Scope

#43 (competing column history), #17 (defined value abstentions), #7 (skipped obsolete metadata lookups). All three stay open until the owner's checklist ([MANUAL-ACCEPTANCE-3.0.1.md](../MANUAL-ACCEPTANCE-3.0.1.md)) passes.

## Verification (macOS arm64, JDK 21, DBeaver CE 26.2.5 plug-ins)

- STANDARD on the exact ZIP: exit 0; JUnit 481 passed, 0 failed; golden 0/258 incorrect, recall 220/221; lightweight editor tier and picker metadata probe passed.
- Against 3.0.0: analytical-v1 precision 1.000 at 0, 1, 2, 3, 5, 10, 50 and 100 executions (3.0.0: 0.9545 from 3), coverage, correct characters and savings unchanged; golden verbose report identical; public-v1-extended open-test identical to Beta 4.
- Picker probe: with 100 candidates and 300 ms JDBC, 10 rapid moves with details open take P50 655 ms (3.0.0: 3690 ms, fails the probe bound); F2 cold ≈ one lookup.
- Headless P2 in a disposable DBeaver 26.2.5 copy: 3.0.0 → beta from the ZIP, rollback to 3.0.0 from the 3.0.0 ZIP, and 3.0.0 → beta through the public `update/beta/` channel; each rc=0 with exactly one `dev.sqlghost.dbeaver` bundle; installed and hosted JARs equal the ZIP's.
- History, journal and preference code (`HistoryFile`, `PredictionHistoryFile`, `SqlHistory`, `FeedbackCollector`, `GhostPreferences`) unchanged since `v3.0.0`.
- Release assets re-downloaded and verified with `shasum -c`.

## Not verified

Owner GUI checklist (pending), CT-138 heap checkpoints (#24, owner step), installed latency (#27), real JDBC beyond SQLite, Windows and Linux, CI (#19).
