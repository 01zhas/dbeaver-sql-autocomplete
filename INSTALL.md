# Install SQL Ghost Text 2.0.0 beta.1

Use DBeaver CE 26.2.4 and Java 21 for the tested configuration. Start with a disposable workspace for beta evaluation.

1. Save open SQL files. Back up the workspace and keep the previous working plugin archive for rollback.
2. Download [sql-ghost-text-2.0.0-beta.1-p2.zip](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v2.0.0-beta.1/sql-ghost-text-2.0.0-beta.1-p2.zip) and [SHA256SUMS.txt](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v2.0.0-beta.1/SHA256SUMS.txt). Verify the ZIP before installing.

   ```text
   b2c484031bea6e98a3733347ebbbb179b90cd2d12ffcc400664ce9c3381abd13
   ```

   On macOS or Linux, run `shasum -a 256 -c SHA256SUMS.txt`. In PowerShell, run `Get-FileHash .\sql-ghost-text-2.0.0-beta.1-p2.zip -Algorithm SHA256` and compare the displayed hash.

3. Open **Help > Install New Software > Add > Archive**, choose the ZIP as downloaded, select **SQL Ghost Text for DBeaver** and complete the installation.
4. Restart normally. Under **Help > About > Installation Details > Plug-ins**, verify that `dev.sqlghost.dbeaver` is version `2.0.0`. Open a SQL editor and type `SEL` to try inline completion.

## Upgrade or rollback

If P2 reports a conflict with `2.0.0.preview`, uninstall the previous feature and any separately installed SQL Ghost Text plug-in entry in **Installation Details > Installed Software**. Restart after saving open editors, then retry the beta archive. A single archive serves the supported P2 installations.

To roll back, uninstall the beta feature and reinstall your previous working archive, or restore the backed-up application if you made a full copy. Keep the workspace in place. Migration from 1.1.0 has not been verified.

This is a prerelease. See the [release notes](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1) for compatibility and known issues.
