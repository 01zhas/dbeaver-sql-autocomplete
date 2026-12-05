# Release evidence — 3.2.5 Beta 2

**State:** Automated tests passed; automated acceptance passed (isolated), Linux GTK, 2026-12-05. Owner GUI acceptance on macOS: [MANUAL-ACCEPTANCE-3.2.5.md](../MANUAL-ACCEPTANCE-3.2.5.md) (PV-01..04), pending. A stable release needs the owner's approval.

## Artifacts

| Item | Value |
|---|---|
| Bundle | `3.2.5.v202612042304-beta2` |
| P2 ZIP | `sql-ghost-text-3.2.5-beta.2-p2.zip`, SHA-256 `2fe5325a7808a9963d5418a09aa5b139d290c64f1368cef9aed43ec8a39f64d8` |
| Plug-in JAR in the ZIP | SHA-256 `37cd81a0fe58f874ef5690ec4d059f1acbe62db2985f5cff954cee3f84f31051` |
| Published | pre-release [v3.2.5-beta.2](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.2.5-beta.2) (tag on merge `6390bd0`, PR #97; tree identical to `dev/3.0.0` `3608fd3`); five assets re-checked against both SHA256SUMS files |
| Update site | gh-pages `149275f`: beta channel only (the stable channel changed only its timestamp). The hosted JAR is identical to the ZIP's. Install from the channel inside DBeaver was not run (isolated instances are offline). |
| Portable Linux aarch64 | SHA-256 `6f6edf4f05ff731d5bde0069711b84622c2e25c000c9fb7f4e62c316d0d07038` |
| Portable Linux x86_64 | SHA-256 `88303f9c123d2056519a1e35db27f7958369f514ba549de6c4a63255cd587302` |

## Content since Beta 1

- #85: request budget, `MetadataIndex` service, wiring into live lookups and accepted completions, DDL/session invalidation.
- #83: Preferences opt-in and delete-all.
- #86: saved names in the explicit list, with an exact live check before insertion.
- #87: four-arm latency harness (slice 1).
- #96: regression guard (closed as not a defect).

## STANDARD on the exact ZIP

macOS arm64, JDK 21.0.13, with PostgreSQL (disposable container with the acceptance fixture):
- JUnit 492 passed, 1 skipped, 0 failed.
- Golden: 0/254 incorrect, recall 218/219, useful characters 1496 (identical to Beta 1).
- Metadata index service, store, budget and identity suites pass; the saved-name live check is tested on PostgreSQL (GRANT/REVOKE/DROP).
- `DiscoveryEditorTest` is BLOCKED (macOS focus, as before).

## Isolated acceptance (Docker, offline, DBeaver 26.2.4, Linux GTK)

Installed ZIP, fresh instance:
- VA-01..05 5/5; provider ghost 6/6; bundled SQLite `ok SQLite 3.49.1`.
- `prefs-index` 4/4: the real preference dialog; listed unchecked; check + OK opts in; uncheck + Cancel keeps it; Restore Defaults + OK opts out.
- `index` 5/5: off by default; an accepted table is stored; a shown-only table is not; opt-out deletes the shard.
- `saved` 5/5:
  - the live row before DROP; accept;
  - after DROP the table is no longer offered live (DDL invalidation);
  - the saved row is shown, and accepting it finds the table missing and inserts nothing.

Portable archives (`portable-check.sh`): every check passes on aarch64 and x86_64. On the shipped aarch64 archive: VA-01..05 5/5 and provider 6/6.

Four-arm latency, slice 1 ([evidence](four-arm-latency-slice1.md)): prototype warm P95 76.8 ms vs candidate 76.3 ms (paired P95 +6.8 ms); all arms are under 100 ms.

## Not verified

- macOS and Windows installed UI (owner checklist); Windows and macOS portables (#94).
- #87 scale rows (1k–1M catalogs, restart/slow/churn), StarRocks for #85.
- Known limitations: #92, #93.
