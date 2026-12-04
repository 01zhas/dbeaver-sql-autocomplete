SQL Ghost Text @LABEL@ portable (@PLATFORM@)
=============================================

Contents
- dbeaver/        DBeaver Community Edition @DBEAVER@, the official archive with its bundled Java runtime, and
                  SQL Ghost Text @VERSION@ preinstalled by DBeaver's own P2 installer.
- sql-ghost-text.sh   The launcher.
- data/           Created on first start: workspace, connections, scripts, settings and learned SQL history.

Start
  Extract the archive to a folder you can write to, then run:
      ./sql-ghost-text-portable/sql-ghost-text.sh
  No installation, administrator rights or download is needed to start DBeaver or SQL Ghost Text.
  Start it through sql-ghost-text.sh. Running dbeaver/dbeaver directly uses your personal DBeaver profile instead.
  On first start SQL Ghost Text asks which completion provider to use; Preferences -> SQL Ghost Text changes it.

Data and privacy
  Everything is kept in sql-ghost-text-portable/data. The archive contains no connections, credentials or history.
  To remove the portable installation, delete the folder.

Databases and drivers
  DBeaver starts offline. A JDBC driver is downloaded by DBeaver the first time you connect to a database type,
  which needs network access (or the driver files configured by hand). Offline use of arbitrary connections is not
  promised.

Upgrade
  Extract the new archive to a new folder and move the data folder from the old one into it. Updates of the
  plug-in alone also work through the SQL Ghost Text update site (see INSTALL.md in the project repository).

Troubleshooting
  - Nothing starts: the folder must be writable; check data/DBeaverData/workspace6/.metadata/.log.
  - SQL Ghost Text missing: Help -> About DBeaver -> Installation Details must list "SQL Ghost Text". Installation
    diagnostics are in Preferences -> SQL Ghost Text.
  - Report problems at https://github.com/01zhas/dbeaver-sql-autocomplete/issues

Licences
  DBeaver CE: Apache License 2.0, see dbeaver/licenses. Java runtime: see dbeaver/jre/legal.
  SQL Ghost Text and the components it bundles: see licenses-sql-ghost-text.
