<p align="center"><img src="docs/media/hero.svg" alt="SQL Ghost Text — inline SQL suggestions shaped by query context, database metadata, and local history. Installed UI P95 33.69 milliseconds; 93 percent offline keystroke savings on public synthetic replay." width="100%"></p>

<p align="center">
  <a href="https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1"><img alt="Release beta.1" src="https://img.shields.io/badge/preview-2.0.0--beta.1-7257E8?style=flat-square"></a>
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-3178C6?style=flat-square">
  <img alt="DBeaver CE 26.2.4" src="https://img.shields.io/badge/DBeaver%20CE-26.2.4-2E8B74?style=flat-square">
  <a href="LICENSE.md"><img alt="License status" src="https://img.shields.io/badge/license-see%20LICENSE.md-777?style=flat-square"></a>
</p>

<p align="center"><a href="#install">Install</a> · <a href="#see-it-work">See it work</a> · <a href="#performance">Performance</a> · <a href="#privacy">Privacy</a></p>

<p align="center"><strong>33.69 ms</strong> installed UI P95 <sub>· 1,000 events</sub> &nbsp; <strong>93%</strong> offline keystrokes saved <sub>· public synthetic replay</sub><br>
<sub>UI timing from DBeaver CE 26.2.4 on Linux ARM64. Replay savings use a 1,200-case open synthetic set and an offline Tab model; they are not measured user behavior. <a href="qa/PACKAGE-I.md#installed-swt-and-public-replay">See evidence and limits →</a></sub></p>

---

## From typing to a useful query

Start a clause, inspect a suggestion grounded in the active connection, then decide what to accept. SQL Ghost Text previews SQL; it does not execute or silently rewrite your query.

<p align="center"><img src="docs/media/workflow-before-after.svg" alt="Illustrative before and after: manually write and verify a JOIN, or review the metadata-backed JOIN preview and accept it with Tab" width="100%"></p>

## Three ways SQL Ghost Text uses context

### Alias learning

<p align="center"><img src="docs/media/alias-learning.svg" alt="Successfully executed aliases are learned locally and suggested first for the same table and connection" width="100%"></p>

Aliases from successful queries can be suggested first for the same table and connection. Occupied aliases are excluded; history follows the local learning preference.

### Historical replay

<p align="center"><img src="docs/media/historical-replay.svg" alt="A matching prefix from local query history provides a previously seen continuation in the current editor" width="100%"></p>

When current SQL matches a familiar prefix, local history can offer its next continuation. History stays in the DBeaver workspace and remains scoped to its connection context.

### Context-aware completion

<p align="center"><img src="docs/media/context-completion.svg" alt="Typing an aliased table prefix offers columns from the table bound to that alias" width="100%"></p>

The current clause and resolved table aliases narrow suggestions to relevant metadata. Incomplete or ambiguous context can produce a shorter suggestion or no result.

## See it work

Type a partial statement. Ghost Text previews a continuation inline; accept a token at a time with **→**, or take the full visible suggestion with **Tab**. Open the searchable popup when you want to inspect metadata before inserting it.

<p align="center"><img src="docs/media/ghost-text.webp" alt="Recorded DBeaver demo: type SEL, accept SQL tokens, then open suggestions for a SQLite table alias" width="100%"></p>

*Recorded in DBeaver with the installed beta bundle. The sequence shows inline completion, token acceptance, and a metadata-backed popup.*

<details>
<summary>Inspect a column before using it</summary>
<br>
<p align="center"><img src="docs/media/column-popup.webp" alt="DBeaver SQL Ghost Text popup with column choices and metadata details" width="100%"></p>
The popup filters column choices and shows type, nullability, defaults, descriptions, and key information when the JDBC driver provides them. **Load examples** runs only when requested.
</details>

## What it helps with

- **Keep flow:** inline SQL continuations with Tab, token-by-token Right Arrow, or Esc to dismiss.
- **Use your schema:** tables, columns, aliases, functions, and JOIN candidates from connection metadata.
- **Recall your patterns:** local query history can rank familiar continuations and aliases within their connection context.
- **Inspect before inserting:** searchable popup with column details and optional sample values.
- **Choose your pace:** automatic, command-driven, or disabled suggestions in Preferences → SQL Ghost Text.

## Install

<p align="center"><img src="docs/media/install-guide.svg" alt="Three steps: download and verify the beta archive, install it through DBeaver Archive, restart and try SEL" width="100%"></p>

