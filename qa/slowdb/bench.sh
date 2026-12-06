#!/usr/bin/env bash
# Four-arm installed benchmark on the slow-database environment (#27, #85, #87): native DBeaver, stable 3.1.1, the
# candidate without the persistent index and the candidate with it, each in its own fresh isolated instance (2 CPUs),
# each connected through its own Toxiproxy/metaproxy port pair, so metadata requests and bytes are attributed exactly.
#
#   qa/slowdb/bench.sh <stable.zip> <candidate.zip> <db> <scale-schema|-> "<profiles>" [warm-repetitions=5]
#
# For every profile: all instances restart (empty in-memory caches; the prototype keeps its persistent index, i.e. a
# restart with a populated index), connect under "local", then the profile is applied and repetition 0 (cold) and the
# warm repetitions run with rotated arm order, accepting the expected row each time (selection to insertion).
# heavy and critical add the concurrent workload; heavy, critical and unavailable also run the responsiveness probe.
<<<<<<< HEAD
# Output under build/slowdb/bench/<db>/: latency.jsonl, responsive.jsonl, resources.jsonl, phases.tsv and the
# metaproxy request log; qa/slowdb/report.py summarizes them.
=======
# Output under $BENCH_OUT (default build/slowdb/bench/<db>/): latency.jsonl, responsive.jsonl, resources.jsonl, phases.tsv and the
# metaproxy request log; qa/slowdb/report.py summarizes them. A profile may be listed several times ("slow slow slow"):
# every pass restarts the instances and its rows carry phase p<pass>, so repeated passes pool without colliding.
>>>>>>> work
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
STABLE=$1 CANDIDATE=$2 DB=$3 SCALE=$4 PROFILES=$5 REPS=${6:-5}
ISO=$REPO/qa/isolated/isolated.sh SLOW=$REPO/qa/slowdb/slowdb.sh
<<<<<<< HEAD
OUT=$REPO/build/slowdb/bench/$DB
=======
OUT=${BENCH_OUT:-$REPO/build/slowdb/bench/$DB}
>>>>>>> work
mkdir -p "$OUT"
# BENCH_DB_KIND=starrocks: the arms connect to StarRocks (ports 1940N, generated-catalog cases only).
KIND=${BENCH_DB_KIND:-postgresql}
export DOCKER_CPUS=${DOCKER_CPUS:-2} ISOLATED_PG_HOST=sqlghost-slow-toxi ISOLATED_PG_DB=$DB ISOLATED_DB_KIND=$KIND
arms=(native stable candidate prototype)
base=1540; [[ "$KIND" == starrocks ]] && base=1940
declare -A port=([native]=${base}1 [stable]=${base}2 [candidate]=${base}3 [prototype]=${base}4)
declare -A zip=([native]=none [stable]=$STABLE [candidate]=$CANDIDATE [prototype]=$CANDIDATE)
probe() { local arm=$1; shift; "$ISO" probe "$arm" "$@"; }
props() {
<<<<<<< HEAD
  local profile=$1 timeout=8000
  case "$profile" in heavy) timeout=20000 ;; critical|unavailable) timeout=30000 ;; slow) timeout=12000 ;; esac
  echo "-Dsqlghost.profile=$profile -Dsqlghost.attemptTimeoutMs=$timeout -Dsqlghost.insert=true -Dsqlghost.catalog=$DB"
=======
  local profile=$1 timeout=8000 phase=${2:-steady}
  case "$profile" in heavy) timeout=20000 ;; critical|unavailable) timeout=30000 ;; slow) timeout=12000 ;; esac
  echo "-Dsqlghost.profile=$profile -Dsqlghost.attemptTimeoutMs=$timeout -Dsqlghost.insert=true -Dsqlghost.catalog=$DB -Dsqlghost.phase=$phase"
>>>>>>> work
  [[ "$SCALE" != - ]] && echo "-Dsqlghost.scaleSchema=$SCALE"
  [[ "$KIND" == starrocks ]] && echo "-Dsqlghost.connection=Isolated-StarRocks -Dsqlghost.cases=generated -Dsqlghost.bindSeconds=90"
  return 0
}
resources() { # arm profile
  docker exec "sqlghost-iso-$1" bash -c '
    pid=$(pgrep -f -- -Dosgi.requiredJavaVersion | head -1)
    read -r rss cpu < <(ps -o rss=,times= -p "$pid")
    heap=$(/jdk/bin/jcmd "$pid" GC.heap_info 2>/dev/null | sed -n "s/.*total \([0-9]*\)K, used \([0-9]*\)K.*/\2/p" | head -1)
    index=$(du -sk /home/qa/.local/share/DBeaverData/workspace6/.metadata/.plugins/dev.sqlghost.dbeaver/metadata-index 2>/dev/null | cut -f1)
    printf "{\"rss_kb\":%s,\"cpu_s\":%s,\"heap_used_kb\":%s,\"index_kb\":%s\n" "${rss:-0}" "${cpu:-0}" "${heap:-0}" "${index:-0}"' \
    | sed "s/\$/,\"arm\":\"$1\",\"profile\":\"$2\",\"catalog\":\"$DB\",\"ts\":$(date +%s)}/" >>"$OUT/resources.jsonl"
}

