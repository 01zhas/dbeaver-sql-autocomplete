#!/bin/bash
# CT-138 (#24): class-histogram checkpoint of the running disposable acceptance copy (never your own DBeaver).
#
#   qa/acceptance/ct138-heap.sh <label>        e.g. 0, 20 (the number of SQL editors opened and closed so far)
#
# Writes $SQLGHOST_ACCEPTANCE_DIR/logs/ct138-<label>.hist (class names and counts only, no heap contents) and prints
# the live SQL editor and SQL Ghost Text instances. GC.class_histogram triggers a full GC first, so only reachable
# objects are counted.
set -euo pipefail
ACC=${SQLGHOST_ACCEPTANCE_DIR:-$HOME/SQLGhostAcceptance}
APP=$ACC/DBeaver-Acceptance.app
label=${1:?usage: $0 <label>}
[[ "$label" =~ ^[A-Za-z0-9_-]+$ ]] || { echo "label: letters, digits, - or _ only" >&2; exit 2; }
pid=$(pgrep -f "$APP/Contents/MacOS/dbeaver" | head -1 || true)
[[ -n "$pid" ]] || { echo "DBeaver Acceptance is not running" >&2; exit 1; }
jcmd=$(find "$APP/Contents/Eclipse/jre" -name jcmd -type f 2>/dev/null | head -1)
[[ -x "${jcmd:-}" ]] || jcmd=${JAVA_HOME:+$JAVA_HOME/bin/}jcmd
out=$ACC/logs/ct138-$label.hist
mkdir -p "$ACC/logs"
"$jcmd" "$pid" GC.class_histogram >"$out"
printf 'Checkpoint %s (pid %s): %s\n' "$label" "$pid" "$out"
awk '$4 ~ /^org\.jkiss\.dbeaver\.ui\.editors\.sql\.SQLEditor$|^dev\.sqlghost\./ {printf "  %-70s %8d instances %10d bytes\n", $4, $2, $3}' "$out"
