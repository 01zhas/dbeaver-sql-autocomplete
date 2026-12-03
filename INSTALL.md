# Install SQL Ghost Text 3.0.0 Beta 1

Pre-release for evaluation. Built and tested against DBeaver CE 26.2.5 with Java 21 on macOS arm64. Back up before installing.

## Before you install

1. Save open SQL files and close DBeaver normally.
2. Back up the DBeaver application folder (or at least its `configuration` and `p2` folders) and your workspace. On macOS the workspace is `~/Library/DBeaverData/workspace6`; on Windows `%APPDATA%\DBeaverData\workspace6`; on Linux `~/.local/share/DBeaverData/workspace6`.
3. Keep the archive of the version you use now (for example [2.0.0 beta.1](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1)) for rollback.

## Install or upgrade

1. Download [`sql-ghost-text-3.0.0-beta.1-p2.zip`](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v3.0.0-beta.1/sql-ghost-text-3.0.0-beta.1-p2.zip) and [`SHA256SUMS.txt`](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v3.0.0-beta.1/SHA256SUMS.txt) into the same folder and verify:

   ```bash
   shasum -a 256 -c SHA256SUMS.txt
   ```

   In PowerShell: `Get-FileHash .\sql-ghost-text-3.0.0-beta.1-p2.zip -Algorithm SHA256`, then compare with `SHA256SUMS.txt`.

2. Start DBeaver. **Help → Install New Software → Add → Archive**, choose the ZIP, select **SQL Ghost Text for DBeaver**, finish and restart.
3. **Help → About → Installation Details → Plug-ins** must list `dev.sqlghost.dbeaver` `3.0.0.beta1` once. **Preferences → SQL Ghost Text → Installation diagnostics…** shows the same version.
4. Open a SQL editor and type `SEL`.

**Upgrading from 2.0.** History, aliases and preferences stay in the workspace and are read by 3.0. If P2 reports a conflict, uninstall the old SQL Ghost Text feature first (**Installation Details → Installed Software**), restart, then install the beta. The upgrade has not yet been verified on a 2.0 installation, so keep your backup.

**Development builds** (`3.0.0.devYYYYMMDD…`) sort after `3.0.0.beta1` in P2. Uninstall the development build first, restart, then install the beta.

## Roll back or uninstall

1. **Installation Details → Installed Software**, select **SQL Ghost Text for DBeaver**, **Uninstall**, restart.
2. To return to 2.0, install its archive the same way. Learned history stays in the workspace. Rollback from this beta to 2.0 has not yet been verified, so keep your backup.
3. If DBeaver does not start, restore the backed-up `configuration` and `p2` folders (or the whole application folder).

Uninstalling leaves your learned history in the workspace. To remove it before uninstalling, use **Clear learned values…** in **Preferences → SQL Ghost Text** and the **Clear SQL Ghost Text History for Current Connection** command for each connection.

See the [release notes](RELEASE-NOTES.md#300-beta1) for known limitations.
