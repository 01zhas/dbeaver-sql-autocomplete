# Release evidence — 3.2.5 Beta 1

**State:** Automated tests passed; automated acceptance passed (isolated), Linux GTK, 2026-12-05. Owner GUI acceptance on macOS: [MANUAL-ACCEPTANCE-3.2.5.md](../MANUAL-ACCEPTANCE-3.2.5.md), pending. A stable release needs the owner's approval.

## Artifacts

| Item | Value |
|---|---|
| Bundle | `3.2.5.v202612042204-beta1` |
| P2 ZIP | `sql-ghost-text-3.2.5-beta.1-p2.zip`, SHA-256 `03b1d7f36776df8fd6b323db86a54df91299d8eaa9c8889c2f4892b336c2958a` |
| Plug-in JAR in the ZIP | SHA-256 `bee8650f0fce3efd3fe7673e43c2bc78e66414214393291bc105457e52ef52ff` (38 MB, bundles SQLite JDBC 3.49.1.0) |
| Portable Linux aarch64 | `sql-ghost-text-3.2.5-beta.1-portable-linux-aarch64.tar.gz`, SHA-256 `0c9b0fb15e312c2b3bba26af8992f6633c9a0f880556ac92ba2cb30bf94c3537` |
| Portable Linux x86_64 | `sql-ghost-text-3.2.5-beta.1-portable-linux-x86_64.tar.gz`, SHA-256 `e6c735d75094cf5ea4251f344b31350ba941c463900028a74faa8b45ed98f810` |
| Published | pre-release [v3.2.5-beta.1](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.2.5-beta.1) (tag on merge `3586b88`, PR #95; tree identical to `dev/3.0.0` `7bbbc17`); all five assets re-checked against both SHA256SUMS files |
| Update site | gh-pages `3a7f0dd`: beta channel only (stable channel: timestamp only, still 3.1.1). Hosted JAR SHA-256 identical to the ZIP's. Install from the channel itself in a DBeaver was not run (isolated instances have no internet). |
| Portable base | DBeaver CE 26.2.4 (pinned in `packaging/portable.lock`) |

## STANDARD on the exact ZIP

macOS arm64, JDK 21.0.13, with PostgreSQL (disposable container with `qa/acceptance/postgres-fixture.sql`):
- JUnit 492 passed, 1 skipped, 0 failed.
- Golden: 0/254 incorrect, mandatory recall 218/219, useful characters 1496 (identical to 3.1.0/3.2.0).
- PostgreSQL suites pass: virtual keys, temporary relations, temporal expressions, schema discovery, metadata index identity.
- Metadata store P95 (4849 names): exact 0.15 ms, prefix 0.04 ms, substring 0.16 ms.
- Budget simulation, 5 s server: 8 requests in 20 minutes, at most 3 per rolling minute.
- Lightweight editor passes. `DiscoveryEditorTest` is BLOCKED (the macOS background JVM cannot take keyboard focus, as in earlier releases).

The first run failed only because the disposable database lacked the acceptance fixture; with the fixture loaded it passed (environment, not product).

## Isolated acceptance (Docker, offline, Linux GTK aarch64)

Installed ZIP in a fresh DBeaver 26.2.4 (`qa/isolated/isolated.sh`, probe `tests/ui/IsolatedAcceptanceProbe.java`):
- VA-01..05 (#8 #32 #38 #30 #55 #68): PASS.
- Provider ghost (#89), 6/6 PASS: automatic after a dot, Ctrl+Space, Ctrl+Alt+G and typing letters each open only the Ghost list, never the native popup; toggle comment and Undo work; no native session.
- Bundled SQLite self-test in the installed bundle: `ok SQLite 3.49.1`.

Portable archives (`qa/isolated/portable-check.sh`), both on aarch64 and x86_64 (amd64 emulation), all checks PASS:
- p2 configuration lists exactly this version;
- DBeaver's first-run wizard applied; the workbench starts offline with the bundled runtime;
- welcome shown once; exactly one live add-in;
- provider saved in the portable workspace;
- graceful exit and restart, with no welcome after the restart;
- nothing written outside the folder or to a personal profile.

On the aarch64 portable archive as shipped (`isolated.sh up <n> portable:<archive>`): VA-01..05 PASS and provider ghost 6/6 PASS.

## Not verified

- macOS and Windows installed UI (owner checklist; #94 for portables).
- The persistent metadata index is experimental, off, and has no UI (#83–#87).
- Known limitations: #92 and #93.
