#!/bin/bash
# Isolated DBeaver environments for the owner's manual acceptance session (qa/3.0/MANUAL-ACCEPTANCE.md).
#
#   qa/acceptance/setup-acceptance.sh            create both environments (refuses if the directory exists)
#   qa/acceptance/setup-acceptance.sh multiline on|off
#   qa/acceptance/setup-acceptance.sh status
#
# Your own /Applications/DBeaver.app is only read (copied). Nothing is written to it, to ~/Library/DBeaverData or
# to your workspace. Each copy gets its own bundle id, its own user.home (workspace, connections, history) and its
# own P2 profile. Removal: quit both copies, then delete the acceptance directory.
set -euo pipefail

ACC=${SQLGHOST_ACCEPTANCE_DIR:-$HOME/SQLGhostAcceptance}
REPO=$(cd "$(dirname "$0")/../.." && pwd)
SOURCE_APP=${SQLGHOST_SOURCE_APP:-/Applications/DBeaver.app}
CANDIDATE=$REPO/build/accept1/sql-ghost-text-3.0.0.v202612041500-accept1-p2.zip
CANDIDATE_SHA=5f329cd31cf58c96442629bef03a1bb68dff62189f455e96dfd06bfef433323f
CANDIDATE_VERSION=3.0.0.v202612041500-accept1
BETA6_URL=https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v3.0.0-beta.6/sql-ghost-text-3.0.0-beta.6-p2.zip
BETA6_SHA=3e60d6c0a66ff937e8db2c560834ad13a5a6857a4804f25a95fc729224b351f2
BETA6_VERSION=3.0.0.v202612040645-beta6
SQLITE_JDBC=${SQLITE_JAR:-$HOME/.cache/sqlghost/sqlite-jdbc-3.49.1.0.jar}
SQLITE_SHA=5c8609d2ca341deb8c6f71778974b5ba4995c7d32d7c7c89d9392a3e72c39291
FEATURE=dev.sqlghost.dbeaver.feature.feature.group
APP_A=$ACC/DBeaver-Acceptance.app
APP_B=$ACC/DBeaver-Upgrade.app
FLAG=-Dsqlghost.spike.multiline=true

die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
say() { printf '==> %s\n' "$*"; }
sha_ok() { [[ "$(shasum -a 256 "$1" | cut -d' ' -f1)" == "$2" ]]; }
running() { pgrep -f "$1/Contents/MacOS/dbeaver" >/dev/null 2>&1; }

installed() { # app -> installed SQL Ghost bundle versions
  grep -h '^dev\.sqlghost\.dbeaver,' "$1/Contents/Eclipse/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info" 2>/dev/null \
    | cut -d, -f2 || true
}

director() { # app log args...
  local app=$1 log=$2; shift 2
  local data; data=$(mktemp -d "$ACC/tmp/director.XXXXXX")
  "$app/Contents/MacOS/dbeaver" -nosplash -consoleLog -application org.eclipse.equinox.p2.director \
    "$@" -data "$data" -vmargs -Declipse.p2.mirrors=false >>"$log" 2>&1 || { tail -20 "$log" >&2; die "P2 director failed, see $log"; }
}

make_copy() { # target bundle-id name home
  local app=$1 id=$2 name=$3 home=$4
  say "Copying $SOURCE_APP to $app (read-only source)"
  ditto "$SOURCE_APP" "$app"
  plutil -replace CFBundleIdentifier -string "$id" "$app/Contents/Info.plist"
  plutil -replace CFBundleName -string "$name" "$app/Contents/Info.plist"
  printf -- '-Duser.home=%s\n' "$home" >>"$app/Contents/Eclipse/dbeaver.ini"
  codesign --force --deep -s - "$app" >/dev/null 2>&1 || die "ad-hoc signing of $app failed"
}

