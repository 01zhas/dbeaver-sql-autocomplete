<p align="center"><img src="docs/media/sql-ghost-tile.svg" width="88" height="88" alt=""></p>

<h1 align="center">SQL Ghost Text</h1>

<p align="center"><strong>Local SQL completion for DBeaver that finishes the statement you were about to write.</strong></p>

<p align="center">
  <a href="https://github.com/01zhas/dbeaver-sql-autocomplete/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/01zhas/dbeaver-sql-autocomplete?sort=date&amp;style=flat-square&amp;color=5B45C2"></a>
  <a href="#compatibility"><img alt="DBeaver CE 26.2" src="https://img.shields.io/badge/DBeaver%20CE-26.2-2E8B74?style=flat-square"></a>
  <a href="#compatibility"><img alt="Java 21+" src="https://img.shields.io/badge/Java-21%2B-0969da?style=flat-square"></a>
  <a href="https://github.com/01zhas/dbeaver-sql-autocomplete/releases"><img alt="Plug-in downloads" src="https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2F01zhas.github.io%2Fdbeaver-sql-autocomplete%2Fstats%2Flatest.json&amp;query=%24.packages_total&amp;label=downloads&amp;style=flat-square&amp;color=2E8B74"></a>
  <a href="https://github.com/01zhas/dbeaver-sql-autocomplete/stargazers"><img alt="GitHub stars" src="https://img.shields.io/github/stars/01zhas/dbeaver-sql-autocomplete?style=flat-square"></a>
</p>

<p align="center">
  <a href="#install">Install</a> ·
  <a href="#features">Features</a> ·
  <a href="#how-it-compares">Compared</a> ·
  <a href="#keyboard">Keyboard</a> ·
  <a href="#settings">Settings</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="CHANGELOG.md">Changelog</a>
</p>

## Install

**Download** (latest stable, 4.0.2):

| File | Use it when |
|---|---|
| **[Standard ZIP](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v4.0.2/sql-ghost-text-4.0.2.zip)** (recommended) | Normal install; also adds the update site for later updates. |
| **[Portable ZIP](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v4.0.2/sql-ghost-text-4.0.2-portable.zip)** | Offline: needs no network, adds no update site. |

In DBeaver choose **Help → Install New Software… → Add… → Archive…**, select the ZIP without extracting it, tick **SQL Ghost Text for DBeaver**, click **Next** and **Finish**, trust the unsigned content, and restart DBeaver. For the Portable ZIP, also clear **Contact all update sites during install to find required software**.

**Or from the update site** (updates arrive through **Help → Installation Information → Installed Software → Update…**): in **Help → Install New Software…** paste into **Work with**

```text
https://01zhas.github.io/dbeaver-sql-autocomplete/update/stable/
```

Pre-releases are on `…/update/beta/`. Upgrading from 2.0 or 3.x keeps your learned history and preferences; back up the workspace first. Verification, rollback and uninstall: [INSTALL.md](INSTALL.md).

<p align="center"><a href="docs/media/history-replay.gif"><img src="docs/media/history-replay.gif" alt="In the DBeaver SQL editor the rest of a statement you ran before appears in grey and is accepted with Tab" width="850"></a></p>

<p align="center"><b>389</b> plug-in downloads · <b>17</b> GitHub stars</p>
<p align="center"><sub>Downloads of the install ZIPs from GitHub Releases, counted daily; installs from the update site are not counted. Live numbers in the badges above.</sub></p>

## Why SQL Ghost Text

**It predicts the rest, not just the next word.** The likely continuation appears as grey text at the caret. Press `Tab` to take it all, `→` to take one token, or keep typing.

**It knows your database.** Suggestions come from the active connection's metadata, the SQL dialect and the statements you have already run, ranked together in one list.

**It stays on your machine.** No language model, no network service, nothing sent anywhere. Learned history lives in your DBeaver workspace.

**It never guesses loudly.** Nothing changes until you accept, suggested SQL is never executed, and a replay stops where your own history disagrees with itself.

## How it compares

Numbers below are measured in installed DBeaver instances or on the same recorded workload for both sides; the sources are in [`qa/`](qa/). There was no 1.x: the first public version is 2.0.

<p align="center"><img src="docs/media/compare.svg" alt="Out of 100 times a completion was needed, how often the right one was shown, by version and against original DBeaver; time to first suggestion on a slow database" width="720"></p>

| Situation | Original DBeaver | SQL Ghost Text |
|---|---|---|
| **Fast, local database** | List opens in about 41 ms | About 61 ms. Both feel instant (under 100 ms); original is about 20 ms ahead |
| **Slow, big database** (100,000 tables, 150 ms network delay, 1 s per metadata query) | First suggestion after 0.54 s, right one in 89 of 100 | First suggestion after 0.06 s, right one in 95 of 100 |
| **Very slow database** (200 ms delay, 5 s per metadata query) | First suggestion after 8.0 s | After 6.8 s |
| **Server stops answering** | Not measured | Keeps suggesting from what it already knows: 23 of 24 right, worst case 55 ms |
| **Continues a whole statement, replays your history, learns values, templates** | No | Yes |

