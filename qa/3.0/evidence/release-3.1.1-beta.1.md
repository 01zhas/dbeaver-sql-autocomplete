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

## Acceptance environment rework (after the owner's "plug-in inactive" report)

**Cause.** The checklist said to start the acceptance copy with `-clean`. That deleted the plug-in.
- DBeaver 26.2.5's P2 profile cache property points at the vendor's build server, so P2 stores every installed plug-in JAR inside the OSGi cache: `configuration/org.eclipse.osgi/105/data/<n>/plugins/`.
- `-clean` wipes that cache, but `bundles.info` still names the missing JAR, so the bundle never loads.
- The owner's own installation stores the plug-in the same way. Filed as #72 (product limitation, INSTALL warning added).

**Fix.** `qa/acceptance/setup-acceptance.sh` no longer uses `-clean`. It verifies the plug-in at runtime after every install and before every start:
- exactly one bundle;
- the JAR exists and equals the one in the ZIP;
- a headless OSGi console start shows `dev.sqlghost.dbeaver_<version>` STARTING, from that JAR;
- `pt -v org.jkiss.dbeaver.sql.editorAddIns` lists `dev.sqlghost.GhostTextAddIn`.

It has new commands: `start`, `check`, `update [ZIP]`, `rollback`, `reset-fixtures`, `stop` and `full-reset`.

**Preconfigured copies.** All keys were read from DBeaver 26.2.5 classes:
- English UI: `-Duser.language=en -Dosgi.nl=en_US`.
- No product wizard: `-Dproduct.config.disable=true`.
- DBeaver preferences: `sample.database.canceled`, tip-of-the-day off, update check off.
- SQL Ghost preferences: `completionMode=auto`, `welcomeSeen=true`.
- Drivers from the local cache, with the Maven entries disabled.
- An "Acceptance PostgreSQL" connection (user from `configuration.user`, which `DataSourceSerializerModern` reads) and an "Acceptance Music (SQLite)" connection.
- `Scripts/acceptance.sql`, bound through `project-metadata.json` `default-datasource` and opened with `-f`.

**PostgreSQL 17** (Homebrew `postgresql@17` 17.12, private cluster, 127.0.0.1:55432, trust, synthetic data). `qa/acceptance/postgres-fixture.sql` contains:
- 7 schemas: public, sales, finance, reporting, staging, analytics, archive;
- 24 tables and 3 views;
- same-named tables in several schemas;
- long and fragment names, PK/FK/composite keys, composite indexes, temporal columns, quoted identifiers.

It loads in 0.8 s and reloads idempotently. PostgreSQL JDBC 42.7.14 comes from Maven Central and was checked against its published SHA-1 (SHA-256 `73914527…332c`).

**Headless workflow run** (disposable directory, port 55434): `setup` → `check` → a `-clean` start (check fails: "JAR … does not exist") → `update` repairs it → `rollback` → `update <local ZIP>` → `reset-fixtures` → `stop` → `full-reset`. Every step passed, with runtime verification of both copies.

**Controller on PostgreSQL.** `DiscoveryEditorTest` has a PostgreSQL mode (`-Ddiscovery.postgres`; `QA_POSTGRES_URL`/`QA_POSTGRES_JAR` in the editor tier) that drives the production add-in against the fixture. 29 checks pass:
- a cold-metadata first list;
- schemas, then `reporting.` relations, with views marked VIEW;
- `reporting.sales|` and `reporting.invoice|` fragments;
- temporal column fragments;
- same-named `customer` tables in their own schemas;
- JOIN, right context, exact-first, and quoted `staging."R|`.

Editor tier: SQLite 56 checks, warm P95 24.1 ms; PostgreSQL 29 checks.

**New issues:**
- #73: names needing quotes are listed only after a quote is typed.
- #74: one unreproduced cold-JVM miss of the first list (0 in 9 later runs).

**Not verified (owner GUI, DC-00):** in the real DBeaver UI, that there is no wizard, sample prompt or driver download; that the UI is English; and that the editor opens bound to the connection.