configure_home() { # home fixtures-dir with-warehouse
  local home=$1 fixtures=$2 warehouse=$3
  local data=$home/Library/DBeaverData
  mkdir -p "$data/settings" "$data/drivers" "$data/workspace6/General/.dbeaver" "$data/workspace6/.metadata/.plugins/org.jkiss.dbeaver.core"
  cp "$SQLITE_JDBC" "$data/drivers/sqlite-jdbc-3.49.1.0.jar"
  local drivers
  drivers=$(cat <<XML
<?xml version="1.0" encoding="UTF-8"?>
<drivers>
 <provider id="sqlite">
  <driver id="sqlite_jdbc" category="" categories="sql,embedded" name="SQLite" class="org.sqlite.JDBC" url="jdbc:sqlite:{file}" port="" description="SQLite JDBC driver" custom="false" embedded="true" anonymous="true" allowsEmptyPassword="false" instantiable="true" promoteScore="1">
   <library type="jar" path="$data/drivers/sqlite-jdbc-3.49.1.0.jar" custom="true"/>
  </driver>
 </provider>
</drivers>
XML
)
  printf '%s\n' "$drivers" >"$data/settings/drivers.xml"
  printf '%s\n' "$drivers" >"$data/workspace6/.metadata/.plugins/org.jkiss.dbeaver.core/drivers.xml"
  /usr/bin/python3 -I - "$data/workspace6/General/.dbeaver/data-sources.json" "$fixtures" "$warehouse" <<'PY'
import json, sys
out, fixtures, warehouse = sys.argv[1], sys.argv[2], sys.argv[3] == "yes"
def connection(name, db):
    return {"provider": "sqlite", "driver": "sqlite_jdbc", "name": name, "save-password": True,
            "configuration": {"database": f"{fixtures}/{db}", "url": f"jdbc:sqlite:{fixtures}/{db}",
                              "configurationType": "MANUAL", "type": "dev"}}
connections = {"sqlghost-acceptance-music": connection("Acceptance Music", "acceptance-music.db")}
if warehouse:
    connections["sqlghost-acceptance-warehouse"] = connection("Acceptance Warehouse", "acceptance-warehouse.db")
json.dump({"folders": {}, "connections": connections}, open(out, "w"), indent=1)
PY
}

install_into() { # app zip version log
  local app=$1 zip=$2 version=$3 log=$4
  if [[ -n "$(installed "$app")" ]]; then
    say "Removing the SQL Ghost version inherited from your DBeaver ($(installed "$app" | tr '\n' ' ')) from the copy only"
    director "$app" "$log" -uninstallIU "$FEATURE"
    [[ -z "$(installed "$app")" ]] || die "the inherited plug-in is still installed in $app"
  fi
  say "Installing $version into $(basename "$app")"
  director "$app" "$log" -repository "jar:file:$zip!/" -installIU "$FEATURE"
  [[ "$(installed "$app")" == "$version" ]] || die "expected exactly $version in $app, found: $(installed "$app" | tr '\n' ' ')"
  codesign --force --deep -s - "$app" >/dev/null 2>&1 || die "ad-hoc signing of $app failed"
}

