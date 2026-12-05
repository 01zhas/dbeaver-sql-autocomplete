#!/usr/bin/env bash
# Slow enterprise database environment for isolated benchmarks (#27, #85, #87). Disposable containers on the isolated
# harness network (internal, no Internet), all labelled dev.sqlghost.test=1:
#
#   DBeaver instance ──► Toxiproxy (network RTT, jitter, outage) ──► metaproxy (metadata delay, failures, request log)
#                         sqlghost-slow-toxi                          sqlghost-slow-meta
#                     ──► PostgreSQL sqlghost-iso-pg  /  StarRocks sqlghost-slow-sr
#
# One port pair per benchmark arm, so request counts and bytes are attributed exactly:
#   arm        PostgreSQL via Toxiproxy   StarRocks via Toxiproxy
#   native     sqlghost-slow-toxi:15401   :19401
#   stable     :15402                     :19402
#   candidate  :15403                     :19403
#   prototype  :15404                     :19404
#   verify     :15409                     :19409   (delay verification only)
#
#   slowdb.sh up                         start Toxiproxy and metaproxy (PostgreSQL from qa/isolated/isolated.sh pg)
#   slowdb.sh starrocks                  also start StarRocks 3.3 (allin1) and its listeners
#   slowdb.sh profile <name>             local|remote|moderate|slow|heavy|critical|unavailable|flaky
#   slowdb.sh profile custom RTT JITTER DELAY [META_JITTER] [FAIL_RATE]   (ms, ms, ms, ms, 0..1)
#   slowdb.sh verify [label] [port]           measure the injected delays (network and metadata separately) -> JSON line
#   slowdb.sh catalog <db> S T V C [pg|starrocks]   synthetic catalog (catalog.py) plus, for pg, the acceptance fixture
#   slowdb.sh workload start|stop        concurrent load (pgbench; StarRocks scan loop when it runs)
#   slowdb.sh churn start|stop <db>      external DDL and GRANT/REVOKE every 2 s in schema churn
#   slowdb.sh drop                       close every proxied connection once (connection loss)
#   slowdb.sh down                       remove the slow-environment containers (PostgreSQL stays with the harness)
# UNAVAILABLE=hang (default: connections accepted, never answered) or refuse (connection refused) for "unavailable".
# Output: build/slowdb/{config.json,metaproxy.jsonl,verify.jsonl}.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
NET=sqlghost-iso PG=sqlghost-iso-pg SR=sqlghost-slow-sr META=sqlghost-slow-meta TOXI=sqlghost-slow-toxi
LABEL=dev.sqlghost.test=1 IMAGE=sqlghost-isolated:1 TOXIPROXY=ghcr.io/shopify/toxiproxy:2.12.0
STARROCKS=starrocks/allin1-ubuntu:3.3-latest
OUT=${SLOWDB_OUT:-$REPO/build/slowdb}
ARMS=(native:1 stable:2 candidate:3 prototype:4 verify:9)
mkdir -p "$OUT"
die() { printf 'slowdb: %s\n' "$*" >&2; exit 1; }
cli() { docker exec "$TOXI" /toxiproxy-cli "$@"; }
running() { [[ "$(docker inspect -f '{{.State.Running}}' "$1" 2>/dev/null)" == true ]]; }

# name rtt_ms jitter_ms meta_delay_ms meta_jitter_ms fail_rate
profile_row() {
  case "$1" in
    local) echo 0 0 0 0 0 ;;
    remote) echo 50 5 100 10 0 ;;
    moderate) echo 100 10 500 50 0 ;;
    slow) echo 150 15 1000 100 0 ;;
    heavy) echo 200 20 3000 300 0 ;;
    critical) echo 200 20 5000 500 0 ;;
    flaky) echo 50 5 100 10 0.2 ;;
    unavailable) echo 200 0 0 0 0 ;;
    *) die "unknown profile $1" ;;
  esac
}

