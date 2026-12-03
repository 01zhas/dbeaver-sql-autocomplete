# Install, update and roll back SQL Ghost Text

Applies to 3.0.0 Beta 1 (plug-in version `3.0.0.v202612031830-beta1`) on DBeaver Community Edition 26.2. Tested on 26.2.5, macOS arm64.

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
3. Tick **SQL Ghost Text for DBeaver** (category **DBeaver SQL Editing**), then **Next**, **Next**, accept the license and **Finish**.
4. DBeaver warns that the content is unsigned. Choose **Install anyway** (or **Trust**) to continue.
5. Restart DBeaver when asked.
6. Check: **Help → About DBeaver → Installation Details → Installed Software** lists **SQL Ghost Text for DBeaver** `3.0.0.v202612031830-beta1` once. Open a SQL editor and type `SEL`.

## Updates

**Help → Check for Updates** offers a newer SQL Ghost Text from the channel you added. Nothing is checked or downloaded in the background by the plug-in; DBeaver's own update check uses the sites listed in **Preferences → Install/Update → Available Software Sites**. Updates within 3.x replace the plug-in in place and keep your workspace data.

Version order: each beta has a higher version than the previous one, and stable 3.0.0 has a higher version than every 3.0 beta, so the beta channel moves to stable on its own. P2 never offers an older version as an update.

## Install from the ZIP (offline)

1. Download `sql-ghost-text-3.0.0-beta.1-p2.zip` and `SHA256SUMS.txt` from the [release page](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.0.0-beta.1) into one folder and verify:

   ```bash
   shasum -a 256 -c SHA256SUMS.txt
   ```

   In PowerShell: `Get-FileHash .\sql-ghost-text-3.0.0-beta.1-p2.zip -Algorithm SHA256`, then compare with `SHA256SUMS.txt`.

2. **Help → Install New Software… → Add… → Archive…**, choose the ZIP, then continue from step 3 above.

The ZIP registers the beta update site, so **Check for Updates** works afterwards when the site is reachable.

## Upgrade from 2.0

History, aliases and preferences stay in the workspace and are read by 3.0. Install 3.0 from the update site or the ZIP as above; P2 replaces 2.0 with 3.0. If P2 reports a conflict instead, uninstall **SQL Ghost Text for DBeaver** 2.0 (**Installed Software → Uninstall**), restart, then install 3.0. Keep your backup.

**Development builds** (`3.0.0.dev…`) from before the beta are replaced by the beta in the same way.

## Roll back or uninstall

- **Uninstall:** **Installation Details → Installed Software**, select **SQL Ghost Text for DBeaver**, **Uninstall**, restart.
- **Return to an earlier version:** P2 does not downgrade through updates. Uninstall, restart, then install the earlier version's ZIP (for example [2.0.0 beta.1](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1)) with **Add → Archive**. Learned history stays in the workspace.
- **If DBeaver does not start:** restore the backed-up `configuration` and `p2` folders, or the whole application folder.

Uninstalling leaves learned history in the workspace. To remove it first, use **Clear learned values…** in **Preferences → SQL Ghost Text** and **Clear SQL Ghost Text History for Current Connection** for each connection.

Known limitations: [release notes](RELEASE-NOTES.md#known-limitations).
