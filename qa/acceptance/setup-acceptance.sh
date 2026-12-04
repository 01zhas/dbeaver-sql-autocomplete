#!/bin/bash
# Isolated, preconfigured DBeaver copies for the owner's manual acceptance session (qa/3.0/MANUAL-ACCEPTANCE-3.2.5.md).
#
#   setup-acceptance.sh setup            create everything (refuses if the directory exists; see full-reset)
#   setup-acceptance.sh start            start the database server and the acceptance copy with its SQL editor
#   setup-acceptance.sh check            prove the plug-in loads: one bundle, its JAR, OSGi state, editor add-in
#   setup-acceptance.sh update [ZIP]     install a newer candidate in place (default: the candidate below)
#   setup-acceptance.sh rollback         put the published stable baseline into the acceptance copy
#   setup-acceptance.sh reset-fixtures   reload the synthetic databases (PostgreSQL and SQLite)
#   setup-acceptance.sh stop             stop the database server
#   setup-acceptance.sh full-reset       delete the acceptance directory and run setup again
#   setup-acceptance.sh multiline on|off | status
#
# Your own /Applications/DBeaver.app is only read (copied). Nothing is written to it, to ~/Library/DBeaverData or to
# your workspace. Each copy gets its own bundle id, its own user.home (workspace, connections, history, preferences)
# and its own P2 profile. The PostgreSQL server is a private cluster inside the acceptance directory, listening on
# 127.0.0.1 only, with synthetic data. Never start the copies with -clean: DBeaver keeps P2-installed plug-ins inside
# the OSGi cache, and -clean deletes them (#72).
set -euo pipefail

ACC=${SQLGHOST_ACCEPTANCE_DIR:-$HOME/SQLGhostAcceptance}
[[ -n "$ACC" && "$ACC" != / ]] || { echo "ERROR: bad acceptance directory" >&2; exit 1; }
REPO=$(cd "$(dirname "$0")/../.." && pwd)
SOURCE_APP=${SQLGHOST_SOURCE_APP:-/Applications/DBeaver.app}
# Candidate: the published 3.2.5-beta.1 (downloaded); upgrade copy and rollback: the published stable 3.1.1.
RELEASES=https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download
CANDIDATE_URL=$RELEASES/v3.2.5-beta.1/sql-ghost-text-3.2.5-beta.1-p2.zip
CANDIDATE_SHA=03b1d7f36776df8fd6b323db86a54df91299d8eaa9c8889c2f4892b336c2958a
BASE_URL=$RELEASES/v3.1.1/sql-ghost-text-3.1.1-p2.zip
BASE_SHA=2b6bfe28a4c1af1e765559475d1c05b0ad87cf50aa7a3f2ff922691667b25211
BASE_VERSION=3.1.1.v202612041344
SQLITE_JDBC=${SQLITE_JAR:-$HOME/.cache/sqlghost/sqlite-jdbc-3.49.1.0.jar}
SQLITE_SHA=5c8609d2ca341deb8c6f71778974b5ba4995c7d32d7c7c89d9392a3e72c39291
PG_BIN=${SQLGHOST_PG_BIN:-/opt/homebrew/opt/postgresql@17/bin}
PG_PORT=${SQLGHOST_PG_PORT:-55432}
PG_DB=sqlghost_acceptance
PG_USER=sqlghost
PG_DATA=$ACC/postgres/data
PG_JDBC=${SQLGHOST_PG_JDBC:-$HOME/.cache/sqlghost/postgresql-42.7.14.jar}
PG_JDBC_URL=https://repo1.maven.org/maven2/org/postgresql/postgresql/42.7.14/postgresql-42.7.14.jar
PG_JDBC_SHA=73914527305a40cce504b0d3d90b23caf565136912d607ae8ae7c5895512332c
FEATURE=dev.sqlghost.dbeaver.feature.feature.group
APP_A=$ACC/DBeaver-Acceptance.app
APP_B=$ACC/DBeaver-Upgrade.app
SCRIPT_A=$ACC/home-a/Library/DBeaverData/workspace6/General/Scripts/acceptance.sql
FLAG=-Dsqlghost.spike.multiline=true

