#!/usr/bin/env bash
# #91 acceptance of the portable (offline) plug-in ZIP in disposable DBeaver instances with the Internet blocked.
# The isolated network is --internal; on top of that every public host DBeaver or the plug-in could contact
# (DBeaver/Eclipse update sites, GitHub, the project's update site, Maven) resolves to a tarpit that accepts and never
# answers, so a mandatory Internet dependency shows up as a hang and a logged connection instead of a fast DNS failure.
# DBeaver's own update check is left ON (ISOLATED_UPDATE_CHECK=true) to separate host traffic from the plug-in's.
#   qa/isolated/offline-check.sh <portable.zip> <bundle-version> <stable.zip> <stable-version>
# Checks: fresh install with DBeaver's P2 director from the local ZIP only, exact version, start-up time, OSGi activation
# and add-in (provider probe), SQL completion on the synthetic database (VA-05), restart, uninstall/reinstall with
# preferences and learned history kept, rollback to the stable ZIP, in-place upgrade from it. Results:
# build/isolated/offline-check/results.tsv and tarpit.log.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
ISO=$REPO/qa/isolated/isolated.sh
ZIP=$1 VERSION=$2 STABLE=$3 STABLE_VERSION=$4
OUT=$REPO/build/isolated/offline-check
rm -rf "$OUT"; mkdir -p "$OUT"
RESULTS=$OUT/results.tsv FAILED=0
record() { printf '%s\t%s\t%s\n' "$1" "$2" "$3" | tee -a "$RESULTS"; [[ "$2" == PASS ]] || FAILED=$((FAILED + 1)); }
check() { local name=$1; shift; if "$@" >>"$OUT/steps.log" 2>&1; then record "$name" PASS "${DETAIL:-}"; else record "$name" FAIL "${DETAIL:-see steps.log}"; fi; DETAIL=; }
version_is() { docker exec "sqlghost-iso-$1" bash -c "grep -h '^dev\.sqlghost\.dbeaver,' /home/qa/dbeaver/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info | cut -d, -f2" | tee -a "$OUT/steps.log" | grep -qx "$2" \
  && [[ "$(docker exec "sqlghost-iso-$1" bash -c "grep -c '^dev\.sqlghost\.dbeaver,' /home/qa/dbeaver/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info")" == 1 ]]; }
probe() { "$ISO" probe "$1" /probes/IsolatedAcceptanceProbe.java 5005 "${@:2}"; }
META=/home/qa/.local/share/DBeaverData/workspace6/.metadata
# Preferences line for line, except savedNativeAutoActivation: the plug-in's own record of DBeaver's native value while
# Ghost is the provider, removed again on every stop by design (#92). Learned history (DBeaver may append when it stops)
# as a superset of the earlier lines.
prefs() { docker exec "sqlghost-iso-$1" cat $META/.plugins/org.eclipse.core.runtime/.settings/dev.sqlghost.dbeaver.prefs | grep -v '^savedNativeAutoActivation='; }
snapshot() { prefs "$1" >"$OUT/prefs.before"
  docker exec "sqlghost-iso-$1" bash -c "sort -u $META/.plugins/dev.sqlghost.dbeaver/learned-sql.tsv 2>/dev/null" >"$OUT/history.before"; }
kept() { prefs "$1" | cmp -s - "$OUT/prefs.before" \
  && [[ -s "$OUT/history.before" ]] \
  && [[ -z "$(docker exec "sqlghost-iso-$1" bash -c "sort -u $META/.plugins/dev.sqlghost.dbeaver/learned-sql.tsv" | comm -23 "$OUT/history.before" -)" ]]; }
timed() { local start; start=$(date +%s); "$@" >>"$OUT/steps.log" 2>&1; echo $(( $(date +%s) - start )); }

"$ISO" image >/dev/null
"$ISO" pg >/dev/null
docker rm -f sqlghost-iso-tarpit sqlghost-iso-offline sqlghost-iso-offline-up >/dev/null 2>&1 || true
docker run -d --name sqlghost-iso-tarpit --label dev.sqlghost.test=1 --network sqlghost-iso -v "$REPO/qa/isolated:/iso:ro" \
  -v "$OUT:/out" sqlghost-isolated:1 python3 -I /iso/tarpit.py /out/tarpit.log >/dev/null
