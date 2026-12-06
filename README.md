<p align="center"><img src="docs/media/sql-ghost-mark.svg" width="64" height="64" alt=""></p>

<h1 align="center">SQL Ghost Text for DBeaver</h1>

<p align="center">Local SQL completion from your database metadata and query history.</p>

<p align="center">
  <a href="https://github.com/01zhas/dbeaver-sql-autocomplete/releases/latest"><img alt="Latest stable release" src="https://img.shields.io/github/v/release/01zhas/dbeaver-sql-autocomplete?sort=date&amp;style=flat-square&amp;color=5B45C2"></a>
  <a href="#compatibility"><img alt="DBeaver CE 26.2" src="https://img.shields.io/badge/DBeaver%20CE-26.2-2E8B74?style=flat-square"></a>
  <a href="https://github.com/01zhas/dbeaver-sql-autocomplete/stargazers"><img alt="GitHub stars" src="https://img.shields.io/github/stars/01zhas/dbeaver-sql-autocomplete?style=flat-square"></a>
  <a href="#download-history"><img alt="Plug-in downloads from GitHub Releases" src="https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2F01zhas.github.io%2Fdbeaver-sql-autocomplete%2Fstats%2Flatest.json&amp;query=%24.packages_total&amp;label=downloads&amp;style=flat-square"></a>
</p>

<p align="center">
  <strong><a href="#install">Install</a></strong> ·
  <a href="#see-it-work">Watch the demos</a> ·
  <a href="#keyboard">Keyboard shortcuts</a> ·
  <a href="#development-roadmap">Roadmap</a> ·
  <a href="#documentation">Documentation</a>
</p>

The likely rest of your statement appears as grey text at the caret, built from the active connection's metadata, the SQL dialect and queries you have run before. Press **Tab** to take it all, **→** to take one token, or keep typing. Everything runs locally; there is no language model and no network service.

