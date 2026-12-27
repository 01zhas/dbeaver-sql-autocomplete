# Changelog

## Unreleased
- The saved table lists of a datasource are no longer deleted by `CREATE`, `ALTER` or `DROP` of a table or view: they stay on disk, come back as stale hints after the live lists are dropped, and the next lookup asks the server again. Role, schema and user changes still delete them. Before, one `CREATE TABLE` made a slow datasource list every schema from the start, also after a restart.
- Saved table lists are no longer lost by other paths either: a damaged row of the saved file costs only that row, a file in another format or with a damaged header is moved aside as `.unreadable` instead of being overwritten by the next save, and switching the opt-in metadata index keeps the saved lists as hints. `MetadataEngineTest.savedListsSurvive` lists every statement and store event with what it may do to the lists.
- ORDER BY is offered as ghost text after a window's PARTITION BY list, and ghost text now also draws in front of brackets the editor closed itself.
- StarRocks connected through the MySQL driver is recognised: when the driver reports MySQL 5.1.0 (what StarRocks answers MySQL clients), one background `SELECT current_version()` per connection confirms it, and the StarRocks rules (grammar words, window functions with `OVER (`, date spellings) apply from then on. Real MySQL and MariaDB are never asked; history learned earlier stays found.
- No keyword is offered where a query names an alias after `AS` (`FROM t AS gro|` no longer completes `group by`; `CAST(x AS type)` is unchanged) (#161). Where an operand starts (after `GROUP BY`, `ORDER BY`, a comma, an operator) the list no longer shows words that only continue an operand (`IS NOT NULL`, `AND`, `IN`, `LIKE`, `ASC`, `AS`...), and conditions and `QUALIFY` do not offer `AS` (#227).
- MariaDB functions are looked up like MySQL's: the MariaDB product name used to skip the function catalog, so a user-defined function (`f_to|` → `f_total(x int)`) was never offered there.
- MySQL and MariaDB offer `row_number() over (`, `rank`, `dense_rank`, `lag`, `lead`, `ntile`, `first_value` and the other window functions (MySQL 8.0.2+, MariaDB 10.2+) although they publish no function catalog (#253). Lists of statement grammar words (`ALTER TABLE t |`, `CREATE |`, `SHOW |`) keep the most common word first instead of sorting by length.
- Grey ghost text without Ctrl+Space where the grammar leaves one word: `GROUP |` → `BY`, `ORDER |` → `BY`, `PARTITION BY x |` → `ORDER BY`, `DISTRIBUTED BY |` → `HASH(`, `DUPLICATE |` → `KEY`, `GROUPING |` → `SETS`, `UNION ALL |` and after a CTE → `SELECT`, `WITH c |` → `AS`. Several or optional words stay in the Ctrl+Space list. `UPDATE ... SET a = 1 |` offers `WHERE`, and `GROUP BY |` offers `ROLLUP (`, `CUBE (`, `GROUPING SETS (` on StarRocks, PostgreSQL and Oracle.
- Grammar words for statements beyond queries on StarRocks, PostgreSQL and MySQL: `CREATE` (table, view, materialized view, database), column attributes, StarRocks table clauses in order (`DUPLICATE KEY`, `PARTITION BY`, `DISTRIBUTED BY HASH(`, `BUCKETS`, `PROPERTIES`), `ALTER TABLE`, `DROP ... IF EXISTS`, `TRUNCATE`, `SHOW`, `EXPLAIN`. Set operators, `IN (`, CTE names and window frames list only the words the grammar allows.
- Date offers also appear inside `IN (...)` and after `DATE(column) =` / `CAST(column AS DATE) =` (#252).

- More window-function snippets in the explicit list (Ctrl+Space in a select list): `DENSE_RANK`, `LAG`, `LEAD`, `NTILE`, `FIRST_VALUE`, plus a "top N per group" query template (`ROW_NUMBER` in a subquery, works everywhere including StarRocks). Filtering a date or datetime column (`WHERE dt >= `) now also offers "7 days ago" and "start of the month" in each dialect's own spelling (PostgreSQL, MySQL, StarRocks, Oracle), next to the current date and the typed literal. A date kept in a text or integer column (`20261227`, `'2026-12-27'`) is offered in the format its column description names (yyyyMMdd, yyyy-MM-dd, yyyy-MM-dd hh:mm:ss, yyyyMM); with no format in the description nothing is guessed. `GROUP BY ro|` and `cu|` continue to ROLLUP ( and CUBE ( on PostgreSQL, StarRocks and Oracle.
- Learned history no longer keeps DBeaver busy. Reading the journal of 5000 long statements at start took 28 s of CPU, 20 GB of short-lived memory and 335 MB kept; now 6 s, 3.6 GB and 159 MB (each statement is analysed in one pass and kept in one scope, and the newest are read first, so recent habits work at once and the ceilings leave out the oldest). With a full journal every executed query used to read all of it again (about 25 s); now that happens once per 500 displaced rows and takes 5 s. New `FullJournalTest`; `HistoryMemoryTest` limit 200 -> 100 MB.
- Habits survive the day: the line history (continuations, aliases, familiar words) held 500 entries over all connections, about 30 multi-line queries; now 5000. Dev corpus, 60 other queries later: r@1 0.82 -> 0.88, r@5 0.85 -> 0.97.
- `SELECT |` offers the queries this user runs next to `* FROM`, which hid them, and lets typing continue them; `* FROM` stays first while nothing else was executed or `SELECT *` is a habit. `SELECT p.` before any FROM lists the verified columns of the table recent queries called `p`, also inside a call, a window or a common table expression. Dev corpus after one execution: r@1 0.83 -> 0.89, r@5 0.90 -> 0.97, inline correct 0.77 -> 0.84, inline wrong 0.029 -> 0.009.
- A learned line is no longer offered when loaded metadata proves that a table or `alias.column` it names is gone.
- Suggestions no longer stop at a just typed opening quote (`FROM "`): the analysis threw there, and cut the last letter of a quoted name that was not closed yet.
- The unused fastutil library left the bundle: 38.6 -> 17.1 MB.
- Memory of the learned-history index cut by 5-6 times (a reviewer reported a heavy metadata cache; the heavy part was the history index, and the connection-wide fallback of the previous change had doubled it): next-word rows hold one or two counts in small arrays instead of a hash map each, statement-prefix counts are keyed by a 64-bit hash instead of the prefix text (that was quadratic in statement length), the connection-wide copy keeps contexts of up to three words and no prefix counts, and a connection stops learning new long contexts after 150 000 rows (100 000 statement prefixes) while known ones keep counting. 800 long varied statements: 590 MB -> 101 MB; 5000: about 1.9 GB -> 0.4 GB. Dev-corpus quality is unchanged. New `HistoryMemoryTest` guards it. The log now tells a busy UI thread (`ui-dispatch`) from this plug-in's own UI work (`ui-run`).
- Search Everywhere popup sizes follow the font instead of fixed pixels: row height, type badges (now drawn, not bitmaps), filter icons, window width and the search field. With larger fonts or display scaling (Windows 125–150 %) the search text no longer sits at the top of its field and the type column is no longer cut off.
- Habits carry over between databases of one connection as a weak fallback (owner decision 2026-12-25): every observation is also counted for the whole connection (`HistoryIndex.ANY`), and next-word counts, statement counts and the latest statements are read from there only while the asked database/schema has none for these words. Lines, statement starts, words and literal values stay scoped (#166), and the fallback never crosses connection, login or dialect. Dev corpus, history learned in another database: r@1 0.36 -> 0.60, inline correct 0.19 -> 0.44, inline wrong 0.041 -> 0.027; same database unchanged (0.85 / 0.78).
- Test `HabitRetentionTest` replays the dev corpus with the history learned in the asked scope and in another database: r@1 0.37 without habits, 0.84 with the habits of this database, 0.36 with the habits of another database (history is scoped by database and schema, #166). The history lives in its own files (`learned-sql.tsv`, `prediction-history.tsv`), apart from the metadata cache, so a cache reset does not erase it.
- Saved columns now reach the editor: after a restart they stand in for the live list (kept in the spelling they were stored in) until the server answers. Column lists have their own quota in the saved store, so they never push out table lists or function catalogs. Columns of written relations load after the caret lookup, and `extract(.. from ..)`, `IS DISTINCT FROM`, comments, strings and CTE column lists are no longer taken for relations (independent audit of #240).
- The column list of a table is saved between sessions like the table lists (names only, plain names, dropped with them on a structure change): after a restart `alias.` offers the saved columns at once and the server's answer replaces them in the background, so a dropped or renamed column does not stay (#238).
- Columns of the tables already written in the statement (FROM/JOIN name followed by a space) are read in the background while typing continues, so `alias.` finds them ready. Live stand, 600 ms round trip: first column after `from tbl x` and a pause 2.4 s to 0.47 s; after a restart 3.05 s to 0.43 s.
- Stand: `scenarios.sh` reports the first-suggestion aim (1 s) apart from the regression thresholds; `.github/workflows/stand.yml` runs it every night and on demand.
- StarRocks: the list of builtin functions is read once per connection (the server cannot filter it) and every two-letter bucket is cut from that one answer, instead of one full dump per bucket, two of them at once.
- Saved and live table lists survive more: a refresh that fails (timeout, lost connection) keeps the list instead of wiping it; `USE` and an ordinary `SET` no longer delete every saved list (only role, session and catalog changes and DDL do, and the list is asked for again right after); the list is also refreshed on a slow datasource (one request per expiry); a name the list does not know falls through to the normal lookups, and an exact name is never hidden behind longer ones.
- Table names: the whole table list of a schema (up to 20 000 names) is now loaded once in the background, kept in memory and saved between sessions, so every typed prefix is answered locally. Before, each new letter or word could start another request, which on a slow network took five seconds or more; after a restart the first list now appears at once from the saved list while the server is asked again. A large list is cut to one page of suggestions, as before.
- Search Everywhere: redesigned popup: flat filter tabs (All, Objects, Code, Scripts, Files, Commands; `Alt+0`…`Alt+5`) with two small icon toggles for the active connection (`Alt+6`) and asking the database (`Alt+7`), coloured type badges, highlighted matches, muted secondary text, light and dark themes; text search inside open editors (Enter jumps to the line); objects of the active connection are searched first or only; when the saved names find nothing, the database itself is asked through the active connection (`information_schema`: table, column and routine names, routine code, view definitions; at most 60 rows, 8 s limit, nothing is stored). Enter on such a hit opens the object in DBeaver's own editor. On StarRocks, names, columns and view definitions are found; it has no stored procedures, so routine code is not searched there. With "Ask the database" pressed the search also reads DBeaver's own DDL text (on StarRocks `SHOW CREATE TABLE`) of the tables of the active schema only, at most 200 objects and 20 s, cancellable; the DDL is compared and dropped, never stored, and the status line says when the limit cut the search short.
- "Delete saved names" (Preferences) no longer fails silently: when a saved index file cannot be deleted (for example it is locked on Windows), the other files are still deleted and the page shows which error stopped it. Before, the first undeletable file ended the reset and the page said nothing.

## 4.0.2 — 2026-12-17

Plug-in version `4.0.2.v202612180352`.

- Search Everywhere supports `:` for SQL templates in the current editor and boosts active connection and schema matches. DDL indexing recognizes two-character fields and skips strings and comments. INSERT hints recognize bracketed identifiers.
- Closing an editor no longer deletes the datasource's saved lookups. Background reads preserve newer answers and respect invalidation. Empty answers no longer corrupt the file. Stored suggestions remain provisional until checked.
- Explicit completion skips the typing delay. Prefix searches skip unrelated pages. Slow operations appear under `SQL Ghost latency` in the workspace log. See [diagnostics](DIAGNOSTICS-WINDOWS.md).
- Generated function names respect the SQL keyword case preference (#216).

- A new SQL script of a datasource that is already in use starts with the names loaded for it before: table lookups, column details and type labels are shared by all editors of the datasource (the editor's own connection no longer splits them) and a list's table rows are labelled with one request instead of two per row (#214, #215).
- Table and schema names a datasource answered are kept on disk (`lookups/` in the plug-in's state folder, names only) and restored after a restart. Saved table suggestions require live confirmation. They are forgotten when the datasource's structure changes.
- Lines `SQL Ghost cache hit|stale|miss|seeded db=… key=…` in DBeaver's log (Help → Show Log) say why a list started empty.

- **Search Everywhere** (`Shift Shift` or `Ctrl+Shift+Alt+A`): one popup for tables, views, columns, routines of all connections, scripts, open editors, commands and settings. Fuzzy match, recents first, prefixes `@` `/` `>` `?` (#209).
- Search Everywhere keeps itself current and small: names are forgotten by disuse, not by a size limit: an item unused for the set number of days (default 90, times 1 + how often you used it) is dropped, and frequently or recently used items rank higher (200,000 per source stays as an emergency fuse), scripts are updated from file changes (add, delete, rename) instead of rescans, and an entry whose object or script no longer exists is dropped when you open it (the snapshot is rewritten). Objects open in DBeaver's own editor, scripts in the normal SQL editor.
- Search Everywhere also finds words inside the code of routines, views and tables you open (column names, variables, called objects): the definition is read once in the background and only its distinct words are kept (setting "Find words inside the code…"). The result shows where the word occurs and opens that object.
- Search Everywhere fixes found on a real PostgreSQL: the shortcut is now `Ctrl+Shift+Alt+A` (`Ctrl+Shift+A` clashed with DBeaver's "Set as default" and was ignored in object editors; double Shift is unchanged); expanding a Functions, Views or Tables folder now also remembers the code words of its routines and views and the column names of its tables (up to 300 objects per expansion, in the background); `$body$` tags and string literals no longer produce noise words.
- Catalog names (schemas, tables, views, routines, optionally columns) of every connection, for any database, are saved as a names-only snapshot and loaded at startup, so search works after a restart without connecting (#208). Saved lookup hints require live validation before insertion.
- Inlay hints: `INSERT INTO t (a, b) VALUES (1, 2)` shows `a:` and `b:` in front of the values, taken from the statement's own column list (no database access). Rows with a different number of values get no hints. Setting: *Show column names in front of INSERT ... VALUES values* (on by default). Uses the platform's code-mining extension point, SQL editors only.
- New **Report issue…** button in the preferences (Project group): a short editable report (plug-in, its version, DBeaver version, platform) copied to the clipboard. Nothing else is collected or sent.

## 4.0.1 — 2026-12-11

Plug-in version `4.0.1.v202612111540`.

- New setting **SQL keyword case** (Automatic, UPPERCASE, lowercase) for generated syntax and templates; identifiers, literals and history rows keep their spelling (#197).
- The completion list draws its label and metadata over its full width (#196).

## 4.0.0 — 2026-12-11

Plug-in version `4.0.0.v202612111105`. Everything in the 4.0.0 betas below, and since beta.6:

- Templates for CTEs (also recursive), grouped and joined queries, conditional and running totals, CAST, EXTRACT, dates and JSON, gated by dialect and server version (#123, #124).
- PostgreSQL: `WITHIN GROUP`, `ILIKE`, `NULLS`, `RETURNING`, `MERGE` on 15 and later; `filter` only after aggregates (#182, #183). StarRocks: `LEFT`/`RIGHT` after an alias, `FROM t PARTITION (` (#181).
- `sum(` stays above the SUM templates (#195).

## 4.0.0-beta.6 — 2026-12-10

Plug-in version `4.0.0.v202612101045-beta6`. Experimental pre-release; see [release notes](RELEASE-NOTES.md#400-beta6).

- Delete Line, Undo and other editing commands no longer leave an empty phantom line while a multiline suggestion is shown (#189).
- The automatic list closes at once when the name you typed is all it has left, and no longer offers a name whose acceptance would change nothing (#148). Longer matches stay; Backspace brings the list back; Ctrl+Space still lists everything.
- The list selects the best row when columns arrive after it opened, keeps your row while typing narrows it, and is recomputed when a statement is recorded after it was built (#186).
- Two editors of one connection under different database roles no longer read each other's learned SQL; more role and transaction changes are followed, and temporary table names are not kept after a rollback (#170, #130, #157).
- PostgreSQL and StarRocks: new continuations for half-written constructs (CTE, CAST types, CASE, window frames, upsert assignments); Ghost Text only where one word is certain.
- Oracle: keywords, hierarchy, MERGE, FETCH FIRST and analytic forms, 53 documented functions and several snippets. Checked against Oracle documentation only, not against an Oracle server.

## 4.0.0-beta.5 — 2026-12-09

Plug-in version `4.0.0.v202612090745-beta5`. Experimental pre-release; see [release notes](RELEASE-NOTES.md#400-beta5).

- PostgreSQL lists `RECURSIVE` from two letters after `WITH`; StarRocks completes `LATERAL` after `CROSS JOIN` or a `FROM` comma (#182).
- Observed joins rank only in the catalog and SQL dialect where they were seen, no longer in every database of the connection with the same schema and table names. Saved history that records no catalog is kept but not used for join ranking (#169).
- PostgreSQL functions that SQL cannot call (an `internal` argument or result, trigger functions) are no longer offered, so `string_agg` and `array_agg` are not listed behind their support functions (#184).
- A statement executed twice is also offered about another table, column or alias of the same shape, once `FROM` is typed and the columns exist there (#158).

## 4.0.0-beta.4 — 2026-12-09

Plug-in version `4.0.0.v202612082249-beta4`. Experimental pre-release; see [release notes](RELEASE-NOTES.md#400-beta4).

- PostgreSQL (#182): `ON CONFLICT`, `DO NOTHING|UPDATE`, `UPDATE SET`, `excluded`, `WITH RECURSIVE`, `UNION ALL`, `LATERAL`, `FILTER (WHERE`, `OVER` after window-only calls and `WINDOW` complete without history. Measured headlessly against the function catalog of server 16.16; not yet checked in an installed DBeaver.
- A multi-line suggestion cut short by the time budget is recomputed on the next key instead of being typed through as if complete (#179).
- StarRocks (#152): aggregate and window functions are offered after a select-list comma and ranking functions after `QUALIFY`; functions with many overloads no longer hide other names; table functions after a `FROM` comma or `LATERAL`; `QUALIFY` (server 2.5+) and `LEFT/RIGHT ANTI|SEMI` complete without history. Measured headlessly against the function catalog of server 3.3.22; not yet checked in an installed DBeaver.
- The remaining #172 limits (partial pools, per-key re-sort, metadata delay) were measured and left unchanged; a seeded typing/Backspace test now checks every reused answer against a fresh one. No behaviour change.
- Learned SQL follows more role changes: `SET LOCAL ROLE` at transaction end, initialisation SQL, and two editors under different roles. When the role cannot be told (a rolled back `SET ROLE`, `set_config`, a `DO` block), nothing learned is shown or stored until `RESET ROLE` or reconnect (#170).

## 4.0.0-beta.3 — 2026-12-08

Plug-in version `4.0.0.v202612081846-beta3`. Experimental pre-release; see [release notes](RELEASE-NOTES.md#400-beta3).

- Fewer repeated database requests while typing (#175, #177, #178). Until a table's details are opened, the list filter no longer matches its column count, primary key or referenced tables.
- The table cache is asked for again at most once a minute, so a navigator Refresh does not bring the per-key table queries back until reconnect (#177).
- On SQL Server, a name typed inside an open or auto-closed `[bracket]` is completed and closed (#174).
- In a select list typed before its `FROM`, an explicitly opened list offers the columns of recently queried tables (#152).
- Column type labels and details are read again after a statement that changes the catalog (#176).
- Typing a table name no longer makes DBeaver's background parser query the server on every key: the schema's tables are loaded into DBeaver's own cache once (#175).

## 4.0.0-beta.2 — 2026-12-08

Plug-in version `4.0.0.v202612080953-beta2`. Experimental pre-release; see [release notes](RELEASE-NOTES.md#400-beta2).

- No flicker or recomputation while a word is typed or erased (#172); learned SQL per database user and role (#157).

## 4.0.0-beta.1 — 2026-12-08

Plug-in version `4.0.0.v202612080557-beta1`. Experimental pre-release; see [release notes](RELEASE-NOTES.md#400-beta1).

- Shared recommendation pipeline, learning after one execution, per-schema learned knowledge (#152, #166), more cold-start suggestions, faster first lists on slow databases (#162).
- A column of the queried table is listed ahead of a database function with the same prefix (#147).
- With the automatic list open, the table or column completion is drawn inline beside it too, and a prediction that arrives late no longer erases that text (#146).
- Enter is no longer swallowed when the selected name is already typed in full (#148).
- After a snippet's fields are filled and linked editing ends (Esc), one Undo restores the text before the snippet (#142).
- The list you open yourself works before a `FROM` clause is written; it used to open nothing (#143).
- A completion no longer mixes the typed case with the catalog's (`am` + `OUNT`) (#139).
- Column rows show the data type's icon; `PK`, `FK`, `indexed` and `partition key` are written beside the type. Partition keys are read from PostgreSQL, MySQL and StarRocks catalogs (#140).

## 3.3.0 — 2026-12-07

Plug-in version `3.3.0.v202612062009`. Stable release. Updates 3.2.5 in place and keeps learned history and preferences. See [release notes](RELEASE-NOTES.md#330).

- Multiline Ghost Text (#44), on by default (**Preferences → SQL Ghost Text**, switch off there).
- Dialect-aware SQL snippets with editable linked fields (#28), in the list you open yourself.
- Inline Ghost Text and the dropdown are shown together; Tab accepts the inline continuation, Enter the selected row (#120).
- The persistent metadata index is no longer experimental: on by default for PostgreSQL connections, opt out per connection, delete all saved names in the preferences (#83-#87). Names only, per verified server, database, user, role and search path; always revalidated before use.
- Adaptive metadata cache: soft TTL 2-60 minutes from observed churn; bounded background queue; failed key/index lookups retry after 30 s (#85, #103).
- Names that need quoting before a quote is typed (#73); tables created in a successful execution at once (#112); schemas and relations in a chosen schema (#68); saved names in automatic lists (#86).
- INSTALL.md and the Installation preferences describe the `-clean` limitation of ordinary P2 installs (#72).
- QA: Xvfb editor tier in CI, isolated STANDARD image, corrected benchmark aggregation (#87, #106, #70, #109).

## 3.2.5 — 2026-12-05

Plug-in version `3.2.5.v202612050555`. Stable release; contains 3.2.0 Beta 1 and 3.2.5 Beta 1 and 2. See [release notes](RELEASE-NOTES.md#325).

Since 3.2.5 Beta 2:

- Every release has a portable offline ZIP, `sql-ghost-text-<version>-portable.zip`. It is the self-contained plug-in repository and installs with **Archive…** without network access. The standalone Linux "portable DBeaver" archives of Beta 1 and 2 are discontinued (#91).
- DBeaver's automatic completion is now switched off in memory only while SQL Ghost Text is the provider. A crash or force quit can no longer leave it off after uninstalling. The setting left behind by Beta 1 or 2 is repaired at the next start (#92).
- When a connection's own SQL editor settings turn automatic completion on, SQL Ghost Text steps aside in that editor, says so once in the status line and names the connection in **Installation diagnostics…** (#93).
- Live metadata lookups recover after the connection was lost (server restart, network drop), like DBeaver's own. Before this, suggestions could stay empty until the connection was reopened (#99).
- Experimental index: saved names also appear before the first live lookup has identified the connection.

## 3.2.5-beta.2 — 2026-12-05 (pre-release)

Plug-in version `3.2.5.v202612042304-beta2`. Experimental persistent metadata index, first usable version (off by default). See [release notes](RELEASE-NOTES.md#325-beta2).

- After a successful CREATE, ALTER, DROP, GRANT, REVOKE or session change (SET ROLE, search_path), the connection's cached table and column names are refreshed. Before this, a dropped table could stay in the list for up to 10 minutes (#85).
- Experimental persistent metadata index (ADR-001; PostgreSQL; off until you check a connection in **Preferences → SQL Ghost Text → Experimental**) (#83, #85, #86).
  - Table names you accept from the list are saved on this computer, separately for each verified server, database, user, role and search path. Only names are saved, never data or credentials.
  - In a list you open yourself, saved names that the live list does not show appear as **Saved name (check)**. Choosing one first checks the table and your privilege live; nothing is inserted if it is gone or not accessible.
  - Requests are bounded: at most 12 per minute per connection, one at a time, 2 s each, with backoff after failures. Nothing runs at startup or for other connections.
  - **Delete all saved names…** removes everything; unchecking a connection deletes its names.

## 3.2.5-beta.1 — 2026-12-05 (pre-release)

Plug-in version `3.2.5.v202612042204-beta1`. 3.2.5 update: exclusive completion, onboarding and portable distribution. See [release notes](RELEASE-NOTES.md#325-beta1).

- Exactly one completion provider runs: SQL Ghost Text or native DBeaver SQL Assist (#89).
  - With SQL Ghost Text, DBeaver's automatic completion is turned off, and Ctrl+Space and Ctrl+Alt+G open the SQL Ghost Text list.
  - Your previous DBeaver setting is restored when you switch to native, and on every exit, so uninstalling leaves DBeaver as it was.
- First-run welcome (#88).
  - It explains what SQL Ghost Text does, lets you choose the provider and offers optional project links (star, watch releases, follow, report an issue). It is shown once.
  - Existing users who never chose a provider see a short provider prompt. *Not now* keeps native completion only.
- Preferences page regrouped (#88): Completion provider · Suggestions · History, learning and privacy · Column examples · Project. The old "Off" suggestion mode is now the native provider.
- Portable Linux archives (x86_64, aarch64) (#91).
  - Each is the official DBeaver CE 26.2.4 with SQL Ghost Text preinstalled.
  - The launcher keeps all data in the archive's own folder and starts offline.
- Installation diagnostics report whether the bundled SQLite engine works in this installation. It belongs to the experimental persistent metadata index (ADR-001, off by default, not yet used by completion), and the plug-in is about 14 MB larger.

## 3.2.0-beta.1 — 2026-12-04 (pre-release)

Plug-in version `3.2.0.v202612041820-beta1`. Consolidated 3.2.0 candidate. See [release notes](RELEASE-NOTES.md#320-beta1).

- JOIN conditions also come from DBeaver virtual foreign keys (Logical structure). They are labelled "Virtual foreign key" and scoped to the same data source, catalog and schema. A declared key with the same condition wins (#8).
- Temporary tables created in an editor's session are offered in that session, with their columns from the CREATE statement. The list follows commit, rollback, ON COMMIT DROP, DROP, ALTER/RENAME and reconnect (#38).
- After `<timestamp> >=`, the "any time today" range is offered only where the right-hand expression ends. It no longer absorbs a following `+ INTERVAL …` or `::type` and changes the filter (#30).
- With a typed fragment, schemas beyond the first 96 names are found on every driver, not only PostgreSQL. PostgreSQL filters with one bounded catalog query in the active database (#68).
- Columns are offered after a schema-qualified table name (`reporting.daily_sales.`) when that table is in the query without an alias. Same-named tables of other schemas stay separate (#55).
- The release ZIP is a self-contained P2 repository that installs and updates without network access (#76).

## 3.1.1 — 2026-12-04 (stable)

Plug-in version `3.1.1.v202612041344`. Identifier discovery hotfix for 3.1.0 (#69). Accepted by the owner on 3.1.1 Beta 1 in the preconfigured acceptance environment and published under the owner's release authorization. See [release notes](RELEASE-NOTES.md#311).

- Contains everything from 3.1.1 Beta 1 (#33, #35, #54, #68, #69); the plug-in code is unchanged since Beta 1.
- Automatic identifier lists are the default behavior (**Preferences → SQL Ghost Text → Suggestions: Automatic**); no flag is needed.
- INSTALL warns that starting DBeaver with `-clean` silently removes the installed plug-in (#72).
- Acceptance tooling: `qa/acceptance/setup-acceptance.sh` builds preconfigured DBeaver copies with a private seven-schema PostgreSQL database. It also checks at runtime that the plug-in really loads.

## 3.1.1-beta.1 — 2026-12-04 (pre-release)

Plug-in version `3.1.1.v202612041254-beta1`. Hotfix candidate for the identifier discovery regression reported on installed 3.1.0 (#69). See [release notes](RELEASE-NOTES.md#311-beta1).

- Automatic lists for tables, views, schemas and unqualified columns open again while typing; in 3.1.0 only the list after a qualifier dot opened automatically (#33, #69).
- Lists also open with SQL to the right of the caret (`SELECT cust| FROM orders`), and learned history no longer hides an eligible list.
- Columns are found by a fragment of their name (`WHERE date` → `created_date`, `payment_date`), qualified or not; the exact name ranks first (#35).
- Schemas are offered in relation positions; choosing one inserts `schema.` and lists its relations; schemas have their own icon (#68).
- An automatic list without a selectable name closes instead of showing empty.

## 3.1.0 — 2026-12-04 (stable)

Plug-in version `3.1.0.v202612041202`. See [release notes](RELEASE-NOTES.md#310). Published under the owner's explicit 3.1.0 release authorization; 3.1.0 Beta 2 was prepared but not published.

- A remembered query continues as Ghost Text past a comparison value when value learning is on and exactly one value was learned for that comparison at or after the query's latest run. On by default; **Preferences → SQL Ghost Text → History** turns it off, and it is off whenever value learning is off (#50).
- Exact and template history replay follow the latest statement only while its continuation is not contested: they stop before the first token where the latest continuation holds less than 65% of the time-decayed weight of the matching history (CT-044 revised, #64).
- Values of a statement executed while value learning was off are no longer learned when learning is switched on before the statement is stored.
- With two or more tables in scope, a partial double-quoted column name (`SELECT "Art`) lists the matching quoted columns when the list is requested; names match case-sensitively, a shared name is inserted qualified (`ar."ArtistId"`), and an auto-closed quote is replaced (#33).
- Everything from 3.1.0 Beta 1 (#54, #34) and stable 3.0.1.

## 3.1.0-beta.1 — 2026-12-04 (pre-release)

Plug-in version `3.1.0.v202612041042-beta1`. See [release notes](RELEASE-NOTES.md#310-beta1).

- After FROM or JOIN, the suggestion list also finds tables and views by a fragment of their name (three or more characters), after the prefix matches; choosing one replaces only the typed fragment (#54).
- Output aliases are offered in HAVING on MySQL/MariaDB and SQLite, and aliases written without AS after a call or CASE expression count as output aliases (#34).
- Contains the 3.0.1 fixes.

## 3.0.1 — 2026-12-04 (stable)

Plug-in version `3.0.1.v202612041024`. See [release notes](RELEASE-NOTES.md#301). Accepted by the owner on 3.0.1 Beta 1; the release has the same production code.

- Everything from 3.0.1 Beta 1 (#43, #17, #7).

## 3.0.1-beta.1 — 2026-12-04 (pre-release)

Plug-in version `3.0.1.v202612041014-beta1`. See [release notes](RELEASE-NOTES.md#301-beta1).

- After `WHERE alias.`, a column remembered only from queries over one set of tables is no longer offered as Ghost Text when queries joining the same table chose another column as often (#43).
- Block selection, several carets and the other cases in which learned values are intentionally not offered are defined, tested and documented (#17).
- Moving quickly through the suggestion list with details open no longer queues a metadata lookup for every row passed; the selected row's details arrive after at most one running lookup (#7).

## 3.0.0 — 2026-12-04 (stable)

Plug-in version `3.0.0.v202612040808`. See [release notes](RELEASE-NOTES.md#300). Accepted by the owner on the acceptance candidate `3.0.0.v202612041500-accept1`; the release has the same production code.

- History replay continues through a comma or closing bracket remembered from the executed statement, and through an `ORDER BY` output alias that the typed statement declares (#50).
- The suggestion list fills type labels for its first 20 rows in the background and loads column details only while F2 is open, so a long list opens without waiting for metadata (#7).
- Opt-in multiline Ghost Text (`-Dsqlghost.spike.multiline=true` in `dbeaver.ini`): replay across the remembered line breaks, with the remembered relative indentation; off by default (#44).
- Two importable DBeaver templates for searched `CASE` and `ROW_NUMBER()` in `qa/experiments/sql-snippets.xml`, outside the plug-in (#28, experiment).
- The lightweight SWT editor test runs without an OSGi instance location or application activation (#21).
- Everything from betas 1–6.

## 3.0.0-beta.6 — 2026-12-04 (pre-release)

Plug-in version `3.0.0.v202612040645-beta6`. See [release notes](RELEASE-NOTES.md#300-beta6).

- In a `WITH` statement, the main `SELECT` no longer offers the `* FROM` template over your own history (#43).
- `ASC`, `DESC` and `NULLS` are offered only after a sort expression, and history that continued with an output alias no longer gets a different word in its place (#43).
- History replay now continues through aliases that your earlier statement declared further on, such as `PARTITION BY t.AlbumId` before `FROM Track t`. These are checked against that statement and the live metadata (#50, part).

## 3.0.0-beta.5 — 2026-12-04 (pre-release)

Plug-in version `3.0.0.v202612040608-beta5`. See [release notes](RELEASE-NOTES.md#300-beta5).

- A replayed suggestion stops where your earlier statement started a new line, instead of offering the rest flattened onto one line (#42).
- After `UNION`, `INTERSECT` or `EXCEPT`, `ORDER BY` offers the first arm's output aliases (#34, part).
- On DBeaver shutdown the plug-in waits (up to 5 s) for its last history save instead of letting it race the exit.
- Offline installation from the release ZIP is documented: the ZIP registers the beta channel for later updates (#20).

## 3.0.0-beta.4 — 2026-12-04 (pre-release)

Plug-in version `3.0.0.v202612040515-beta4`. See [release notes](RELEASE-NOTES.md#300-beta4).

- The automatic list opens on entering an empty slot: a space after `FROM`/`JOIN` lists tables; a space after `SELECT` or a comma in the SELECT list lists the columns of the statement's source, also before an existing `FROM` (#33, part).
- With several tables in scope, a typed column name lists every table's columns; a name two tables share is inserted qualified (`al.ArtistId`) in place of the typed letters (#33, part).
- Column details (F2) show the indexes containing the column, its position, uniqueness and partial or expression indexes; list rows mark columns that lead an index; foreign key JOIN candidates say which side is indexed (#32, part).
- After `<timestamp column> >=`, the value list offers "any time today" as a half-open calendar-day range (#30, part).
- An unquoted compared column typed in another letter case finds its type (#30, part).

## 3.0.0-beta.3 — 2026-12-04 (pre-release)

Plug-in version `3.0.0.v202612040450-beta3`. See [release notes](RELEASE-NOTES.md#300-beta3).

- At `GROUP BY`, the list offers the SELECT expressions that are not grouped yet, together and one by one (#36).
- Foreign key JOIN candidates say whether one parent row can match several child rows, and warn when SUM, AVG or COUNT over parent columns would count it repeatedly (#37).
- The suggestion list filter finds columns by name fragments (`cust id` → `customer_id`) and by words of cached descriptions (#35).

## 3.0.0-beta.2 — 2026-12-04 (pre-release)

Plug-in version `3.0.0.v202612040440-beta2`. See [release notes](RELEASE-NOTES.md#300-beta2).

- Keep the rest of a replayed suggestion after → accepts its first token (#13).
- ⌘⌥G also works with the Russian, Ukrainian and Belarusian layouts on macOS (#14).
- Open the automatic list at typed table names after FROM/JOIN and at typed column names after SELECT, WHERE, ON, BY, commas and operators (#33, part).
- Offer SELECT output aliases at ORDER BY, and at GROUP BY in PostgreSQL, MySQL/MariaDB, SQLite and StarRocks (#34, part).
- Parameter Info opens on the overload that accepts the typed arguments (#16); Alt+Up / Alt+Down switch overloads (#3).
- Comparisons against DATE and TIMESTAMP columns offer the current date or instant and an editable literal in PostgreSQL, MySQL/MariaDB and StarRocks (#30, part).
- Loaded text examples show the observed letter case (#11).
- A single unambiguous foreign key predicate after `JOIN … ON` appears as Ghost Text (#18).
- Foreign key JOIN predicates in CTE statements, subqueries and comma lists; a CTE shadowing a table never borrows its keys (#29).

## 3.0.0-beta.1 — 2026-12-03 (pre-release)

Plug-in version `3.0.0.v202612031830-beta1`. Highlights: automatic adaptive dropdown, Quick Documentation (F2), five-row example preview (Shift+Tab), standalone Parameter Info, learned literal values, longer verified historical replay. Stable 3.0.0 acceptance is open; see [release notes](RELEASE-NOTES.md#300-beta1).

- Continue exact history through GROUP BY, ORDER BY, HAVING, window and CAST clauses, after closed string literals and with quoted identifiers; every replayed qualifier, alias and column is checked against the current scope and metadata.
- Do not skip a learned alias in a statistical continuation.
- Give each branch of UNION, INTERSECT, EXCEPT and MINUS its own alias scope.
- Offer foreign key JOIN predicates with aggregates, comments or quoted identifiers in the SELECT list (#4), and after comments above the statement.
- Keep Enter and Tab for the learned-value list while DBeaver's linked mode for auto-closed quotes is active.
- Publish releases to a P2 update site with beta and stable channels; versions use a timestamped qualifier so later betas and the stable release sort higher.
- Shift+Tab loads examples only for a column with examples enabled; otherwise DBeaver's own Shift+Tab runs; the hint names Shift+Tab (#2).
- Clear learned literal values separately from other history, with confirmation and an error message if the write fails (#10).
- Learn literal values locally, skipping statements with credentials, secrets or account commands.
- Standalone Parameter Info above function calls with current argument, return type and overloads.
- F2 shows verified table and view metadata for table candidates.

- Protect cropped PostgreSQL dollar-quoted strings with a background partitioner using DBeaver's SQL rules, including unfinished tags and document edits.
- Complete `LIMIT` from an unambiguous prefix after a simple SELECT or a completed literal condition in supported dialects.
- Complete `WHERE`, `GROUP BY` and `ORDER BY` from unambiguous prefixes in simple, eligible statements without requiring query history.
- Prevent MySQL `IS DISTINCT` suggestions while retaining `SELECT DISTINCT`.
- Complete PostgreSQL `IS DISTINCT FROM` and `IS NOT DISTINCT FROM` without query history.
- Complete unambiguous `IS NOT`, `IS NULL`, `IS TRUE` and `IS FALSE` prefixes without history; ambiguous prefixes remain uncompleted.
- Allow deterministic SQL keyword continuations while column metadata is loading; unverified identifiers remain suppressed.
- Preserve WHERE continuation after logical Unicode whitespace and line breaks.
- Do not force `NULL` when a user begins typing `IS NOT`; the remaining operand stays under user control.
- Complete learned aliases in the case already typed by the user, while retaining collision checks.
- Learn table aliases from explicit acceptance or repeated executed queries within their connection, dialect, catalog, schema and relation; automatic use still requires matching metadata. Ambiguous legacy alias records are not reused when a default scope is known.
- Parse alias bindings once per executed query while retaining legacy and scoped learning records.
- Update the automatic column list in place as an unquoted prefix is typed or erased; prevent stale acceptance and discard results after catalog changes.
- Show the verified function signature, current argument, return type and overload count in the parameter-information row.
- Completion lists open above the cursor when there is insufficient room below.
- Automatic and explicit completion lists use a compact layout of up to eight rows. Automatic lists hide the filter; F2 opens details, and Shift+Tab opens examples on request.
- Avoid opening the plugin's automatic column list while DBeaver's native completion session is active.
- Pass Tab and Escape to an active native completion session and clear the inline preview; Escape also cancels a pending automatic list; installed DBeaver verification remains pending.

Stable 3.0.0 gates that remain open are listed in the [acceptance matrix](qa/3.0/ACCEPTANCE-MATRIX.md).

## 2.0.0-beta.1

- Inline completion accepts the whole preview with Tab or the next SQL token with Right Arrow.
- Local history learns aliases and replays query patterns within the connection context.
- Database metadata drives object and function completions. The column popup shows the qualified name and current SQL alias.
- P2 installation, runtime behavior and performance were checked on the frozen beta archive.

See the [beta release notes](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1) and [Package I report](qa/PACKAGE-I.md) for evidence and limitations.

[Previous releases and development notes](RELEASE-NOTES.md)
