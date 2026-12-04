#!/usr/bin/env bash
# #91 acceptance of a portable archive in a clean disposable container with no network: no DBeaver installed, a fresh
# HOME, the archive's own Java runtime and launcher, unmodified. Checks the exact plug-in version in the P2
# configuration, start-up, OSGi activation and the editor add-in (live GhostTextAddIn instances), the first-run prompt,
# restart persistence, and that nothing is written outside the portable folder.
#   qa/isolated/portable-check.sh <archive.tar.gz> <version> [linux/arm64|linux/amd64]
# Log and screenshots: build/isolated/portable-<platform>/.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
ARCHIVE=$(cd "$(dirname "$1")" && pwd)/$(basename "$1") VERSION=$2 PLATFORM=${3:-linux/arm64}
IMAGE=sqlghost-isolated:1
[[ "$PLATFORM" == linux/arm64 ]] || IMAGE=sqlghost-isolated:1-${PLATFORM#linux/}
docker image inspect "$IMAGE" >/dev/null 2>&1 || docker build -q --platform "$PLATFORM" -t "$IMAGE" "$REPO/qa/isolated" >/dev/null
OUT=$REPO/build/isolated/portable-${PLATFORM#linux/}
rm -rf "$OUT"; mkdir -p "$OUT"
docker rm -f sqlghost-iso-portable >/dev/null 2>&1 || true
docker run --rm --name sqlghost-iso-portable --platform "$PLATFORM" --network none --label dev.sqlghost.test=1 \
  --shm-size=512m -e VERSION="$VERSION" -v "$ARCHIVE:/in/portable.tar.gz:ro" -v "$REPO/qa/isolated:/iso:ro" \
  -v "$OUT:/out" "$IMAGE" bash /iso/portable-inside.sh
