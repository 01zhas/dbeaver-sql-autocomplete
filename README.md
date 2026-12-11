<p align="center"><img src="docs/media/sql-ghost-mark.svg" width="72" height="72" alt=""></p>

<h1 align="center">SQL Ghost Text</h1>

<p align="center"><strong>Local SQL completion for DBeaver that finishes the statement you were about to write.</strong></p>

<p align="center">
  <a href="https://github.com/01zhas/dbeaver-sql-autocomplete/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/01zhas/dbeaver-sql-autocomplete?sort=date&amp;style=flat-square&amp;color=5B45C2"></a>
  <a href="#compatibility"><img alt="DBeaver CE 26.2" src="https://img.shields.io/badge/DBeaver%20CE-26.2-2E8B74?style=flat-square"></a>
  <a href="#compatibility"><img alt="Java 21+" src="https://img.shields.io/badge/Java-21%2B-0969da?style=flat-square"></a>
  <a href="https://github.com/01zhas/dbeaver-sql-autocomplete/stargazers"><img alt="GitHub stars" src="https://img.shields.io/github/stars/01zhas/dbeaver-sql-autocomplete?style=flat-square"></a>
</p>

<p align="center">
  <a href="#install">Install</a> ·
  <a href="#features">Features</a> ·
  <a href="#keyboard">Keyboard</a> ·
  <a href="#settings">Settings</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="CHANGELOG.md">Changelog</a>
</p>

<p align="center"><a href="docs/media/history-replay.gif"><img src="docs/media/history-replay.gif" alt="In the DBeaver SQL editor the rest of a statement you ran before appears in grey and is accepted with Tab" width="850"></a></p>

## Why SQL Ghost Text

**It predicts the rest, not just the next word.** The likely continuation appears as grey text at the caret. Press `Tab` to take it all, `→` to take one token, or keep typing.

**It knows your database.** Suggestions come from the active connection's metadata, the SQL dialect and the statements you have already run, ranked together in one list.

**It stays on your machine.** No language model, no network service, nothing sent anywhere. Learned history lives in your DBeaver workspace.

**It never guesses loudly.** Nothing changes until you accept, suggested SQL is never executed, and a replay stops where your own history disagrees with itself.

## Install

In DBeaver choose **Help → Install New Software…**, paste the update site into **Work with** and press Enter:

```text
https://01zhas.github.io/dbeaver-sql-autocomplete/update/stable/
```

Select **SQL Ghost Text for DBeaver**, click **Next** and **Finish**, trust the unsigned content, and restart DBeaver. Later releases arrive through **Help → Installation Information → Installed Software → Update…**.

- **Offline or rollback:** every release attaches a *Standard* ZIP and a *Portable* ZIP (no network needed). Add it with **Add → Archive** without extracting.
- **Pre-releases:** `https://01zhas.github.io/dbeaver-sql-autocomplete/update/beta/`
- **Upgrading from 2.0 or 3.x** keeps your learned history and preferences. Back up the workspace first.

Verification, upgrade paths, rollback and uninstall: [INSTALL.md](INSTALL.md).

## Features

| | |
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

<table>
<tr>
<td width="50%" valign="top"><b>One token at a time</b><br><a href="docs/media/token-acceptance.gif"><img src="docs/media/token-acceptance.gif" alt="Typing SEL shows ECT in grey; Right Arrow accepts one token at a time"></a></td>
<td width="50%" valign="top"><b>Columns, details and example rows</b><br><a href="docs/media/dropdown-details.gif"><img src="docs/media/dropdown-details.gif" alt="A list of columns after a dot; F2 and Shift+Tab show type and example values"></a></td>
</tr>
<tr>
<td width="50%" valign="top"><b>Learned values</b><br><a href="docs/media/learned-values.gif"><img src="docs/media/learned-values.gif" alt="After c.Country = a list offers previously used values"></a></td>
<td width="50%" valign="top"><b>Foreign key JOINs</b><br><a href="docs/media/fk-join.gif"><img src="docs/media/fk-join.gif" alt="After JOIN … ON the list shows the foreign key predicate first"></a></td>
</tr>
<tr>
<td colspan="2" valign="top"><b>Parameter Info</b><br><a href="docs/media/parameter-info.gif"><img src="docs/media/parameter-info.gif" alt="Typing substr( shows the signature and an overload counter" width="520"></a></td>
</tr>
</table>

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

## How it compares

Measured in disposable, installed DBeaver instances with a synthetic workload. Sample sizes are small (one run per version) and the host was shared, so read the numbers as indicative. Raw data and caveats: [`qa/4.0/MEASUREMENTS.md`](qa/4.0/MEASUREMENTS.md).

**4.0 against 3.3.0, same 10-round replay (240 steps)**

| | 3.3.0 | 4.0 |
|---|---|---|
| Useful suggestions | 154 | **230** |
| Missed | 86 | **10** |

**Slow and unresponsive databases**

| | 3.3.0 | 4.0 |
|---|---|---|
| 300 ms added to every server reply, useful of 72 | 41 | **65–67** |
| Server stalled completely, useful of 24 | 10 warm / 16 stalled | **23 / 23**, worst case 55 ms |
| `SHOW` statements sent to the server | 136 | 96 (−29%) |

**Against DBeaver's native completion.** Native SQL Assist lists names well; it does not continue statements, replay your history, learn values or offer templates. In the one installed latency comparison (explicit list, 140-schema PostgreSQL, 3.2.5 beta) native opened the list about 20 ms sooner (P50 41 ms against 61 ms); both stayed under 100 ms. SQL Ghost Text does not claim to be faster than native, only to predict more of what you type. Catalog-scale and slow-network comparison against native is still open ([#87](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/87)).

**Still open:** 4.0 misses the first table list on a cold, slow connection that 3.3.0 shows sooner, and the 5× fewer missed suggestions goal was not met (two holdouts show 1.3× and 1.4×). Details in the [release notes](RELEASE-NOTES.md#known-limitations).

## Actively developed

28 releases in the two weeks since 2026-11-27, from the 2.0 preview to the 4.0.0 stable, with 240+ commits. Every release ships a changelog entry, release notes with known limitations, and installed-DBeaver checks. Open work is tracked in [issues](https://github.com/01zhas/dbeaver-sql-autocomplete/issues) and [milestones](https://github.com/01zhas/dbeaver-sql-autocomplete/milestones).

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

## Roadmap and docs

Scope and progress live in [GitHub milestones](https://github.com/01zhas/dbeaver-sql-autocomplete/milestones); goals are in [ROADMAP.md](ROADMAP.md).

[Install](INSTALL.md) · [Release notes](RELEASE-NOTES.md) · [Changelog](CHANGELOG.md) · [Design](DESIGN.md) · [Contributing](CONTRIBUTING.md) · [Download statistics](https://01zhas.github.io/dbeaver-sql-autocomplete/stats/latest.json)

## License

No license is declared yet; see [LICENSE.md](LICENSE.md).

<a href="https://www.star-history.com/#01zhas/dbeaver-sql-autocomplete&amp;Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=01zhas/dbeaver-sql-autocomplete&amp;type=Date&amp;theme=dark">
    <img src="https://api.star-history.com/svg?repos=01zhas/dbeaver-sql-autocomplete&amp;type=Date&amp;theme=light" alt="GitHub stars over time" width="560">
  </picture>
</a>