meta_specs() {
  local specs=() arm
  for arm in "${ARMS[@]}"; do
    specs+=("${arm%%:*}=pg:540${arm##*:}:$PG:5432")
    running "$SR" && specs+=("${arm%%:*}-sr=mysql:940${arm##*:}:$SR:9030")
  done
  echo "${specs[@]}"
}

up() {
  "$REPO/qa/isolated/isolated.sh" pg >/dev/null
  [[ -f "$OUT/config.json" ]] || echo '{"meta_delay_ms": 0, "meta_jitter_ms": 0, "fail_rate": 0}' >"$OUT/config.json"
  docker rm -f "$META" >/dev/null 2>&1 || true
  # shellcheck disable=SC2046
  docker run -d --name "$META" --label "$LABEL" --network "$NET" -v "$REPO/qa/slowdb:/slowdb:ro" -v "$OUT:/out" \
    "$IMAGE" python3 -I /slowdb/metaproxy.py /out/config.json /out/metaproxy.jsonl $(meta_specs) >/dev/null
  if ! running "$TOXI"; then
    docker rm -f "$TOXI" >/dev/null 2>&1 || true
    docker run -d --name "$TOXI" --label "$LABEL" --network "$NET" "$TOXIPROXY" >/dev/null
    sleep 1
  fi
  local arm
  for arm in "${ARMS[@]}"; do
    cli delete "pg_${arm%%:*}" >/dev/null 2>&1 || true
    cli create -l "0.0.0.0:1540${arm##*:}" -u "$META:540${arm##*:}" "pg_${arm%%:*}" >/dev/null
    if running "$SR"; then
      cli delete "sr_${arm%%:*}" >/dev/null 2>&1 || true
      cli create -l "0.0.0.0:1940${arm##*:}" -u "$META:940${arm##*:}" "sr_${arm%%:*}" >/dev/null
    fi
  done
  echo "slow environment up: $(cli list | grep -c 'enabled') proxies"
}

starrocks() {
  if ! running "$SR"; then
    docker rm -f "$SR" >/dev/null 2>&1 || true
    docker run -d --name "$SR" --label "$LABEL" --network "$NET" "$STARROCKS" >/dev/null
  fi
  for _ in $(seq 180); do
    docker exec "$SR" mysql -h127.0.0.1 -P9030 -uroot -e 'SELECT 1' >/dev/null 2>&1 && break; sleep 2
  done
  docker exec "$SR" mysql -h127.0.0.1 -P9030 -uroot -e 'SELECT 1' >/dev/null || die "StarRocks did not start"
  up
  echo "StarRocks ready"
}

proxies() { cli list | awk '$1 ~ /^(pg|sr)_/ {print $1}'; }

profile() {
  local name=$1 row rtt jitter delay mjitter fail
  if [[ "$name" == custom ]]; then row="$2 $3 $4 ${5:-0} ${6:-0}"; else row=$(profile_row "$name"); fi
  read -r rtt jitter delay mjitter fail <<<"$row"
  printf '{"profile": "%s", "rtt_ms": %s, "jitter_ms": %s, "meta_delay_ms": %s, "meta_jitter_ms": %s, "fail_rate": %s}\n' \
    "$name" "$rtt" "$jitter" "$delay" "$mjitter" "$fail" >"$OUT/config.json.new"
  mv "$OUT/config.json.new" "$OUT/config.json"
  local proxy toxic
  for proxy in $(proxies); do
    for toxic in latency_upstream latency_downstream timeout_downstream timeout_upstream; do
      cli toxic remove -n "$toxic" "$proxy" >/dev/null 2>&1 || true
    done
    # Re-enable a proxy the "refuse" mode disabled (never toggle an enabled one: that drops its connections).
    cli list | awk -v p="$proxy" '$1 == p && $4 == "disabled" {found = 1} END {exit !found}' && cli toggle "$proxy" >/dev/null
    if ((rtt > 0)); then
      # The round trip is split evenly over both directions; jitter likewise.
      cli toxic add -n latency_upstream -t latency -u -a latency=$((rtt / 2)) -a jitter=$((jitter / 2)) "$proxy" >/dev/null
      cli toxic add -n latency_downstream -t latency -d -a latency=$((rtt / 2)) -a jitter=$((jitter / 2)) "$proxy" >/dev/null
    fi
    if [[ "$name" == unavailable ]]; then
      if [[ "${UNAVAILABLE:-hang}" == refuse ]]; then cli toggle "$proxy" >/dev/null
      else cli toxic add -n timeout_downstream -t timeout -d -a timeout=0 "$proxy" >/dev/null; fi
    fi
  done
  echo "profile $name: rtt ${rtt} ms ±${jitter}, metadata +${delay} ms ±${mjitter}, fail ${fail}${UNAVAILABLE:+, $UNAVAILABLE}"
}