1. Download [SQL Ghost Text 2.0.0 beta.1](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v2.0.0-beta.1/sql-ghost-text-2.0.0-beta.1-p2.zip) and [SHA256SUMS.txt](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v2.0.0-beta.1/SHA256SUMS.txt). Verify archive checksum before install.
2. In DBeaver, open **Help → Install New Software → Add → Archive**, select the downloaded ZIP, then select **SQL Ghost Text for DBeaver**.
3. Restart DBeaver. Check **Help → About → Installation Details → Plug-ins** for `dev.sqlghost.dbeaver` version `2.0.0`; open a SQL editor and type `SEL`.

Use a disposable workspace for beta evaluation. Save open SQL files and back up an existing workspace first. If p2 reports a conflict with `2.0.0.preview`, remove the old preview feature and standalone bundle from **Installation Details → Installed Software**, restart, then retry. See [INSTALL.md](INSTALL.md) for checksum commands and rollback steps.

### Keyboard

| Key | Action |
|---|---|
| `Tab` | Accept visible inline suggestion |
| `→` | Accept next SQL token or finish current token |
| `Esc` | Dismiss suggestion |
| `Ctrl+Alt+G` | Open suggestions popup on Linux and Windows |
| `⌘+⌥+G` | Open popup on macOS with default DBeaver key scheme |
| `↑` / `↓`, `Enter` | Navigate popup and insert selected suggestion |

Change the popup binding in DBeaver's key preferences under **Show SQL Ghost Text Suggestions**. `Ctrl+→` keeps editor navigation behavior.

## Performance

These measurements come from one Apple M3 Pro ARM64 machine with Microsoft OpenJDK 21.0.7. The JMH runs compare paired builds; the installed SWT measurements use DBeaver CE 26.2.4, Linux ARM64, a 100 KB SQL document, and a SQLite catalog of 200 tables × 30 columns. Percentiles describe these workloads, not a latency guarantee for every database or machine.

<p align="center"><img src="docs/media/performance.svg" alt="Performance chart with separate panels: candidate headless P95 0.073 milliseconds autocomplete and 4.465 milliseconds for a 100 kilobyte document; installed DBeaver SWT P95 33.689 milliseconds key to useful Ghost Text and 15.964 milliseconds warm popup readiness" width="100%"></p>

| Installed editor path | P50 | P95 | P99 | Samples |
|---|---:|---:|---:|---:|
| Keystroke → useful Ghost Text | 24.278 ms | 33.689 ms | 47.629 ms | 1,000 |
| Warm metadata popup → ready controls | 12.948 ms | 15.964 ms | 20.011 ms | 1,000 |

Candidate headless JMH P95: **0.073 ms** autocomplete, **0.072 ms** warm 100k-name metadata, **0.030 ms** exact replay, and **4.465 ms** on a 100 KB document. These are separate direct-provider workloads; they do not include SWT rendering, JDBC network time, or database execution. The paired G/H comparison did not establish a general speedup. See the [Package I report](qa/PACKAGE-I.md) for methodology, sample counts, allocations, and caveats.

## Compatibility and scope

The beta targets **DBeaver CE 26.2.4** and **Java 21**. The same P2 archive passed install, uninstall, and reinstall checks on Linux ARM64 and macOS ARM64. Installed SWT interaction checks ran on Linux; macOS received bundle activation smoke checks. Windows and broader platform/database coverage remain open. PostgreSQL, MySQL, SQLite, and StarRocks JDBC integration suites passed for the candidate, with database and driver affecting metadata available to suggestions.

**Preview status: not a stable 2.0 release.** Independent holdout quality, full OS/database matrix, full installed memory profiles, an eight-hour soak, five-user acceptance, and migration from 1.1.0 remain open. DBeaver may retain closed SQL editors upstream ([CT-138](qa/CT-138-UPSTREAM.md)). Complex SQL, incomplete metadata, or time limits can yield a shorter continuation or no suggestion. StarRocks native function signatures can be partial. Review [release notes](RELEASE-NOTES.md) and [known gates](qa/PACKAGE-I.md) before testing.

## Privacy

Prediction and learning run locally. History stays in the DBeaver workspace and may contain SQL; turn off recording in **Preferences → SQL Ghost Text** or clear the current connection's history. Column examples are fetched from the active database only when requested and can be disabled separately.

## Project

- [Installation and rollback](INSTALL.md)
- [Release notes](RELEASE-NOTES.md)
- [3.0 roadmap](ROADMAP-3.0.0.md)
- [Contributing](CONTRIBUTING.md)
- [License status and dependency notices](LICENSE.md)
