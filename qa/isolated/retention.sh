#!/usr/bin/env bash
# #24 closed-editor retention in a running isolated instance (qa/isolated/isolated.sh up <name> ...): opens N new SQL
# scripts, types a query that exercises the add-in (or native SQL Assist), empties and closes each one, forces full GCs
# and prints live instance counts of SQL Ghost Text and DBeaver editor classes before and after.
#   qa/isolated/retention.sh <name> [editors=20]
set -euo pipefail
C=sqlghost-iso-$1 N=${2:-20}
inside() { docker exec -e DISPLAY=:99 "$C" bash -c "$1"; }
pid=$(inside 'pgrep -f -- -Dosgi.requiredJavaVersion | head -1')
histogram() {
  inside "/jdk/bin/jcmd $pid GC.run >/dev/null; sleep 2; /jdk/bin/jcmd $pid GC.run >/dev/null; sleep 2; /jdk/bin/jcmd $pid GC.class_histogram" |
    awk -v label="$1" '$4 ~ /^(dev\.sqlghost\.(GhostTextAddIn|SuggestionPicker|GhostText[A-Za-z]*)|org\.jkiss\.dbeaver\.ui\.editors\.sql\.SQLEditor|org\.eclipse\.swt\.custom\.StyledText)$/ {
      printf "%s %s %s\n", label, $4, $2 }' | sort
}
histogram before
for ((i = 1; i <= N; i++)); do
  inside 'xdotool key ctrl+bracketright; sleep 2.5; xdotool type --delay 30 "SELECT * FROM sales.orders o WHERE o."; sleep 2;
          xdotool key Escape Escape ctrl+a BackSpace; sleep 0.5; xdotool key ctrl+w; sleep 1.5'
done
histogram "after-$N"
