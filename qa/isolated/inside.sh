#!/usr/bin/env bash
# Runs inside the disposable sqlghost-isolated container (as /iso/inside.sh) (started by qa/isolated/isolated.sh). Never on a host.
# Unpacks a fresh DBeaver CE, optionally installs the SQL Ghost P2 ZIP with DBeaver's own P2 director, preconfigures a
# synthetic workspace (PostgreSQL container + SQLite, no wizards, automatic suggestions), then starts Xvfb, openbox and
# DBeaver with a loopback-only JDWP listener and the prepared SQL editor open.
#   inside.sh <zip|none> <postgres-host>   with /in/from.zip mounted: install that first, then upgrade in place to <zip>
#   inside.sh --reinstall <zip>             (docker exec) stop DBeaver, uninstall the plug-in, install <zip>, restart
# With /in/portable.tar.gz mounted (#91), the portable archive is used as it is: its preinstalled plug-in, its data
# folder and its launcher.
set -euo pipefail
FEATURE=dev.sqlghost.dbeaver.feature.feature.group
APP=/home/qa/dbeaver DATA=/home/qa/.local/share/DBeaverData
PORTABLE=/home/qa/sql-ghost-text-portable
[[ -f /in/portable.tar.gz || -d "$PORTABLE" ]] && APP=$PORTABLE/dbeaver DATA=$PORTABLE/data/DBeaverData
WS=$DATA/workspace6 OUT=/out
mkdir -p "$OUT"
log() { printf '==> %s\n' "$*" | tee -a "$OUT/inside.log"; }
# Command-line -vmargs replace the ini's, so the director never opens the JDWP port.
director() {
  "$APP/dbeaver" -nosplash -consoleLog -application org.eclipse.equinox.p2.director "$@" -data /tmp/director-ws \
    -vmargs -Declipse.p2.mirrors=false >>"$OUT/director.log" 2>&1
}
installed() { grep -h '^dev\.sqlghost\.dbeaver,' "$APP/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info" | cut -d, -f2 || true; }
install() { # zip
  log "installing $(basename "$1")"
  director -repository "jar:file:$1!/" -installIU "$FEATURE"
  log "installed: $(installed | tr '\n' ' ')"
  [[ "$(installed | wc -l)" -eq 1 ]] || { log "expected exactly one dev.sqlghost.dbeaver"; exit 1; }
}
start_dbeaver() {
  log "starting DBeaver"
  local launcher=$APP/dbeaver
  [[ -x "$PORTABLE/sql-ghost-text.sh" ]] && launcher=$PORTABLE/sql-ghost-text.sh
  DISPLAY=:99 NO_AT_BRIDGE=1 setsid "$launcher" -nosplash -f "$WS/General/Scripts/acceptance.sql" >>"$OUT/dbeaver.log" 2>&1 &
  echo $! >/tmp/dbeaver.pid
}

stop_dbeaver() {
  # Close the workbench gracefully first (openbox Alt+F4 sends WM_DELETE_WINDOW, as a user closing the window), then
  # stop the launcher and its workbench JVM (the only process started with -Dosgi.requiredJavaVersion).
  local window
  window=$(DISPLAY=:99 xdotool search --name "^DBeaver " 2>/dev/null | head -1 || true)
  if [[ -n "$window" ]]; then
    DISPLAY=:99 xdotool windowactivate --sync "$window" key alt+F4 2>/dev/null || true
    for _ in $(seq 30); do pgrep -f -- "-Dosgi.requiredJavaVersion" >/dev/null || break; sleep 1
      # DBeaver asks "Exit DBeaver? Are you sure?" with No as the default button: move to Yes and press it.
      confirm=$(DISPLAY=:99 xdotool search --name "^Exit DBeaver" 2>/dev/null | head -1 || true)
      [[ -n "$confirm" ]] && DISPLAY=:99 xdotool windowactivate --sync "$confirm" key shift+Tab space 2>/dev/null || true
    done
  fi
  pgrep -f -- "-Dosgi.requiredJavaVersion" >/dev/null && log "graceful close timed out; stopping the process"
  kill "$(cat /tmp/dbeaver.pid)" 2>/dev/null || true
  pkill -f -- "-Dosgi.requiredJavaVersion" || true
  for _ in $(seq 60); do pgrep -f -- "-Dosgi.requiredJavaVersion" >/dev/null || break; sleep 1; done
  pgrep -f -- "-Dosgi.requiredJavaVersion" >/dev/null && { log "DBeaver did not stop"; exit 1; }
  log "DBeaver stopped"
}

