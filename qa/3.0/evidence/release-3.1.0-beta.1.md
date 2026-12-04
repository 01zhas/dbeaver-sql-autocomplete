# Release evidence — SQL Ghost Text 3.1.0 Beta 1

| Item | Value |
|---|---|
| Tag / label | `v3.1.0-beta.1` / `3.1.0-beta.1` (pre-release) |
| Bundle-Version | `3.1.0.v202612041042-beta1` |
| Tested tree | `0740a48` on `dev/3.0.0` (later commits: checklist and setup script only) |
| Main / tag | tracking PR #62 merged as `1767af0` (tree equals `dev/3.0.0`); annotated tag `v3.1.0-beta.1` → `1767af0` |
| ZIP | `sql-ghost-text-3.1.0-beta.1-p2.zip`, SHA-256 `c24fe7b9d84c7a9831055197b443a568d57c707837d7691986472195e6a57b81` |
| Plug-in JAR | SHA-256 prefix `32846e55a0de2669` (ZIP, installed and hosted copies equal) |
| Update site | `gh-pages` `e8dde86`: listed on `update/beta/`; `update/stable/` unchanged (3.0.0) |

Scope: #54 (fragment search), #34 (HAVING and implicit aliases), plus the 3.0.1 fixes. Stable 3.0.1 is prepared but unpublished (owner approval pending); the README documents 3.0.0 as stable.

## Verification (macOS arm64, JDK 21, DBeaver CE 26.2.5 plug-ins)

- STANDARD on the exact ZIP, no concurrent load: exit 0; JUnit 481/0; golden 0/258 incorrect, recall 220/221; editor tier and picker probe passed.
- Against 3.0.0: golden verbose report identical; public-v1-extended open-test identical to Beta 4. Fragment search and alias tests run on the real SQLite driver (`StorageTest`, `SearchRankTest`, `OutputAliasTest`).
- Fragment lookup cost (SQLite in-memory, JDBC call): 1k tables P95 1.5 ms; 100k tables P95 58.9 ms (prefix lookup 55.3 ms); cached results make no JDBC call per keystroke.
- Headless P2 in a disposable DBeaver copy: 3.0.1 → beta (ZIP), rollback to 3.0.0, and 3.0.0 → beta through the public `update/beta/` channel; each rc=0 with one bundle.
- History, journal and preference code unchanged since `v3.0.0`.

## Not verified

Owner GUI checklist ([MANUAL-ACCEPTANCE-3.1.0.md](../MANUAL-ACCEPTANCE-3.1.0.md)), server dialects (Docker hung, gate 14), installed latency (#27), Windows and Linux, CI (#19).
