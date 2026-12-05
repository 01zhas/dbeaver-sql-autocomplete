#!/usr/bin/env bash
# DISCONTINUED (#91 corrected scope, #100): standalone DBeaver archives are no longer built or published. Kept only to
# reproduce the 3.2.5 Beta 1/2 evidence; never attach its output to a release.
# #91 portable archives: the official DBeaver CE archive for a platform with the exact SQL Ghost Text P2 ZIP
# preinstalled by DBeaver's own p2 director, a workspace inside the archive and a launcher.
#   packaging/portable.sh <label> [platform ...]      (default: every platform in packaging/portable.lock)
# Upstream inputs are pinned in portable.lock and cached in build/qa-tools: fetched once from the official DBeaver
# release and verified against the pinned SHA-256. The build itself runs offline (--network none) in the isolated
# image (qa/isolated/isolated.sh image). Output, next to the P2 ZIP:
#   build/release/<label>/sql-ghost-text-<label>-portable-<platform>.tar.gz and portable-SHA256SUMS.txt
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd)
LABEL=${1:?usage: packaging/portable.sh <label> [platform ...]}; shift
LOCK=$REPO/packaging/portable.lock CACHE=$REPO/build/qa-tools OUT=$REPO/build/release/$LABEL
ZIP=$OUT/sql-ghost-text-$LABEL-p2.zip IMAGE=sqlghost-isolated:1
die() { printf 'portable: %s\n' "$*" >&2; exit 1; }
[[ -f "$ZIP" ]] || die "missing $ZIP (run packaging/release.py build $LABEL first)"
VERSION=$(unzip -Z1 "$ZIP" | sed -n 's#^plugins/dev\.sqlghost\.dbeaver_\(.*\)\.jar$#\1#p')
[[ -n "$VERSION" ]] || die "no plug-in JAR in $ZIP"
sha() { shasum -a 256 "$1" | cut -d' ' -f1; }
row() { awk -v p="$1" '!/^#/ && $1 == p' "$LOCK"; }

fetch() { # platform -> cached, verified upstream archive path
  local -a f; read -ra f <<<"$(row "$1")"
  [[ ${#f[@]} -eq 7 ]] || die "platform $1 is not in portable.lock"
  local file=$CACHE/${f[2]}
  if [[ ! -f "$file" ]]; then
    mkdir -p "$CACHE"
    curl -fL --retry 2 -o "$file.part" "https://github.com/dbeaver/dbeaver/releases/download/${f[1]}/${f[2]}"
    mv "$file.part" "$file"
  fi
  [[ "$(sha "$file")" == "${f[3]}" ]] || die "$file does not match the pinned SHA-256"
  echo "$file"
}

case "$(uname -m)" in arm64|aarch64) TOOL=$(fetch linux-aarch64) ;; *) TOOL=$(fetch linux-x86_64) ;; esac
platforms=("$@")
[[ ${#platforms[@]} -gt 0 ]] || read -ra platforms <<<"$(awk '!/^#/ && NF {printf "%s ", $1}' "$LOCK")"
docker image inspect "$IMAGE" >/dev/null 2>&1 || "$REPO/qa/isolated/isolated.sh" image >/dev/null

for platform in "${platforms[@]}"; do
  read -ra f <<<"$(row "$platform")"
  target=$(fetch "$platform")
  name=sql-ghost-text-$LABEL-portable-$platform.tar.gz
  rm -f "$OUT/$name"
  docker run --rm --network none --label dev.sqlghost.test=1 \
    -e PLATFORM="$platform" -e DBEAVER="${f[1]}" -e P2OS="${f[4]}" -e P2WS="${f[5]}" -e P2ARCH="${f[6]}" \
    -e LABEL="$LABEL" -e VERSION="$VERSION" -e NAME="$name" \
    -v "$TOOL:/in/tool.tar.gz:ro" -v "$target:/in/target.tar.gz:ro" -v "$ZIP:/in/plugin.zip:ro" \
    -v "$REPO/packaging/portable:/portable:ro" -v "$REPO/LICENSE.md:/in/LICENSE.md:ro" \
    -v "$REPO/packaging/licenses:/in/licenses:ro" -v "$OUT:/out" \
    "$IMAGE" bash /portable/build-inside.sh
  echo "$name $(du -h "$OUT/$name" | cut -f1) $(sha "$OUT/$name")"
done
(cd "$OUT" && shasum -a 256 sql-ghost-text-"$LABEL"-portable-*.tar.gz >portable-SHA256SUMS.txt)
echo "checksums: $OUT/portable-SHA256SUMS.txt"
