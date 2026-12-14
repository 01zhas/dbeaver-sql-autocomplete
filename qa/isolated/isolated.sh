#!/usr/bin/env bash
# Host-side orchestration of disposable, isolated DBeaver test instances in Docker (AGENTS.md "Autonomous isolated
# testing"). Everything it creates carries the label dev.sqlghost.test=1 and the prefix sqlghost-iso-; it never touches
# other Docker resources, the host's DBeaver or any real database.
#   isolated.sh image                     build the sqlghost-isolated:1 image
#   isolated.sh pg                        start the synthetic PostgreSQL container and load the acceptance fixture
#   isolated.sh oracle                    start the synthetic Oracle Database Free container (#182; needs ORACLE_FREE_TERMS_ACCEPTED=1
#                                         set by the owner, see qa/research/oracle-test-environment.md) and load the fixture
#   isolated.sh up <name> <zip|none> [from-zip]  start DBeaver instance sqlghost-iso-<name> (fresh) with the ZIP
#                                         installed; with from-zip, that is installed first and upgraded in place
#   isolated.sh up <name> portable:<archive.tar.gz>  start the portable archive (#91) as it is, plug-in preinstalled
#   isolated.sh reinstall <name> <zip>    roll the running instance's plug-in back/forward to <zip> and restart DBeaver
#   isolated.sh restart <name>            stop and start DBeaver in the instance (same install and workspace)
#   isolated.sh probe <name> <args...>    run tests/ui/*Probe.java inside the instance (JDI on loopback, X11 in Xvfb)
#   isolated.sh shot <name> <file.png>    screenshot of the instance's virtual display
#   isolated.sh down <name>|all           remove instance(s) (and, for all, the PostgreSQL container and network)
# The network is --internal: instances reach the PostgreSQL container but not the internet (offline, #76).
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
IMAGE=sqlghost-isolated:1 NET=sqlghost-iso PG=sqlghost-iso-pg LABEL=dev.sqlghost.test=1
DBEAVER_TGZ=${DBEAVER_TGZ:-$REPO/build/qa-tools/dbeaver-ce-26.2.4-linux-aarch64.tar.gz}
JDK=${QA_LINUX_JDK:-$REPO/build/qa-linux-jdk21}
PG_JAR=${PG_JAR:-$HOME/.cache/sqlghost/postgresql-42.7.14.jar}
SQLITE_JAR=${SQLITE_JAR:-$HOME/.cache/sqlghost/sqlite-jdbc-3.49.1.0.jar}
MAVEN_CACHE=${ISOLATED_MAVEN:-$REPO/build/isolated-maven}
OUT_ROOT=${ISOLATED_OUT:-$REPO/build/isolated}
abspath() { echo "$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"; }
die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }

network() { docker network inspect "$NET" >/dev/null 2>&1 || docker network create --internal --label "$LABEL" "$NET" >/dev/null; }

pg() {
  network
  if ! docker inspect "$PG" >/dev/null 2>&1; then
    docker run -d --name "$PG" --label "$LABEL" --network "$NET" -e POSTGRES_USER=sqlghost \
      -e POSTGRES_DB=sqlghost_acceptance -e POSTGRES_HOST_AUTH_METHOD=trust ${PG_PORT:+-p 127.0.0.1:$PG_PORT:5432} \
      postgres:16-alpine -c max_connections=200 >/dev/null
  fi
  for _ in $(seq 60); do docker exec "$PG" pg_isready -U sqlghost -d sqlghost_acceptance >/dev/null 2>&1 && break; sleep 1; done
  docker exec -i "$PG" psql -q -X -U sqlghost -d sqlghost_acceptance <"$REPO/qa/acceptance/postgres-fixture.sql" >/dev/null
  echo "$PG ready (fixture loaded)"
}

