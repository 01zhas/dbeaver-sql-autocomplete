#!/usr/bin/env bash
# #27 installed three-way latency in isolated containers: stock DBeaver (native SQL Assist, Ctrl+Space), the stable ZIP
# and the candidate ZIP (SQL Ghost Text explicit list, Ctrl+Alt+G). Same image, DBeaver, JDK, CPU limit, fixture and
# typing trace for every arm; fresh instances; repetition 0 is the first use after start, the rest are warm; the arm
# order rotates every repetition. Rows: build/isolated/latency.jsonl; summary: build/isolated/latency-summary.jsonl.
# PROTOTYPE=1 adds #87's fourth arm: the candidate ZIP with the persistent metadata index opted in (and one saved name).
#   qa/isolated/latency.sh <stable.zip> <candidate.zip> [repetitions=20]
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
STABLE=$1 CANDIDATE=$2 REPS=${3:-20}
export DOCKER_CPUS=${DOCKER_CPUS:-2}
ISO=$REPO/qa/isolated/isolated.sh OUT=${ISOLATED_OUT:-$REPO/build/isolated}
"$ISO" pg >/dev/null
arms=(native stable candidate)
"$ISO" up native none & "$ISO" up stable "$STABLE" & "$ISO" up candidate "$CANDIDATE" &
if [[ "${PROTOTYPE:-0}" == 1 ]]; then arms+=(prototype); "$ISO" up prototype "$CANDIDATE" & fi
wait
if [[ "${PROTOTYPE:-0}" == 1 ]]; then
  "$ISO" probe prototype /probes/IsolatedAcceptanceProbe.java 5005 optin | grep -E '^(PASS|FAIL|RESULT)'
fi
for arm in "${arms[@]}"; do rm -f "$OUT/$arm/latency.jsonl"; done
n=${#arms[@]}
for ((r = 0; r <= REPS; r++)); do
  for ((i = 0; i < n; i++)); do
    arm=${arms[$(((r + i) % n))]}
    "$ISO" probe "$arm" /probes/IsolatedAcceptanceProbe.java 5005 latency "$arm" "$r" 2>&1 | grep -E '^(native|stable|candidate|prototype) '
  done
done
for arm in "${arms[@]}"; do cat "$OUT/$arm/latency.jsonl"; done >"$OUT/latency.jsonl"
"${QA_PYTHON:-python3}" -I "$REPO/qa/installed-completion-report.py" <"$OUT/latency.jsonl" >"$OUT/latency-summary.jsonl"
echo "rows: $(wc -l <"$OUT/latency.jsonl"), summary: $OUT/latency-summary.jsonl"
