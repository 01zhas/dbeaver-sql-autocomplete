# Install, update and roll back SQL Ghost Text

Applies to 3.0.0 Beta 6 (plug-in version `3.0.0.v202612040645-beta6`) on DBeaver Community Edition 26.2. Tested on 26.2.5, macOS arm64.

## Before you start

1. Save open SQL files and close DBeaver normally.
2. Back up the DBeaver application folder (at least its `configuration` and `p2` folders) and your workspace: `~/Library/DBeaverData/workspace6` on macOS, `%APPDATA%\DBeaverData\workspace6` on Windows, `~/.local/share/DBeaverData/workspace6` on Linux. Learned history, aliases, values and preferences live in the workspace.

## Install from the update site (recommended)

| Channel | URL | Contents |
|---|---|---|
| Beta | `https://01zhas.github.io/dbeaver-sql-autocomplete/update/beta/` | Approved betas and stable releases |
| Stable | `https://01zhas.github.io/dbeaver-sql-autocomplete/update/stable/` | Stable releases only (none yet; available from stable 3.0.0) |

1. **Help → Install New Software…**
2. Paste the beta URL into **Work with** and press Enter.
3. Tick **SQL Ghost Text for DBeaver** (category **DBeaver SQL Editing**), then **Next** and **Finish**.
4. **Trust Artifacts** asks about unsigned content: tick the **Unsigned** row and click **Trust Selected**. If **Trust Authorities** lists `https://dbeaver.io`, that is DBeaver's own site, contacted while P2 resolves the installation.
5. Restart DBeaver when asked.
6. Check: **Help → Installation Information → Installed Software** lists **SQL Ghost Text for DBeaver** `3.0.0.v202612040645-beta6` once. Open a SQL editor and type `SEL`.

## Updates

**Help → Installation Information → Installed Software**, select **SQL Ghost Text for DBeaver**, **Update…**: P2 offers the newest version from the channel you added, then **Finish**, trust the unsigned content and restart. **Install New Software** with the channel URL does the same. DBeaver's own **Help → Check for Updates** checks only for new DBeaver versions, not for plug-ins. The plug-in never checks or downloads anything by itself. Updates replace the plug-in in place and keep your workspace data.

Version order: each beta has a higher version than the previous one, and stable 3.0.0 has a higher version than every 3.0 beta, so the beta channel moves to stable on its own. P2 never offers an older version as an update.

## Install from the ZIP (offline)

1. Download `sql-ghost-text-3.0.0-beta.6-p2.zip` and `SHA256SUMS.txt` from the [release page](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.0.0-beta.6) into one folder and verify:

   ```bash
   shasum -a 256 -c SHA256SUMS.txt
   ```

   In PowerShell: `Get-FileHash .\sql-ghost-text-3.0.0-beta.6-p2.zip -Algorithm SHA256`, then compare with `SHA256SUMS.txt`.

2. **Help → Install New Software… → Add… → Archive…**, choose the ZIP, then continue from step 3 above.

The ZIP refers to the beta channel. Loading it registers `https://01zhas.github.io/dbeaver-sql-autocomplete/update/beta/` as an enabled update site, so **Installed Software → Update…** works afterwards without adding the URL. The site is registered as a system site, so it is not shown under **Available Software Sites**.

If the computer is online and **Contact all update sites during install to find required software** is ticked (the default), P2 may download the plug-in from that channel instead of the ZIP. **Trust Authorities** then lists `https://01zhas.github.io`. The content is the same release and the checksum still applies. For a strictly offline install, untick that box.

The plug-in is unsigned (owner decision, no paid code signing). Verify the ZIP with `SHA256SUMS.txt` before installing, and trust only the **Unsigned** row for `dev.sqlghost.dbeaver`.

## Upgrade from 2.0

History, aliases and preferences stay in the workspace and are read by 3.0. Install 3.0 with **Install New Software** as above: P2 reports that SQL Ghost Text is already installed and performs an update instead, so no uninstall is needed. Keep your backup.

**Development builds** (`3.0.0.dev…`) from before the beta are replaced by the beta in the same way.

## Roll back or uninstall

- **Uninstall:** **Help → Installation Information → Installed Software**, select **SQL Ghost Text for DBeaver**, **Uninstall**, restart.
- **Return to an earlier version:** P2 does not downgrade through updates. Uninstall, restart, then install the earlier version's ZIP (for example [3.0.0 beta.1](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.0.0-beta.1) or [2.0.0 beta.1](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1)) with **Add → Archive**. Learned history stays in the workspace.
- **If DBeaver does not start:** restore the backed-up `configuration` and `p2` folders, or the whole application folder.

Uninstalling leaves learned history in the workspace. To remove it first, use **Clear learned values…** in **Preferences → SQL Ghost Text** and **Clear SQL Ghost Text History for Current Connection** for each connection.

Known limitations: [release notes](RELEASE-NOTES.md#known-limitations).