# Network RTT: SELECT 1 through the proxy minus direct. Metadata delay: a catalog query through the proxy minus
# (direct catalog query + network RTT). Medians of 15 statements in one session, measured with psql \timing.
verify() {
  local label=${1:-$(sed -n 's/.*"profile": "\([^"]*\)".*/\1/p' "$OUT/config.json")}
  local script=$'\\timing on\n' i
  for i in $(seq 15); do script+=$'SELECT 1;\n'; done
  for i in $(seq 15); do script+=$'SELECT count(*) FROM pg_catalog.pg_class WHERE relnamespace = 2200;\n'; done
  local direct proxied
  direct=$(docker exec -i "$PG" psql -X -q -At -h 127.0.0.1 -U sqlghost -d sqlghost_acceptance <<<"$script" 2>&1 | sed -n 's/^Time: \([0-9.]*\) ms.*/\1/p' | tr '\n' ' ')
  proxied=$(PGCONNECT_TIMEOUT=10 timeout 90 docker exec -i -e PGCONNECT_TIMEOUT "$PG" psql -X -q -At -h "$TOXI" -p "${2:-15409}" -U sqlghost \
    -d sqlghost_acceptance <<<"$script" 2>&1 | sed -n 's/^Time: \([0-9.]*\) ms.*/\1/p' | tr '\n' ' ' || true)
  "${QA_PYTHON:-python3}" -I - "$label" "$OUT/config.json" "$direct" "$proxied" <<'PY' | tee -a "$OUT/verify.jsonl"
import json, statistics, sys
label, config, direct, proxied = sys.argv[1], json.load(open(sys.argv[2])), sys.argv[3].split(), sys.argv[4].split()
d = [float(x) for x in direct]; p = [float(x) for x in proxied]
med = lambda xs: round(statistics.median(xs), 1) if xs else None
row = {"profile": label, "configured": config, "samples": {"direct": len(d), "proxied": len(p)}}
if len(d) == 30 and len(p) == 30:
    rtt = med(p[:15]) - med(d[:15])
    row.update({"network_rtt_ms": round(rtt, 1), "network_rtt_p95_ms": round(sorted(p[:15])[13] - med(d[:15]), 1),
                "metadata_delay_ms": round(med(p[15:]) - med(d[15:]) - rtt, 1),
                "direct_select1_ms": med(d[:15]), "direct_catalog_ms": med(d[15:])})
else:
    row["outcome"] = "unreachable or timed out" if len(p) < 30 else "incomplete"
print(json.dumps(row))
PY
}

catalog() {
  local db=$1 s=$2 t=$3 v=$4 c=$5 dialect=${6:-pg}
  if [[ "$dialect" == pg ]]; then
    docker exec "$PG" psql -X -q -U sqlghost -d postgres -c "DROP DATABASE IF EXISTS $db" -c "CREATE DATABASE $db" >/dev/null
    docker exec -i "$PG" psql -X -q -U sqlghost -d "$db" <"$REPO/qa/acceptance/postgres-fixture.sql" >/dev/null
    "${QA_PYTHON:-python3}" -I "$REPO/qa/slowdb/catalog.py" --dialect pg --schemas "$s" --tables "$t" --views "$v" --columns "$c" \
      2>"$OUT/catalog-$db.txt" | docker exec -i "$PG" psql -X -q -U sqlghost -d "$db" -v ON_ERROR_STOP=1 >/dev/null
    docker exec "$PG" psql -X -q -U sqlghost -d "$db" -c "ANALYZE" >/dev/null
  else
    running "$SR" || die "StarRocks is not running (slowdb.sh starrocks)"
    "${QA_PYTHON:-python3}" -I "$REPO/qa/slowdb/catalog.py" --dialect starrocks --schemas "$s" --tables "$t" --views "$v" --columns "$c" \
      2>"$OUT/catalog-$db.txt" | docker exec -i "$SR" mysql -h127.0.0.1 -P9030 -uroot >/dev/null
  fi
  echo "$db: $(cat "$OUT/catalog-$db.txt")"
}