**The honest summary.** On a fast database the plug-in is a few milliseconds behind DBeaver's own list and nobody will feel it. The gap opens on loaded and slow databases: DBeaver has to wait for the server before it can show names, while the plug-in answers from what it has already learned about your catalog and queries, and keeps getting the answer right more often. Compared with 3.3, version 4.0 raised the share of right suggestions from 64 to 96 of 100 in the tuning replay, and from 57 to 90 of 100 when every server reply is delayed by 300 ms. On two untouched test sets the gain is smaller (1.3 and 1.4 times fewer misses).

**Limits of these numbers.** Each row comes from one run on a shared machine. The slow-database comparison with original DBeaver was measured on 3.3; 4.0 against original DBeaver on a slow database is still open ([#87](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/87)), and 4.0 shows the very first table list later than 3.3 on a cold slow connection. Raw data: [`qa/4.0/MEASUREMENTS.md`](qa/4.0/MEASUREMENTS.md), [`qa/3.0/evidence/benchmark-3.3.0-scale100k.md`](qa/3.0/evidence/benchmark-3.3.0-scale100k.md), [`qa/3.0/ACCEPTANCE-MATRIX.md`](qa/3.0/ACCEPTANCE-MATRIX.md).

## Features

| Feature | What it does |
|---|---|
| **Ghost Text** | Grey continuation at the caret, also over several lines. `Tab` accepts all, `→` one SQL token. |
| **Suggestion list** | Opens by itself after `alias.` or `table.`, with column types. Open it anywhere with `⌘⌥G` / `Ctrl+Alt+G`. |
| **History replay** | Statements you ran are offered again, also for another table or column of the same shape. Every alias and column is checked against the current query. |
| **Learned values** | After `column =`, values you used for that column before are offered. Stored locally. |
| **Foreign key JOINs** | Predicates from declared, virtual and observed keys come first after `JOIN … ON`. |
| **Templates** | CTEs (also recursive), grouped and joined queries, running totals, `CAST`, `EXTRACT`, dates and JSON, gated by dialect and server version. |
| **Parameter Info** | Function signature, return type and overloads above the call. |
| **Column details** | `F2` shows column metadata; `Shift+Tab` loads up to five example values, only when you ask. |
| **Context** | Clause and scope aware: CTEs, subqueries, set operations, temporary tables of the session, schema-qualified paths. |

### See it work

**One token at a time.** Type `SEL` and the rest appears in grey; `→` takes one token, `Tab` takes everything.

<p align="center"><img src="docs/media/token-acceptance.gif" alt="Typing SEL shows ECT in grey; Right Arrow accepts one token at a time" width="800"></p>

**History replay.** Start a statement you ran before and the rest of it appears; then pick a value you used earlier.

<p align="center"><img src="docs/media/history-replay.gif" alt="A previously run statement is completed with Tab and a learned value is chosen from the list" width="800"></p>

**Learned values.** After `column =` the values you used for that column are offered.

<p align="center"><img src="docs/media/learned-values.gif" alt="After c.Country = a list offers previously used values" width="800"></p>

**Foreign key JOINs.** After `JOIN … ON` the predicate from the foreign key comes first.

<p align="center"><img src="docs/media/fk-join.gif" alt="After JOIN … ON the list shows the foreign key predicate first" width="800"></p>

**Columns, details and example rows.** After `alias.` a list opens with column types; `F2` shows details and `Shift+Tab` loads example values.

<p align="center"><img src="docs/media/dropdown-details.gif" alt="A list of columns after a dot with details and example values for the selected column" width="800"></p>

**Parameter Info.** The signature and overloads of the function you are typing.

<p align="center"><img src="docs/media/parameter-info.gif" alt="Typing substr( shows the signature and an overload counter" width="800"></p>

**Dialects:** PostgreSQL, MySQL, StarRocks and SQLite have dedicated SQL knowledge; Oracle knowledge is checked against documentation only, and SQL Server by unit tests only. Any other JDBC connection DBeaver supports works with metadata and history.

## Keyboard

| Shortcut | Context | Action |
|---|---|---|
| `Tab` | Ghost Text | Accept the whole suggestion |
| `→` | Ghost Text | Accept the next SQL token |
| `Esc` | Ghost Text or list | Dismiss |
| `↑` `↓` | List | Move selection |
| `Enter` `Tab` | List | Insert selection |
| `F2` | List | Show or hide details |
| `Shift+Tab` | List, column selected | Load example values |
| `⌘⌥G` · `Ctrl+Alt+G` | Editor | Open the suggestion list |

Rebind it under **Preferences → General → Keys → Show SQL Ghost Text Suggestions**.

## Settings

Open **Preferences → SQL Ghost Text**.

- **Completion provider:** SQL Ghost Text or DBeaver's own SQL Assist, one at a time. Switching back restores DBeaver as it was.
- **List:** automatic while typing, or only when requested. Multiline suggestions can be turned off.
- **SQL keyword case:** Automatic, UPPERCASE or lowercase for generated syntax and templates; identifiers and literals keep their spelling.
- **Learning:** learn from executed SQL, learn literal values, continue remembered statements past a value, clear learned values.
- **Column examples:** allow them, maximum rows (1–20) and query timeout (1–15 s).
- **Persistent metadata index** (PostgreSQL, on by default, can be turned off per connection): saved table names, checked against the database before use.

Clear one connection's history with the command **Clear SQL Ghost Text History for Current Connection**.

## Privacy

Prediction, learning and storage run inside DBeaver. Learned history and values stay in your workspace and can contain SQL and literals from queries you ran. Literal values from statements that mention passwords, secrets, tokens or keys, from user and grant commands, and from statements over 8,192 characters are not learned; the sanitized statement structure can still be. Example rows are read only when you press `Shift+Tab`.

## Compatibility

| | |
|---|---|
| DBeaver | Community Edition 26.2 (tested on 26.2.4 and 26.2.5) |
| Java | 21 or later. Use the runtime bundled with DBeaver |
| Platforms | Windows, macOS and Linux. Installed testing of 4.0.0: Linux aarch64; macOS and Windows: install smoke check |
| Databases | Real JDBC tests: SQLite, PostgreSQL, MySQL, StarRocks in CI containers |

4.0.0 was published without independent code review (#128). Known limitations: [release notes](RELEASE-NOTES.md#known-limitations).

## Quality

Every pull request runs smoke, standard (including the SWT editor tier under Xvfb) and acceptance tests. Container JDBC integration and mutation tests run nightly or on manual dispatch; full benchmarks are run separately. Measured numbers and the gaps that are still open are published in the [release notes](RELEASE-NOTES.md) and under [`qa/`](qa/). No latency or large-catalog advantage over native completion is claimed beyond what is measured there.

## Build from source

```bash
export DBEAVER_PLUGIN_DIR=/path/to/DBeaver/plugins   # read-only build input
export SQLITE_JAR=/path/to/sqlite-jdbc.jar           # only for non-editor tests
./build.sh                  # compile and package the plug-in
./test.sh fast              # quick checks; also: smoke, standard, acceptance, integration
```

| Path | Role |
|---|---|
| `src/dev/sqlghost` | Plug-in source |
| `tests/` | Unit, golden, property, editor and integration tests |
| `packaging/` | p2 repository, portable ZIP, release tooling |
| `qa/` | Gates, benchmarks and evidence |

See [CONTRIBUTING.md](CONTRIBUTING.md), [DESIGN.md](DESIGN.md) and [RELEASING.md](RELEASING.md).

## The DBeaver plug-in suite

Six plug-ins by the same author. Each installs and updates on its own; [Platypus](https://github.com/01zhas/dbeaver-platypus) installs them together.

<p align="center"><img src="docs/media/suite.png" alt="Marks of the six plug-ins: SQL Ghost Text, Data Profiler, Workspace Tabs, Multi-Caret, JSON Tools, Platypus" width="900"></p>

| Plug-in | What it adds |
|---|---|
| **SQL Ghost Text** (this plug-in) | Finishes the SQL statement you were about to write |
| **[Data Profiler](https://github.com/01zhas/dbeaver-data-profiler)** | Profile columns and chart results |
| **[Workspace Tabs](https://github.com/01zhas/dbeaver-workspace-tabs)** | Folders, search and preview for open editors |
| **[Multi-Caret](https://github.com/01zhas/dbeaver-multi-caret)** | Many carets and one-step SQL wrapping |
| **[JSON Tools](https://github.com/01zhas/dbeaver-json-tools)** | JSON tree, search and copy path as SQL |
| **[Platypus](https://github.com/01zhas/dbeaver-platypus)** | One install for the whole suite |

## Documentation

[Install](INSTALL.md) · [Release notes](RELEASE-NOTES.md) · [Changelog](CHANGELOG.md) · [Roadmap](ROADMAP.md) · [Design](DESIGN.md) · [Contributing](CONTRIBUTING.md) · [Download statistics](https://01zhas.github.io/dbeaver-sql-autocomplete/stats/latest.json)

## License

No license is declared yet; see [LICENSE.md](LICENSE.md).

<a href="https://www.star-history.com/#01zhas/dbeaver-sql-autocomplete&amp;Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=01zhas/dbeaver-sql-autocomplete&amp;type=Date&amp;theme=dark">
    <img src="https://api.star-history.com/svg?repos=01zhas/dbeaver-sql-autocomplete&amp;type=Date&amp;theme=light" alt="GitHub stars over time" width="560">
  </picture>
</a>

### SQL templates in Search Everywhere

In an SQL editor press Ctrl+Shift+Alt+A or double Shift. Type `:` to list DBeaver SQL templates for that editor, including matching driver and provider templates. Type `:scount` and press Enter to insert the row-count template. Edit template definitions in DBeaver's SQL Templates preferences. Insertion uses DBeaver's own template editor support and does not run the statement.

Type `@orders` to search objects. Matches from the active connection and schema receive extra weight. With code search enabled, opening a routine or expanding a table folder indexes names such as columns, parameters and local variables. No full DDL is saved by this index. Ambiguous escape syntax can skip indexing. Older code snapshots are ignored. Reopen definitions to populate the new index.
