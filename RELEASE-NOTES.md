# Release Notes

## 4.0.2

Stable update for 4.0.1. Plug-in version `4.0.2.v202612180345`.

- Search Everywhere supports `:` for SQL templates in the current editor and boosts active connection and schema matches. DDL indexing recognizes two-character fields and skips strings and comments. INSERT hints recognize bracketed identifiers.
- Open another script on the same datasource to reuse cached metadata. Table, schema and function hints reload from disk after a restart while the server verifies them.
- Search Everywhere, INSERT column hints and the Report issue action are included. Generated function names follow the keyword case setting.
- Manual completion starts without waiting for the typing timer. For slow requests, look for `SQL Ghost latency` in the workspace log. See [diagnostics](DIAGNOSTICS-WINDOWS.md).
- Cache diagnostics use opaque keys. Redact unrelated workspace messages before sharing logs. A live connection is still needed to validate saved results.

## 4.0.1

Stable release. Plug-in version `4.0.1.v202612111540`. Updates 4.0.0, 3.3.0 and the 4.0.0 betas. Back up the DBeaver workspace first.

- **SQL keyword case** in **Preferences → SQL Ghost Text**: Automatic (default), UPPERCASE or lowercase. It applies to generated syntax and templates; identifiers, literals and suggestions from your history keep their spelling (#197).
- The completion list uses its full width for names and details (#196).

The 4.0.0 known limitations below still apply.

## 4.0.0

Stable release. Plug-in version `4.0.0.v202612111105`. Updates 3.3.0 and the 4.0.0 betas. Back up the DBeaver workspace first.

**Published without independent code review** (#128, owner's one-time decision). Installed testing covers Linux aarch64 DBeaver 26.2.4; Windows and macOS are covered only by the installation smoke check.

### New since 3.3.0

- One recommendation engine: metadata, learned SQL, templates and the pretrained dialect prior are ranked together; typing and Backspace reuse the computed list instead of searching again.
- Ghost Text and the list stay together; the list closes once a name is fully typed.
- Statements you execute are offered again, also about another table or column of the same shape.
- Joins from declared, virtual and observed keys; temporary tables and views of the session; table descriptions on demand.
- More SQL knowledge for PostgreSQL, StarRocks and Oracle, and analytical templates.
- Learned knowledge is separated by connection, database role, catalog and schema.

### Behaviour changes

- After a procedure `CALL`, or when the current database role cannot be told, nothing learned is shown or stored until `RESET ROLE` or reconnect.
- Join history saved without a catalog is kept but no longer used for ranking joins.

### Known limitations

- A key pressed while a list that takes focus is still appearing can be lost (#190).
- Reopening the list with Backspace can sometimes stall the editor for about 0.3 s (#191).
- A multiline suggestion is sometimes shown as its first line only (#192). In one test run Tab accepted a multiline suggestion only partly (#188).
- At 30,000 lines and more no multiline suggestion appears; very large scripts without string literals are slow in DBeaver itself (#164).
- Oracle knowledge was not tested against an Oracle server; SQL Server behaviour is covered by unit tests only.
- MariaDB older than 10.2 would be offered CTE templates (#194).
- The goal of five times fewer missed suggestions than 3.3.0 is not met.

## 4.0.0-beta.6

Experimental pre-release for testing. Plug-in version `4.0.0.v202612101045-beta6`. Not a stable release: not independently reviewed, and not on the update channels. Updates 4.0.0-beta.5 and 3.3.0. Back up the DBeaver workspace first.

### Changed since beta.5

- Delete Line, Undo and other editing commands no longer leave an empty phantom line while a multiline suggestion is shown (#189).
- The automatic list closes at once when the name you typed is all it has left, and no longer offers a name whose acceptance would change nothing (#148). Longer matches stay; Backspace brings the list back; Ctrl+Space still lists everything.
- The list selects the best row when columns arrive after it opened, keeps your row while typing narrows it, and is recomputed when a statement is recorded after it was built (#186).
- Two editors of one connection under different database roles no longer read each other's learned SQL; more role and transaction changes are followed, and temporary table names are not kept after a rollback (#170, #130, #157).
- PostgreSQL and StarRocks: new continuations for half-written constructs (CTE, CAST types, CASE, window frames, upsert assignments); Ghost Text only where one word is certain.
- Oracle: keywords, hierarchy, MERGE, FETCH FIRST and analytic forms, 53 documented functions and several snippets. Checked against Oracle documentation only, not against an Oracle server.

### Behaviour change

- After a procedure `CALL`, or when the current database role cannot be told, nothing learned is shown or stored until `RESET ROLE` or reconnect.
- Join history saved without a catalog is kept but no longer used for ranking joins.

### Known limitations

- A key pressed while a list that takes focus is still appearing can be lost (#190).
- Reopening the list with Backspace can sometimes stall the editor for about 0.3 s (#191).
- A multiline suggestion is sometimes shown as its first line only (#192).
- At 30,000 lines and more no multiline suggestion appears; very large scripts without string literals are slow in DBeaver itself (#164).
- One check right after upgrading from 3.3.0 failed once and has not been reproduced (#185).
- Oracle knowledge was not tested against an Oracle server; SQL Server behaviour is covered by unit tests only.
- Remaining StarRocks and PostgreSQL gaps: #181, #182. `filter` is still listed after a non-aggregate call (#183).
- The 4.0 target of five times fewer missed suggestions is not met. No independent review (#128). Only Linux aarch64 was tested in an installed DBeaver.

## 4.0.0-beta.5

Experimental pre-release for testing. Plug-in version `4.0.0.v202612090745-beta5`. Not a stable release: not independently reviewed, and not on the update channels. Updates 4.0.0-beta.4 and 3.3.0. Back up the DBeaver workspace first.

### Changed since beta.4

- A statement executed twice is also offered about another table, column or alias of the same shape, once `FROM` is typed (#158). After one execution nothing changes.
- PostgreSQL functions that SQL cannot call are no longer offered, so `string_agg` and `array_agg` are no longer listed behind their support functions (#184).
- Learned joins rank only in the catalog and SQL dialect where they were seen (#169).
- PostgreSQL lists `RECURSIVE` after `WITH re`; StarRocks completes `LATERAL` after `CROSS JOIN lat` (#182).

### Behaviour change

- Join history saved without a catalog is kept but no longer used for ranking joins.
- When the current database role cannot be told, nothing learned is shown or stored until `RESET ROLE` or reconnect (since beta.3).

### Known limitations

- A column typed in a transferred statement is taken to play the same part as in the learned one; this is an inference.
- Window functions are offered only once `OVER` is written (PostgreSQL). `filter` is still listed after a non-aggregate call (#183).
- Remaining StarRocks and PostgreSQL gaps: #181, #182. No Oracle dialect knowledge; no Oracle server was tested.
- Very large scripts without string literals are slow to type in with or without the plug-in (#164).
- SQL Server `REVERT` and role changes inside stored procedures are not seen (#170).
- The dialect prior comes from regression tests and examples, not from real users' queries.
- Table rows are filtered by name, type and description until details are opened. Some metadata statements are still sent twice (#178).
- Join scoping (#169), column type refresh after DDL (#176) and SQL Server brackets (#174) are covered by unit tests only.
- The 4.0 target of five times fewer missed suggestions is not met. No independent review (#128). Only Linux aarch64 was tested in an installed DBeaver.

## 4.0.0-beta.4

Experimental pre-release for testing. Plug-in version `4.0.0.v202612082249-beta4`. Not a stable release: not independently reviewed, and not on the update channels. Updates 4.0.0-beta.3 and 3.3.0. Back up the DBeaver workspace first.

### Changed since beta.3

- StarRocks: aggregate and window functions after a select-list comma, ranking functions after `QUALIFY`, `QUALIFY` and `LEFT/RIGHT ANTI|SEMI`, table functions after `FROM` commas and `LATERAL`; functions with many overloads no longer hide other names.
- PostgreSQL: `ON CONFLICT`, `DO NOTHING|UPDATE`, `excluded`, `WITH RECURSIVE`, `LATERAL`, `FILTER (WHERE`, `WINDOW` and related words without history.
- PostgreSQL and StarRocks keyword and function rows are ordered by a small prior built from permissively licensed public SQL (licence notices are included in the plug-in). It reorders the list only.
- Fewer keywords listed where the database rejects them (#183).
- Learned SQL follows more role changes (#170).
- A multi-line suggestion cut short by the time budget is recomputed on the next key (#179).

### Behaviour change

- When the current database role cannot be told (for example after a rolled back `SET ROLE`, `set_config` or a `DO` block), nothing learned is shown or stored until `RESET ROLE` or reconnect.

### Known limitations

- Window functions are offered only once `OVER` is written (PostgreSQL). `filter` is still listed after a non-aggregate call (#183). Some PostgreSQL support functions rank above `string_agg` and `array_agg` (#184).
- Remaining StarRocks and PostgreSQL gaps: #181, #182. No Oracle dialect knowledge; no Oracle server was tested.
- `with re` does not suggest `RECURSIVE` (PostgreSQL) and `CROSS JOIN lat` does not suggest `LATERAL` (StarRocks); these are the one failing case in each installed dialect check.
- SQL Server `REVERT` and role changes inside stored procedures are not seen (#170).
- The dialect prior comes from regression tests and examples, not from real users' queries.
- Table rows are filtered by name, type and description until details are opened. Some metadata statements are still sent twice (#178).
- Column type refresh after DDL (#176) and SQL Server brackets (#174) are covered by unit tests only.
- The 4.0 target of five times fewer missed suggestions is not met. No independent review (#128). Only Linux aarch64 was tested in an installed DBeaver.

## 4.0.0-beta.3

Experimental pre-release for testing. Plug-in version `4.0.0.v202612081846-beta3`. Not a stable release: not independently reviewed, and not on the update channels. Updates 4.0.0-beta.2 and 3.3.0. Back up the DBeaver workspace first.

### Changed since beta.2

- Typing a table name no longer queries the server on every key (#175), including again within a minute of a navigator Refresh (#177).
- Far fewer repeated metadata requests for the list's row labels (#178).
- Column types and details are re-read after a statement that changes the catalog (#176).
- Suggestions inside an unclosed quoted name on StarRocks, MySQL and PostgreSQL (#173) and `[bracket]` names on SQL Server (#174).
- Before `FROM` is written, an opened list offers columns of recently queried tables (#152).

### Behaviour change

- The list filter matches a table row by name, type and description. It matches column count, primary key and referenced tables only after that table's details have been opened (F2).

### Known limitations

- Some metadata statements are still sent twice (#178). On a slow datasource the table cache is not preloaded (#177).
- Words whose candidate list is incomplete are recomputed (#172). Matching inside quotes and brackets is case-sensitive (#180).
- SQL Server brackets are covered by unit tests only; no SQL Server was available.
- Re-reading column types after DDL (#176) is covered by unit tests only: the installed check verified current names, not displayed types.
- Role changes in a rolled-back transaction, with `SET LOCAL ROLE`, or made outside the editor are not seen (#170).
- Join evidence is not separated by catalog or dialect (#169). StarRocks and MySQL table names are not saved on disk (#157).
- A list may reorder before the first arrow key (#168). One multi-line suggestion check failed once and has not recurred (#179).
- Very large scripts are slow to edit in DBeaver itself (#164).
- The 4.0 target of five times fewer missed suggestions is not met. No independent review (#128). Only Linux aarch64 was tested in an installed DBeaver.

## 4.0.0-beta.2

Experimental pre-release for testing. Plug-in version `4.0.0.v202612080953-beta2`. Not a stable release: not independently reviewed, and not on the update channels. Updates 4.0.0-beta.1 and 3.3.0. Back up the DBeaver workspace first.

### Fixed since beta.1

- Typing and Backspace no longer blank the ghost text or close and reopen the list while the same word is edited, and the suggestions already computed are reused (#172).
- Learned SQL is separated by database user and role; after `SET ROLE` it is no longer offered (#157).

### Known limitations

- While a table name is typed on StarRocks, the same table query is sent repeatedly; DBeaver without the plug-in does not do this (#175).
- Words whose candidate list is still incomplete are recomputed, keeping the current ghost text.
- Role changes made inside a rolled-back transaction, with `SET LOCAL ROLE`, or outside the editor are not seen (#170).
- Nothing is offered inside an unclosed quoted name on StarRocks (#173).
- A list may reorder before the first arrow key press (#168); very large scripts are slow to edit in DBeaver itself (#164).
- StarRocks and MySQL table names are not saved on disk (#157).
- The 4.0 target of five times fewer missed suggestions is not met. No independent review (#128). Only Linux aarch64 was tested in an installed DBeaver.

## 4.0.0-beta.1

Experimental pre-release for testing. Plug-in version `4.0.0.v202612080557-beta1`. Not a stable release: not independently reviewed, and not on the update channels. Back up the DBeaver workspace before installing.

### What's new since 3.3.0

- One recommendation pipeline for Ghost Text and the list: one candidate pool, one ranker.
- A statement executed once is learned and offered again; learned continuations compete with database names.
- More suggestions before any history exists (next clause keywords, `OVER (`, `count(*`).
- Slow databases: the first table and column lists arrive sooner; local suggestions do not wait for optional metadata work.
- Learned lines and joins are kept per connection, dialect, catalog and schema; joins survive a restart (#166).

### Changes to saved data

- Line completions learned by 3.3.0 or earlier stay in the history file but are no longer offered, because they carry no schema. Execution history is kept.
- StarRocks and MySQL table names are not saved on disk in this beta (#157).

### Known limitations

- Per-user and per-role separation of saved PostgreSQL names has not been checked in an installed DBeaver (#157); learned history is separated by connection and schema, not by database user.
- The first minute after opening a 10,000-line script can be slow (#164).
- A list may reorder before the first arrow key press (#168).
- The 4.0 goal of five times fewer missed suggestions is not met.
- No independent review (#128). Linux aarch64 is the only installed platform tested.

## 3.3.0

Stable release. Plug-in version `3.3.0.v202612062009`. Updates 3.2.5 in place and keeps learned history and preferences. Back up DBeaver before installing, as for any plug-in.

### What's new since 3.2.5

- **Multiline Ghost Text** (#44) and **SQL snippets** with linked fields (#28).
- **Inline Ghost Text beside the dropdown** (#120): Tab takes the inline text, Enter the selected row, Escape closes both.
- **Persistent metadata index on by default** for PostgreSQL (#83-#87): table names you accept are saved on this computer and revalidated against the database before use; opt out per connection or delete all names in **Preferences → SQL Ghost Text**.
- **Adaptive, bounded metadata work** (#85, #103): soft TTL 2-60 minutes, at most 12 automatic requests per minute and connection, retry of failed lookups after 30 s.
- **Names and schemas**: quoted names (#73), new tables at once (#112), schemas (#68), saved names in automatic lists (#86).

### Known limitations (accepted by the owner, 2026-12-07)

- Starting DBeaver with `-clean` after an ordinary P2 installation removes the plug-in, because DBeaver's P2 profile stores it in the OSGi cache. Use the portable archive; see INSTALL.md (#72).
- Closed SQL editors are retained in stock DBeaver itself, without the plug-in (#24).
- Gate 10 warm length: gap closure 0.135 (multiline on) against the original 0.25 target; the owner accepted the achieved value (#23).
- StarRocks latency and request results are unavailable; none are claimed (#104).
- No latency or request-count advantage on large or slow catalogs is claimed beyond the measurements listed in the verification evidence.
- Historical manual acceptance sessions were waived by the owner; evidence is automated and isolated only.

### Verification

See [qa/3.0/evidence/release-3.3.0.md](qa/3.0/evidence/release-3.3.0.md): lists passed, unavailable and waived checks separately.

## 3.2.5

Stable release. Plug-in version `3.2.5.v202612050555`. Updates 3.1.1 and every 3.2 pre-release in place and keeps learned history and preferences. Back up DBeaver before installing, as for any plug-in.

### What's new since 3.1.1

- **Exactly one completion provider** (#89). SQL Ghost Text (recommended) or DBeaver's native SQL Assist, chosen on first start or in **Preferences → SQL Ghost Text → Completion provider**. With SQL Ghost Text, DBeaver's automatic list is switched off in memory only; your own DBeaver setting is never overwritten, so a crash, force quit or uninstall leaves DBeaver as it was (#92). If a connection's own SQL editor settings turn automatic completion on, SQL Ghost Text steps aside in that editor and says so (#93).
- **First-run welcome and regrouped preferences** (#88).
- **Context** (3.2.0): JOIN conditions from virtual foreign keys (#8); temporary tables of the editor's session (#38); columns after `schema.table.` (#55); schemas beyond the first 96 names with a typed fragment (#68); the "any time today" range no longer absorbs a following `+ INTERVAL` (#30).
- **Fresher names after DDL** (#85): a successful CREATE, ALTER, DROP, GRANT, REVOKE, SET ROLE or search_path change refreshes the connection's cached names.
- **Recovery after a lost connection** (#99): live table, column and function lookups reconnect the way DBeaver's own lookups do.
- **Portable offline ZIP** (#91): `sql-ghost-text-3.2.5-portable.zip` installs with **Add → Archive** (clear **Contact all update sites during install**) without network access. It is byte-identical to the P2 ZIP and contains no remote references.
- **Experimental, off by default: persistent metadata index** (#83, #85, #86). PostgreSQL only; enable per connection in **Preferences → SQL Ghost Text → Experimental**. Table names you accept are saved locally per verified server, database, user, role and search path, and shown as **Saved name (check)** in a list you open yourself; choosing one checks it live first. Database load is bounded (12 requests per minute per connection, one at a time, 2 s each).

### Verification

- STANDARD on the exact ZIP (macOS arm64, with PostgreSQL): JUnit 492 passed, 0 failed; golden 0/254 incorrect offers, identical to Beta 2.
- Isolated installed checks in DBeaver 26.2.4 on Linux GTK with the Internet blocked: fresh install from the portable ZIP, restart, reinstall and rollback with preferences and learned history kept, in-place upgrade from 3.1.1, no network access by the plug-in; VA-01..05, provider switch, crash safety (#92), connection override (#93), metadata index opt-in, saved names. Evidence: `qa/3.0/evidence/release-3.2.5.md`.
- After a lost connection with cold caches, 3.2.5 offered the expected candidates in 5 of 5 cases where 3.1.1 offered none (#99).

### Known limitations

- **Enterprise-scale performance is not yet validated.** The four-arm installed benchmark on slow and large catalogs (#27, #87) started before publication and continues; no latency or request-reduction advantage on large or slow catalogs is claimed until it is published.
- The metadata index is experimental: PostgreSQL only, table names only, saved names only in a list you open yourself, and DDL run outside DBeaver is noticed only when a saved name is chosen.
- Installed-UI acceptance on macOS of the 3.2.5 additions (welcome, provider switch, diagnostics, offline ZIP, force quit, connection override) is pending the owner's checklist; they pass in isolated Linux GTK instances. Windows is not verified.
- `-clean` resets DBeaver's plug-in state (#72). The standalone portable DBeaver archives of Beta 1 and 2 stay published but are not continued (#94 closed).

## 3.2.5-beta.2

Pre-release for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.2.5.v202612042304-beta2`. Contains everything from [3.2.5 Beta 1](#325-beta1) and updates it, 3.2.0 Beta 1 or 3.1.1 in place.

### What's new

- **Fresher names after DDL** (#85). A successful CREATE, ALTER, DROP, GRANT, REVOKE, SET ROLE or search_path change refreshes the connection's cached names, again at commit or rollback. A dropped table no longer stays in the list.
- **Experimental: persistent metadata index** (#83, #85, #86). Off by default; PostgreSQL only.
  - Turn it on per connection in **Preferences → SQL Ghost Text → Experimental: persistent metadata index**.
  - Table names you accept from the list are then saved locally, per verified server, database, user, role and search path. Names only.
  - When you open the list yourself (Ctrl+Space or Ctrl+Alt+G), saved names the live list does not show appear as **Saved name (check)**. Choosing one checks the table and your privilege live first. If it is gone or not accessible, nothing is inserted and the status line says so. Any key cancels the check.
  - Database load is bounded: at most 12 requests per minute per connection, one at a time, 2 s each, with backoff after failures. Nothing runs at startup or for connections you did not check.
  - **Delete all saved names…** removes them; unchecking a connection deletes its names.

### Verification

- STANDARD on the exact ZIP (macOS arm64, with PostgreSQL), plus isolated installed checks in DBeaver 26.2.4 on Linux GTK:
  - VA-01..05; provider 6/6;
  - index 5/5, saved names 5/5, preferences 4/4;
  - portable archives on aarch64 and x86_64.
- Four-arm latency (#87 slice 1): with the index on, the explicit list's warm P95 is 76.8 ms vs 76.3 ms off (paired P95 +6.8 ms). Evidence: `qa/3.0/evidence/release-3.2.5-beta.2.md`.

### Known limitations

- The index saves table names only (no columns) and supports PostgreSQL only. Saved names appear only in a list you open yourself.
- DDL run outside DBeaver is noticed only when a saved name is chosen (its live check).
- #92, #93, #72 as in Beta 1. Not verified: macOS/Windows installed UI (owner checklist), Windows/macOS portables (#94).

## 3.2.5-beta.1

Pre-release of the 3.2.5 update, for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.2.5.v202612042204-beta1`. It contains everything from [3.2.0 Beta 1](#320-beta1) and updates 3.1.1 or 3.2.0 Beta 1 in place. History, learned values and preferences are kept.

### What's new

- **One completion provider at a time** (#89). Choose **SQL Ghost Text** or **Native DBeaver SQL Assist** in the welcome dialog or in **Preferences → SQL Ghost Text → Completion provider**. They never run together.
  - With SQL Ghost Text:
    - DBeaver's automatic completion is turned off.
    - Ctrl+Space and Ctrl+Alt+G open the SQL Ghost Text list.
    - Comments, formatting and Undo keep working as before.
  - Your previous DBeaver setting is saved. It is restored when you switch to native and whenever DBeaver exits normally, so uninstalling leaves DBeaver as it was.
  - Switching takes effect immediately and survives restarts.
- **Welcome** (#88). On first start, a short dialog explains what SQL Ghost Text does and asks for the provider.
  - It offers optional links to star the project, watch releases, follow the maintainer and report issues. Nothing is sent unless you click a link.
  - It is shown once. If you upgrade from 3.1.1 or 3.2.0 Beta 1 and never chose a provider, you see a short provider prompt instead.
  - *Not now* keeps native completion only.
- **Clearer preferences** (#88). Groups: Completion provider, Suggestions, History, learning and privacy, Column examples, Project. Apply, Cancel and Restore Defaults behave as usual; Restore Defaults selects SQL Ghost Text.
- **Portable Linux archives** (#91). `sql-ghost-text-3.2.5-beta.1-portable-linux-x86_64.tar.gz` and `…-linux-aarch64.tar.gz` contain the official DBeaver CE 26.2.4, its Java runtime and this plug-in, preinstalled.
  - Extract and run `sql-ghost-text-portable/sql-ghost-text.sh`.
  - Data stays in the archive's `data` folder, and your personal DBeaver profile is not touched.
  - DBeaver starts offline. JDBC drivers still download on first connection.
  - Checksums are in `portable-SHA256SUMS.txt`, and instructions are in `README-PORTABLE.txt` and [INSTALL.md](INSTALL.md).
  - Windows and macOS archives are not available yet (#94).

### Verification

All of this ran in disposable Docker instances of DBeaver CE 26.2.4, Linux GTK on Xvfb, offline, with a synthetic PostgreSQL. See the GitHub release for the exact commit and checksums.
- STANDARD on the exact ZIP.
- **Provider checks** (ghost and native, 6 each): automatic list, Ctrl+Space, Ctrl+Alt+G, typing letters, toggle comment plus Undo, and no native session while SQL Ghost Text is active.
- **Provider lifecycle:** live switching, restart persistence, and rollback to 3.1.1 restoring DBeaver's setting.
- **Welcome:** the first-run and upgrade prompts.
- **Preferences:** the Apply, Cancel and Restore Defaults round trip.
- **VA-01..05** on the installed ZIP and on the portable archive. The VA-02 probe now really executes `DROP` (#38).
- **Portable archives** (`qa/isolated/portable-check.sh`), on both architectures, x86_64 under emulation:
  - offline start with the bundled runtime;
  - exact plug-in version;
  - live editor add-in;
  - first-run prompt;
  - restart;
  - nothing written outside the folder or to a personal profile.
- The bundled SQLite self-test passes in the installed plug-in on Linux aarch64.

**Not verified:** macOS and Windows installed behavior, including the owner's GUI checklist, and the portable archives for those platforms (#94).

### Known limitations

As in [3.2.0 Beta 1](#320-beta1), plus:
- If DBeaver crashes or is killed while SQL Ghost Text is the provider and the plug-in is then uninstalled, DBeaver's automatic completion stays off. Re-enable it in **Preferences → Editors → SQL Editor → Code Completion** (#92). Switching to native before uninstalling avoids this.
- A connection with its own SQL editor setting that enables automatic completion keeps native completion in its editors, and SQL Ghost Text stays inactive there (#93).
- Plug-ins installed through P2 into an existing DBeaver are still removed by starting DBeaver with `-clean` (#72). The portable archives are not affected.

## 3.2.0-beta.1

Pre-release of 3.2.0 Context Intelligence, for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.2.0.v202612041820-beta1`. It updates 3.1.1 in place from the beta channel or the release ZIP. History, learned values and preferences are kept.

### What's new

- **Virtual foreign keys** (#8). Relationships you define in DBeaver (**Logical structure → Add virtual foreign key**) are offered as JOIN conditions, labelled *Virtual foreign key*. They are read from DBeaver's local model without any query and only for the same data source, catalog and schema. A declared key with the same condition takes precedence.
- **Temporary tables** (#38). After `CREATE TEMP TABLE recent_orders (order_id int, …)` runs successfully, `recent_orders` and its columns are offered in that editor's session only. Rollback, `ON COMMIT DROP`, `DROP`, `ALTER`/`RENAME` and reconnect are followed. Nothing is stored.
- **Columns after `schema.table.`** (#55), when that table is in the query without an alias.
- **Large catalogs** (#68). A typed fragment finds schemas beyond the first 96 names on every driver.
- **Offline installation** (#76). The ZIP is a self-contained P2 repository.

### What's fixed

- **Date ranges** (#30). After `ts >=`, the "any time today" range is no longer offered before a continuing expression such as `+ INTERVAL '1 day'` or `::timestamp`, where it changed the filter.

### Verification

See the GitHub release for the exact commit and checksums.
- STANDARD on the exact ZIP.
- Real-server tests on PostgreSQL 17 and SQLite: virtual keys, temporary-table lifecycle across two physical sessions, exact rows selected by the temporal offers, and schema discovery at 104 schemas, including generic-driver modes.

**Not verified:** installed DBeaver GUI behavior (owner checklist [MANUAL-ACCEPTANCE-3.2.0](qa/3.0/MANUAL-ACCEPTANCE-3.2.0.md)), the three-way installed benchmark against native DBeaver and 3.1.1 (#27), MySQL, StarRocks, Windows and Linux.

### Known limitations

As in [3.1.1](#311), plus:
- Temporary tables: names that need quotes, `LIKE` and `CREATE … AS` columns are not offered. Neither are temporary tables from another session or created before the plug-in started.
- On drivers that fold identifiers (for example Oracle), a quoted mixed-case schema is not found by fragment.

## 3.1.1

Stable hotfix for the identifier discovery regression in 3.1.0 (#69), published under the owner's release authorization after their acceptance of 3.1.1 Beta 1. Plug-in version `3.1.1.v202612041344`. It updates 3.1.0 and 3.1.1 Beta 1 in place through **Installed Software → Update…** (stable or beta channel). History, learned values and preferences are kept. It contains no 3.2.0 work.

### What's fixed since 3.1.0

- **Automatic lists while typing** (#33, #69). In 3.1.0 only the list after a qualifier dot opened by itself. Tables, views, schemas and unqualified columns now open automatically again, including with SQL to the right of the caret. Learned history no longer hides them. This is the default (**Suggestions: Automatic**).
- **Name fragments** (#35, #54). A typed fragment finds columns (`date` → `created_date`, `payment_date`) and tables (`invoice` → `fact_supplier_invoice_daily_snapshot`) after the prefix matches. The exact name ranks first.
- **Schemas** (#68) appear in relation positions with their own icon. Choosing one inserts `schema.` and lists its relations; views are marked as views.

### Verification

See the GitHub release for the exact commit and checksums, and [release-3.1.1](qa/3.0/evidence/release-3.1.1.md) for the evidence.
- The owner accepted 3.1.1 Beta 1 overall in installed DBeaver, using the preconfigured acceptance environment with PostgreSQL 17 and seven schemas. No individual check results were recorded.
- STANDARD passed on the exact ZIP.
- `DiscoveryEditorTest` drives the production editor add-in: 56 checks on SQLite and 29 on PostgreSQL, with warm key-to-visible-list P95 about 24 ms.
- The P2 swap stress test for #65 always left exactly one installed bundle.

**Not verified:** MySQL, StarRocks, Windows, Linux, CI (#19).

### Known limitations

As in [3.1.0](#310), plus:
- Names that need quoting are listed only after you type `"` (#73).
- An unqualified name is searched only in the current schema.
- Do not start DBeaver with `-clean` after installing (#72).

## 3.1.1-beta.1

Hotfix pre-release for the identifier discovery regression the owner reported on installed stable 3.1.0 (#69), for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.1.1.v202612041254-beta1`; updates 3.1.0 in place from the beta channel. History, learned values and preferences are kept. Contains no 3.2.0 work.

### What's fixed

- **Automatic lists while typing** (#33, #69): in 3.1.0 a reset in the editor controller let only the list after a qualifier dot (`o.`) open by itself; lists for tables and views after `FROM`/`JOIN`, for schemas, and for columns typed without a qualifier never opened without ⌘⌥G. They open again, also with SQL to the right of the caret, and learned history no longer hides them. Ghost Text continues the SQL where no list is open.
- **Name fragments** (#35, #54): typed fragments find columns (`date` → `created_date`, `payment_date`) and tables (`invoice` → `fact_supplier_invoice_daily_snapshot`, three or more characters) after the prefix matches; the exact name ranks first.
- **Schemas** (#68): offered in relation positions next to tables and views, with their own icon; choosing one inserts `schema.` and opens the list of its relations.

### Verification

See the GitHub release for the exact commit and checksums. New `DiscoveryEditorTest` drives the production editor add-in with key events on a real JFace editor and SQLite metadata (attached schema); it fails on 3.1.0 and passes 56 checks here, with warm key-to-visible-list P95 about 24 ms (budget 100 ms). STANDARD on the exact ZIP. **Not verified:** installed DBeaver GUI behavior (owner checklist [MANUAL-ACCEPTANCE-3.1.1](qa/3.0/MANUAL-ACCEPTANCE-3.1.1.md)), native DBeaver completion conflicts, PostgreSQL/MySQL/StarRocks (no servers available), Windows and Linux.

### Known limitations

As in [3.1.0](#310). Table fragments need three characters; column fragments come from the relation's cached column list (at most 96 names per request); MySQL/MariaDB databases appear as schemas.

## 3.1.0

Stable release of the 3.1.0 prediction milestone, published under the owner's explicit release authorization. Plug-in version `3.1.0.v202612041202`. Updates 3.0.x, 3.1.0 Beta 1 and the 3.0 betas in place through **Installed Software → Update…** (stable or beta channel); history, learned values and preferences are kept. The consolidated owner GUI checklist ([MANUAL-ACCEPTANCE-3.1.0](qa/3.0/MANUAL-ACCEPTANCE-3.1.0.md)) runs on this release; 3.1.0 Beta 2 was prepared but not published.

### What's new since 3.0.1

- **History replay past a single learned value** (#50), on by default: while value learning is on, a remembered statement continues past a comparison value when exactly one value was learned for that comparison, at or after that statement's latest run. Two values, an older value, another connection, schema or column, a changed operator, a sensitive statement or value learning off all stop it before the value as before. Turn it off in **Preferences → SQL Ghost Text → Continue remembered statements past a value…**.
- **Contested history stops early** (#64, CT-044 revised): exact and template replay follow your latest statement only while its continuation holds at least 65% of the time-decayed weight of the matching history; where your habits split, the Ghost Text stops at the shared part. A habit you changed takes over after a few runs.
- **Quoted column prefixes with several tables** (#33): `SELECT "Art` lists the matching quoted columns when you request the list; case-sensitive, a shared name inserted qualified, an auto-closed quote replaced.
- **Table fragments** (#54) and **output aliases in HAVING and without AS** (#34) from [3.1.0 Beta 1](#310-beta1).
- **Fix:** values of a statement executed while value learning was off are no longer learned when learning is switched on before the statement is stored.

### Verification

See the GitHub release for the exact commit and checksums and [release-3.1.0](qa/3.0/evidence/release-3.1.0.md) for the evidence. STANDARD on the exact ZIP (490 acceptance tests); public-v1 identical to 3.0.1. Golden report: recall 218/219, 0 incorrect offers; the CT-044 revision turns HIS-003 and HIS-015 into abstentions and lowers useful characters from 1553 to 1496. Frozen analytical-v1 unchanged except two characters at 50 executions (savings 0.1505); with value learning on, reported separately, unchanged at displayed savings 0.1438. Literal-replay matrix (#50), contested-replay tests and the timed personalization benchmark (#6, #64). P2: install, update from 3.0.1 and rollback to 3.0.1 in a disposable copy.

**Not met / not verified:** gate 10 useful length (G 0.088 by default, 0.092 with values; #23 stays open). Installed DBeaver GUI checks (owner checklist MC-01..MC-05), server dialects (Docker unavailable), Windows and Linux, CI (#19).

### Known limitations

As in [3.0.0](#300). Where competing habits have no clear majority, history Ghost Text is now shorter than in 3.0.1 (#64); Top-1 in the timed benchmark drops where no habit dominates, in exchange for far fewer wrong offers.

## 3.1.0-beta.1

Pre-release of the 3.1.0 prediction milestone, for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.1.0.v202612041042-beta1`; updates 3.0.x and earlier betas in place from the beta channel. History, learned values and preferences are kept.

### What's new

- **Table fragments** (#54): after `FROM` or `JOIN`, typing three or more characters also lists tables and views whose name contains them, in the written schema or the current one. They come after the prefix matches: matches at a word boundary first, then the rest. Choosing one replaces only what you typed and keeps a schema prefix and the SQL to the right. They never appear as Ghost Text. Quoted names are not searched by fragment yet.
- **Output aliases** (#34): in `HAVING` conditions on MySQL/MariaDB and SQLite, the SELECT's aliases are offered (aggregates included). Aliases written without `AS` after a call or `CASE` expression (`COUNT(*) n`) are offered at `ORDER BY` and `GROUP BY` like other aliases.
- Contains the 3.0.1 fixes (#43, #17, #7).

### Verification

See the GitHub release for the exact commit and checksums. STANDARD on the exact ZIP; golden report and public-v1 identical to 3.0.0; real SQLite tests for fragment search (middle and end fragments, literal underscore, views, results beyond a full page, an attached schema) and for HAVING/implicit aliases. **Not verified:** installed DBeaver GUI checks (owner checklist pending), server dialects (Docker unavailable), Windows and Linux, CI (#19).

### Known limitations

As in [3.0.0](#300), except the #43 sibling-column offer (fixed).

## 3.0.1

Stable release of the 3.0.1 reliability milestone. Plug-in version `3.0.1.v202612041024`. Updates 3.0.0, 3.0.1 Beta 1 and the 3.0 betas in place through **Installed Software → Update…** (stable or beta channel); history, learned values and preferences are kept. The owner accepted 3.0.1 Beta 1 as a whole; this release has the same production code.

### What's new

The fixes of [3.0.1 Beta 1](#301-beta1): competing column history after `WHERE alias.` (#43), defined and documented value abstentions (#17), and no queued metadata lookups for rows passed with details open (#7).

### Verification and open items

See the GitHub release for the exact commit and checksums. STANDARD on the exact ZIP; P2 updates from 3.0.0 and 3.0.1 Beta 1 in a disposable copy. Not verified: the individual owner checklist results, installed F2 timings (#7), closed-editor memory checkpoints (#24), installed latency (#27), real JDBC beyond SQLite, Windows and Linux, CI (#19).

### Known limitations

As in [3.0.0](#300), except the #43 sibling-column offer (fixed).

## 3.0.1-beta.1

Pre-release of the 3.0.1 reliability milestone, for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.0.1.v202612041014-beta1`; updates 3.0.0 and the 3.0.0 betas in place through **Installed Software → Update…** on the beta channel. History, learned values and preferences are kept.

### What's new

- **Competing column history** (#43): after `WHERE o.`, history from single-table queries no longer decides alone when queries joining the same table filtered on another column as often. A column needs the same majority for that table as any inline offer; the list keeps its order. A clear habit still completes.
- **Learned values** (#17): nothing is offered in block selection (column editing), with several carets or a selection, while DBeaver's own completion list is open, or when value learning is off. Values are learned from the first execution, except from statements longer than 8,192 characters or ones that mention passwords, secrets, tokens or keys. This was the behavior before; it is now tested and documented.
- **Suggestion list details** (#7): with F2 details open, moving quickly through a long list no longer queues one database metadata lookup per row passed. The selected row waits for at most the lookup already running; a lookup nobody waits for any more is skipped.

### Verification

See the GitHub release for the exact commit and checksums. STANDARD on the exact ZIP; synthetic replays against 3.0.0: analytical-v1 precision 1.000 at 0–100 executions (3.0.0: 0.955 from three executions), coverage and savings unchanged; golden report and public-v1 identical. A UI probe of the list in the lightweight SWT editor (not installed DBeaver) measures the details timings. **Not verified:** installed DBeaver GUI checks (owner checklist pending), CT-138 heap checkpoints (#24), real JDBC beyond SQLite, Windows and Linux, CI (#19).

### Known limitations

As in [3.0.0](#300), except the #43 sibling-column offer (fixed).

## 3.0.0

Stable release of SQL Ghost Text 3.0. Plug-in version `3.0.0.v202612040808`. It updates 2.0 and every 3.0 beta in place through **Installed Software → Update…**. The owner tested the acceptance candidate manually and approved it for release on 2026-12-04. This release has the same production code. That approval is a product decision; it is not evidence that every technical gate below has passed.

### What's new since beta 6

- **History replay through punctuation and output aliases**: a remembered `,` or `)` and an `ORDER BY` output alias that the typed statement declares are replayed. Text after the cursor still takes precedence (#50).
- **Faster suggestion list**: type labels for the first 20 rows load one at a time in the background. Column details are read only while F2 details are open, and Shift+Tab examples wait for the selected column's details (#7).
- **Multiline Ghost Text (experimental, off by default)**: with `-Dsqlghost.spike.multiline=true` in `dbeaver.ini`, a replayed statement continues across its remembered line breaks, with the relative indentation you used. Word wrap and host-styled lines fall back to one line (#44).
- **SQL templates (experiment)**: `qa/experiments/sql-snippets.xml` holds `sgcase` and `sgrow` for DBeaver's own template import. They are not installed by the plug-in (#28).
- Everything from betas 1–6: the automatic adaptive list, F2 details and Shift+Tab examples, learned literal values, Parameter Info, foreign key JOIN predicates with index and row-multiplication notes, GROUP BY and output-alias suggestions, and verified history replay.

### Verification

- **Exact artifact:** STANDARD on the release commit and the exact release ZIP. This covers the JUnit acceptance, property and learning suites; 380 golden scenarios with 0 incorrect offers in 258 and 220/221 required suggestions; and the lightweight SWT editor test, which now runs on macOS. The FAST regression set passed.
- **Frozen corpus:** the public-v1-extended replay is identical to beta 4. On analytical-v1 (warm), precision is 1.000 with 0 hallucinated identifiers. Useful coverage is 0.826 against 0.391 for 2.0.
- **Upgrade data:** learned history written by beta 6 is read in full by 3.0.0, and the reverse also works for rollback; the files are byte-identical. Preference keys and the preference store are unchanged.
- **Installation:** a headless P2 installation of the release ZIP into a disposable DBeaver 26.2.5 copy, and an update from beta 6 to 3.0.0 in such a copy, each leave one active bundle whose JAR equals the release ZIP's.
- **Owner acceptance:** the owner ran the manual acceptance session ([MANUAL-ACCEPTANCE.md](qa/3.0/MANUAL-ACCEPTANCE.md)) on macOS arm64 and approved the candidate.

### Known limitations

Open acceptance criteria. These are not met, are blocked, or were not run, and they are tracked in [ACCEPTANCE-MATRIX.md](qa/3.0/ACCEPTANCE-MATRIX.md) and GitHub Issues:

- **Gate 10:** the length target is not met. Warm gap closure is G = 0.083 by default and 0.135 with the multiline flag, against a target of ≥ 0.25. The other gate 10 criteria pass (#23).
- **Gate 9:** recall is 220/221. Scenario WIN-004 awaits independent semantic review (#22).
- **Gate 12:** installed latency against DBeaver's native completion was not measured (#27). Headless engine latency passes: worst P95 is 4.82 ms.
- **Gate 13:** the memory and soak test was not run. DBeaver may keep closed SQL editors in memory (upstream CT-138, #24).
- **Gate 14:** real JDBC was tested only on SQLite. PostgreSQL, MySQL and StarRocks are blocked because no container engine is available.
- **Gate 15:** only macOS arm64 is verified; Windows and Linux are not. Two editor mutations need a Linux display (#21).
- **Gates 8, 16 and 18:** an independent holdout, five independent users and an independent audit need external people.
- **CI:** GitHub Actions does not run on this account (#19); all results are from local runs.

Behaviour:

- After three or more executions, a column used with a different set of joined tables may be offered in a simpler query (#43).
- History replay stops at functions unknown to the dialect and at literal values (#50).
- A quoted prefix (`"Art`) with several tables in scope does not open the column list (#33).
- Temporary tables created in the editor's session may be missing from completion when DBeaver reads metadata on a separate connection (#38).
- Date suggestions are not offered on SQLite (by design, #30).
- Multiline Ghost Text and the SQL templates are experimental and stay opt-in (#44, #28).
- The plug-in is not signed, so DBeaver asks you to confirm unsigned content (#20). **Help → Check for Updates** checks only DBeaver itself.
- Learned history and values stay in the local workspace. They may contain SQL and literal values from executed queries.

### Install, update, rollback

See [INSTALL.md](INSTALL.md). The release ZIP checksum is in `SHA256SUMS.txt` on the release page. The 3.0 betas stay available for rollback.

## 3.0.0-beta.6

Pre-release for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.0.0.v202612040645-beta6`; updates betas 1–5 in place through **Installed Software → Update…**.

### What's new

- **WITH statements**: at the main `SELECT` of a `WITH` statement, the `* FROM` template no longer comes before your history and the semantic checks. A plain `SELECT` and a subquery `(SELECT` still offer it (#43).
- **Sort modifiers**: `ASC`, `DESC` and `NULLS` need a sort expression before them. When your history continued `ORDER BY` with an output alias, shorter contexts no longer offer some other word there (#43).
- **Forward aliases in history**: replaying a statement you executed now continues through an alias that the statement declares later. Examples: `OVER (PARTITION BY t.AlbumId …)` before `FROM Track t`, or the main query of a `WITH` before `FROM ranked r`. The alias and column are checked against that statement and the live metadata. Text you have already typed after the cursor still takes precedence, and a dropped table or missing column stops the suggestion (#50).
- Everything from beta 5.

### Verification

- STANDARD on the exact release commit and ZIP (commit on the GitHub release): JUnit acceptance, property and learning suites, and 380 golden scenarios with 0 incorrect offers. Scenario WIN-003, a known gap until now, passes. The FAST regression set has new tests. The lightweight SWT editor test is blocked on macOS (focus, #21).
- Synthetic replay: the frozen public-v1-extended corpus is identical to beta 5. On analytical-v1 (#23), cold and warm precision are 1.000 (2.0: 0.500 / 0.750), with 0 hallucinated identifiers, 0 positions lost to 2.0, and warm coverage of 0.739 (2.0: 0.391). Gate 10 is still not met: warm gap closure is 0.074 against the 0.25 target. Even a perfect single-line display could reach only 0.242, so multiline display (#44) is needed.
- A headless P2 update from beta 5 to this release through the public beta channel.
- **Not verified for this beta:** real JDBC on PostgreSQL, MySQL and StarRocks (SQLite only), Windows and Linux. No GitHub Actions CI on this account (#19); all results are local.

### Known limitations

As in [beta 5](#300-beta5), except the `* FROM` template after a CTE (fixed). After three or more executions, a column used with a different set of joined tables may be offered in a simpler query (#43).

### Install, update, rollback

See [INSTALL.md](INSTALL.md). Release ZIP checksum: `SHA256SUMS.txt` on the release page. Betas 1–5 stay available for rollback.

## 3.0.0-beta.5

Pre-release for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.0.0.v202612040608-beta5`; updates betas 1–4 in place through **Installed Software → Update…**.

### What's new

- **Multiline history**: when an earlier statement was written over several lines, the replayed suggestion now ends at its line break. Ghost Text shows one line, so the rest was previously offered flattened onto the current line, which no longer matched your layout. Continue on the next line to get the next part. History stores only the positions of line breaks, never comments or indentation (#42).
- **ORDER BY after a set operation**: `ORDER BY` after `UNION`, `INTERSECT` or `EXCEPT` offers the first arm's output aliases, which is what the engines accept (#34).
- **Shutdown save**: when DBeaver closes, the plug-in now waits up to 5 seconds for the final history save. Before, the save was only queued and could be cut off by the exit, losing the last few observations.
- **Offline install**: [INSTALL.md](INSTALL.md) explains that the release ZIP registers the beta channel for later updates, and how to keep the installation strictly offline (#20).
- Everything from beta 4.

### Verification

- STANDARD on the exact release commit and ZIP (commit on the GitHub release): JUnit acceptance, property and learning suites, 380 golden scenarios with 0 incorrect offers, and the FAST regression set with new tests for the line-break replay. The lightweight SWT editor test is blocked on macOS (focus, #21).
- Synthetic replay: the frozen public-v1-extended corpus is identical to beta 4 (open-test precision 1.000). The new analytical-v1 corpus of longer multiline SQL (#23) gives warm precision 0.933 vs 0.750 for 2.0 and 0 positions lost to 2.0, but gate 10 is still not met (precision below 0.99; see #43).
- GUI Archive installation of beta 4 in a disposable DBeaver 26.2.5 copy (#20), and a headless P2 update from beta 4 to this release through the public beta channel.
- **Not verified for this beta:** real JDBC on PostgreSQL, MySQL and StarRocks (SQLite only), Windows and Linux. No GitHub Actions CI on this account (#19); all results are local.

### Known limitations

As in [beta 4](#300-beta4), plus: at the outer `SELECT` after a CTE the suggestion may be `* FROM` instead of your column list (#43).

### Install, update, rollback

See [INSTALL.md](INSTALL.md). Release ZIP checksum: `SHA256SUMS.txt` on the release page. Betas 1–4 stay available for rollback.

## 3.0.0-beta.4

Pre-release for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.0.0.v202612040515-beta4`; updates betas 1–3 in place through **Installed Software → Update…**.

### What's new

- **Lists on empty slots**: typing a space after `FROM` or `JOIN` opens the table list; a space after `SELECT` (or `SELECT DISTINCT`) or a comma in the SELECT list opens the columns of the statement's source, including a `FROM` already written to the right of the caret. Without a resolvable source nothing opens. `GROUP BY`, `ORDER BY`, `WHERE`, function arguments, comments and strings still wait for the first letter (#33).
- **Columns of several tables**: with two or more tables in scope, a typed column name lists each table's columns with the owning alias. A name both tables have is offered once per table and inserted qualified (`ar.ArtistId`), replacing the typed letters as one undoable edit (#33).
- **Index evidence**: F2 column details list the indexes that contain the column (leading, position *k* of *n*, unique, partial or containing expressions). List rows show `indexed` for a column that leads an index. Foreign key JOIN candidates say `indexed on both sides` or on which side. Evidence is shown only when the driver reports it; nothing is ever called "unindexed" (#32).
- **Any time today**: after `<timestamp column> >=` the value list offers `CURRENT_DATE AND col < CURRENT_DATE + 1` (MySQL: `+ INTERVAL 1 DAY`; StarRocks: `DATE_ADD(…)`), a half-open calendar-day range in the session time zone (#30).
- Unquoted compared columns typed in another letter case (`o.CREATED_AT`) now find their declared type (#30).
- Everything from beta 3.

### Verification

- STANDARD on the exact release commit and ZIP (commit on the GitHub release): JUnit acceptance, property and learning suites, 380 golden scenarios with 0 incorrect offers, and the FAST regression set with new tests for each change (SQLite fixtures for indexes, partial and expression indexes, role foreign keys, and the execution of a qualified column inserted where the bare name is ambiguous). The lightweight SWT editor test is blocked on macOS (focus, #21).
- Headless P2 update of a disposable DBeaver 26.2.5 copy (macOS arm64) from beta 3 to this release through the public beta channel: one active bundle, installed JAR equal to the ZIP plug-in.
- **Not verified for this beta:** the new behaviour inside an installed DBeaver UI, real JDBC on PostgreSQL, MySQL and StarRocks (SQLite only; the day-range and index expressions follow the engines' documentation), Windows and Linux. No GitHub Actions CI on this account (#19); all results are local.

### Known limitations

As in [beta 3](#300-beta3), plus: quoted column prefixes do not open the multi-table list (#33); PostgreSQL expression indexes report the expression text as a column name, so they are not marked as expression indexes (#32); the day range uses the session time zone only (#30).

### Install, update, rollback

See [INSTALL.md](INSTALL.md). Release ZIP checksum: `SHA256SUMS.txt` on the release page. Betas 1–3 stay available for rollback.

## 3.0.0-beta.3

Pre-release for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.0.0.v202612040450-beta3`; updates beta 1 and beta 2 in place through **Installed Software → Update…**.

### What's new

- **GROUP BY from the SELECT list**: at `GROUP BY` (after `BY` or a comma) the suggestion list offers the SELECT expressions that are not grouped yet, all together and one by one, in their original spelling. Constants, aggregates, window and volatile expressions are left out; ROLLUP, CUBE and GROUPING SETS are not handled (#36).
- **Row multiplication in JOIN candidates**: a foreign key candidate says "one o row can match several i rows" when the child key is not unique, "at most one … row" when a primary key or unfiltered unique index proves it, and nothing when metadata cannot tell. With `SUM`, `AVG` or `COUNT` over parent columns in the statement it adds that each parent row is counted once per match (#37).
- **Search the list by meaning**: the list's filter field matches name fragments in any order (`cust id` → `customer_id`, camelCase) and words of loaded column descriptions (#35).
- Everything from beta 2.

### Verification

- STANDARD on the exact release commit and ZIP (commit on the GitHub release): JUnit acceptance, property and learning suites, 380 golden scenarios with 0 incorrect offers, and the FAST regression set with new tests for each change (including an SQLite execution of the produced GROUP BY and of a multiplied SUM). The lightweight SWT editor test is blocked on macOS (focus, #21).
- Headless P2 update of a disposable DBeaver 26.2.5 copy (macOS arm64) to this ZIP: one active bundle, installed JAR equal to the ZIP plug-in.
- **Not verified for this beta:** the new behaviour inside an installed DBeaver UI, real JDBC on PostgreSQL, MySQL and StarRocks (SQLite only), Windows and Linux. No GitHub Actions CI on this account (#19); all results are local.

### Known limitations

As in [beta 2](#300-beta2), plus: grouping suggestions do not check that each qualifier resolves (#36); column descriptions are searchable only after the list has loaded them (#35); temporary tables created in the editor's session may be missing from completion when DBeaver reads metadata on a separate connection (#38).

### Install, update, rollback

See [INSTALL.md](INSTALL.md). Release ZIP checksum: `SHA256SUMS.txt` on the release page. Beta 1 and beta 2 stay available for rollback.

## 3.0.0-beta.2

Pre-release for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.0.0.v202612040440-beta2`; updates beta 1 in place through **Installed Software → Update…**.

### What's new

- **Right Arrow keeps the rest** of a replayed suggestion after accepting its first token (#13).
- **⌘⌥G with non-Latin layouts** on macOS: the command also binds to the key in the Russian, Ukrainian and Belarusian layouts (#14).
- **Automatic list at typed names**: typing a table name after `FROM`/`JOIN`, or a column name after `SELECT`, `WHERE`, `ON`, `BY`, a comma or an operator, opens the list for the single resolved relation (#33, part).
- **Output aliases** from the SELECT list are offered first at `ORDER BY`, and at `GROUP BY` in PostgreSQL, MySQL/MariaDB, SQLite and StarRocks (not aliases of aggregates or window functions) (#34, part).
- **Parameter Info** opens on the first overload that accepts the arguments typed so far (#16); **Alt+Up / Alt+Down** (⌥↑ / ⌥↓) switch overloads while the hint is visible (#3).
- **Date and time filters**: after a comparison operator against a column whose declared type is DATE or TIMESTAMP, the list offers the current date or instant and an editable literal in the dialect's spelling (PostgreSQL, MySQL/MariaDB, StarRocks). SQLite is left out because its storage format cannot be read from metadata (#30, part).
- **Letter case of examples**: loaded text examples show a summary such as "2 uppercase, 1 lowercase" (#11).
- **Foreign key JOIN as Ghost Text** when exactly one foreign key links the joined table to the statement and history has nothing; several keys stay in the list (#18).
- **Foreign key JOIN predicates in CTE statements, subqueries and comma lists**; a CTE that shadows a table never uses that table's keys (#29).

### Verification

- STANDARD on the exact release commit and ZIP (see the GitHub release for the commit): JUnit acceptance, property and learning suites, 380 golden scenarios with 0 incorrect offers, and the FAST regression set including new tests for each change above. The lightweight SWT editor test is blocked on macOS (focus, #21) and was not run.
- Headless P2 install of this ZIP into a disposable DBeaver 26.2.5 copy on macOS arm64, and in-place update from beta 1 on that copy: one active bundle, installed JAR equal to the ZIP plug-in, SQL Ghost data unchanged.
- **Not verified for this beta:** the new behaviour inside an installed DBeaver UI (the test machine's screen was locked), real JDBC on PostgreSQL, MySQL and StarRocks (Docker unavailable), Windows and Linux. GitHub Actions CI does not run on this account (billing lock, #19); all results are from local runs.

### Known limitations

- **Stable acceptance is incomplete**: independent sealed holdout, installed latency comparison (#27), memory and soak (#24), real JDBC beyond SQLite, Windows and Linux, five independent users and an independent audit are open. Engine latency (JMH, headless): worst P95 4.82 ms, worst P99 4.94 ms.
- Columns that exist in several joined tables are not yet offered with their owning alias (#33).
- Date filters do not yet offer an "any time today" range (#30).
- Alt+Up / Alt+Down are fixed keys, not rebindable commands (#3).
- Parameter Info may close when its overload arrows are clicked (#15, not reproduced).
- Two golden scenarios (WIN-003, WIN-004) await independent semantic review (#22); the +50% length target is not met (#23).
- DBeaver may keep closed SQL editors in memory (upstream CT-138, #24).
- The plug-in is not signed; DBeaver asks to confirm unsigned content (#20). **Help → Check for Updates** checks only DBeaver itself.
- Learned history and values stay in the local workspace and may contain SQL and literal values from executed queries.

### Install, update, rollback

See [INSTALL.md](INSTALL.md). Release ZIP checksum: `SHA256SUMS.txt` on the release page. Beta 1 stays available for rollback.

## 3.0.0-beta.1

Pre-release of SQL Ghost Text 3.0 for evaluation on a backed-up DBeaver installation. Not a stable release. Plug-in version `3.0.0.v202612031830-beta1`.

### What's new

- **Automatic adaptive dropdown** after `alias.` or `table.`: icons, the typed part in bold, the type on the right, up to eight rows; it filters in place as you type.
- **Quick Documentation (F2)** for columns, tables and views from JDBC metadata.
- **Five-row data preview (Shift+Tab)**: example values load only on request, with a timeout; can be turned off.
- **Standalone Parameter Info** above function calls: current argument, return type, overloads.
- **Learned literal values** from executed queries, stored locally, never from statements with credentials, secrets or account commands; **Clear learned values…** removes only them (#10).
- **Longer historical replay**: exact replay continues through `GROUP BY`, `ORDER BY`, `HAVING`, window and `CAST` clauses, after closed literals and with quoted identifiers; each replayed qualifier, alias and column is checked against the active scope (#5).
- **Set operations**: each `UNION` / `INTERSECT` / `EXCEPT` branch has its own aliases.
- **Foreign key JOIN predicates** in the suggestion list with any projection and after a comment above the statement (#4).
- **Shift+Tab** loads examples only for a column; otherwise DBeaver's own Shift+Tab runs (#2).
- **Update site**: install through **Help → Install New Software**, update through **Installed Software → Update…**; 2.0 is updated in place ([INSTALL.md](INSTALL.md)).
- Inline Ghost Text, multi-token acceptance (Tab, →), alias learning, context-aware completion and local-only operation continue from 2.0.

### Verification

- Headless, on the production prediction pipeline: 380 golden scenarios (219/221 required suggestions, 0 incorrect offers in 258, 82/82 required abstentions, 0 invented names, deterministic); about 12,500 property variants; 160 stateful typing and learning sequences; 49 of 54 semantic mutations killed (3 equivalent, 2 blocked); against frozen 2.0 on the same workload, +70% correct suggestions cold and +28% warm.
- FAST and STANDARD on the release commit; the lightweight SWT editor test is blocked on macOS (focus) and was not run.
- Disposable DBeaver 26.2.5 copy on macOS arm64 with a synthetic SQLite database, through the DBeaver UI: update from an older 3.0 build to this beta and from this beta to a later test build (**Installed Software → Update…**), update from 2.0 with **Install New Software**, uninstall and rollback to 2.0; one active bundle each time, the installed JAR matches the release ZIP, preferences and learned history kept. The README recordings come from this copy.
- The owner accepted the UI on macOS arm64 development builds.

### Known limitations

- **Stable acceptance is incomplete.** Not done: independent sealed holdout, 3.0 performance and memory measurements (the JMH run failed with `AssertionError: Title` before producing a result), long soak test, real JDBC on PostgreSQL, MySQL and StarRocks (SQLite only), Windows and Linux, five independent users, independent audit.
- After a partial acceptance with →, the remaining replay can be shorter than the original statement (for example ` c.` instead of ` c.Country =`).
- Parameter Info does not pick the overload from the number of arguments typed; switch with ‹ ›. Drivers that report only an argument count (SQLite) show `substr(2 arguments)` instead of argument names.
- Foreign key JOIN predicates appear in the suggestion list (⌘⌥G / Ctrl+Alt+G), not as automatic Ghost Text.
- With a non-Latin keyboard layout active (for example Russian), DBeaver may not trigger ⌘⌥G / Ctrl+Alt+G; switch the layout or rebind the command in **Preferences → General → Keys**.
- Two golden scenarios (WIN-003, WIN-004: expression replay inside window functions) are not suggested; they await independent semantic review.
- The 3.0 target of +50% suggestion length over 2.0 is not met: on positions both versions cover the length is equal, and on the reference corpus the ceiling is about +10%.
- Editor lifecycle mutations MUT-13/16 need a Linux display.
- DBeaver may keep closed SQL editors in memory (upstream CT-138).
- The plug-in is not signed; DBeaver asks to confirm unsigned content during installation.
- DBeaver's **Help → Check for Updates** checks only DBeaver itself; plug-in updates come from **Installed Software → Update…**.
- Learned history and values may contain SQL and literal values from executed queries; they stay in the local workspace.

### Install, update, rollback

See [INSTALL.md](INSTALL.md). Release ZIP checksum: `SHA256SUMS.txt` on the release page.

## 2.0.0.preview

- Preview использует PatriciaTrie, fastutil и JGraphT. Точная история обрабатывается перед Greedy Decoding. Смесь 0,70 / 0,20 / 0,10 учитывает массу OTHER. Проверены JDBC на SQLite, PostgreSQL и MySQL, чистая установка p2 и обновление 1.6.2 на отдельной копии macOS. Сравнение с 1.6.3 и незакрытые критерии приёмки описаны в [PREDICTION-2.0.md](docs/history/PREDICTION-2.0.md).

## 1.6.3 — границы запросов и частота команд

- Контекст, история и алиасы используют один текущий запрос. Редактор отделяет соседние `SELECT` без точки с запятой, когда следующий запрос начинается на новой строке.
- Кандидаты в начале команды ранжируются по частоте в истории подключения с начальным весом для распространённых команд. Чужие алиасы не входят в список кандидатов.

## 1.6.2 — последовательность ввода и история

- До `FROM ` автоматические подсказки ограничены текущим этапом SQL. Пустые строки редактора не получают подсказок.
- Алиасы предлагаются в начале предикатов. История ищет самые свежие совпадения с началом текущего SQL в своём подключении. Табуляция и стрелка вправо принимают серое продолжение целиком.
- Добавлены сценарии набора, удаления текста и конфликтующей истории в 24 воспроизводимых порядках.

## 1.6.1 — последовательные подсказки и компактная карточка

- На пустом SQL-редакторе подсказки молчат. После `S` выше ранжируется `SELECT`; после `SELECT` предлагается продолжение `* FROM`; таблицы загружаются после `FROM` с ограничением списка метаданных.
- После `WHERE`, `ON` и `HAVING` предлагаются алиасы текущего запроса. История больше не подбирает фрагмент из другого запроса по последнему совпавшему слову.
- Карточка убирает дубли имени колонки, таблицы и алиаса. Примеры показываются в SWT-таблице `# / Value`.
- Автотесты контекста, истории и SQLite/JDBC прошли. Установка p2 в DBeaver CE 26.2.5 под macOS подтверждена. После установки UI-сценарии ещё требуют проверки пользователем; Windows не проверялась.

## 1.6.0 — встроенный анализ DBeaver, 27 ноября 2026

- Для выбора свободных алиасов плагин дополнительно обращается к фоновой семантической модели SQL-редактора DBeaver. Пока результат недоступен, работают локальный разбор и история. Анализ выполняется в фоновом потоке.
- Внешний LSP отсутствует. Диалект, функции и метаданные продолжают поступать от DBeaver и активного соединения.
- Автотесты SQLite и PostgreSQL прошли. На Linux проверены p2-обновление 1.5.2 → 1.6.0, запуск редактора и выбор свободного алиаса. Отдельно не подтверждено, какие из предложений были изменены именно семантической моделью.
- StarRocks, Windows, macOS и нагрузочное поведение долгого фонового разбора не проверены. Зависимость от API модели DBeaver проверена только для 26.2.4.

### Следующий этап

- Проверить семантическую модель на вложенных запросах и CTE и добавить UI-регрессию, различающую результат DBeaver и локального разбора.
- Провести userflow, измерения отзывчивости и проверку StarRocks/Windows; затем подготовить миграцию и приёмку 2.0.0.


## 1.5.2 — 27 ноября 2026

- По запросу удалены экспериментальный внешний LSP-клиент, настройка пути к серверу и зависимость Gson, добавленная для него. Версия возвращена на линию 1.5.
- Подсказки в выражениях дополнены совпадающими ключевыми словами активного SQLDialect DBeaver. Метаданные и функции продолжают использовать активное подключение и диалект DBeaver.
- Автотесты прошли на SQLite и PostgreSQL. Откат 1.6.0 → 1.5.2 через p2 выполнен в изолированной установке на Linux. StarRocks, Windows и macOS не проверялись.
- Если установлена 1.6.0, удалите её через Installed Software, перезапустите DBeaver и установите архив 1.5.2. Обычный Check for Updates не устанавливает более старую версию.

### Следующий этап

- Продолжить интеграцию встроенного анализа DBeaver для контекста запроса, диалектов и метаданных, не подключая внешний языковой сервер.
- Проверить StarRocks, пользовательские сценарии, сохранение настроек при откате и конфликт встроенного окна автодополнения с Tab.

---

Историческая запись 1.6.0 ниже описывает удалённый эксперимент и не относится к текущей сборке.

## 1.6.0 — отозванный эксперимент с внешним LSP

- Добавлен экспериментальный LSP-клиент для локального `sql-language-server`, запускаемый при явном указании исполняемого файла в настройках. Результаты простых вставок отображаются в списке по Ctrl+Alt+G.
- Метаданные, история и синтаксис DBeaver остаются отдельными источниками. Диалект и список доступных имён передаются как нестандартные initializationOptions; их поддержка сервером не подтверждена. Пароли DBeaver серверу не передаются.
- На Linux проверены p2-обновление и отображение ответа тестового LSP-сервера в DBeaver, автоматический обмен и fallback при недоступном файле. Обмен с sql-language-server 1.7.1 прошёл, но сервер без собственной конфигурации БД вернул пустой список. SQLite и PostgreSQL прошли автотесты.
- Ограничения: LSP-сервер не входит в архив; в него передаётся открытый SQL-документ. Сниппеты и textEdit не применяются. Интеграция с метаданными DBeaver в реальном сервере, StarRocks, Windows и macOS не проверены. 1.6.0 — экспериментальная сборка, а не завершённая приёмка 2.0.

### Следующий этап

- Согласовать и реализовать реальный адаптер метаданных для выбранного сервера, проверить схемы, диалекты и StarRocks.
- Добавить поддержку безопасных LSP textEdit и сниппетов с тестами курсора, отмены и задержек; провести пользовательскую и кроссплатформенную приёмку.


## 1.5.1 — 27 ноября 2026

- В начале SQL-запроса подсказки учитывают ключевые слова, которые предоставляет активный SQLDialect DBeaver. Функции и JDBC-метаданные по-прежнему берутся из активного подключения.
- Проверены автотесты SQLite и PostgreSQL, включая изоляцию диалектных ключевых слов.
- LSP-клиент и языковой сервер ещё не подключены. Исследованы sql-language-server и sqls: оба обычно создают отдельное подключение к базе и не принимают непосредственно существующее JDBC-соединение DBeaver. Интеграция требует отдельного адаптера и проверки жизненного цикла, приватности SQL и соответствия схем. StarRocks и Windows не проверены.

### Следующий этап

- Реализовать и протестировать LSP-транспорт, согласование диалекта и адаптер метаданных DBeaver; сравнить на пользовательских сценариях и подключениях, включая StarRocks.
- Завершить приёмку предыдущих этапов и проверки миграции для 2.0.0.


## 1.5.0 — 27 ноября 2026

- При вводе `li` после имени поля в WHERE, HAVING или ON доступен шаблон `LIKE '%%'`. После вставки курсор находится между знаками процента, регистр введённого значения сохраняется.
- Для PostgreSQL по идентификатору диалекта DBeaver предлагается `ILIKE`; для SQLite такой вариант не добавляется. Список функций по-прежнему берётся у активного SQL-диалекта DBeaver.
- Автотесты прошли на SQLite и PostgreSQL, включая шаблон в верхнем и нижнем регистре и исключение строк/комментариев. В DBeaver 26.2.4/Linux проверены p2-обновление, выбор шаблона и ввод `AbC` между процентами.
- Ограничения: шаблон предлагается по синтаксису без проверки типа колонки, поддержка диалектов неполная. Сравнение со сторонним LSP, проверка StarRocks, Windows, macOS и пользовательская приёмка не выполнены. 1.5.0 ещё не принят полностью по ТЗ.

### Следующий этап

- Завершить FR-08: сравнить штатный анализ DBeaver с подходящим LSP на корпусе запросов, проверить имена в кавычках, CTE и области видимости разных диалектов.
- Проверить выбор шаблона по типу данных и провести пользовательские сценарии 1.3–1.5 на StarRocks и Windows.
- Затем перейти к 2.0.0: миграция с 1.1.0, матрица совместимости, пользовательские и нагрузочные проверки.


## 1.4.0 — 27 ноября 2026

- JOIN: предложения по нескольким предыдущим таблицам в простых цепочках, составные ключи и self JOIN. Поддержаны простые некавыченные алиасы и условия равенства.
- После `ON a.column = ` предлагается только правая часть простого условия. Предполагаемые связи отмечены отдельно; совпадения двух общих `id` больше недостаточно.
- В предложениях по FK показывается имя ограничения, если оно доступно. Для SQLite используется идентификатор из метаданных. В карточке колонки показан введённый некавыченный алиас.
- Тесты SQLite, PostgreSQL и MySQL 8.0.46 прошли, включая составные ключи, self JOIN, две схемы и отмену выполняющегося запроса PostgreSQL. Предыдущая сборка 1.4.0 проверена в DBeaver 26.2.4/Linux с выбором правой части JOIN; финальная правка подписи FK прошла автоматические тесты.
- Ограничения: вложенные JOIN, имена и алиасы в кавычках, частично введённая правая часть и сложные предикаты не поддержаны для новых предложений. StarRocks, Windows и macOS не проверялись. Полная приёмка userflow 1.3/1.4 остаётся открытой.

### Следующий этап

- Завершить пользовательскую приёмку и диагностику на StarRocks и Windows, включая конфликты горячих клавиш DBeaver.
- Развивать поддержку синтаксиса разных СУБД и LIKE по этапу 1.5; проверить LSP и штатный анализ DBeaver по одинаковому набору запросов.


## 1.3.3 — 27 ноября 2026

- При чтении метаданных карточка учитывает каталог и схему и сохраняет точный регистр имён таблиц в кавычках. В карточке показывается квалифицированное имя таблицы, если оно доступно.
- Добавлен интеграционный тест PostgreSQL для одноимённых таблиц в разных схемах, разных типов, описаний и примеров, а также для имён с кавычками и разным регистром.
- Пройдены тесты SQLite, PostgreSQL и MySQL 8.0.46. StarRocks, Windows и графический поток с двумя схемами не проверены.
- Следующая работа: показать алиас в карточке, проверить отмену медленного запроса и пользовательские сценарии в DBeaver; после закрытия приёмки 1.3 перейти к JOIN в 1.4.


## 1.3.2 — 27 ноября 2026

- При вводе `sel` в автоматических подсказках первым предлагается дополнение ключевого слова `select`, а не целый запрос из истории.
- Tab принимает один токен из подсказки истории, что позволяет самостоятельно выбрать имя таблицы. Полное предложение доступно через список Ctrl+Alt+G и Enter.
- При пустом префиксе SQL-команды выбирается регистр по уже введённым ключевым словам.
- Проверены автоматические тесты SQLite и PostgreSQL. В DBeaver 26.2.4 на Linux обнаружено, что собственное окно автодополнения DBeaver может перехватывать Tab и вставлять SELECT в своём регистре.


## 1.3.1 — 27 ноября 2026

- В списке подсказок тип колонки показывается после фоновой загрузки метаданных. Фильтр ищет по имени, типу и доступному описанию.
- Кнопка Cancel loading отменяет запрос примеров. При смене выбранной колонки или закрытии окна выполняется попытка отмены. Результат отменённого запроса не отображается и не сохраняется в кэше. Скорость остановки зависит от JDBC-драйвера.
- При смене каталога или схемы данные прежнего контекста не используются для обновления списка.
- Автотесты прошли на SQLite, PostgreSQL и MySQL 8.0.46 с MySQL Connector/J 9.2.0. В DBeaver 26.2.4 под Linux проверены установка, типы в списке и фильтр по типу.

Ограничения: StarRocks и Windows не проверены. Реальная отмена медленного запроса и поиск по описанию на сервере с заполненными комментариями ещё требуют интеграционной проверки. Приёмка этапа 1.3.0 из ТЗ остаётся открытой, в том числе для полного имени и алиаса в карточке и изоляции одноимённых таблиц разных схем.

## Следующий этап

1. Завершить приёмку 1.3: добавить полное имя и алиас в карточку, проверить две схемы, поиск по описанию, отмену медленного запроса и StarRocks.
2. Перейти к 1.4: несколько связей JOIN, составные ключи, self JOIN и точные предложения правой части условия с проверкой типов.
3. Выпускать Release Notes и план следующего этапа после каждой завершённой версии.
