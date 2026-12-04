#!/usr/bin/env bash
# Runs inside the isolated image with no network (packaging/portable.sh). /in/tool.tar.gz is a Linux DBeaver for this
# container's architecture (it runs the p2 director); /in/target.tar.gz is the platform's official archive.
set -euo pipefail
FEATURE=dev.sqlghost.dbeaver.feature.feature.group
: "${PLATFORM:?}" "${DBEAVER:?}" "${P2OS:?}" "${P2WS:?}" "${P2ARCH:?}" "${LABEL:?}" "${VERSION:?}" "${NAME:?}"
T=/tmp/tool S=/tmp/scratch ROOT=/tmp/root R=/tmp/root/sql-ghost-text-portable
fail() { printf 'portable %s: %s\n' "$PLATFORM" "$*" >&2; exit 1; }
mkdir -p "$T" "$S" "$R" /tmp/repo
tar xzf /in/tool.tar.gz -C "$T"
tar xzf /in/target.tar.gz -C "$S"
tar xzf /in/target.tar.gz -C "$R"
(cd /tmp/repo && unzip -q /in/plugin.zip)

director() { # destination work-name
  "$T/dbeaver/dbeaver" -nosplash -consoleLog -application org.eclipse.equinox.p2.director \
    -repository file:/tmp/repo -installIU "$FEATURE" -destination "$1" -profile DefaultProfile \
    -p2.os "$P2OS" -p2.ws "$P2WS" -p2.arch "$P2ARCH" -data "/tmp/director-$2" \
    -vmargs -Declipse.p2.mirrors=false >>/tmp/director.log 2>&1 || { tail -30 /tmp/director.log; fail "director failed"; }
}

# 1. The upstream archive ships no bundle-pool index, so p2 would keep the plug-in JAR in its OSGi data area, where
#    -clean deletes it (#72). A scratch install makes p2 generate the index of the upstream bundles.
director "$S/dbeaver" scratch
index=$(grep -l "name='$S/dbeaver'" "$T"/dbeaver/configuration/org.eclipse.osgi/*/data/*/artifacts.xml | head -1)
[[ -n "$index" ]] || fail "p2 generated no bundle-pool index"
python3 -I - "$index" "$R/dbeaver/artifacts.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
tree = ET.parse(sys.argv[1])
artifacts = tree.getroot().find("artifacts")
for artifact in list(artifacts):
    if artifact.get("id", "").startswith("dev.sqlghost"):
        artifacts.remove(artifact)
artifacts.set("size", str(len(artifacts)))
tree.getroot().set("name", "Bundle pool")
tree.write(sys.argv[2], xml_declaration=True, encoding="UTF-8")
PY

# 2. The real install, into the archive's own bundle pool.
director "$R/dbeaver" final
info=$R/dbeaver/configuration/org.eclipse.equinox.simpleconfigurator/bundles.info
line=$(grep '^dev\.sqlghost\.dbeaver,' "$info" || true)
[[ "$line" == "dev.sqlghost.dbeaver,$VERSION,plugins/dev.sqlghost.dbeaver_$VERSION.jar,4,false" ]] || fail "bundles.info: $line"
cmp -s "$R/dbeaver/plugins/dev.sqlghost.dbeaver_$VERSION.jar" "/tmp/repo/plugins/dev.sqlghost.dbeaver_$VERSION.jar" \
  || fail "installed JAR differs from the release ZIP"
[[ -d "$R/dbeaver/features/dev.sqlghost.dbeaver.feature_$VERSION" ]] || fail "feature not installed"
if grep -E '/tmp/' "$info" "$R/dbeaver/configuration/config.ini" || grep -E ',\.\./' "$info"; then
  fail "build paths or paths outside the archive in the configuration"
fi
[[ ! -e "$R/data" && -z "$(find "$R" -name '*.lock' -path '*workspace*' -print -quit)" ]] || fail "unexpected user data"

# 3. Launcher, notices and instructions.
install -m 755 /portable/sql-ghost-text.sh "$R/sql-ghost-text.sh"
sed -e "s/@LABEL@/$LABEL/g" -e "s/@VERSION@/$VERSION/g" -e "s/@DBEAVER@/$DBEAVER/g" -e "s/@PLATFORM@/$PLATFORM/g" \
  /portable/README-PORTABLE.txt >"$R/README-PORTABLE.txt"
mkdir -p "$R/licenses-sql-ghost-text"
cp /in/LICENSE.md "$R/licenses-sql-ghost-text/LICENSE-STATUS.md"
cp /in/licenses/* "$R/licenses-sql-ghost-text/"
tar --sort=name --mtime="$(date -u +%Y-%m-%dT%H:%M:%SZ)" --owner=0 --group=0 --numeric-owner -czf "/out/$NAME" -C "$ROOT" sql-ghost-text-portable
