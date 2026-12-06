#!/usr/bin/env bash
# STANDARD (build, JUnit, golden, Python unit tests and the editor tier under Xvfb) for one git ref, inside the isolated
# Linux image: no network, nothing on the host desktop (AGENTS.md "Autonomous isolated testing"). Use it instead of
# ./test.sh standard on a developer's Mac, whose editor tier would take keyboard focus (#109).
#   qa/isolated/standard.sh [ref]          default HEAD; log: build/isolated-standard/<sha>.log
# Inputs as for isolated.sh: DBEAVER_TGZ, QA_LINUX_JDK, SQLITE_JAR, PG_JAR; build/dependencies must exist (./build.sh once).
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
IMAGE=sqlghost-isolated:1 LABEL=dev.sqlghost.test=1
DBEAVER_TGZ=${DBEAVER_TGZ:-$REPO/build/qa-tools/dbeaver-ce-26.2.4-linux-aarch64.tar.gz}
JDK=${QA_LINUX_JDK:-$REPO/build/qa-linux-jdk21}
SQLITE_JAR=${SQLITE_JAR:-$HOME/.cache/sqlghost/sqlite-jdbc-3.49.1.0.jar}
ref=${1:-HEAD}; sha=$(git -C "$REPO" rev-parse --verify "$ref^{commit}")
[[ -d "$REPO/build/qa-dependencies" ]] || echo "warning: build/qa-dependencies missing; JUnit needs network" >&2
[[ -f "$DBEAVER_TGZ" && -d "$JDK" && -f "$SQLITE_JAR" && -d "$REPO/build/dependencies" ]] || { echo "missing DBeaver tarball, JDK, SQLite jar or build/dependencies" >&2; exit 2; }
work=$REPO/build/isolated-standard/$sha; log=$REPO/build/isolated-standard/$sha.log
rm -rf "$work"; mkdir -p "$work/build"
git -C "$REPO" archive "$sha" | tar -x -C "$work"
cp -R "$REPO/build/dependencies" "$work/build/dependencies"
# JUnit libraries come from the host cache: the container has no network (qa/junit.sh would curl them).
[[ -d "$REPO/build/qa-dependencies" ]] && cp -R "$REPO/build/qa-dependencies" "$work/build/qa-dependencies"
# The slim image has sha256sum but not shasum (build.sh checks dependencies with shasum -a 256 -c).
mkdir -p "$work/.shim"; printf '#!/bin/sh\nshift 2\nexec sha256sum "$@"\n' >"$work/.shim/shasum"; chmod +x "$work/.shim/shasum"
set +e
docker run --rm --init --label "$LABEL" --network none --shm-size=1g ${DOCKER_CPUS:+--cpus "$DOCKER_CPUS"} \
  -v "$work:/work" -v "$JDK:/jdk:ro" -v "$DBEAVER_TGZ:/in/dbeaver.tar.gz:ro" -v "$SQLITE_JAR:/in/sqlite.jar:ro" "$IMAGE" bash -c '
    set -e
    mkdir -p /tmp/db && tar -xzf /in/dbeaver.tar.gz -C /tmp/db
    export JAVA_HOME=/jdk PATH=/jdk/bin:$PATH DBEAVER_PLUGIN_DIR=$(dirname "$(find /tmp/db -maxdepth 4 -type d -name plugins | head -1)")/plugins
    export SQLITE_JAR=/in/sqlite.jar QA_PYTHON=python3
    export PATH=/work/.shim:$PATH QA_REQUIRE_GIT=1
    cd /work && ./build.sh && xvfb-run -a -s "-screen 0 1600x1000x24" bash ${QA_TRACE:+-x} ./test.sh ${STD_MODE:-standard}' >"$log" 2>&1
rc=$?
set -e
echo "STANDARD $sha: exit $rc; log $log"
grep -E "tests (successful|failed)|incorrect offers|Mandatory recall|EDITOR|DISCOVERY|BLOCKED" "$log" | tail -12
exit $rc
