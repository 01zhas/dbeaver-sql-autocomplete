# Release evidence — SQL Ghost Text 3.1.1-beta.1 (pre-release)

| Item | Value |
|---|---|
| Label | `3.1.1-beta.1` (pre-release, beta channel only) |
| Bundle-Version | `3.1.1.v202612041254-beta1` |
| Built tree | `ec2a08f` on `hotfix/3.1.1` (from `v3.1.0`; no 3.2.0 work) |
| ZIP | `sql-ghost-text-3.1.1-beta.1-p2.zip`, SHA-256 `1ccfd7f1df6427a2d5669748e8d0732d21880ce247bef84ced486b8a7552604b` |
| Plug-in JAR | SHA-256 prefix `fab9e55c3aa2bd15` |

## Purpose

Hotfix candidate for the owner-reported 3.1.0 identifier discovery regression (#69; #33, #35, #54 reopened; #68). Root cause: `GhostTextAddIn.refreshResolved` reset `automaticPickerRevision` after the qualifier-dot rule, so no other automatic list rule could fire.

## Verification (macOS arm64, JDK 21, DBeaver CE 26.2.5 plug-ins, no concurrent load)

- STANDARD with `QA_ARTIFACT` = the exact ZIP: exit 0; JUnit 490/0; golden identical to 3.1.0 (218/219, 0/254 incorrect, 1496 useful characters); automatic trace set 40/40, 0/21 unsolicited; editor tier passed.
- `DiscoveryEditorTest` (new, editor tier): the production `GhostTextAddIn` on a real JFace SourceViewer, typing through StyledText key events, SQLite metadata (main + attached `reporting`) through MetadataSuggestions/JdbcNames; workbench, editor site, data source container and execution-context shell faked. Fails on the released 3.1.0 JAR at `SELECT * FROM |`; 56 checks pass here. Warm key-to-visible-candidate P50 21.5 ms, P95 22.7 ms (n=20, budget 100 ms).
- P2 in a disposable copy: 3.1.0 → beta, rollback to 3.1.0 (stable channel), 3.1.0 → beta; rc=0 each; installed JAR = ZIP JAR. **The first upgrade left two `dev.sqlghost.dbeaver` bundles in bundles.info (#65 reproduced, intermittent); the two later swaps left one.**

## Not verified

Owner GUI checklist [MANUAL-ACCEPTANCE-3.1.1](../MANUAL-ACCEPTANCE-3.1.1.md) (DC-01..07); native DBeaver completion conflicts; PostgreSQL, MySQL, StarRocks (no servers); Windows and Linux; CI (#19). Issues stay open until the owner's results.

## Publication

- PR #71 (`hotfix/3.1.1` → `main`) merged with the Actions check failing at start-up (#19); annotated tag `v3.1.1-beta.1`; GitHub pre-release with the exact ZIP and `SHA256SUMS.txt` (downloaded: `shasum -c` OK). 3.1.0 stays Latest.
- `gh-pages` `7874661`: `update/releases/3.1.1-beta.1/` added to the beta channel only; `update/stable/` = 3.0.0, 3.0.1, 3.1.0. Hosted JAR = ZIP JAR (`fab9e55c…`).
- Public channels in the disposable copy: stable lists 3.0.0/3.0.1/3.1.0 (no beta); stable → 3.1.0, beta channel → 3.1.1-beta1, stable rollback → 3.1.0; rc=0, one bundle each.
