# Install, update and roll back SQL Ghost Text

Applies to 3.1.1 (plug-in version `3.1.1.v202612041344`) on DBeaver Community Edition 26.2. Tested on 26.2.5, macOS arm64.

## Before you start

1. Save open SQL files and close DBeaver normally.
2. Back up the DBeaver application folder (at least its `configuration` and `p2` folders) and your workspace: `~/Library/DBeaverData/workspace6` on macOS, `%APPDATA%\DBeaverData\workspace6` on Windows, `~/.local/share/DBeaverData/workspace6` on Linux. Learned history, aliases, values and preferences live in the workspace.

## Install from the update site (recommended)

| Channel | URL | Contents |
|---|---|---|
| Stable | `https://01zhas.github.io/dbeaver-sql-autocomplete/update/stable/` | Stable releases only (recommended) |
| Beta | `https://01zhas.github.io/dbeaver-sql-autocomplete/update/beta/` | Pre-releases and stable releases |

1. **Help → Install New Software…**
2. Paste the stable URL into **Work with** and press Enter.
3. Tick **SQL Ghost Text for DBeaver** (category **DBeaver SQL Editing**), then **Next** and **Finish**.
4. **Trust Artifacts** asks about unsigned content: tick the **Unsigned** row and click **Trust Selected**. If **Trust Authorities** lists `https://dbeaver.io`, that is DBeaver's own site, contacted while P2 resolves the installation.
5. Restart DBeaver when asked.
6. Check: **Help → Installation Information → Installed Software** lists **SQL Ghost Text for DBeaver** `3.1.1.v202612041344` once. Open a SQL editor and type `SEL`.

## Updates

**Help → Installation Information → Installed Software**, select **SQL Ghost Text for DBeaver**, **Update…**: P2 offers the newest version from the channel you added, then **Finish**, trust the unsigned content and restart. **Install New Software** with the channel URL does the same. DBeaver's own **Help → Check for Updates** checks only for new DBeaver versions, not for plug-ins. The plug-in never checks or downloads anything by itself. Updates replace the plug-in in place and keep your workspace data.

Version order: each beta has a higher version than the previous one, and each stable release has a higher version than its betas: stable 3.1.1 sorts above 3.1.1 Beta 1, 3.1.0 and every earlier release. From the stable channel, **Update…** offers 3.1.1. The beta channel offers the newest release of either kind. To return from a beta to the latest stable release, uninstall and install the stable release as described under rollback. P2 never offers an older version as an update.

**From 3.0.0, 3.0.1 beta 1 or 3.0.0 beta 6:** learned history, aliases, values and preferences are kept. The history file format and preference keys did not change, and history written by 3.0.0 is still readable by beta 6 if you roll back.

**Acceptance candidate `3.0.0.v202612041500-accept1`:** this was never published. 3.0.1 sorts above it, so **Update…** or installing the 3.0.1 ZIP replaces it in place; 3.0.0 could not.

## Install offline from the portable ZIP (no Internet needed)

From 3.2.5 every release includes `sql-ghost-text-<version>-portable.zip`: a self-contained, local-only P2 repository
for an existing DBeaver installation. It carries the feature, the plug-in and all its runtime libraries (including
SQLite for the optional metadata index), has no external repository references, no remote artifact mappings and no
URLs in its metadata, and is byte-for-byte the same verified content as `sql-ghost-text-<version>-p2.zip`. It is not a
DBeaver distribution: it needs a compatible DBeaver (26.2) and its Java.

1. Download `sql-ghost-text-<version>-portable.zip` and `SHA256SUMS.txt` from the release page into one folder and
   verify (`shasum -a 256 -c SHA256SUMS.txt --ignore-missing`; PowerShell: `Get-FileHash … -Algorithm SHA256`).
2. In DBeaver: **Help → Install New Software… → Add… → Archive…**, select the ZIP (a USB drive works).
3. **Clear "Contact all update sites during install to find required software".** This host option makes DBeaver's
   installer consult the other enabled update sites (dbeaver.io, eclipse.org); the plug-in cannot control it. With it
   cleared, the installation reads only the ZIP.
4. Tick **SQL Ghost Text for DBeaver**, **Next**, **Finish**, trust the **Unsigned** row, restart.

