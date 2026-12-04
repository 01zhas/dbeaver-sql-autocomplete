#!/usr/bin/env bash
# Inside the disposable container of qa/isolated/portable-check.sh (no network).
set -uo pipefail
OUT=/out R=/home/qa/sql-ghost-text-portable failures=0
log() { printf '%s\n' "$*" | tee -a "$OUT/portable-check.log"; }
ok() { log "PASS $*"; }
bad() { log "FAIL $*"; failures=$((failures + 1)); }
export DISPLAY=:99 NO_AT_BRIDGE=1
printf 'SELECT 1;\n' >/home/qa/check.sql
touch /tmp/marker; sleep 1
cd /home/qa && tar xzf /in/portable.tar.gz || { log "FAIL extract"; exit 1; }
Xvfb :99 -screen 0 1600x1000x24 -nolisten tcp >/dev/null 2>&1 &
sleep 2; openbox >/dev/null 2>&1 &

line=$(grep '^dev\.sqlghost\.dbeaver,' "$R/dbeaver/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info")
[[ "$line" == "dev.sqlghost.dbeaver,$VERSION,plugins/dev.sqlghost.dbeaver_$VERSION.jar,4,false" && \
   -f "$R/dbeaver/plugins/dev.sqlghost.dbeaver_$VERSION.jar" ]] && ok "P2 configuration lists exactly $VERSION in plugins/" \
  || bad "bundles.info: $line"

workbench() { pgrep -f -- -Dosgi.requiredJavaVersion | head -1; }
window() { # title-regex seconds
  for _ in $(seq "$2"); do w=$(xdotool search --name "$1" 2>/dev/null | head -1); [[ -n "$w" ]] && { echo "$w"; return 0; }; sleep 1; done
  return 1
}
start() { (cd / && setsid "$R/sql-ghost-text.sh" -nosplash -f /home/qa/check.sql >>"$OUT/dbeaver.log" 2>&1 &); }
stop() {
  w=$(xdotool search --name "^DBeaver [0-9]" 2>/dev/null | head -1)
  [[ -n "$w" ]] && xdotool windowactivate --sync "$w" key alt+F4 2>/dev/null
  for _ in $(seq 60); do [[ -z "$(workbench)" ]] && break; sleep 1
    c=$(xdotool search --name "^Exit DBeaver" 2>/dev/null | head -1)
    [[ -n "$c" ]] && xdotool windowactivate --sync "$c" key shift+Tab space 2>/dev/null; done
  [[ -z "$(workbench)" ]] && ok "graceful exit" || { bad "graceful exit"; pkill -f -- -Dosgi.requiredJavaVersion; sleep 3; }
}
addins() {
  "$R/dbeaver/jre/bin/jcmd" "$(workbench)" GC.class_histogram 2>/dev/null | awk '$4 == "dev.sqlghost.GhostTextAddIn" {print $2}'
}

start; t0=$SECONDS
# DBeaver's own first-run Product Configuration wizard (upstream, kept): answer it as a user would, with Apply.
if c=$(window "^Product Configuration" 240); then
  scrot -o "$OUT/product-configuration.png"; xdotool windowactivate --sync "$c" key Return; ok "DBeaver first-run wizard applied"
fi
window "^DBeaver [0-9]" 300 >/dev/null && ok "workbench started offline with the bundled runtime in $((SECONDS - t0)) s" || bad "no workbench window"
if w=$(window "^SQL Ghost Text *$" 120); then
  ok "first-run welcome shown (the add-in attached to the SQL editor)"
  scrot -o "$OUT/welcome.png"
  n=$(addins); [[ "${n:-0}" -ge 1 ]] && ok "bundle active: $n live GhostTextAddIn" || bad "no live GhostTextAddIn"
  xdotool windowactivate --sync "$w" key Return; sleep 3
  grep -q '^completionProvider=ghost$' "$R/data/DBeaverData/workspace6/.metadata/.plugins/org.eclipse.core.runtime/.settings/dev.sqlghost.dbeaver.prefs" \
    && ok "provider choice saved in the portable workspace" || bad "provider choice not saved"
else
  bad "no first-run welcome"; scrot -o "$OUT/no-welcome.png"
fi
scrot -o "$OUT/first-run.png"
stop
start
window "^DBeaver [0-9]" 300 >/dev/null && ok "restarted" || bad "no workbench after restart"
sleep 20
[[ -z "$(xdotool search --name '^SQL Ghost Text *$' 2>/dev/null)" ]] && ok "no welcome after restart" || bad "welcome shown again"
n=$(addins); [[ "${n:-0}" -ge 1 ]] && ok "after restart: $n live GhostTextAddIn" || bad "no live GhostTextAddIn after restart"
scrot -o "$OUT/restart.png"
stop

# Toolkit caches outside the folder are expected and hold no user data: fontconfig, the Java font cache, SWT's
# window-trim cache (~/.swt/trims.prefs), D-Bus; openbox and Xvfb belong to the test display.
outside=$(find /home/qa /tmp -newer /tmp/marker -type f -not -path "$R/*" 2>/dev/null |
  grep -v -E '^/home/qa/\.cache/(fontconfig|openbox)/|^/home/qa/\.dbus/|^/home/qa/\.java/fonts/|^/home/qa/\.swt/trims\.prefs$|^/tmp/(\.X|hsperfdata_)|^/tmp/marker$' || true)
[[ -z "$outside" ]] && ok "no files written outside the portable folder" || bad "written outside: $outside"
profile=$(find /home/qa/.local/share/DBeaverData /home/qa/.dbeaver4 /home/qa/.dbeaver 2>/dev/null || true)
log "personal profile paths present: ${profile:-none}"
[[ -n "$profile" ]] && ls -la /home/qa/.local/share/DBeaverData /home/qa/.local/share/DBeaverData/* 2>&1 | tee -a "$OUT/portable-check.log"
[[ -z "$(find /home/qa/.local/share/DBeaverData /home/qa/.dbeaver4 /home/qa/.dbeaver -type f 2>/dev/null)" ]] \
  && ok "nothing written to a personal DBeaver profile" || bad "personal DBeaver profile written"
log "failures: $failures"
exit "$failures"