setup() {
  [[ "$(uname -s)" == Darwin ]] || die "this script prepares macOS app copies"
  [[ -d "$SOURCE_APP" ]] || die "missing $SOURCE_APP"
  [[ ! -e "$ACC" ]] || die "$ACC already exists; quit its DBeaver copies and delete it yourself to start over"
  [[ -f "$CANDIDATE" ]] || die "missing candidate ZIP $CANDIDATE"
  sha_ok "$CANDIDATE" "$CANDIDATE_SHA" || die "candidate ZIP checksum mismatch"
  [[ -f "$SQLITE_JDBC" ]] && sha_ok "$SQLITE_JDBC" "$SQLITE_SHA" || die "missing or wrong SQLite JDBC 3.49.1.0 at $SQLITE_JDBC"
  local free; free=$(df -Pk "$(dirname "$ACC")" | awk 'NR==2 {print $4}')
  (( free > 2 * 1024 * 1024 )) || die "need about 2 GB free next to $ACC"

  mkdir -p "$ACC/tmp" "$ACC/candidate" "$ACC/downloads" "$ACC/logs" "$ACC/fixtures-a" "$ACC/fixtures-b"
  cp "$CANDIDATE" "$ACC/candidate/"
  printf '%s  %s\n' "$CANDIDATE_SHA" "$(basename "$CANDIDATE")" >"$ACC/candidate/SHA256SUMS"
  say "Downloading the published Beta 6 ZIP for the upgrade environment"
  curl -fsSL -o "$ACC/downloads/sql-ghost-text-3.0.0-beta.6-p2.zip" "$BETA6_URL"
  sha_ok "$ACC/downloads/sql-ghost-text-3.0.0-beta.6-p2.zip" "$BETA6_SHA" || die "Beta 6 ZIP checksum mismatch"

  say "Creating synthetic fixtures"
  /usr/bin/python3 -I "$REPO/qa/acceptance/create-fixtures.py" "$ACC/fixtures-a" >/dev/null
  /usr/bin/python3 -I "$REPO/qa/acceptance/create-fixtures.py" "$ACC/fixtures-b" >/dev/null
  cp "$REPO/qa/acceptance/seed-history.sql" "$REPO/qa/acceptance/upgrade-history.sql" "$ACC/"

  make_copy "$APP_A" dev.sqlghost.acceptance "DBeaver Acceptance" "$ACC/home-a"
  make_copy "$APP_B" dev.sqlghost.upgrade "DBeaver Upgrade" "$ACC/home-b"
  configure_home "$ACC/home-a" "$ACC/fixtures-a" yes
  configure_home "$ACC/home-b" "$ACC/fixtures-b" no
  if [[ -n "${SQLGHOST_ACCEPTANCE_SKIP_DIRECTOR:-}" ]]; then
    say "SKIPPED P2 installation (SQLGHOST_ACCEPTANCE_SKIP_DIRECTOR is set)"
  else
    install_into "$APP_A" "$ACC/candidate/$(basename "$CANDIDATE")" "$CANDIDATE_VERSION" "$ACC/logs/install-a.log"
    install_into "$APP_B" "$ACC/downloads/sql-ghost-text-3.0.0-beta.6-p2.zip" "$BETA6_VERSION" "$ACC/logs/install-b.log"
  fi
  rm -rf "$ACC/tmp"
  status
  cat <<EOF

Ready. Start the acceptance copy (your own DBeaver may keep running). The first start uses -clean because the
copies inherited your DBeaver's OSGi cache:
  open -n "$APP_A" --args -clean
The upgrade copy is used only at the end of the session:
  open -n "$APP_B" --args -clean
EOF
}

multiline() {
  local ini=$APP_A/Contents/Eclipse/dbeaver.ini
  [[ -f "$ini" ]] || die "run the setup first"
  running "$APP_A" && die "quit DBeaver Acceptance first"
  grep -v -x -- "$FLAG" "$ini" >"$ini.new" || true
  [[ "${1:-}" == on ]] && printf -- '%s\n' "$FLAG" >>"$ini.new"
  mv "$ini.new" "$ini"
  codesign --force --deep -s - "$APP_A" >/dev/null 2>&1 || die "ad-hoc signing failed"
  say "Multiline Ghost Text flag: $(grep -q -x -- "$FLAG" "$ini" && echo ON || echo OFF)"
}

status() {
  for app in "$APP_A" "$APP_B"; do
    [[ -d "$app" ]] || continue
    printf '%s: SQL Ghost %s; multiline flag %s; %s\n' "$(basename "$app")" "$(installed "$app" | tr '\n' ' ')" \
      "$(grep -q -x -- "$FLAG" "$app/Contents/Eclipse/dbeaver.ini" && echo ON || echo OFF)" \
      "$(running "$app" && echo running || echo 'not running')"
  done
}

case "${1:-setup}" in
  setup) setup ;;
  multiline) [[ "${2:-}" == on || "${2:-}" == off ]] || die "usage: $0 multiline on|off"; multiline "$2" ;;
  status) status ;;
  *) die "usage: $0 [setup | multiline on|off | status]" ;;
esac
