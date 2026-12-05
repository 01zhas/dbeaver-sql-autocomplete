#!/usr/bin/env bash
# #92 in a disposable instance: with Ghost chosen, DBeaver's saved preferences must never hold native auto-activation
# "false" written by the plug-in, so a killed DBeaver followed by an uninstall/rollback leaves native completion on.
# Also the migration of a 3.2.5 Beta 1/2 state (a persisted "false" with the plug-in's saved "default"): the next start
# removes it from the file while Ghost stays exclusive. And #93 (override probe).
#   qa/isolated/provider-crash-check.sh <candidate.zip> <stable.zip> <stable-version>
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
ISO=$REPO/qa/isolated/isolated.sh
ZIP=$1 STABLE=$2 STABLE_VERSION=$3 FAILED=0
OUT=$REPO/build/isolated/provider-crash; rm -rf "$OUT"; mkdir -p "$OUT"
SETTINGS=/home/qa/.local/share/DBeaverData/workspace6/.metadata/.plugins/org.eclipse.core.runtime/.settings
record() { printf '%s\t%s\t%s\n' "$1" "$2" "${3:-}" | tee -a "$OUT/results.tsv"; [[ "$2" == PASS ]] || FAILED=$((FAILED + 1)); }
persisted_off() { docker exec "sqlghost-iso-$1" bash -c "grep -H 'auto.activation.enable=false' $SETTINGS/org.jkiss.dbeaver.*.prefs" 2>/dev/null; }
probe() { "$ISO" probe "$1" /probes/IsolatedAcceptanceProbe.java 5005 "${@:2}" >>"$OUT/probe.log" 2>&1; }
kill9() { docker exec "sqlghost-iso-$1" pkill -9 -f -- -Dosgi.requiredJavaVersion || true; sleep 2; }

"$ISO" pg >/dev/null
SQLGHOST_PROVIDER=ghost "$ISO" up crash "$ZIP" >>"$OUT/steps.log"
probe crash provider ghost && record "Ghost exclusive (provider ghost)" PASS || record "Ghost exclusive (provider ghost)" FAIL
probe crash override && record "#93 connection override: inactive, announced, Diagnostics, recovers" PASS || record "#93 connection override" FAIL
[[ -z "$(persisted_off crash)" ]] && record "no persisted 'false' while Ghost runs" PASS || record "no persisted 'false' while Ghost runs" FAIL "$(persisted_off crash)"
kill9 crash
[[ -z "$(persisted_off crash)" ]] && record "no persisted 'false' after kill -9" PASS || record "no persisted 'false' after kill -9" FAIL
"$ISO" reinstall crash "$STABLE" >>"$OUT/steps.log" 2>&1 || true
version=$(docker exec sqlghost-iso-crash bash -c "grep -h '^dev\.sqlghost\.dbeaver,' /home/qa/dbeaver/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info | cut -d, -f2")
[[ "$version" == "$STABLE_VERSION" && -z "$(persisted_off crash)" ]] && record "rollback after kill: native auto-activation not off" PASS "$version" \
  || record "rollback after kill: native auto-activation not off" FAIL "$version $(persisted_off crash)"
"$ISO" down crash >/dev/null

# Migration from a Beta 1/2 state: the old code had persisted "false" and recorded the user's value as "default".
SQLGHOST_PROVIDER=ghost "$ISO" up migrate "$ZIP" >>"$OUT/steps.log"
kill9 migrate
# (Beta 2 wrote it to org.jkiss.dbeaver.core.prefs only, verified in an instance.)
docker exec sqlghost-iso-migrate bash -c "echo SQLEditor.ContentAssistant.auto.activation.enable=false >>$SETTINGS/org.jkiss.dbeaver.core.prefs; grep -q savedNative $SETTINGS/dev.sqlghost.dbeaver.prefs || echo savedNativeAutoActivation=default >>$SETTINGS/dev.sqlghost.dbeaver.prefs"
"$ISO" restart migrate >>"$OUT/steps.log" 2>&1
probe migrate provider ghost && record "migration: Ghost exclusive" PASS || record "migration: Ghost exclusive" FAIL
[[ -z "$(persisted_off migrate)" ]] && record "migration: the old persisted 'false' is removed" PASS || record "migration: the old persisted 'false' is removed" FAIL "$(persisted_off migrate)"
"$ISO" down migrate >/dev/null
echo "RESULT provider-crash failed=$FAILED"
exit $(( FAILED > 0 ))
