<p align="center"><img src="docs/media/hero.svg" alt="SQL Ghost Text 3.0: a DBeaver SQL editor showing grey inline ghost text that completes a JOIN predicate from foreign key metadata" width="100%"></p>

<p align="center">
  <a href="https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.0.0-beta.1"><img alt="Pre-release 3.0.0-beta.1" src="https://img.shields.io/badge/pre--release-3.0.0--beta.1-5B45C2?style=flat-square"></a>
  <img alt="DBeaver CE 26.2" src="https://img.shields.io/badge/DBeaver%20CE-26.2-2E8B74?style=flat-square">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-3178C6?style=flat-square">
  <img alt="Local only" src="https://img.shields.io/badge/runtime-local%20only-555766?style=flat-square">
</p>

<p align="center"><a href="#install">Install</a> · <a href="#whats-new-in-30">What's new</a> · <a href="#features">Features</a> · <a href="#keyboard">Keyboard</a> · <a href="#quality-and-status">Status</a> · <a href="#privacy">Privacy</a></p>

**SQL Ghost Text** is a DBeaver plug-in that completes SQL as you type. It shows the rest of the statement as grey inline text, drawn from the active connection's metadata, the dialect and your own executed queries. Accept it with **Tab**, one token at a time with **→**, or ignore it. Nothing leaves your computer, and there is no language model at runtime.

