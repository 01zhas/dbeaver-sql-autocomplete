#!/usr/bin/env bash
# Connection loss (#27, #87): every arm's open connections are closed once by the proxy (a network blip, a server
# restart or a failover); then the explicit list must recover without the user doing anything. Rows: latency.jsonl of
# each arm with phase after-drop-cold (first lookups after a restart, all needing the server) and after-30s.
#   qa/slowdb/drop-check.sh   (instances from qa/slowdb/bench.sh must be up)
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
ISO=$REPO/qa/isolated/isolated.sh SLOW=$REPO/qa/slowdb/slowdb.sh
arms=(native stable candidate prototype)
run() { for arm in "${arms[@]}"; do
  "$ISO" probe "$arm" -Dsqlghost.phase="$1" -Dsqlghost.catalog=drop_check /probes/IsolatedAcceptanceProbe.java 5005 latency "$arm" "$2" 2>&1 \
    | grep -E '^(native|stable|candidate|prototype) ' || true; done; }
"$SLOW" profile local >/dev/null
for arm in "${arms[@]}"; do "$ISO" restart "$arm" >/dev/null & done; wait
for arm in "${arms[@]}"; do "$ISO" probe "$arm" /probes/IsolatedAcceptanceProbe.java 5005 bind | grep FAIL || true; done
# Cold in-memory caches: every lookup of the first run after the drop needs the server.
"$SLOW" drop
run after-drop-cold 0
sleep 30
run after-30s 1