# Oracle Database Free (#182). Pinned by the digest of the multi-arch index (linux/arm64 resolves natively). The owner has
# to accept the Oracle Free Use Terms and Conditions once; this script refuses to pull without ORACLE_FREE_TERMS_ACCEPTED=1
# and never sets it. The throwaway password is generated per run into build/isolated/oracle/pwd (mode 600), never printed.
ORA=sqlghost-iso-oracle
ORA_IMAGE=${ORACLE_IMAGE:-container-registry.oracle.com/database/free@sha256:f5a1791bf5628fd1a97e07584ff5ac5537da5021c23e70f5083f48c8fcd6476e}
oracle() {
  [[ "${ORACLE_FREE_TERMS_ACCEPTED:-}" == 1 ]] || die "Oracle Free Use Terms not accepted by the owner (see qa/research/oracle-test-environment.md)"
  network
  local dir=$OUT_ROOT/oracle; mkdir -p "$dir"; chmod 700 "$dir"
  if ! docker inspect "$ORA" >/dev/null 2>&1; then
    (umask 077; LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c 24 | sed 's/^/Zq1_/' >"$dir/pwd")
    (umask 077; printf 'ORACLE_PWD=%s\n' "$(cat "$dir/pwd")" >"$dir/env")
    docker run -d --name "$ORA" --label "$LABEL" --network "$NET" --env-file "$dir/env" --memory 3g \
      ${ORACLE_PORT:+-p 127.0.0.1:$ORACLE_PORT:1521} "$ORA_IMAGE" >/dev/null
  fi
  for _ in $(seq 240); do docker logs "$ORA" 2>&1 | grep -q 'DATABASE IS READY TO USE!' && break; sleep 2; done
  docker logs "$ORA" 2>&1 | grep -q 'DATABASE IS READY TO USE!' || die "$ORA not ready"
  { printf 'DEFINE 1 = "%s"\n' "$(cat "$dir/pwd")"; cat "$REPO/qa/acceptance/oracle-fixture.sql"; } \
    | docker exec -i "$ORA" sqlplus -s / as sysdba >"$dir/fixture.log" 2>&1 || { sed 's/"[^"]*"/"***"/' "$dir/fixture.log" | tail -20; die "fixture failed"; }
  rm -f "$dir/fixture.log"
  echo "$ORA ready (fixture loaded; password in $dir/pwd)"
}