if [[ "${1:-}" == --restart ]]; then
  stop_dbeaver
  # Large-document runs: replace the script while DBeaver cannot overwrite it.
  [[ -f /tmp/prefill.sql ]] && cp /tmp/prefill.sql /home/qa/.local/share/DBeaverData/workspace6/General/Scripts/acceptance.sql
  start_dbeaver
  exit 0
fi
if [[ "${1:-}" == --reinstall ]]; then
  stop_dbeaver
  log "uninstalling $(installed | tr '\n' ' ')"
  director -uninstallIU "$FEATURE"
  [[ -z "$(installed)" ]] || { log "plug-in still installed after uninstall"; exit 1; }
  install "$2"
  start_dbeaver
  exit 0
fi

ZIP=$1 PG_HOST=$2
if [[ -f /in/portable.tar.gz ]]; then
  tar xzf /in/portable.tar.gz -C /home/qa
  log "portable archive, preinstalled: $(installed | tr '\n' ' ')"
  [[ "$(installed | wc -l)" -eq 1 ]] || { log "expected exactly one dev.sqlghost.dbeaver"; exit 1; }
else
  tar xzf /in/dbeaver.tar.gz -C /home/qa
fi
if [[ -f /in/portable.tar.gz ]]; then
  :
elif [[ -f /in/from.zip ]]; then
  install /in/from.zip
  # In-place upgrade: the director has no update verb, so replace the feature in ONE provisioning plan (one profile
  # transaction, as the update Install New Software resolves to), never a separate uninstall first.
  log "upgrading in place from $(installed)"
  director -repository "jar:file:$ZIP!/" -uninstallIU "$FEATURE" -installIU "$FEATURE"
  log "installed: $(installed | tr '\n' ' ')"
  [[ "$(installed | wc -l)" -eq 1 ]] || { log "expected exactly one dev.sqlghost.dbeaver"; exit 1; }
elif [[ "$ZIP" != none ]]; then
  install "$ZIP"
else
  log "stock DBeaver (no plug-in)"
fi
# The bundled JRE has no JDWP agent: run on the mounted Temurin JDK 21 (the same for every compared arm).
sed -i '1i -vm\n/jdk/bin/java' "$APP/dbeaver.ini"
# English UI and no first-run product configuration wizard (ProductConfigUtils: product.config.disable), as on macOS.
printf '%s\n' '-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:5005' -Duser.language=en \
  -Duser.country=US -Dosgi.nl=en_US -Dproduct.config.disable=true >>"$APP/dbeaver.ini"
[[ -n "${DBEAVER_XMX:-}" ]] && sed -i "s/^-Xmx.*/-Xmx$DBEAVER_XMX/" "$APP/dbeaver.ini"

settings=$WS/.metadata/.plugins/org.eclipse.core.runtime/.settings
mkdir -p "$DATA/drivers" "$WS/General/.dbeaver" "$WS/General/Scripts" "$WS/.metadata/.config" "$settings"
# DBeaver resolves its stock drivers from its own Maven cache; a pre-seeded, checksum-verified copy (mounted read-only)
# means no download prompt and no network access when connecting.
[[ -d /in/maven ]] && mkdir -p "$DATA/drivers/maven" && cp -R /in/maven/. "$DATA/drivers/maven/"
# #104: a driver's remote licence is fetched before its jars are loaded; offline that fails the whole driver (StarRocks:
# "ClassNotFoundException"). A local placeholder stands in for the test instance.
mkdir -p "$DATA/drivers/remote/licenses/old-licenses"
echo "Placeholder for the offline test instance: https://www.gnu.org/licenses/old-licenses/gpl-2.0.txt" >"$DATA/drivers/remote/licenses/old-licenses/gpl-2.0.txt"
printf '%s\n' eclipse.preferences.version=1 sample.database.canceled=true ui.show.tip.of.the.day.on.startup=false \
  tipOfTheDayInitializer.notFirstRun=true "ui.auto.update.check=${ISOLATED_UPDATE_CHECK:-false}" \
  SQLEditor.ContentAssistant.insert.single.proposal=false >"$settings/org.jkiss.dbeaver.core.prefs"
