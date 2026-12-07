## Download & Install

SQL Ghost Text is a plug-in for an existing DBeaver Community Edition {DBEAVER} installation (with its bundled Java 21). It does not include DBeaver or Java.

| Download | Choose it when |
|---|---|
| **[Standard — Recommended](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v{LABEL}/sql-ghost-text-{LABEL}.zip)** `sql-ghost-text-{LABEL}.zip` | Conventional installation with later updates through DBeaver. Adds the {CHANNEL} update site. |
| **[Portable — Offline](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v{LABEL}/sql-ghost-text-{LABEL}-portable.zip)** `sql-ghost-text-{LABEL}-portable.zip` | Restricted networks and offline installation. Everything is in the file; nothing is downloaded. |

1. Download the appropriate ZIP.
2. Open DBeaver.
3. Go to **Help → Install New Software…**
4. Select **Add… → Archive…**
5. Select the downloaded ZIP without extracting it.
6. For Portable, clear **Contact all update sites during install to find required software**.
7. Tick **SQL Ghost Text for DBeaver**, finish, trust the **Unsigned** row and restart.

Alternative: install online from the update site `https://01zhas.github.io/dbeaver-sql-autocomplete/update/{CHANNEL}/` with **Help → Install New Software…**. `SHA256SUMS.txt` verifies both ZIPs (`shasum -a 256 -c SHA256SUMS.txt`); the **Source code** archives are for developers. Upgrade, rollback and details: [INSTALL.md](https://github.com/01zhas/dbeaver-sql-autocomplete/blob/main/INSTALL.md).

## What's New

- …

## Bug Fixes

- … (#issue)

## Compatibility

- DBeaver Community Edition {DBEAVER}, Java 21 (bundled with DBeaver).
- Databases: any JDBC connection DBeaver supports; dialect knowledge for SQLite, PostgreSQL, MySQL and StarRocks.
- Verified platforms for this release: …; expected but not verified: …

## Known Limitations

- …

## Verification

- … (detailed evidence: `qa/3.0/evidence/release-{LABEL}.md`)

Plug-in version `{VERSION}`. SHA-256: Standard `{STANDARD_SHA}`, Portable `{PORTABLE_SHA}`.