die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
say() { printf '==> %s\n' "$*"; }
sha_ok() { [[ "$(shasum -a 256 "$1" | cut -d' ' -f1)" == "$2" ]]; }
running() { pgrep -f "$1/Contents/MacOS/dbeaver" >/dev/null 2>&1; }
quit_first() { local app; for app in "$@"; do ! running "$app" || die "quit $(basename "$app" .app) first (it may have unsaved work)"; done; }
scratch() { mkdir -p "$ACC/tmp"; mktemp -d "$ACC/tmp/$1.XXXXXX"; }
clean_scratch() { rm -rf "${ACC:?}/tmp"; }

installed() { # app -> installed SQL Ghost bundle versions
  grep -h '^dev\.sqlghost\.dbeaver,' "$1/Contents/Eclipse/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info" 2>/dev/null \
    | cut -d, -f2 || true
}

jar_of() { # app -> absolute path of the plug-in JAR that bundles.info names
  local rel; rel=$(grep -h '^dev\.sqlghost\.dbeaver,' "$1/Contents/Eclipse/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info" | head -1 | cut -d, -f3)
  rel=${rel#file:}
  if [[ "$rel" == /* ]]; then printf '%s\n' "$rel"; else printf '%s\n' "$1/Contents/Eclipse/$rel"; fi
}

director() { # app log args...
  local app=$1 log=$2; shift 2
  local data; data=$(scratch director)
  "$app/Contents/MacOS/dbeaver" -nosplash -consoleLog -application org.eclipse.equinox.p2.director \
    "$@" -data "$data" -vmargs -Declipse.p2.mirrors=false >>"$log" 2>&1 || { tail -20 "$log" >&2; die "P2 director failed, see $log"; }
}

# ---- PostgreSQL: a private cluster, loopback only, trust authentication, synthetic data -----------------------------
# PostgreSQL refuses to start under some macOS locales ("postmaster became multithreaded"); English UTF-8 works.
pg() { LC_ALL=en_US.UTF-8 LANG=en_US.UTF-8 "$PG_BIN/$1" "${@:2}"; }
pg_up() { [[ -d "$PG_DATA" ]] && pg pg_ctl -D "$PG_DATA" status >/dev/null 2>&1; }
pg_start() {
  [[ -d "$PG_DATA" ]] || return 0
  pg_up || pg pg_ctl -D "$PG_DATA" -l "$ACC/postgres/server.log" -w \
    -o "-p $PG_PORT -k $ACC/postgres -c listen_addresses=127.0.0.1" start >/dev/null || die "PostgreSQL did not start, see $ACC/postgres/server.log"
}
pg_load() { pg psql -q -X -h 127.0.0.1 -p "$PG_PORT" -U "$PG_USER" -d "$PG_DB" -f "$REPO/qa/acceptance/postgres-fixture.sql" >/dev/null; }
pg_create() {
  [[ -x "$PG_BIN/initdb" ]] || { say "No PostgreSQL at $PG_BIN (brew install postgresql@17): only the SQLite connection is created"; return 0; }
  say "Creating the private PostgreSQL cluster (127.0.0.1:$PG_PORT, database $PG_DB, user $PG_USER, no password)"
  mkdir -p "$ACC/postgres"
  pg initdb -D "$PG_DATA" -U "$PG_USER" --auth=trust -E UTF8 --locale=C >"$ACC/logs/initdb.log" 2>&1 || die "initdb failed, see $ACC/logs/initdb.log"
  pg_start
  pg createdb -h 127.0.0.1 -p "$PG_PORT" -U "$PG_USER" "$PG_DB"
  pg_load
}

# ---- DBeaver copies ------------------------------------------------------------------------------------------------
make_copy() { # target bundle-id name home
  local app=$1 id=$2 name=$3 home=$4
  say "Copying $SOURCE_APP to $app (read-only source)"
  ditto "$SOURCE_APP" "$app"
  plutil -replace CFBundleIdentifier -string "$id" "$app/Contents/Info.plist"
  plutil -replace CFBundleName -string "$name" "$app/Contents/Info.plist"
  plutil -replace CFBundleDisplayName -string "$name" "$app/Contents/Info.plist"
  # Own user.home; English UI; no first-run product configuration wizard (ProductConfigUtils: product.config.disable).
  printf -- '%s\n' "-Duser.home=$home" -Duser.language=en -Duser.country=US -Dosgi.nl=en_US -Dproduct.config.disable=true \
    >>"$app/Contents/Eclipse/dbeaver.ini"
  codesign --force --deep -s - "$app" >/dev/null 2>&1 || die "ad-hoc signing of $app failed"
}

configure_home() { # home fixtures-dir with-postgres
  local home=$1 fixtures=$2 postgres=$3
  local data=$home/Library/DBeaverData
  local ws=$data/workspace6 settings=$data/workspace6/.metadata/.plugins/org.eclipse.core.runtime/.settings
  mkdir -p "$data/settings" "$data/drivers" "$ws/General/.dbeaver" "$ws/General/Scripts" "$ws/.metadata/.plugins/org.jkiss.dbeaver.core" "$settings"
  cp "$SQLITE_JDBC" "$data/drivers/sqlite-jdbc-3.49.1.0.jar"
  if [[ "$postgres" == yes ]]; then cp "$PG_JDBC" "$data/drivers/postgresql-42.7.14.jar"; fi
  # Drivers from the local cache: the Maven entries are disabled, so DBeaver has nothing to download.
  local drivers
  drivers=$(cat <<XML
<?xml version="1.0" encoding="UTF-8"?>
<drivers>
 <provider id="sqlite">
  <driver id="sqlite_jdbc" category="" categories="sql,embedded" name="SQLite" class="org.sqlite.JDBC" url="jdbc:sqlite:{file}" port="" description="SQLite JDBC driver" custom="false" embedded="true" anonymous="true" allowsEmptyPassword="false" instantiable="true" promoteScore="1">
   <library type="jar" path="maven:/org.xerial:sqlite-jdbc:RELEASE" custom="false" disabled="true"/>
   <library type="jar" path="$data/drivers/sqlite-jdbc-3.49.1.0.jar" custom="true"/>
  </driver>
 </provider>
 <provider id="postgresql">
  <driver id="postgres-jdbc" category="" categories="sql" name="PostgreSQL" class="org.postgresql.Driver" url="jdbc:postgresql://{host}[:{port}]/[{database}]" port="5432" defaultDatabase="postgres" defaultUser="postgres" description="PostgreSQL standard driver" custom="false">
   <library type="jar" path="maven:/org.postgresql:postgresql:RELEASE[42.7.14]" custom="false" disabled="true"/>
   <library type="jar" path="maven:/net.postgis:postgis-jdbc:RELEASE[2.5.0]" custom="false" disabled="true"/>
   <library type="jar" path="maven:/net.postgis:postgis-geometry:RELEASE[2.5.0]" custom="false" disabled="true"/>
   <library type="jar" path="maven:/com.github.waffle:waffle-jna:RELEASE[3.5.1]" custom="false" disabled="true"/>
   <library type="jar" path="$data/drivers/postgresql-42.7.14.jar" custom="true"/>
  </driver>
 </provider>
</drivers>
XML
)
  printf '%s\n' "$drivers" >"$data/settings/drivers.xml"
  printf '%s\n' "$drivers" >"$ws/.metadata/.plugins/org.jkiss.dbeaver.core/drivers.xml"
  # No sample-database prompt, no tip of the day, no update check; SQL Ghost in automatic mode, its welcome already seen.
  printf '%s\n' eclipse.preferences.version=1 sample.database.canceled=true ui.show.tip.of.the.day.on.startup=false \
    tipOfTheDayInitializer.notFirstRun=true ui.auto.update.check=false >"$settings/org.jkiss.dbeaver.core.prefs"
  cp "$settings/org.jkiss.dbeaver.core.prefs" "$settings/org.jkiss.dbeaver.ui.app.standalone.prefs"
  printf '%s\n' eclipse.preferences.version=1 completionMode=auto welcomeSeen=true >"$settings/dev.sqlghost.dbeaver.prefs"
  /usr/bin/python3 -I - "$ws/General" "$fixtures" "$postgres" "$PG_PORT" "$PG_DB" "$PG_USER" <<'PY'
import json, sys
project, fixtures, postgres, port, db, user = sys.argv[1:7]
def sqlite(name, file):
    return {"provider": "sqlite", "driver": "sqlite_jdbc", "name": name, "save-password": True,
            "configuration": {"database": f"{fixtures}/{file}", "url": f"jdbc:sqlite:{fixtures}/{file}",
                              "configurationType": "MANUAL", "type": "dev"}}
connections = {}
if postgres == "yes":
    connections["sqlghost-acceptance-postgres"] = {
        "provider": "postgresql", "driver": "postgres-jdbc", "name": "Acceptance PostgreSQL", "save-password": True,
        "configuration": {"host": "127.0.0.1", "port": port, "database": db,
                          "url": f"jdbc:postgresql://127.0.0.1:{port}/{db}", "configurationType": "MANUAL",
                          "type": "dev", "auth-model": "native", "user": user}}
connections["sqlghost-acceptance-music"] = sqlite("Acceptance Music (SQLite)", "acceptance-music.db")
json.dump({"folders": {}, "connections": connections}, open(f"{project}/.dbeaver/data-sources.json", "w"), indent=1)
default = "sqlghost-acceptance-postgres" if postgres == "yes" else "sqlghost-acceptance-music"
open(f"{project}/Scripts/acceptance.sql", "w").write("-- SQL Ghost acceptance editor (synthetic database only). Type below.\n\n")
json.dump({"resources": {"Scripts/acceptance.sql": {"default-datasource": default}}},
          open(f"{project}/.dbeaver/project-metadata.json", "w"), indent=1)
PY
}

# Runtime evidence, not P2 metadata alone: exactly one bundle; its JAR exists (and equals the candidate's); a headless
# start of the copy (OSGi console, no workbench window) resolves that bundle from that JAR and registers the editor add-in.
verify() { # app version [zip]
  local app=$1 version=$2 zip=${3:-} name; name=$(basename "$1" .app)
  local log=$ACC/logs/check-$name.log
  quit_first "$app"
  [[ "$(installed "$app" | grep -c . || true)" == 1 && "$(installed "$app")" == "$version" ]] \
    || die "$name: expected one dev.sqlghost.dbeaver $version, found: $(installed "$app" | tr '\n' ' ')"
  local jar; jar=$(jar_of "$app")
  [[ -f "$jar" ]] || die "$name: bundles.info names $jar, which does not exist (was it started with -clean? $0 update repairs it)"
  if [[ -n "$zip" ]]; then
    [[ "$(shasum -a 256 "$jar" | cut -d' ' -f1)" == "$(unzip -p "$zip" "plugins/dev.sqlghost.dbeaver_$version.jar" | shasum -a 256 | cut -d' ' -f1)" ]] \
      || die "$name: the installed JAR differs from the one in $zip"
  fi
  local data; data=$(scratch probe)
  printf '%s\n' 'ss dev.sqlghost.dbeaver' 'lb -l dev.sqlghost' 'diag dev.sqlghost.dbeaver' \
    'pt -v org.jkiss.dbeaver.sql.editorAddIns' 'echo PROBE-END' >"$data/in"
  "$app/Contents/MacOS/dbeaver" -nosplash -console -noExit -application org.eclipse.equinox.p2.director -listInstalledRoots \
    -data "$data/ws" -vmargs -Declipse.p2.mirrors=false <"$data/in" >"$log" 2>&1 &
  local pid=$! waited=0
  # The launcher stays up after the console input ends; stop this probe process once the answers are in.
  until { grep -q 'PROBE-END' "$log" && grep -q 'Operation completed' "$log"; } || (( waited >= 120 )); do sleep 1; waited=$((waited + 1)); done
  kill "$pid" 2>/dev/null || true
  wait "$pid" 2>/dev/null || true
  grep -Eq "^[0-9]+[[:space:]]+(ACTIVE|STARTING|RESOLVED)[[:space:]]+dev\.sqlghost\.dbeaver_${version//./\\.}\$" "$log" \
    || die "$name: the OSGi framework did not resolve dev.sqlghost.dbeaver_$version, see $log"
  grep -qF "${jar#"$app/Contents/Eclipse/"}" "$log" || die "$name: the bundle is not loaded from $jar, see $log"
  grep -q 'class = dev.sqlghost.GhostTextAddIn' "$log" || die "$name: the SQL editor add-in is not registered, see $log"
  say "$name: dev.sqlghost.dbeaver $version resolved at runtime from $(basename "$jar"); SQL editor add-in registered"
}

install_into() { # app zip version log
  local app=$1 zip=$2 version=$3 log=$4
  if [[ -n "$(installed "$app")" ]]; then
    say "Removing SQL Ghost $(installed "$app" | tr '\n' ' ')from $(basename "$app") only"
    director "$app" "$log" -uninstallIU "$FEATURE"
    [[ -z "$(installed "$app")" ]] || die "the previous plug-in is still installed in $app"
  fi
  say "Installing $version into $(basename "$app")"
  director "$app" "$log" -repository "jar:file:$zip!/" -installIU "$FEATURE"
  [[ "$(installed "$app")" == "$version" ]] || die "expected exactly $version in $app, found: $(installed "$app" | tr '\n' ' ')"
  codesign --force --deep -s - "$app" >/dev/null 2>&1 || die "ad-hoc signing of $app failed"
  verify "$app" "$version" "$zip"
}

zip_version() { unzip -Z1 "$1" | sed -n 's|^plugins/dev\.sqlghost\.dbeaver_\(.*\)\.jar$|\1|p'; }

# ---- commands ------------------------------------------------------------------------------------------------------
setup() {
  [[ "$(uname -s)" == Darwin ]] || die "this script prepares macOS app copies"
  [[ -d "$SOURCE_APP" ]] || die "missing $SOURCE_APP"
  [[ ! -e "$ACC" ]] || die "$ACC already exists; use: $0 full-reset"
  [[ -f "$SQLITE_JDBC" ]] && sha_ok "$SQLITE_JDBC" "$SQLITE_SHA" || die "missing or wrong SQLite JDBC 3.49.1.0 at $SQLITE_JDBC"
  if [[ -x "$PG_BIN/initdb" && ! -f "$PG_JDBC" ]]; then
    say "Caching the PostgreSQL JDBC driver once at $PG_JDBC"
    mkdir -p "$(dirname "$PG_JDBC")"
    curl -fsSL -o "$PG_JDBC" "$PG_JDBC_URL"
  fi
  [[ ! -x "$PG_BIN/initdb" ]] || sha_ok "$PG_JDBC" "$PG_JDBC_SHA" || die "wrong PostgreSQL JDBC driver at $PG_JDBC"
  local free; free=$(df -Pk "$(dirname "$ACC")" | awk 'NR==2 {print $4}')
  (( free > 2 * 1024 * 1024 )) || die "need about 2 GB free next to $ACC"

  mkdir -p "$ACC/candidate" "$ACC/downloads" "$ACC/logs" "$ACC/fixtures-a" "$ACC/fixtures-b"
  local candidate=$ACC/candidate/$(basename "$CANDIDATE_URL") base=$ACC/downloads/$(basename "$BASE_URL")
  say "Downloading the candidate and the published stable baseline ZIP"
  curl -fsSL -o "$candidate" "$CANDIDATE_URL"
  sha_ok "$candidate" "$CANDIDATE_SHA" || die "candidate ZIP checksum mismatch"
  printf '%s  %s\n' "$CANDIDATE_SHA" "$(basename "$candidate")" >"$ACC/candidate/SHA256SUMS"
  curl -fsSL -o "$base" "$BASE_URL"
  sha_ok "$base" "$BASE_SHA" || die "base ZIP checksum mismatch"

  say "Creating synthetic databases"
  /usr/bin/python3 -I "$REPO/qa/acceptance/create-fixtures.py" "$ACC/fixtures-a" >/dev/null
  /usr/bin/python3 -I "$REPO/qa/acceptance/create-fixtures.py" "$ACC/fixtures-b" >/dev/null
  cp "$REPO/qa/acceptance/seed-history.sql" "$REPO/qa/acceptance/upgrade-history.sql" "$ACC/"
  pg_create
  local postgres=no
  if [[ -d "$PG_DATA" ]]; then postgres=yes; fi

  make_copy "$APP_A" dev.sqlghost.acceptance "DBeaver Acceptance" "$ACC/home-a"
  make_copy "$APP_B" dev.sqlghost.upgrade "DBeaver Upgrade" "$ACC/home-b"
  configure_home "$ACC/home-a" "$ACC/fixtures-a" "$postgres"
  configure_home "$ACC/home-b" "$ACC/fixtures-b" no
  if [[ -n "${SQLGHOST_ACCEPTANCE_SKIP_DIRECTOR:-}" ]]; then
    say "SKIPPED P2 installation (SQLGHOST_ACCEPTANCE_SKIP_DIRECTOR is set)"
  else
    install_into "$APP_A" "$candidate" "$(zip_version "$candidate")" "$ACC/logs/install-a.log"
    install_into "$APP_B" "$base" "$BASE_VERSION" "$ACC/logs/install-b.log"
  fi
  clean_scratch
  status
  printf '\nReady. Start the acceptance copy with (never add -clean):\n  %s start\n' "$0"
}

start() {
  [[ -d "$APP_A" ]] || die "run the setup first"
  pg_start
  if running "$APP_A"; then say "DBeaver Acceptance is already running"; return; fi
  verify "$APP_A" "$(installed "$APP_A" | head -1)"
  clean_scratch
  # -f opens the prepared script, bound to the acceptance connection, in a SQL editor.
  open -n "$APP_A" --args -f "$SCRIPT_A"
  say "Started DBeaver Acceptance with Scripts/acceptance.sql (connection: Acceptance PostgreSQL)"
}

check() {
  status
  local app
  for app in "$APP_A" "$APP_B"; do
    [[ -d "$app" ]] || continue
    if running "$app"; then say "$(basename "$app" .app): running; quit it for the runtime probe"; continue; fi
    verify "$app" "$(installed "$app" | head -1)"
  done
  clean_scratch
  if [[ -d "$PG_DATA" ]]; then
    if pg_up; then
      say "PostgreSQL: running on 127.0.0.1:$PG_PORT with $(pg psql -X -At -h 127.0.0.1 -p "$PG_PORT" -U "$PG_USER" -d "$PG_DB" -c \
        "select count(*) from information_schema.schemata where schema_name in ('public','sales','finance','reporting','staging','analytics','archive')") of 7 schemas"
    else
      say "PostgreSQL: stopped ($0 start starts it)"
    fi
  fi
}

update() { # [zip]
  local zip=${1:-$ACC/candidate/$(basename "$CANDIDATE_URL")}
  [[ -d "$APP_A" ]] || die "run the setup first"
  quit_first "$APP_A"
  if [[ -z "${1:-}" ]]; then
    [[ -f "$zip" ]] || curl -fsSL -o "$zip" "$CANDIDATE_URL"
    sha_ok "$zip" "$CANDIDATE_SHA" || die "candidate ZIP checksum mismatch"
  fi
  local version; version=$(zip_version "$zip")
  [[ -n "$version" ]] || die "$zip is not a SQL Ghost Text P2 ZIP"
  install_into "$APP_A" "$zip" "$version" "$ACC/logs/update-a.log"
  clean_scratch
}

rollback() {
  [[ -d "$APP_A" ]] || die "run the setup first"
  quit_first "$APP_A"
  install_into "$APP_A" "$ACC/downloads/$(basename "$BASE_URL")" "$BASE_VERSION" "$ACC/logs/rollback-a.log"
  clean_scratch
}

reset_fixtures() {
  quit_first "$APP_A" "$APP_B"
  local dir
  for dir in "$ACC/fixtures-a" "$ACC/fixtures-b"; do
    rm -f "$dir"/acceptance-music.db "$dir"/acceptance-warehouse.db
    /usr/bin/python3 -I "$REPO/qa/acceptance/create-fixtures.py" "$dir" >/dev/null
  done
  if [[ -d "$PG_DATA" ]]; then pg_start; pg_load; fi
  say "Synthetic databases reloaded (SQL Ghost history and preferences are kept; full-reset clears them)"
}

stop() {
  if pg_up; then pg pg_ctl -D "$PG_DATA" -w stop >/dev/null; say "PostgreSQL stopped"; fi
}

full_reset() {
  if [[ -d "$ACC" ]]; then
    quit_first "$APP_A" "$APP_B"
    [[ -f "$ACC/candidate/SHA256SUMS" ]] || die "$ACC does not look like an acceptance directory; not deleting it"
    stop
    say "Deleting $ACC (copies, synthetic databases, acceptance history and preferences)"
    rm -rf "${ACC:?}"
  fi
  setup
}

multiline() {
  local ini=$APP_A/Contents/Eclipse/dbeaver.ini
  [[ -f "$ini" ]] || die "run the setup first"
  quit_first "$APP_A"
  grep -v -x -- "$FLAG" "$ini" >"$ini.new" || true
  [[ "${1:-}" == on ]] && printf -- '%s\n' "$FLAG" >>"$ini.new"
  mv "$ini.new" "$ini"
  codesign --force --deep -s - "$APP_A" >/dev/null 2>&1 || die "ad-hoc signing failed"
  say "Multiline Ghost Text flag: $(grep -q -x -- "$FLAG" "$ini" && echo ON || echo OFF)"
}

status() {
  local app
  for app in "$APP_A" "$APP_B"; do
    [[ -d "$app" ]] || continue
    printf '%s: SQL Ghost %s; multiline flag %s; %s\n' "$(basename "$app")" "$(installed "$app" | tr '\n' ' ')" \
      "$(grep -q -x -- "$FLAG" "$app/Contents/Eclipse/dbeaver.ini" && echo ON || echo OFF)" \
      "$(running "$app" && echo running || echo 'not running')"
  done
}

case "${1:-setup}" in
  setup) setup ;;
  start) start ;;
  check) check ;;
  update) update "${2:-}" ;;
  rollback) rollback ;;
  reset-fixtures) reset_fixtures ;;
  stop) stop ;;
  full-reset) full_reset ;;
  multiline) [[ "${2:-}" == on || "${2:-}" == off ]] || die "usage: $0 multiline on|off"; multiline "$2" ;;
  status) status ;;
  *) die "usage: $0 [setup | start | check | update [ZIP] | rollback | reset-fixtures | stop | full-reset | multiline on|off | status]" ;;
esac