# (single-proposal auto-insert off: native SQL Assist then always shows its list, the endpoint measured for #27)
cp "$settings/org.jkiss.dbeaver.core.prefs" "$settings/org.jkiss.dbeaver.ui.app.standalone.prefs"
# SQLGHOST_PROVIDER (#89): ghost (default: acceptance and benchmarks), native, firstrun (nothing preset, as a new user)
# or legacy (a user of a release before 3.2.5, which had no provider choice).
case "${SQLGHOST_PROVIDER:-ghost}" in
  firstrun) : ;;
  legacy) printf '%s\n' eclipse.preferences.version=1 completionMode=auto welcomeSeen=true >"$settings/dev.sqlghost.dbeaver.prefs" ;;
  ghost|native) printf '%s\n' eclipse.preferences.version=1 completionMode=auto welcomeSeen=true providerPrompted=true \
    "completionProvider=${SQLGHOST_PROVIDER:-ghost}" >"$settings/dev.sqlghost.dbeaver.prefs" ;;
  *) log "unknown SQLGHOST_PROVIDER"; exit 1 ;;
esac
# ISOLATED_PG_PORT / ISOLATED_PG_DB (qa/slowdb): the connection goes through the slow-environment proxy of this arm
# and to a synthetic catalog database instead of the fixture database.
# ISOLATED_DB_KIND=starrocks: one StarRocks connection "Isolated-StarRocks" (DBeaver's StarRocks driver from the
# pre-seeded Maven cache) at ISOLATED_PG_HOST:ISOLATED_PG_PORT, database ISOLATED_PG_DB, instead of PostgreSQL.
# ISOLATED_DB_KIND=oracle (#182, unverified until the owner accepts the Oracle terms): "Isolated-Oracle", user sqlghost, service
# ISOLATED_PG_DB (FREEPDB1), password read from /in/dbpass (ISOLATED_DB_PASSWORD_FILE on the host), jar at /in/driver.jar.
# ISOLATED_DB_KIND=mysql: the same for MySQL ("Isolated-MySQL", user root). ISOLATED_DB_KIND=sqlite: "Isolated-SQLite"
# on the file ISOLATED_PG_DB inside the instance. Both load the JDBC jar mounted at /in/driver.jar (through
# ISOLATED_DOCKER_ARGS; StarRocks too, if mounted): DBeaver may not load a driver from the pre-seeded Maven cache offline.
python3 -I - "$WS/General" "$PG_HOST" "${ISOLATED_PG_PORT:-5432}" "${ISOLATED_PG_DB:-sqlghost_acceptance}" "${ISOLATED_DB_KIND:-postgresql}" <<'PY'
import json, os, sys
project, host, port, database, kind = sys.argv[1:6]
connections = {"sqlghost-isolated-postgres": {
    "provider": "postgresql", "driver": "postgres-jdbc", "name": "Isolated PostgreSQL", "save-password": True,
    "configuration": {"host": host, "port": port, "database": database,
                      "url": f"jdbc:postgresql://{host}:{port}/{database}", "configurationType": "MANUAL",
                      "type": "dev", "auth-model": "native", "user": "sqlghost"}}}
# VA-01 (#8): one DBeaver virtual foreign key, archive.orders.customer_id -> archive.customer, persisted exactly as
# DBeaver's DBVModelSerializerModern writes it ("virtual-models", ":" entity keys, refEntityId = DBUtils.getObjectFullId).
connections["sqlghost-isolated-postgres"]["virtual-model-id"] = "sqlghost-isolated-postgres"
models = {"sqlghost-isolated-postgres": {database: {"archive": {":orders": {"foreign-keys": [{
    "entity": f"sqlghost-isolated-postgres/{database}/archive/customer", "constraint": "customer_pkey",
    "attributes": {"customer_id": "customer_id"}}]}}}}}