"$SLOW" up >/dev/null
"$SLOW" profile local >/dev/null
for arm in "${arms[@]}"; do
  ISOLATED_PG_PORT=${port[$arm]} "$ISO" up "$arm" "${zip[$arm]}" >/dev/null &
done
wait
for arm in "${arms[@]}"; do rm -f "$REPO/build/isolated/$arm/latency.jsonl" "$REPO/build/isolated/$arm/responsive.jsonl"; done
# shellcheck disable=SC2046
[[ "$KIND" == postgresql ]] && { probe prototype /probes/IsolatedAcceptanceProbe.java 5005 optin | grep -E '^(PASS|FAIL)' || true; }

<<<<<<< HEAD
for profile in $PROFILES; do
=======
pass=0
for profile in $PROFILES; do
  pass=$((pass + 1))
>>>>>>> work
  "$SLOW" profile local >/dev/null
  for arm in "${arms[@]}"; do "$ISO" restart "$arm" >/dev/null & done
  wait
  # shellcheck disable=SC2046
  for arm in "${arms[@]}"; do probe "$arm" $(props local) /probes/IsolatedAcceptanceProbe.java 5005 bind | grep -E '^(FAIL)' || true; done
  [[ "$profile" == heavy || "$profile" == critical ]] && "$SLOW" workload start >/dev/null
  "$SLOW" profile "$profile"
<<<<<<< HEAD
  printf '%s\tstart\t%s\n' "$profile" "$(date +%s.%N | cut -c1-14)" >>"$OUT/phases.tsv"
=======
  printf '%s\tstart\t%s\n' "$profile/p$pass" "$(date +%s.%N | cut -c1-14)" >>"$OUT/phases.tsv"
>>>>>>> work
  reps=$REPS
  [[ "$profile" == unavailable ]] && reps=0
  for ((r = 0; r <= reps; r++)); do
    for ((i = 0; i < 4; i++)); do
      arm=${arms[$(((r + i) % 4))]}
      # shellcheck disable=SC2046
<<<<<<< HEAD
      probe "$arm" $(props "$profile") /probes/IsolatedAcceptanceProbe.java 5005 latency "$arm" "$r" 2>&1 \
=======
      probe "$arm" $(props "$profile" "p$pass") /probes/IsolatedAcceptanceProbe.java 5005 latency "$arm" "$r" 2>&1 \
>>>>>>> work
        | grep -E '^(native|stable|candidate|prototype) ' || true
    done
  done
  if [[ "$profile" == heavy || "$profile" == critical || "$profile" == unavailable ]]; then
    for arm in "${arms[@]}"; do
      # shellcheck disable=SC2046
<<<<<<< HEAD
      probe "$arm" $(props "$profile") /probes/IsolatedAcceptanceProbe.java 5005 responsive "$arm" 2>&1 | grep -E '^(PASS|FAIL)' || true
    done
  fi
  printf '%s\tend\t%s\n' "$profile" "$(date +%s.%N | cut -c1-14)" >>"$OUT/phases.tsv"
=======
      probe "$arm" $(props "$profile" "p$pass") /probes/IsolatedAcceptanceProbe.java 5005 responsive "$arm" 2>&1 | grep -E '^(PASS|FAIL)' || true
    done
  fi
  printf '%s\tend\t%s\n' "$profile/p$pass" "$(date +%s.%N | cut -c1-14)" >>"$OUT/phases.tsv"
>>>>>>> work
  for arm in "${arms[@]}"; do resources "$arm" "$profile"; done
  "$SLOW" workload stop >/dev/null
done
"$SLOW" profile local >/dev/null
for arm in "${arms[@]}"; do
<<<<<<< HEAD
  cat "$REPO/build/isolated/$arm/latency.jsonl" 2>/dev/null
done >>"$OUT/latency.jsonl"
for arm in "${arms[@]}"; do cat "$REPO/build/isolated/$arm/responsive.jsonl" 2>/dev/null; done >>"$OUT/responsive.jsonl"
=======
  cat "$REPO/build/isolated/$arm/latency.jsonl" 2>/dev/null || true
done >>"$OUT/latency.jsonl"
for arm in "${arms[@]}"; do cat "$REPO/build/isolated/$arm/responsive.jsonl" 2>/dev/null || true; done >>"$OUT/responsive.jsonl"
>>>>>>> work
cp "$REPO/build/slowdb/metaproxy.jsonl" "$OUT/metaproxy.jsonl"
echo "bench $DB done: $(wc -l <"$OUT/latency.jsonl") latency rows"
