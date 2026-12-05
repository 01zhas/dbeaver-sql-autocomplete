# Release evidence — 3.2.5 RC 1

**State:** Implementation complete; automated tests and isolated acceptance in progress. Owner GUI acceptance on macOS: [MANUAL-ACCEPTANCE-3.2.5.md](../MANUAL-ACCEPTANCE-3.2.5.md) (VA-00..06, PV-01..07), pending. A stable release needs the owner's approval.

## Artifacts

| Item | Value |
|---|---|
| Bundle | `3.2.5.v202612050546-rc1` (commit `79e1a35`) |
| P2 ZIP | `sql-ghost-text-3.2.5-rc.1-p2.zip`, SHA-256 `b835fb789e3ab0c8734beba8c6af41db7a7ad9c1c8cbd4f9828bf0e233baad6d` |
| Portable offline ZIP | `sql-ghost-text-3.2.5-rc.1-portable.zip`, byte-identical, same SHA-256 |
| Plug-in JAR in the ZIP | SHA-256 `8ac87f3c68d4bc5a429e3d6a59f82a21e297f1d635962c1f4d7246fca21533a0` |

## Content since Beta 2

- #91: portable offline ZIP in every release (`packaging/release.py`); the release check fails on any remote URL in feature.xml, content.xml or artifacts.xml.
- #92: native auto activation is suppressed in memory (preference default), never persisted; Beta 1/2 state repaired at start.
- #93: connection-level override detected, announced once, named in diagnostics.
- #99: live metadata and function catalog lookups use `DBExecUtils.tryExecuteRecover`.
- #27, #85, #87: slow-database environment (`qa/slowdb/`) and four-arm benchmark.

RESULTS