> [!NOTE]
> **3.2.5 is the stable release.** It runs exactly one completion provider (SQL Ghost Text or DBeaver's own), adds a first-run welcome, a portable offline ZIP and recovery after a lost connection. The owner authorized its publication after the functional, regression and offline installation checks passed. Performance on enterprise-scale catalogs and slow servers is still being measured and is not claimed; see [Quality](#quality). The persistent metadata index is experimental and off by default. Back up DBeaver before installing, as for any plug-in.

## Install

In DBeaver: **Help → Install New Software…**, paste the update site into **Work with** and press Enter:

```text
https://01zhas.github.io/dbeaver-sql-autocomplete/update/stable/
```

Select **SQL Ghost Text for DBeaver**, click **Next** and **Finish**, confirm the prompt about unsigned content (tick it and **Trust Selected**), and restart DBeaver. Later releases install from **Help → Installation Information → Installed Software → Update…**. An existing 2.0 installation or 3.0 beta is updated in place and keeps its learned history and preferences. Pre-releases are published on `…/update/beta/`.

<<<<<<< HEAD
**Offline or for rollback**, download the portable offline ZIP `sql-ghost-text-3.2.5-portable.zip` from the [3.2.5 release](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.2.5) and add it with **Add → Archive**; it needs no network access. The P2 ZIP there is the same repository. Upgrading from 2.0, verification, rollback and uninstall: [INSTALL.md](INSTALL.md).
=======
**From a file** (offline or for rollback): download a ZIP from the [3.2.5 release](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.2.5) and add it with **Add → Archive**, without extracting it. From the next release on, every release has a **Standard** ZIP (recommended; adds the update site for later updates) and a **Portable** ZIP (offline: needs no network access, adds no update site). For 3.2.5 both ZIPs are the offline repository. Upgrading from 2.0, verification, rollback and uninstall: [INSTALL.md](INSTALL.md).
>>>>>>> work

## See it work

**History replay** · Complete a previously run statement, then choose a learned value.

<p align="center"><a href="docs/media/history-replay.gif"><img src="docs/media/history-replay.gif" alt="DBeaver SQL editor: while typing SELECT c.FirstName, c.LastName the rest of a statement run before appears in grey; it is accepted and the learned value 'Canada' is offered after the equals sign" width="850"></a></p>

## What's new in 3.2

- **One completion provider at a time**: SQL Ghost Text or DBeaver's own SQL Assist, chosen on first start or in Preferences; switching back restores DBeaver exactly as it was.
- **Context**: virtual foreign keys for JOINs, temporary tables of the session, schema-qualified column paths and large schema catalogs.
- **Portable offline ZIP** in every release, and live lookups that **recover after a lost connection**.
- **Experimental, off by default**: a persistent per-connection index of table names you used (PostgreSQL).

## What's new in 3.0

- **Automatic adaptive dropdown** after `alias.` or `table.`, filtered as you type.
- **Quick Documentation (F2)** and a **five-row example preview (Shift+Tab)** for the selected column.
- **Learned literal values**: values you compared a column with before are offered again, stored locally.
- **Standalone Parameter Info** above function calls.
- **Longer, verified history replay** through `GROUP BY`, `ORDER BY`, `HAVING`, window clauses and set operations; every replayed alias and column is checked against the current query. When statements you ran continue differently from the same point and none holds a clear majority of your recent use, the replay stops there instead of guessing.
- **Foreign key JOIN predicates** in the suggestion list, whatever the `SELECT` list contains.

Full list: [CHANGELOG](CHANGELOG.md) · [release notes](RELEASE-NOTES.md).

## Features

### Ghost Text, one token at a time

**Tab** accepts the whole suggestion; **→** accepts the next SQL token (keyword, identifier, operator). Nothing changes until you accept, and suggested SQL is never executed.

<p align="center"><a href="docs/media/token-acceptance.gif"><img src="docs/media/token-acceptance.gif" alt="Typing SEL shows ECT in grey; Right Arrow accepts SELECT, then *, FROM, Customer, c and WHERE one token at a time" width="620"></a></p>

### Columns, details and example rows

After `alias.` a compact list opens by itself with column types. **F2** shows the column's metadata; **Shift+Tab** loads up to five example values from the database, only when you ask.

<p align="center"><a href="docs/media/dropdown-details.gif"><img src="docs/media/dropdown-details.gif" alt="Typing a. after WHERE opens a list with Title, AlbumId and ArtistId; F2 and Shift+Tab show the Title column's type and five example titles" width="770"></a></p>

### Learned values

After `column =` the values you used for that column in executed queries are offered: one as Ghost Text, several in the list. When exactly one value was learned for a comparison, a remembered statement also continues past it (turn this off in **Preferences → SQL Ghost Text**).

A value is learned from its first execution. Nothing is offered while block selection (column editing) or several carets are active, while DBeaver's own completion list is open, or when value learning is off. Values are not learned from statements longer than 8,192 characters or from statements that mention passwords, secrets, tokens or keys.

<p align="center"><a href="docs/media/learned-values.gif"><img src="docs/media/learned-values.gif" alt="After c.Country = a list offers 'Canada' and 'Brazil'; Enter inserts 'Canada'" width="830"></a></p>

### Foreign key JOINs

After `JOIN … ON`, open the suggestion list (**⌘⌥G** on macOS, **Ctrl+Alt+G** elsewhere): predicates from the database's foreign keys come first. When exactly one foreign key links the joined table to a table already in the statement and history has no other continuation, it also appears as Ghost Text; several keys (two roles, self-joins) are offered only in the list.

<p align="center"><a href="docs/media/fk-join.gif"><img src="docs/media/fk-join.gif" alt="After JOIN Artist r ON the suggestion list shows a.ArtistId = r.ArtistId labeled Foreign key first; Enter inserts it" width="780"></a></p>

### Parameter Info

The signature of the function you are typing appears above the call, with the return type and the number of overloads (click ‹ › to switch).

<p align="center"><a href="docs/media/parameter-info.gif"><img src="docs/media/parameter-info.gif" alt="Typing substr( shows a popup with the substr signature and an overload counter 1/2 above the line" width="720"></a></p>

Also: context-aware completion by clause and scope (CTEs, subqueries, set operations), alias learning per connection and schema, and history kept per connection, catalog and schema.

## Keyboard

| Shortcut | Context | Action |
|---|---|---|
| `Tab` | Ghost Text | Accept the whole suggestion |
| `→` | Ghost Text | Accept the next SQL token |
| `Esc` | Ghost Text or list | Dismiss |
| `↑` / `↓` | List | Move selection |
| `Enter` / `Tab` | List | Insert selection |
| `F2` | List | Show or hide details |
| `Shift+Tab` | List, column selected | Load example values (otherwise DBeaver's own Shift+Tab) |
| `⌘⌥G` · `Ctrl+Alt+G` | Editor | Open the suggestion list (macOS · Windows/Linux) |

Change the shortcut under **Preferences → General → Keys → Show SQL Ghost Text Suggestions**. Automatic suggestions, learning and example values are configured in **Preferences → SQL Ghost Text**.

## Compatibility

| Component | Compatibility |
|---|---|
| DBeaver | Community Edition 26.2 (tested on 26.2.5) |
| Java | 21, bundled with DBeaver |
| Databases | Any JDBC connection DBeaver supports; dialect knowledge for SQLite, PostgreSQL, MySQL and StarRocks. Real JDBC tests: SQLite |
| Platforms | macOS arm64 tested. Windows and Linux not yet verified for 3.0 |

## Quality

Measured headless on the 3.0.0 prediction pipeline:

| Check | Result |
|---|---|
| Golden scenarios | 380 in 20 categories: 220/221 required suggestions, 0 incorrect offers, 82/82 required abstentions, 0 invented names |
| Property and stateful tests | about 12,500 generated variants; 160 typing and learning sequences with restarts |
| Semantic mutations | 49 of 54 killed, 3 equivalent, 2 need a Linux editor environment |
| 3.0 vs 2.0, same workload | correct suggestions +70% cold, +28% warm |

Not done for 3.0.0, and not claimed:

- installed latency against native completion (headless engine P95 is 4.82 ms);
- memory and the long soak test;
- an independent sealed holdout;
- real JDBC on PostgreSQL, MySQL and StarRocks;
- Windows and Linux;
- five independent users and an independent audit.

The length criterion of gate 10 is not met (gap closure 0.083 by default, 0.135 with experimental multiline, against 0.25). Details: [release notes](RELEASE-NOTES.md#known-limitations) and the [acceptance matrix](qa/3.0/ACCEPTANCE-MATRIX.md).

**3.2.5 performance status.** Installed four-arm measurements (native DBeaver, 3.1.1, 3.2.5 with and without the experimental index) on PostgreSQL and StarRocks with injected network and metadata delays are in progress ([#87](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/87)). Until they finish, no latency or request-reduction advantage on large or slow catalogs is claimed.

## Privacy

Prediction, learning and storage run inside DBeaver. Learned history and values stay in your DBeaver workspace and can contain SQL and literal values from queries you executed. Values from statements that mention passwords, secrets, tokens or keys, and from user and grant commands, are not learned. Example rows are read from the active database only when you press Shift+Tab. Turn learning off or clear learned values in **Preferences → SQL Ghost Text**; clear a connection's history with **Clear SQL Ghost Text History for Current Connection**.

## Development Roadmap

Latest stable release · [3.2.5](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.2.5)

| Milestone | Issue progress |
| --- | --- |
| [3.0.1 — Reliability & Bug Fixes](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/2) | [![Closed issue percentage](https://img.shields.io/github/milestones/progress-percent/01zhas/dbeaver-sql-autocomplete/2?style=flat-square&label=closed)](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/2) |
| [3.1.0 — Prediction Engine Improvements](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/3) | [![Closed issue percentage](https://img.shields.io/github/milestones/progress-percent/01zhas/dbeaver-sql-autocomplete/3?style=flat-square&label=closed)](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/3) |
| [3.1.1 — Identifier Discovery Hotfix](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/10) | [![Closed issue percentage](https://img.shields.io/github/milestones/progress-percent/01zhas/dbeaver-sql-autocomplete/10?style=flat-square&label=closed)](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/10) |
| [3.2.0 — Context Intelligence](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/4) | [![Closed issue percentage](https://img.shields.io/github/milestones/progress-percent/01zhas/dbeaver-sql-autocomplete/4?style=flat-square&label=closed)](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/4) |
| [3.2.5 — Exclusive Completion, Onboarding & Portable Distribution](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/12) | [![Closed issue percentage](https://img.shields.io/github/milestones/progress-percent/01zhas/dbeaver-sql-autocomplete/12?style=flat-square&label=closed)](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/12) |
| [Persistent Metadata Index — Experimental](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/11) | [![Closed issue percentage](https://img.shields.io/github/milestones/progress-percent/01zhas/dbeaver-sql-autocomplete/11?style=flat-square&label=closed)](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/11) |
| [3.3.0 — Multiline Ghost Text & SQL Snippets](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/5) | [![Closed issue percentage](https://img.shields.io/github/milestones/progress-percent/01zhas/dbeaver-sql-autocomplete/5?style=flat-square&label=closed)](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/5) |
| [3.4.0 — Selective Column Lists](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/7) | [![Closed issue percentage](https://img.shields.io/github/milestones/progress-percent/01zhas/dbeaver-sql-autocomplete/7?style=flat-square&label=closed)](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/7) |
| [3.5.0 — JOIN USING Completion](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/8) | [![Closed issue percentage](https://img.shields.io/github/milestones/progress-percent/01zhas/dbeaver-sql-autocomplete/8?style=flat-square&label=closed)](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/8) |
| [4.0.0 — Compound Query Assistance](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/9) | [![Closed issue percentage](https://img.shields.io/github/milestones/progress-percent/01zhas/dbeaver-sql-autocomplete/9?style=flat-square&label=closed)](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/9) |
| [Continuous QA — Quality & Infrastructure](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/6) | [![Closed issue percentage](https://img.shields.io/github/milestones/progress-percent/01zhas/dbeaver-sql-autocomplete/6?style=flat-square&label=closed)](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/6) |

Percentages track closed issues in GitHub Milestones. Release readiness also
depends on the applicable acceptance checks. See the [public roadmap](ROADMAP.md)
for goals, dependencies and experimental features.

## Documentation

- **Install and update** · [Installation, verification and rollback](INSTALL.md)
- **Releases** · [Release notes](RELEASE-NOTES.md) · [Changelog](CHANGELOG.md) · [2.0.0 beta.1](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1)
- **Project** · [Design](DESIGN.md) · [Contributing](CONTRIBUTING.md) · [Releasing](RELEASING.md) · [License](LICENSE.md)

## Download History

<p>
  <img alt="Plug-in downloads" src="https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2F01zhas.github.io%2Fdbeaver-sql-autocomplete%2Fstats%2Flatest.json&amp;query=%24.packages_total&amp;label=plug-in%20downloads&amp;style=flat-square&amp;color=5B45C2">
  <img alt="Stable" src="https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2F01zhas.github.io%2Fdbeaver-sql-autocomplete%2Fstats%2Flatest.json&amp;query=%24.packages_stable&amp;label=stable&amp;style=flat-square&amp;color=2E8B74">
  <img alt="Pre-release" src="https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2F01zhas.github.io%2Fdbeaver-sql-autocomplete%2Fstats%2Flatest.json&amp;query=%24.packages_prerelease&amp;label=pre-release&amp;style=flat-square&amp;color=9A6700">
<<<<<<< HEAD
=======
  <img alt="Standard ZIP" src="https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2F01zhas.github.io%2Fdbeaver-sql-autocomplete%2Fstats%2Flatest.json&amp;query=%24.packages_standard&amp;label=standard&amp;style=flat-square&amp;color=0969da">
  <img alt="Portable ZIP" src="https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2F01zhas.github.io%2Fdbeaver-sql-autocomplete%2Fstats%2Flatest.json&amp;query=%24.packages_portable&amp;label=portable&amp;style=flat-square&amp;color=0969da">
>>>>>>> work
  <img alt="Last update" src="https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2F01zhas.github.io%2Fdbeaver-sql-autocomplete%2Fstats%2Flatest.json&amp;query=%24.ts&amp;label=updated&amp;style=flat-square&amp;color=59636e">
</p>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="https://01zhas.github.io/dbeaver-sql-autocomplete/stats/history-dark.svg">
  <img src="https://01zhas.github.io/dbeaver-sql-autocomplete/stats/history.svg" alt="Plug-in package downloads from GitHub Releases over time, stable and pre-release" width="720">
</picture>

<details>
<summary>Downloads by release</summary>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="https://01zhas.github.io/dbeaver-sql-autocomplete/stats/by-version-dark.svg">
  <img src="https://01zhas.github.io/dbeaver-sql-autocomplete/stats/by-version.svg" alt="Plug-in package downloads per GitHub release, stable and pre-release" width="720">
</picture>

</details>

<<<<<<< HEAD
Source: the public [GitHub Releases API](https://docs.github.com/en/rest/releases/releases) download counters, snapshotted daily into [`stats/`](https://01zhas.github.io/dbeaver-sql-autocomplete/stats/latest.json) on GitHub Pages by [`download_stats.py`](packaging/download_stats.py). Only plug-in packages count (P2 ZIP, portable offline ZIP, the discontinued portable archives); checksum files and documents do not. A download is not an installation, and installs from the update site are not counted. History starts with the first snapshot on 2026-12-05; earlier days are not reconstructed. The plug-in itself sends nothing.
=======
Source: the public [GitHub Releases API](https://docs.github.com/en/rest/releases/releases) download counters, snapshotted daily into [`stats/`](https://01zhas.github.io/dbeaver-sql-autocomplete/stats/latest.json) on GitHub Pages by [`download_stats.py`](packaging/download_stats.py). Only plug-in packages count: Standard ZIPs (including the older `-p2.zip`), Portable ZIPs and the discontinued portable DBeaver archives; checksum files, documents and GitHub's source archives do not. A download is not an installation, and installs from the update site are not counted. History starts with the first snapshot on 2026-12-05; earlier days are not reconstructed. The plug-in itself sends nothing.
>>>>>>> work

## Star History

<a href="https://www.star-history.com/#01zhas/dbeaver-sql-autocomplete&amp;Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=01zhas/dbeaver-sql-autocomplete&amp;type=Date&amp;theme=dark">
    <img src="https://api.star-history.com/svg?repos=01zhas/dbeaver-sql-autocomplete&amp;type=Date&amp;theme=light" alt="GitHub stars over time for SQL Ghost Text" width="640">
  </picture>
</a>