The plug-in itself never connects to the Internet: no update check, telemetry or downloads. Only explicit actions
contact the network: support links you click (#88), online updates you start, and your own database connections.
DBeaver itself may contact dbeaver.io/dbeaver.com at start-up (its news and update checks); verified not to delay
start-up or completion when the Internet is blocked or hangs (3.2.5 release evidence). DBeaver may also download JDBC
drivers the first time you connect to a database type.

Upgrade, roll back and uninstall work as with the P2 ZIP below. The Linux "portable DBeaver" archives published with
3.2.5 Beta 1 and Beta 2 stay available on those releases; they are not produced any more.

## Install from the P2 ZIP (offline)

The `-p2.zip` and `-portable.zip` assets of a release are identical; older releases have only the P2 ZIP.

1. Download `sql-ghost-text-3.1.1-p2.zip` and `SHA256SUMS.txt` from the [release page](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.1.1) into one folder and verify:

   ```bash
   shasum -a 256 -c SHA256SUMS.txt
   ```

   In PowerShell: `Get-FileHash .\sql-ghost-text-3.1.1-p2.zip -Algorithm SHA256`, then compare with `SHA256SUMS.txt`.

2. Disconnect the computer from the network. With a compatible DBeaver already installed, choose **Help → Install New Software… → Add… → Archive…** and select the ZIP, including directly from a USB drive.
3. Clear **Contact all update sites during install to find required software**. Select **SQL Ghost Text for DBeaver**, finish the installation and restart.

The self-contained ZIP carries the feature, plug-in and its runtime libraries. DBeaver's installer may still consult enabled repositories when **Contact all update sites** is checked. Older ZIPs through 3.1.1 also register their online channel. Keep the network disconnected throughout installation when zero network access is required.

For a local upgrade, select the newer ZIP using the same procedure. For future online updates, add the desired channel from the table above when connected, then use **Installed Software → Update…**.

The plug-in is unsigned (owner decision, no paid code signing). Verify the ZIP with `SHA256SUMS.txt` before installing, and trust only the **Unsigned** row for `dev.sqlghost.dbeaver`.

## Upgrade from 2.0

History, aliases and preferences stay in the workspace and are read by 3.0. Install 3.0 with **Install New Software** as above: P2 reports that SQL Ghost Text is already installed and performs an update instead, so no uninstall is needed. Keep your backup.

**Development builds** (`3.0.0.dev…`) and 3.0 betas are replaced by 3.0.1 in the same way.

## Roll back or uninstall

- **Uninstall:** **Help → Installation Information → Installed Software**, select **SQL Ghost Text for DBeaver**, **Uninstall**, restart.
- **Native completion after uninstalling (#92):** from 3.2.5, choosing SQL Ghost Text turns DBeaver's automatic completion off only while the plug-in runs; nothing is written to DBeaver's saved preferences, so uninstalling, even after a crash, leaves native completion as it was. 3.2.5 Beta 1 and Beta 2 saved that change: start 3.2.5 once before uninstalling (it removes the saved value), or re-enable **Preferences → Editors → SQL Editor → Code Completion → Enable auto activation** afterwards.
- **Return to an earlier version:** P2 does not downgrade through updates. Uninstall, restart, then install the earlier version's ZIP (for example [3.0.0 beta.6](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.0.0-beta.6) or [2.0.0 beta.1](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1)) with **Add → Archive**. Learned history stays in the workspace.
- **Do not start DBeaver with `-clean` after installing.** DBeaver stores plug-ins installed through **Install New Software** inside its OSGi cache (`configuration/org.eclipse.osgi`). `-clean` deletes that cache, so the plug-in silently stops loading even though it is still listed as installed ([#72](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/72)). If that already happened, uninstall SQL Ghost Text, restart, and install it again.
- **If DBeaver does not start:** restore the backed-up `configuration` and `p2` folders, or the whole application folder.

Uninstalling leaves learned history in the workspace. To remove it first, use **Clear learned values…** in **Preferences → SQL Ghost Text** and **Clear SQL Ghost Text History for Current Connection** for each connection.

Known limitations: [release notes](RELEASE-NOTES.md#300).

**Experimental multiline Ghost Text** (off by default): add the line `-Dsqlghost.spike.multiline=true` after `-vmargs` in `dbeaver.ini`, then restart. To turn it off, remove the line.

**Value replay** (3.1.0, on by default, #50): while value learning is on, a remembered statement continues past a comparison value as Ghost Text when exactly one value was learned for that comparison, at or after that statement's latest run. Turn it off in **Preferences → SQL Ghost Text → Continue remembered statements past a value…**; turning value learning off also stops it.