workload() {
  if [[ "$1" == start ]]; then
    docker exec "$PG" psql -X -q -U sqlghost -d postgres -tc "SELECT 1 FROM pg_database WHERE datname = 'sqlghost_bench'" | grep -q 1 \
      || { docker exec "$PG" createdb -U sqlghost sqlghost_bench && docker exec "$PG" pgbench -q -i -s 20 -U sqlghost sqlghost_bench >/dev/null 2>&1; }
    docker exec -d "$PG" pgbench -n -c 16 -j 4 -T 36000 -U sqlghost sqlghost_bench
    running "$SR" && docker exec -d "$SR" bash -c 'while :; do mysql -h127.0.0.1 -P9030 -uroot -e "SELECT count(*) FROM information_schema.columns" >/dev/null 2>&1; done'
    echo "workload started: pgbench 16 clients$(running "$SR" && echo ', StarRocks catalog scans')"
  else
    docker exec "$PG" pkill pgbench 2>/dev/null || true
    running "$SR" && docker exec "$SR" pkill -f "information_schema.columns" 2>/dev/null || true
    echo "workload stopped"
  fi
}

churn() {
  local db=$2
  if [[ "$1" == start ]]; then
    docker exec "$PG" psql -X -q -U sqlghost -d "$db" -c "CREATE SCHEMA IF NOT EXISTS churn" \
      -c "DO \$\$ BEGIN CREATE ROLE sqlghost_churn_reader NOLOGIN; EXCEPTION WHEN duplicate_object THEN NULL; END \$\$" >/dev/null
    docker exec -d "$PG" sh -c "i=0; while :; do i=\$((i+1)); psql -X -q -U sqlghost -d $db \
      -c \"CREATE TABLE churn.churn_t_\$i (id int, note text)\" \
      -c \"GRANT SELECT ON churn.churn_t_\$i TO sqlghost_churn_reader\" \
      -c \"DROP TABLE IF EXISTS churn.churn_t_\$((i-5))\" \
      -c \"ALTER TABLE IF EXISTS churn.churn_t_\$((i-1)) ADD COLUMN extra_\$i int\" >/dev/null 2>&1; \
      echo \$i >/tmp/churn.state; sleep 2; done"
    echo "churn started in $db.churn"
  else
    docker exec "$PG" pkill -f "churn_t_" 2>/dev/null || true
    docker exec "$PG" sh -c 'pkill -f "while :; do i=" 2>/dev/null' || true
    echo "churn stopped"
  fi
}

# Connection loss: every open connection through the proxies is closed once (Toxiproxy disable, then enable).
drop() {
  local proxy
  for proxy in $(proxies); do cli toggle "$proxy" >/dev/null; cli toggle "$proxy" >/dev/null; done
  echo "dropped all proxied connections"
}

down() {
  docker rm -f "$META" "$TOXI" "$SR" >/dev/null 2>&1 || true
  echo "slow environment removed"
}

case "${1:-}" in
  up) up ;;
  starrocks) starrocks ;;
  profile) shift; profile "$@" ;;
  verify) verify "${2:-}" "${3:-15409}" ;;
  catalog) shift; catalog "$@" ;;
  workload) workload "$2" ;;
  churn) churn "$2" "${3:-sqlghost_acceptance}" ;;
  drop) drop ;;
  down) down ;;
  *) sed -n '2,30p' "$0"; exit 2 ;;
esac
