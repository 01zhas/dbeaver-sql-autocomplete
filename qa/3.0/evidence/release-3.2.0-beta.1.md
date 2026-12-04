# Release evidence — 3.2.0 Beta 1 (pre-release)

| Item | Value |
|---|---|
| Bundle | `3.2.0.v202612041820-beta1` |
| Tag | `v3.2.0-beta.1` on main `64727ee` (merge of PR #80; dev/3.0.0 `b2585df`, identical tree) |
| ZIP SHA-256 | `f5b7fc11b4c13f42fe70503c811f5e9d0a294710f11716c6eca858a9e28daf43` (rechecked after download from the release) |
| Plug-in JAR SHA-256 | `b6a2a3618df569fff31e3ab0a155d24aefece954bfc3bda389359b72f983e614` (local and hosted beta site identical) |
| Update site | gh-pages `39e2e4e`: beta channel only; the stable channel is unchanged (3.1.1 stays Latest) |

## Content

#8 virtual foreign keys, #38 temporary relations, #30 day-range suffix fix (audit P1), #68 schema fragments for every driver plus the PostgreSQL scoped query (PR #78), #55 columns after `schema.table.`, #76 offline P2 ZIP (PR #77).

## Automated verification on the exact ZIP

- STANDARD (with `POSTGRES_URL`, local PostgreSQL 17 scratch cluster): exit 0. JUnit/jqwik 492 passed, 0 failed, 1 skipped. Golden: recall 218/219, 0/254 incorrect offers, 1496 useful characters. The lightweight editor, picker metadata probe and DiscoveryEditorTest (56 checks) passed.
- Real-server suites:
  - VirtualKeysTest, with a real DBeaver virtual model, on SQLite and PostgreSQL.
  - TempRelationsTest: two physical sessions; after each step the registry matches the server, on SQLite and PostgreSQL.
  - TemporalExpressionsTest: exact selected rows across two days.
  - PostgresSchemaDiscoveryTest: 104 schemas, plus generic folding, mixed-case and catalog modes.
  - JoinTest and ColumnInspectorTest.
- Red checks: removing the #30 gate fails 13 checks, and the old schema lookup fails the generic-driver discovery test.
- P2 on a disposable acceptance copy (never the owner's DBeaver):
  - Install over stable 3.1.1: one bundle, resolved at runtime, add-in registered.
  - Rollback to 3.1.1: the same runtime checks pass.

## Not run

- Installed three-way benchmark against native DBeaver and stable 3.1.1 (#27). It needs the Linux Xvfb probe environment; the Docker Desktop VM is unreachable ("no route to host").
- MySQL/MariaDB and StarRocks servers; Windows and Linux.
- Owner GUI acceptance: [MANUAL-ACCEPTANCE-3.2.0.md](../MANUAL-ACCEPTANCE-3.2.0.md) VA-00..06.