up() {
  local name=$1 zip=$2 from=${3:-} container=sqlghost-iso-$1
  [[ -f "$DBEAVER_TGZ" && -d "$JDK" && -f "$PG_JAR" && -f "$SQLITE_JAR" ]] || die "missing DBeaver tarball, JDK or JDBC drivers"
  docker rm -f "$container" >/dev/null 2>&1 || true
  local out=$OUT_ROOT/$name; rm -rf "$out"; mkdir -p "$out"
  local mounts=(-v "$DBEAVER_TGZ:/in/dbeaver.tar.gz:ro" -v "$JDK:/jdk:ro" -v "$PG_JAR:/in/postgresql.jar:ro"
    -v "$SQLITE_JAR:/in/sqlite.jar:ro" -v "$REPO/qa/isolated:/iso:ro" -v "$REPO/tests/ui:/probes:ro"
    -v "$out:/out")
  [[ -d "$MAVEN_CACHE" ]] && mounts+=(-v "$MAVEN_CACHE:/in/maven:ro")
  [[ -n "$from" ]] && mounts+=(-v "$(abspath "$from"):/in/from.zip:ro")
  [[ -n "${ISOLATED_DB_PASSWORD_FILE:-}" ]] && mounts+=(-v "$(abspath "$ISOLATED_DB_PASSWORD_FILE"):/in/dbpass:ro")
  local target=none
  if [[ "$zip" == portable:* ]]; then mounts+=(-v "$(abspath "${zip#portable:}"):/in/portable.tar.gz:ro")
  elif [[ "$zip" != none ]]; then mounts+=(-v "$(abspath "$zip"):/in/plugin.zip:ro"); target=/in/plugin.zip; fi
  network
  # ISOLATED_DOCKER_ARGS: extra docker run options, e.g. --add-host entries of the #91 Internet tarpit.
  # shellcheck disable=SC2086
  docker run -d --name "$container" --label "$LABEL" --network "$NET" --shm-size=512m ${DOCKER_CPUS:+--cpus "$DOCKER_CPUS"} \
    ${ISOLATED_DOCKER_ARGS:-} -e DBEAVER_XMX -e SQLGHOST_PROVIDER -e ISOLATED_UPDATE_CHECK -e ISOLATED_PG_PORT -e ISOLATED_PG_DB -e ISOLATED_DB_KIND "${mounts[@]}" "$IMAGE" bash /iso/inside.sh "$target" "${ISOLATED_PG_HOST:-$PG}" >/dev/null
  if [[ "$zip" == portable:* ]]; then identify "$name" "${zip#portable:}"; elif [[ "$zip" != none ]]; then identify "$name" "$zip"; fi
  ready "$name"
}

# Ready when the JDWP listener accepts and the workbench window exists.
# QA contract D: every installed log names what it tested. The harness commit is not necessarily the artifact's source.
identify() { # <name> <zip|archive>
  printf 'artifact sha256 %s %s; harness %s%s\n' "$(shasum -a 256 "$2" | cut -d' ' -f1)" "$(basename "$2")" \
    "$(git -C "$REPO" rev-parse HEAD 2>/dev/null || echo unknown)" "$(git -C "$REPO" diff --quiet HEAD 2>/dev/null || echo ' (modified)')" \
    >"$OUT_ROOT/$1/build.txt"
}

ready() {
  local container=sqlghost-iso-$1 out=$OUT_ROOT/$1
  for _ in $(seq 180); do
    if docker exec -e DISPLAY=:99 "$container" bash -c 'xdotool search --name "DBeaver" >/dev/null 2>&1 && (echo >/dev/tcp/127.0.0.1/5005) 2>/dev/null'; then
      echo "$container up ($(grep -h 'installed\|stock' "$out/inside.log" | tail -1))"; return
    fi
    docker inspect -f '{{.State.Running}}' "$container" 2>/dev/null | grep -q true || { tail -20 "$out"/*.log; die "$container exited"; }
    sleep 1
  done
  die "$container did not become ready, see $out"
}

# Stops and starts DBeaver inside the running instance (restart persistence checks).
restart() {
  docker exec "sqlghost-iso-$1" bash /iso/inside.sh --restart
  sleep 5
  ready "$1"
}

reinstall() {
  local container=sqlghost-iso-$1
  docker cp "$2" "$container:/tmp/reinstall.zip"
  identify "$1" "$2"
  docker exec "$container" bash /iso/inside.sh --reinstall /tmp/reinstall.zip
  sleep 5
  ready "$1"
}

probe() {
  local name=$1; shift
  cat "$OUT_ROOT/$name/build.txt" 2>/dev/null || echo "artifact unknown"
  docker exec -e DISPLAY=:99 -e SQL_GHOST_SCREENSHOT_DIR=/out -w /tmp "sqlghost-iso-$name" \
    /jdk/bin/java --add-modules jdk.jdi "$@"
}

shot() { docker exec -e DISPLAY=:99 "sqlghost-iso-$1" scrot -o /out/shot.png && cp "$OUT_ROOT/$1/shot.png" "$2"; }

down() {
  if [[ "$1" == all ]]; then
    docker ps -aq --filter "label=$LABEL" --filter "name=sqlghost-iso-" | xargs -r docker rm -f >/dev/null
    docker network rm "$NET" >/dev/null 2>&1 || true
  else
    docker rm -f "sqlghost-iso-$1" >/dev/null
  fi
}

case "${1:-}" in
  image) docker build -q -t "$IMAGE" "$REPO/qa/isolated" ;;
  pg) pg ;;
  oracle) oracle ;;
  up) up "$2" "$3" "${4:-}" ;;
  reinstall) reinstall "$2" "$3" ;;
  restart) restart "$2" ;;
  probe) shift; probe "$@" ;;
  shot) shot "$2" "$3" ;;
  down) down "$2" ;;
  *) sed -n 2,14p "$0"; exit 2 ;;
esac
