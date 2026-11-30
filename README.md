# SQL Ghost Text

Inline SQL completions for DBeaver. The plugin uses the current SQL context, database metadata, and local query history to suggest continuations as you type.

[![Release: 2.0.0 beta.1](https://img.shields.io/badge/release-2.0.0--beta.1-555)](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1)
[![Java: 21](https://img.shields.io/badge/Java-21-555)](#compatibility)
[![DBeaver target: CE 26.2.4](https://img.shields.io/badge/DBeaver%20target-CE%2026.2.4-555)](#compatibility)

## Demo

![DBeaver recording showing inline SQL, acceptance with Tab and Right Arrow, and the SQL Ghost Text suggestion popup](docs/media/ghost-text.webp)

Recorded in DBeaver with the installed beta bundle. Tab completes `SEL`, Right Arrow accepts one token after `SELECT`, and the popup lists columns for a SQLite table alias.

## Features

- Inline Ghost Text and a searchable popup for manual completion.
- Metadata-aware table, column and function suggestions, including StarRocks function completions.
- Column inspection with qualified names, SQL aliases, defaults and key details when the driver provides them.
- Local adaptive history with replay of familiar query patterns and learned aliases.
- Automatic, manual and off modes in **Preferences > SQL Ghost Text**.

## Installation

1. Download the [beta P2 archive](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v2.0.0-beta.1/sql-ghost-text-2.0.0-beta.1-p2.zip) and verify its checksum.
2. In DBeaver, open **Help > Install New Software > Add > Archive** and choose the ZIP.
3. Select **SQL Ghost Text for DBeaver** and restart after saving your SQL editors.

See the [installation guide](INSTALL.md) for preflight checks and rollback.

## Keyboard shortcuts

| Key | Action |
|---|---|
| Tab | Accept the visible inline suggestion |
| Right Arrow | Accept the next SQL token or finish the current token |
| Esc | Dismiss the suggestion |
| Ctrl+Alt+G | Open the suggestion popup on Linux and Windows |
| Up / Down, Enter | Move through popup results and insert the selection |

On macOS, use **Command+Option+G** with the default DBeaver key scheme. Find **Show SQL Ghost Text Suggestions** in DBeaver's key preferences if your bindings differ. Ctrl+Right keeps the editor's normal navigation behavior.

## Databases

| Database | Verified coverage |
|---|---|
| PostgreSQL | JDBC integration, including native function metadata |
| MySQL | JDBC integration, including routine metadata |
| SQLite | JDBC integration and installed Linux editor checks |
| StarRocks | JDBC integration, with separate installed function and signature checks in Package H |

Driver metadata and server capabilities affect which suggestions and details are available.

## Personalization

Repeated patterns can influence ranking. The plugin learns aliases and query continuations in their connection context, using schema information where available. Clear the current connection's history from **Clear SQL Ghost Text History for Current Connection**.

## Privacy

Prediction and learning run locally. History lives in the DBeaver workspace and can contain SQL. Disable history recording in **Preferences > SQL Ghost Text** if needed. Column value examples query the active database on request and can be disabled separately.

## Performance

Installed DBeaver CE 26.2.4 on Linux ARM64, with a 100 KB SQL document and a SQLite catalog of 200 tables with 30 columns each.

| Measured path | P50 | P95 | P99 | Samples |
|---|---:|---:|---:|---:|
| Key event to inline preview | 24.28 ms | 33.69 ms | 47.63 ms | 1,000 |
| Warm popup to ready controls | 12.95 ms | 15.96 ms | 20.01 ms | 1,000 |

See the [Package I report](qa/PACKAGE-I.md) for the headless benchmarks and measurement boundaries.

## Compatibility

The beta targets DBeaver CE 26.2.4 and Java 21. The same P2 site archive was checked on Linux ARM64 and macOS ARM64. Linux received installed SWT checks. A separate smoke check verified bundle activation on macOS ARM64 with DBeaver 26.2.5.2 and its bundled runtime. Windows 11, Linux x86_64, and broader macOS SWT coverage are open.

## Known limitations

- DBeaver can retain closed SQL editors upstream ([CT-138](qa/CT-138-UPSTREAM.md)).
- Migration from 1.1.0 remains unverified. Keep a workspace backup before upgrading.
- Complex SQL or incomplete metadata can lead to a shorter suggestion or a safe refusal. StarRocks native signatures can be partial.
- The stable Release Gate remains **NOT READY**. The full installed memory profiles, eight-hour soak, independent holdout and five-user acceptance remain open.

## Roadmap

The [3.0.0 roadmap](ROADMAP-3.0.0.md) covers SQL context boundaries, a compact popup, prediction inspection and simpler QA.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for setup, test commands and issue reporting.

## License

The repository currently has no declared first-party license. See the [license status and dependency notices](LICENSE.md).
