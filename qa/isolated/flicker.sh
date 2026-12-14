#!/usr/bin/env bash
# #172: installed flicker/recomputation checks (tests/ui/FlickerProbe.java) for any SQL Ghost P2 ZIP.
#   qa/isolated/flicker.sh <zip> [name=172] [flicker|keys|late|latency ...]
# Needs a running synthetic StarRocks container (FLICKER_SR, default sqlghost-iso-starrocks, with
# qa/acceptance/workload-starrocks.sql loaded; only read) and the inputs of qa/isolated/isolated.sh (DBEAVER_TGZ,
# QA_LINUX_JDK, ISOLATED_MAVEN, SQLITE_JAR). Creates and removes sqlghost-iso-<name> and sqlghost-iso-<name>proxy.
# Exit status 1 when any check is RED.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
zip=$1 name=${2:-172}; shift; [[ $# -gt 0 ]] && shift
out=${ISOLATED_OUT:-$REPO/build/isolated}/$name proxy=sqlghost-iso-${name}proxy
shared=$out-proxy
cleanup() { docker rm -f "$proxy" "sqlghost-iso-$name" >/dev/null 2>&1 || true; }
[[ -n "${FLICKER_KEEP:-}" ]] || trap cleanup EXIT
cleanup
rm -rf "$shared"; mkdir -p "$shared"; echo '{}' >"$shared/proxy.json"
docker network inspect sqlghost-iso >/dev/null 2>&1 || docker network create --internal --label dev.sqlghost.test=1 sqlghost-iso >/dev/null
# Offline, DBeaver does not reliably load the driver from the seeded Maven cache ("Class not found"): name the jar.
driver=${STARROCKS_JAR:-${ISOLATED_MAVEN:-$REPO/build/isolated-maven}/maven-central/com.starrocks/starrocks-connector-j-1.1.2.jar}
[[ -f "$driver" ]] || { echo "ERROR: no StarRocks driver: $driver" >&2; exit 2; }
# The proxy is up before DBeaver, which connects as soon as it opens the script.
docker run -d --name "$proxy" --label dev.sqlghost.test=1 --network sqlghost-iso -v "$REPO/qa/slowdb:/q:ro" -v "$shared:/proxy" \
  sqlghost-isolated:1 python3 -I /q/metaproxy.py /proxy/proxy.json /proxy/proxy.jsonl "flicker=mysql:9030:${FLICKER_SR:-sqlghost-iso-starrocks}:9030" >/dev/null
ISOLATED_DB_KIND=starrocks ISOLATED_PG_HOST=$proxy ISOLATED_PG_PORT=9030 ISOLATED_PG_DB=sqlghost_test \
  ISOLATED_DOCKER_ARGS="-v $shared:/proxy -v $driver:/in/driver.jar:ro" bash "$REPO/qa/isolated/isolated.sh" up "$name" "$zip" </dev/null
status=0
# The acceptance probe's bind connects the editor; FlickerProbe then finds it bound.
bash "$REPO/qa/isolated/isolated.sh" probe "$name" -Dsqlghost.connection=Isolated-StarRocks -Dsqlghost.bindSeconds=90 \
  /probes/IsolatedAcceptanceProbe.java 5005 bind
bash "$REPO/qa/isolated/isolated.sh" probe "$name" ${FLICKER_JAVA_OPTS:-} /probes/FlickerProbe.java 5005 "$@" || status=$?
echo "outputs: $out"
exit $status
