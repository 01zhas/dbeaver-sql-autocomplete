# Package G — installed DBeaver validation

Baseline `dcc8c38bb714b8ccdfec5cb82ad1d50900667051`. Production source frozen. Installed P2 ZIP SHA-256 `3f4418e8d591427705a8da30fb237f35e6de05c4c7a99f3717aca744299bcffa`, bundle `2.0.0.preview`. Alias WIP excluded. Local raw evidence under `build/qa-evidence/package-g`.

## 014A · Lifecycle

Commit `12f51df`. On Linux ARM64/Xvfb with DBeaver CE 26.2.4 and Temurin 21.0.13, both fresh workspaces completed 100 open/edit/save/close cycles. Post-GC SQLEditor counts after 1, 10 and 100 were 1, 10 and 100 in both installations. MAT confirmed the toolbar-renderer root in the clean run. At 100 closes the installed add-ins retained 1,096 bytes each in MAT samples. The JDI audit checked all 100 add-ins for document/viewer and widget paths, popup, pending prediction, per-editor metadata callback and preference listener. No prediction worker remained. The no-datasource cycle saw no completion-cache entry or pending cache load in its checkpoints. Database cache and delayed callback checks are reported separately below. **CT-138 FAIL.** [Unpublished upstream report](CT-138-UPSTREAM.md)

## 014B · Installed editor acceptance

Linux ARM64/Xvfb, DBeaver CE 26.2.4, Java 21.0.13, SQLite sample database. The working copy used the frozen ZIP above.

| Check | Result |
|---|---|
| Tab, Undo, Redo | `SEL → SELECT → SEL → SELECT` with Tab, Ctrl+Z and Ctrl+Shift+Z. Compared saved document after each action. |
| Right Arrow, Esc | Preview ` * FROM ` on `SELECT`. Right Arrow inserted only ` *`. Esc cleared visible `ECT` from `SEL` and preserved the document. |
| Learning off/on (LEARN-007) | Successful SELECT returned AC/DC with OSGi workspace `recordHistory=false`. In-memory history revision remained 0. Enabled control advanced revision 0 → 4 after two executions and persisted both exact observations. The headless OSGi-only JUnit test stays skipped. |
| Learned alias, exact and L2 | Two successful SQLite executions learned `ghost_g`. On qualified trained SQL, both `ghost_g.Ar` and renamed `x.Ar` suggested `tistId =`. |
| Metadata delay | JDI suspended the actual metadata loader thread for 3,101 ms. Typed and saved `SELECT * FROM zqMore` in 162 ms, then Esc and editor close completed while the worker was suspended. This injects delay before JDBC. |
| FR-04 / UF-13 | SQLite card shows `ArtistId`, INTEGER, NOT NULL and PK. Full column identity and SQL alias `x` are missing. FAIL for the checked presentation, with remaining fixture cases open. Owner decision on presentation remains open. |
| StarRocks cold function and argument popup | BLOCKED in SWT. JDBC and headless provider coverage recorded separately. |

| UI path | P50/P95/P99, ms | N |
|---|---:|---:|
| Key event → Ghost Text preview state | 5.324 / 11.223 / 18.218 | 1,000 |
| Ctrl+Alt+G → popup constructed, choices available | 13.446 / 39.802 / 80.945 | 1,000 |

Twenty warmups per sample series. JDI polls live SWT state, with short SQL and the sample schema. The release PERF-01 fixture requires 100 KB and 200 tables of 30 columns. Final paint and the full warm-cache workload remain open. Earlier popup runs stopped on reset failures and are retained separately.

User flows exercised in part: UF-01, UF-06–08, UF-10, UF-13, UF-18, UF-23, UF-24, UF-28, UF-29. UF-02 depends on the migration source and UF-03 on Windows. UF-04/05, UF-09, UF-11/12, UF-14–17, UF-19–22, UF-25–27 and UF-30 require further scenarios. Full platform coverage is open.

## 014C · Compatibility and migration

| Installed host | PostgreSQL | MySQL | SQLite | StarRocks |
|---|---|---|---|---|
| Linux ARM64 CE 26.2.4 / Java 21 | BLOCKED SWT | BLOCKED SWT | PARTIAL, real editor, p2 and two restarts | BLOCKED SWT |
| Linux x86_64 CE 26.2.4 | BLOCKED | BLOCKED | BLOCKED | BLOCKED |
| macOS ARM64 CE 26.2.4 / Java 21 | BLOCKED SWT | BLOCKED SWT | BLOCKED SWT | BLOCKED SWT |
| Windows 11 CE 26.2.4 | BLOCKED | BLOCKED | BLOCKED | BLOCKED |

- **Linux ARM64:** p2 install/uninstall/reinstall checked exact ZIP bytes. Two isolated runtime restarts reported one ACTIVE bundle each. Journal and preferences kept their original checksums. Learned alias `ghost_g` reappeared in the running editor after restart.
- **macOS ARM64:** clean 26.2.4 copy passed p2 install/uninstall/reinstall with exact ZIP bytes. A copied, previously installed same-version profile failed the byte-for-byte check and is kept as a separate failure. macOS editor acceptance remains open. Official DMG SHA-256 `a1a10b2655d149f42a96874c7e769cec170fc92632d04dc793baa39825c0e8d3`. [DBeaver archive](https://dbeaver.io/files/26.2.4/)
- **26.2.5 regression:** Linux ARM64 Java 21 installed exact ZIP, reported ACTIVE and accepted `SEL → SELECT` with Tab in SWT. Runtime tarball SHA-256 `75b2fc11732ccb1a6cf8666e749567774df0b922f9c08b5a28313160280c715a`. [DBeaver archive](https://dbeaver.io/files/26.2.5/)
- **JDBC integration:** `./test.sh integration --containers` passed with the full database scope. This coverage is separate from the SWT platform matrix.
- **Migration 1.1.0 BLOCKED.** GitHub Releases, tags, available Actions artifacts and bundle version history supplied no original archive or source mapped to it. Upgrade from 1.1.0 and Windows old-p2-profile checks remain open.
- **GitHub Actions BLOCKED.** PR regression runs report that the account is locked due to billing and jobs never started. Local checks produced separate evidence. [QA check](https://github.com/01zhas/dbeaver-sql-autocomplete/actions/runs/46233399195/job/141254000655)
