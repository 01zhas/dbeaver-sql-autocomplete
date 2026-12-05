# Release evidence — 3.2.5 (stable)

**State:** Automated tests passed; automated acceptance passed (isolated), Linux GTK, 2026-12-05. **Released** as stable with the owner's explicit authorization (publication before the extended performance research, provided the mandatory functional and release checks pass). Owner GUI acceptance on macOS: [MANUAL-ACCEPTANCE-3.2.5.md](../MANUAL-ACCEPTANCE-3.2.5.md) (VA-00..06, PV-01..07), pending.

## Artifacts

| Item | Value |
|---|---|
| Bundle | `3.2.5.v202612050555` (commit `13decf4`; RC 1 `3.2.5.v202612050546-rc1` was built, superseded and never published) |
| P2 ZIP | `sql-ghost-text-3.2.5-p2.zip`, SHA-256 `930be7d95c565f93db32c6e1d2547ee96506f51cdbb142f8c041b43d024eab58` |
| Portable offline ZIP | `sql-ghost-text-3.2.5-portable.zip`, byte-identical, same SHA-256 |
| Plug-in JAR in the ZIP | SHA-256 `95bf06a63ac266dde6a8a114971b9060c7f38cc425177738744d007d3e181e0f` |

## Content since Beta 2

- #91: portable offline ZIP in every release (`packaging/release.py`); the release check fails on any remote URL in feature.xml, content.xml or artifacts.xml.
- #92: native auto activation is suppressed in memory (preference default), never persisted; Beta 1/2 state repaired at start.
- #93: connection-level override detected, announced once, named in diagnostics.
- #99: live metadata and function catalog lookups use `DBExecUtils.tryExecuteRecover`.
- #27, #85, #87: slow-database environment (`qa/slowdb/`) and four-arm benchmark.

## STANDARD on the exact ZIP

macOS arm64, JDK 21, `QA_ARTIFACT` = the P2 ZIP, PostgreSQL 16 disposable container with the acceptance fixture (database `acceptance`):
- JUnit 493 found, 492 passed, 1 skipped (OSGi preference store), 0 failed.
- Golden: 0/254 incorrect offers, recall 218/219 (WIN-004 known gap), useful characters 1496: identical to Beta 2.
- Metadata index identity on PostgreSQL, budget, store and service suites pass; virtual keys, temporary relations and temporal expressions pass with PostgreSQL.
- `DiscoveryEditorTest` BLOCKED (macOS focus, #21), as in every release; exit 3 only from that.
- An earlier attempt against a database named `qa` failed `PostgresSchemaDiscoveryTest` (its fragment `a` also matched `template1`): a fixture-name artifact, not a product defect.

## Isolated acceptance on the exact ZIP (Docker, DBeaver 26.2.4, Linux GTK)

Fresh installed instance: VA-01..05 5/5; bundled SQLite ok; `prefs-index` 5/5; `index` 5/5; `saved` 5/5; `override` (#93) 7/7 and provider ghost 6/6 afterwards.

`provider-crash-check.sh` (#92): Ghost exclusive, #93 override, no persisted `false` while running or after kill -9, rollback to 3.1.1 keeps native auto-activation, migration removes the Beta 1/2 `false`: all pass. The migration step's provider probe failed once under heavy host load and passed 3/3 when repeated ([#101](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/101)).

`offline-check.sh` on the portable ZIP, Internet blocked, every public host routed to a tarpit:
- stock-DBeaver control, fresh install 16 s, exact version and one bundle, OSGi activation and add-in, VA-05 completion, restart, uninstall/reinstall, rollback to 3.1.1, in-place upgrade from 3.1.1 23 s: all pass.
- Preferences (except the plug-in's own `savedNativeAutoActivation` record, removed on every stop by design, #92) and learned history kept across reinstall and rollback (history verified separately: 5/5 lines kept in both).
- No Internet host contacted beyond those stock DBeaver contacts itself (dbeaver.com, dbeaver.io at each start; non-blocking).
- "Add-in after upgrade" failed once in the second run with the #101 pattern; it passed in the first run and in 3/3 fresh 3.1.1 → 3.2.5 upgrades.

## Performance

Not a release gate by the owner's decision. The four-arm installed benchmark on the slow-database environment (#27, #85, #87) is in progress; its screening run (PostgreSQL 10k catalog, eight profiles) started before publication and continues. No latency or request-reduction advantage is claimed. Recovery after a lost connection (#99): after a drop with cold caches the 3.2.5 code offered 5/5 expected candidates, 3.1.1 0/5 and native 1/5 (drop-check on the pre-release build with the same fix).

## Known limitations

See the [3.2.5 release notes](../../../RELEASE-NOTES.md#325). Open: #101 (intermittent probe), #72, macOS/Windows installed UI pending.