TARPIT=$(docker inspect -f '{{(index .NetworkSettings.Networks "sqlghost-iso").IPAddress}}' sqlghost-iso-tarpit)
hosts=""
for host in dbeaver.io www.dbeaver.io dbeaver.com download.eclipse.org github.com api.github.com objects.githubusercontent.com \
  01zhas.github.io repo1.maven.org repo.maven.apache.org; do hosts+=" --add-host $host:$TARPIT"; done
export ISOLATED_DOCKER_ARGS=$hosts ISOLATED_UPDATE_CHECK=true
mark() { printf '%s\tPHASE\t%s\n' "$(date +%s.%N | cut -c1-14)" "$1" >>"$OUT/tarpit.log"; }

# Control: stock DBeaver without the plug-in, same tarpit, to attribute host-originated connections.
mark stock-dbeaver
DETAIL="start $(timed "$ISO" up offline-stock none) s" check "control: stock DBeaver starts with the Internet hanging" true
sleep 20; "$ISO" down offline-stock >/dev/null
mark fresh-install
DETAIL="install+start $(timed "$ISO" up offline "$ZIP") s" check "fresh install from the local ZIP, DBeaver ready" true
check "exact version $VERSION, one bundle" version_is offline "$VERSION"
mark use
DETAIL="$(timed probe offline provider ghost) s" check "OSGi activation and editor add-in (provider ghost)" probe offline provider ghost
check "SQL completion on the synthetic database (VA-05)" probe offline VA-05
mark restart
DETAIL="$(timed "$ISO" restart offline) s" check "restart" true
check "add-in after restart" probe offline provider ghost
mark reinstall
snapshot offline
DETAIL="$(timed "$ISO" reinstall offline "$ZIP") s" check "uninstall and reinstall" version_is offline "$VERSION"
DETAIL="$(wc -l <"$OUT/history.before" | tr -d ' ') history lines" check "preferences and learned history kept" kept offline
check "add-in after reinstall" probe offline provider ghost
mark rollback
snapshot offline
"$ISO" reinstall offline "$STABLE" >>"$OUT/steps.log" 2>&1 || true
check "rollback to $STABLE_VERSION" version_is offline "$STABLE_VERSION"
check "preferences and learned history kept after rollback" kept offline
mark upgrade
DETAIL="$(timed "$ISO" up offline-up "$ZIP" "$STABLE") s" check "in-place upgrade from $STABLE_VERSION" version_is offline-up "$VERSION"
check "add-in after upgrade" probe offline-up provider ghost
mark end
"$ISO" down offline >/dev/null; "$ISO" down offline-up >/dev/null
docker rm -f sqlghost-iso-tarpit >/dev/null
cp "$REPO/build/isolated/offline/director.log" "$OUT/director.log" 2>/dev/null || true
echo "tarpit connections by phase (the stock-dbeaver phase is DBeaver itself):"
awk -F'\t' '$2 == "PHASE" { phase = $3; next } { count[phase "\t" $4]++ } END { for (k in count) print count[k] "\t" k }' "$OUT/tarpit.log" | sort -k2
mark=$(awk -F'\t' '$2 == "PHASE" { phase = $3; next } { print phase "\t" $4 }' "$OUT/tarpit.log" | sort -u)
DETAIL="hosts outside stock DBeaver's: $(comm -13 <(grep '^stock-dbeaver' <<<"$mark" | cut -f2 | sort -u) <(cut -f2 <<<"$mark" | sort -u) | tr '\n' ' ')"
check "no Internet host beyond those stock DBeaver contacts" test -z "$(comm -13 <(grep '^stock-dbeaver' <<<"$mark" | cut -f2 | sort -u) <(cut -f2 <<<"$mark" | sort -u))"
echo "RESULT offline-check failed=$FAILED"
exit $(( FAILED > 0 ))