> [!NOTE]
> **3.0.0 Beta 1 is a pre-release.** It is for evaluation on a backed-up DBeaver installation. Stable 3.0.0 acceptance is still open: see [Quality and status](#quality-and-status).

## What's new in 3.0

- **Longer, safer continuations.** Exact replay of your recent statements now continues through `GROUP BY`, `ORDER BY`, `HAVING`, window clauses, set operations and quoted identifiers, while every replayed column and alias is checked against the current scope.
- **Automatic adaptive dropdown.** After `alias.` or `table.` a compact list opens by itself, filters as you type and sizes itself to its content.
- **Quick Documentation and a five-row preview.** Column and table details from JDBC metadata (**F2**), and up to five example values loaded only when you ask (**Shift+Tab**).
- **Standalone Parameter Info.** The signature of the function you are typing, with the current argument, return type and overloads.
- **Learned literal values.** Values you used in executed queries are suggested again for the same column, locally, and can be cleared on their own.
- **Foreign key JOINs with any projection.** `ON` predicates are offered with aggregates, comments or quoted identifiers in the `SELECT` list.

Full list: [CHANGELOG](CHANGELOG.md).

## Features

| | |
|---|---|
| **Inline Ghost Text** | The likely rest of the statement, rendered in grey at the caret. It never runs SQL and never changes text until you accept. |
| **Multi-token acceptance** | **Tab** takes the whole suggestion; **→** takes the next SQL token (keyword, identifier, `"quoted id"`, operator). |
| **Context-aware completion** | Clause, scope, CTEs, subqueries and set operations decide which tables, columns and keywords are valid at the caret. |
| **Alias learning** | Aliases you actually use for a table are suggested first, per connection and schema, and never collide with aliases already in the query. |
| **Historical replay** | A statement you have run before can be completed from its familiar prefix, only within its own connection, catalog and schema. |
| **Learned literal values** | `WHERE c.Country = '` can continue with a value you used before for that column. |
| **Adaptive dropdown** | Icons, the typed part in bold, the type on the right; up to eight rows, 280–600 px wide. |
| **Quick Documentation** | Type, nullability, keys, defaults and comments when the driver reports them. |
| **Five-row data preview** | Examples load on request with a timeout; you can turn them off. |
| **Parameter Info** | Verified signatures from the dialect and the connection, shown above the call. |
| **Local-first** | Prediction, learning and storage run inside DBeaver. No runtime LLM, no external service, no telemetry. |

<p align="center"><img src="docs/media/dropdown.svg" alt="Illustration: typing a.Ti opens a compact list with Title and its type, next to a details panel with column metadata and five example rows" width="100%"></p>

<p align="center"><img src="docs/media/parameter-info.svg" alt="Illustration: a Parameter Info popup above substr( showing the current argument, return type and overload counter" width="100%"></p>

<sub>The images on this page are labeled illustrations of the 3.0 interface, not screenshots. No real 3.0 capture from a disposable DBeaver environment was available for this beta.</sub>

## Install

1. Download [`sql-ghost-text-3.0.0-beta.1-p2.zip`](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v3.0.0-beta.1/sql-ghost-text-3.0.0-beta.1-p2.zip) and [`SHA256SUMS.txt`](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v3.0.0-beta.1/SHA256SUMS.txt) and verify the archive:
   ```bash
   shasum -a 256 -c SHA256SUMS.txt
   ```
2. Save open SQL files and back up your DBeaver installation and workspace.
3. In DBeaver: **Help → Install New Software → Add → Archive**, choose the ZIP, select **SQL Ghost Text for DBeaver** and finish.
4. Restart. **Help → About → Installation Details → Plug-ins** shows `dev.sqlghost.dbeaver` version `3.0.0.beta1`. Open a SQL editor and type `SEL`.

3.0 reads the 2.0 history, aliases and preferences in place; an upgrade from a 2.0 installation has not yet been verified end to end, so keep the backup. Upgrade, rollback and uninstall steps: [INSTALL.md](INSTALL.md).

### Compatibility

| | |
|---|---|
| DBeaver | Community Edition 26.2 (built and tested against 26.2.5; 2.0 was tested on 26.2.4) |
| Java | 21 (bundled with DBeaver) |
| Databases | Any JDBC connection DBeaver supports. Dialect knowledge for SQLite, PostgreSQL, MySQL and StarRocks. Real JDBC tests in this beta: SQLite |
| Platforms | macOS arm64 tested by the owner. Windows and Linux not yet verified for 3.0 |

## Keyboard

| Key | Where | Action |
|---|---|---|
| `Tab` | Ghost Text | Accept the whole suggestion |
| `→` | Ghost Text | Accept the next SQL token |
| `Esc` | Ghost Text or list | Dismiss |
| `↑` `↓` · `Enter` / `Tab` | List | Move · insert the selected item |
| `F2` | List | Show or hide Quick Documentation |
| `Shift+Tab` | List, column selected | Load example values (otherwise DBeaver's own Shift+Tab) |
| `Ctrl+Alt+G` · `⌘⌥G` | Editor | Open suggestions on Windows/Linux · macOS |

Change the shortcut under **Preferences → General → Keys → Show SQL Ghost Text Suggestions**. Suggestions can be automatic, only on request, or off in **Preferences → SQL Ghost Text**.

## Quality and status

Measured on this beta's code (headless, production prediction pipeline):

| Check | Result |
|---|---|
| Golden scenarios | 380 in 20 categories: 219/221 required suggestions, 0 incorrect offers in 258, 82/82 required abstentions, 0 hallucinated names, 380/380 deterministic |
| Property and stateful tests | about 12,500 generated variants; 160 typing and learning sequences with restarts |
| Semantic mutations | 49 of 54 killed, 3 equivalent, 2 blocked (need a Linux editor environment) |
| 3.0 vs frozen 2.0, same workload | Correct suggestions +70% cold, +28% warm; unjustified abstentions 390 → 180 cold, 150 → 0 warm |

Not yet done for stable 3.0, and not claimed here: independent sealed holdout, performance and memory measurements of 3.0, the long soak test, real JDBC on PostgreSQL, MySQL and StarRocks, Windows and Linux, five independent users, and an independent audit. The 3.0 target of +50% suggestion length over 2.0 is not met. Details: [acceptance matrix](qa/3.0/ACCEPTANCE-MATRIX.md) and [known limitations](RELEASE-NOTES.md#known-limitations).

## Privacy

Everything runs locally in DBeaver. Learned history and values live in your DBeaver workspace and may contain SQL and literal values from executed queries. Values from statements that mention passwords, secrets, tokens or keys, and from user and grant commands, are not learned. Example values are fetched from the active database only when you ask. You can stop learning or clear learned values in **Preferences → SQL Ghost Text**, and clear a connection's history with the **Clear SQL Ghost Text History for Current Connection** command.

## Documentation

- [Installation, upgrade and rollback](INSTALL.md)
- [Release notes and known limitations](RELEASE-NOTES.md)
- [Changelog](CHANGELOG.md)
- [Contributing](CONTRIBUTING.md)
- [3.0 acceptance matrix](qa/3.0/ACCEPTANCE-MATRIX.md) · [design](DESIGN.md)
- [License](LICENSE.md)
- Previous release: [2.0.0 beta.1](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1)
