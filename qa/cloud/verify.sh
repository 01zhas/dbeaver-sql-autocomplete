#!/usr/bin/env bash
# Runs, on the current machine, every gate qa/cloud/setup.sh reported as available, and prints one verdict per gate:
# PASS, FAIL, BLOCKED (exit 3 of STANDARD: only the known focus-dependent check could not run) or UNAVAILABLE.
#
#   . build/cloud-env.sh && bash qa/cloud/verify.sh [--isolated] [--slowdb]
#
# FAST, STANDARD (Xvfb) and packaging always; --isolated also installs the freshly packaged ZIP into a disposable
# DBeaver container and runs VA-01..05; --slowdb also starts the slow-database environment and checks its profiles.
# Logs: build/cloud-verify/<gate>.log. Exit status: 0 when no gate failed.
set -uo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
cd "$REPO"
LOG=build/cloud-verify; mkdir -p "$LOG"
failed=0
verdict() { printf '%-26s %s\n' "$1" "$2"; [[ "$2" == FAIL* ]] && failed=1; return 0; }
gate() { # name command...
  local name=$1; shift
  if "$@" >"$LOG/$name.log" 2>&1; then verdict "$name" PASS; else
    local rc=$?; [[ "$name" == standard && $rc -eq 3 ]] && verdict "$name" "BLOCKED (exit 3, see log)" || verdict "$name" "FAIL (exit $rc, $LOG/$name.log)"
  fi
}

gate build ./build.sh
gate fast env QA_JAR=build/sql-ghost-text-experimental.jar ./test.sh fast ContextTest RankingTest CompletionCacheTest
if command -v Xvfb >/dev/null && command -v xvfb-run >/dev/null; then
  gate standard xvfb-run -a -s "-screen 0 1600x1000x24" ./test.sh standard
else
  verdict standard "UNAVAILABLE (no Xvfb)"
fi
gate unit-python python3 -m unittest discover -s tests/unit -q
gate package python3 packaging/package.py
zip=$(ls -t build/sql-ghost-text-*-p2.zip 2>/dev/null | head -1)

docker_ok() { command -v docker >/dev/null && docker info >/dev/null 2>&1; }
if [[ " $* " == *" --isolated "* ]]; then
  if docker_ok; then
    gate isolated-image qa/isolated/isolated.sh image
    gate isolated-up qa/isolated/isolated.sh up cloudcheck "$zip"
    gate isolated-va qa/isolated/isolated.sh probe cloudcheck /probes/IsolatedAcceptanceProbe.java 5005
    qa/isolated/isolated.sh down cloudcheck >/dev/null 2>&1 || true
  else verdict isolated "UNAVAILABLE (no Docker daemon)"; fi
fi
if [[ " $* " == *" --slowdb "* ]]; then
  if docker_ok; then
    gate slowdb-up qa/slowdb/slowdb.sh up
    for profile in local slow critical unavailable; do gate "slowdb-$profile" qa/slowdb/slowdb.sh profile "$profile"; done
    qa/slowdb/slowdb.sh profile local >/dev/null 2>&1 || true
  else verdict slowdb "UNAVAILABLE (no Docker daemon)"; fi
fi
exit $failed
