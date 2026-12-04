#!/bin/sh
# Starts the bundled DBeaver CE with SQL Ghost Text. DBeaver's data (DBEAVER_DATA: settings, drivers, connections,
# scripts) and the workspace, with SQL Ghost Text's learned history, stay in the data folder next to this script; the
# personal DBeaver profile is not read or changed.
DIR=$(cd "$(dirname "$0")" && pwd)
DBEAVER_DATA="$DIR/data"
export DBEAVER_DATA
exec "$DIR/dbeaver/dbeaver" -data "$DIR/data/DBeaverData/workspace6" "$@"