if kind == "starrocks":
    connections = {"sqlghost-isolated-postgres": {
        "provider": "starrocks", "driver": "starrocks", "name": "Isolated-StarRocks", "save-password": True,
        "configuration": {"host": host, "port": port, "database": database,
                          "url": f"jdbc:starrocks://{host}:{port}/{database}?useSSL=false", "configurationType": "MANUAL",
                          "type": "dev", "auth-model": "native", "user": "root"}}}
    models = {}
elif kind == "oracle":
    password = open("/in/dbpass").read().strip() if os.path.exists("/in/dbpass") else ""
    connections = {"sqlghost-isolated-postgres": {
        "provider": "oracle", "driver": "oracle_thin", "name": "Isolated-Oracle", "save-password": True,
        "configuration": {"host": host, "port": port, "database": database, "configurationType": "MANUAL",
                          "url": f"jdbc:oracle:thin:@//{host}:{port}/{database}", "type": "dev", "auth-model": "native",
                          "user": "sqlghost", "password": password}}}
    models = {}
elif kind in ("mysql", "sqlite"):
    server = kind == "mysql"
    url = f"jdbc:mysql://{host}:{port}/{database}?useSSL=false&allowPublicKeyRetrieval=true" if server else f"jdbc:sqlite:{database}"
    configuration = {"database": database, "url": url, "configurationType": "MANUAL", "type": "dev"}
    if server: configuration |= {"host": host, "port": port, "auth-model": "native", "user": "root"}
    connections = {"sqlghost-isolated-postgres": {
        "provider": kind, "driver": "mysql8" if server else "sqlite_jdbc", "name": "Isolated-MySQL" if server else "Isolated-SQLite",
        "save-password": True, "configuration": configuration}}
    models = {}
import os
if kind != "postgresql" and os.path.exists("/in/driver.jar"):
    driver, path = {"mysql": ("mysql8", "com.mysql:mysql-connector-j:RELEASE[8.2.0]"), "sqlite": ("sqlite_jdbc", "org.xerial:sqlite-jdbc:RELEASE"),
                    "oracle": ("oracle_thin", "com.oracle.database.jdbc:ojdbc11:RELEASE[23.26.4.0.0]"),
                    "starrocks": ("starrocks", "com.starrocks:starrocks-connector-j:RELEASE[1.1.2]")}[kind]
    config = os.path.join(os.path.dirname(project), ".metadata", ".config")
    os.makedirs(config, exist_ok=True)
    open(f"{config}/drivers.xml", "w").write(
        f'<?xml version="1.0" encoding="UTF-8"?>\n<drivers><provider id="{kind}"><driver id="{driver}">'
        f'<library type="jar" path="maven:/{path}" custom="false" disabled="true"/>'
        '<library type="jar" path="/in/driver.jar" custom="true"/></driver></provider></drivers>\n')
json.dump({"folders": {}, "connections": connections, "virtual-models": models},
          open(f"{project}/.dbeaver/data-sources.json", "w"), indent=1)
for name in ("acceptance.sql", "second.sql"):
    open(f"{project}/Scripts/{name}", "w").write("")
json.dump({"resources": {f"Scripts/{name}": {"default-datasource": "sqlghost-isolated-postgres"}
                         for name in ("acceptance.sql", "second.sql")}},
          open(f"{project}/.dbeaver/project-metadata.json", "w"), indent=1)
PY

export DISPLAY=:99 NO_AT_BRIDGE=1
Xvfb :99 -screen 0 1600x1000x24 -nolisten tcp >"$OUT/xvfb.log" 2>&1 &
xvfb=$!
for _ in $(seq 50); do xdpyinfo >/dev/null 2>&1 && break; sleep 0.1; done 2>/dev/null || sleep 2
openbox >"$OUT/openbox.log" 2>&1 &
start_dbeaver
# The container lives as long as its display; DBeaver can be restarted inside it (--reinstall).
wait "$xvfb"
