#!/usr/bin/env bash
# Live scenarios against the stand: a real DBeaver (Xvfb :99) with the plug-in jar, StarRocks behind a delay proxy.
# usage: scenarios.sh <plugin-jar>      exit 1 when a threshold is missed. See README.md for the set-up.
# Thresholds are for DELAY_MS=300 per direction (round trip 600 ms); override with the T_* variables.
set -uo pipefail
RIG=${RIG:-/tmp/sqlghost-stand}; HERE=$(cd "$(dirname "$0")" && pwd); JAR=$(realpath "$1")
export RIG DISPLAY=:99 KIND=sr PORT=3309
export CUSTOM='{"database.editor.separate.connection":"true","database.meta.separate.connection":"false"}'
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dsqlghost.slowMs=0"
T_NEW_SCRIPT=${T_NEW_SCRIPT:-2.0}; T_NEW_QUERIES=${T_NEW_QUERIES:-4}      # a second and third script of a session
T_RESTART=${T_RESTART:-8.0}; T_RESTART_QUERIES=${T_RESTART_QUERIES:-20}    # new script after a restart
T_CROSS=${T_CROSS:-4.5}                                                     # a table of a second database, first script
T_COLUMNS=${T_COLUMNS:-9.0}                                                 # columns after "alias."
T_KEY_P95=${T_KEY_P95:-100}; T_KEY_MAX=${T_KEY_MAX:-300}                    # plug-in time per keystroke, ms
audit=/data/deploy/starrocks/fe/log/fe.audit.log
mark() { docker exec sr wc -l $audit | cut -d' ' -f1; }
queries() { docker exec sr tail -n +$1 $audit | grep -v "Stmt=\(select 1\|set \)" | grep -c "Stmt="; }
fail=0
check() { # name value limit
   if python3 -c "import sys; sys.exit(0 if float('$2') <= float('$3') else 1)"; then printf 'PASS %-34s %s <= %s\n' "$1" "$2" "$3"
   else printf 'FAIL %-34s %s > %s\n' "$1" "$2" "$3"; fail=1; fi
}
stable() { python3 -c "import sys,ast; print(ast.literal_eval(sys.argv[1])[1])" "$1"; }
firstlist() { python3 -c "import sys,ast; v=ast.literal_eval(sys.argv[1])[0]; print('none' if v is None else v)" "$1"; }
# The aim is a first suggestion within GOAL_FIRST seconds. Missing it is reported, not failed (GOAL_STRICT=1 fails), so a
# green regression run cannot hide it. NOTE says what limits a scenario that misses it.
GOAL_FIRST=${GOAL_FIRST:-1.0}; goal_miss=0
goal() { # name first note
   if [[ "$2" == none ]]; then printf 'GOAL ?    %-34s first list not detected on screen\n' "$1"
   elif python3 -c "import sys; sys.exit(0 if float('$2') <= float('$GOAL_FIRST') else 1)"; then printf 'GOAL ok   %-34s first %s s\n' "$1" "$2"
   else printf 'GOAL MISS %-34s first %s s > %s s (%s)\n' "$1" "$2" "$GOAL_FIRST" "$3"; goal_miss=1; fi
}
open_script() { xdotool mousemove 48 189 click 1; sleep 0.5; xdotool key ctrl+bracketright; }
start() { pkill -9 -f osgi.requiredJavaVersion; sleep 3; [[ $1 == fresh ]] && "$HERE/setup.sh" "$JAR" >/dev/null; "$HERE/start.sh"; sleep 50; open_script; sleep 25; }
session() { # label query [typed first, then a pause]: scripts 1-3, then restart + new script
   local q=$2 m r; export PRE="${3:-}"; [[ -n "$PRE" ]] && export PRE_WAIT=3 || unset PRE PRE_WAIT
   start fresh
   for n in 1 2 3; do
      if [[ $n -gt 1 ]]; then xdotool key Escape; sleep 0.5; xdotool mousemove 48 223 click 1; sleep 0.5; xdotool key ctrl+bracketright; sleep 6; fi
      m=$(mark); r=$(python3 "$HERE/measure.py" "$q"); sleep 2; eval "S${n}_$1='$(stable "$r")'; F${n}_$1='$(firstlist "$r")'; Q${n}_$1=$(queries $m)"
   done
   cp $RIG/home/.local/share/DBeaverData/workspace6/.metadata/.log $RIG/session_$1.log
   start keep; m=$(mark); r=$(python3 "$HERE/measure.py" "$q"); sleep 2
   eval "SR_$1='$(stable "$r")'; FR_$1='$(firstlist "$r")'; QR_$1=$(queries $m)"
   pkill -9 -f osgi.requiredJavaVersion
}
session tbl "select * from tbl_12"
check "new script 2 (s)" "$S2_tbl" $T_NEW_SCRIPT; check "new script 3 (s)" "$S3_tbl" $T_NEW_SCRIPT
check "new script 2 (db queries)" "$Q2_tbl" $T_NEW_QUERIES; check "new script 3 (db queries)" "$Q3_tbl" $T_NEW_QUERIES
check "restart, new script (s)" "$SR_tbl" $T_RESTART; check "restart, new script (queries)" "$QR_tbl" $T_RESTART_QUERIES
session cross "select * from sales.sales_t12"
check "second database, first script (s)" "$S1_cross" $T_CROSS
session cols "where x.c" "select * from tbl_1 x "
check "columns after alias (s)" "$S1_cols" $T_COLUMNS
echo "--- aim: first suggestion within ${GOAL_FIRST} s (reported, not a failure unless GOAL_STRICT=1)"
goal "new script 2" "$F2_tbl" "network"
goal "new script 3" "$F3_tbl" "network"
goal "restart, new script (saved list)" "$FR_tbl" "saved list is on disk; DBeaver opens the editor connection first"
goal "second database, first script" "$F1_cross" "first start of a database never listed: the names come over the network"
goal "columns after alias, first script" "$F1_cols" "columns of a table never read come over the network, 3 round trips"
goal "columns after alias, restart" "$FR_cols" "columns are not saved on disk yet"
# Plug-in time per keystroke (stage=editor lines of the first session, every request logged by slowMs=0).
python3 - "$RIG/session_tbl.log" "$T_KEY_P95" "$T_KEY_MAX" <<'PY' || fail=1
import re, sys
t = sorted(int(m.group(1)) for m in re.finditer(r"stage=editor .*?totalMs=(\d+)", open(sys.argv[1]).read()))
if len(t) < 10: print("FAIL keystrokes: too few samples", len(t)); sys.exit(1)
p95, worst = t[int(len(t) * .95) - 1], t[-1]
ok = p95 <= float(sys.argv[2]) and worst <= float(sys.argv[3])
print(("PASS" if ok else "FAIL"), f"keystroke p95 {p95} ms, worst {worst} ms ({len(t)} samples)")
sys.exit(0 if ok else 1)
PY
[[ ${GOAL_STRICT:-0} == 1 && $goal_miss == 1 ]] && fail=1
exit $fail
