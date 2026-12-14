#!/usr/bin/env bash
set -euo pipefail

archive_dir="$(mktemp -d)"
stage="$(mktemp -d)"
distribution="dbeaver-ce-26.2.4"
case "$RUNNER_OS/$RUNNER_ARCH" in
  Linux/X64)
    file="$distribution-linux-x86_64.tar.gz"
    checksum=a0dce46bb01cd2447c2d51388a39d3cda7ac58930fc558ebf3945aca5b859360
    ;;
  macOS/ARM64)
    file="$distribution-macos-aarch64.dmg"
    checksum=a1a10b2655d149f42a96874c7e769cec170fc92632d04dc793baa39825c0e8d3
    ;;
  Windows/X64)
    file="$distribution-windows-x86_64.zip"
    checksum=e667f516d64f29b87e3571203fc3eb02f0a419b9ff66865043bf9954ebc230c6
    ;;
  *) printf 'Unexpected runner %s/%s\n' "$RUNNER_OS" "$RUNNER_ARCH" >&2; exit 1 ;;
esac

verify() {
  python3 - "$1" "$2" <<'PY'
import hashlib
from pathlib import Path
import sys

path = Path(sys.argv[1])
digest = hashlib.sha256()
with path.open("rb") as stream:
    for block in iter(lambda: stream.read(1024 * 1024), b""):
        digest.update(block)
if digest.hexdigest() != sys.argv[2]:
    raise SystemExit(f"Checksum mismatch for {path.name}")
PY
}

# Verified downloads: a cached copy (actions/cache, keyed by the pinned version) is used when its SHA-256 matches; otherwise the file is
# fetched with a long backoff (GitHub and Maven answer HTTP 429 under load) and cached for later runs (#136).
cache_dir="${SQLGHOST_DOWNLOAD_CACHE:-}"
fetch() { # url destination sha256
  local url="$1" dest="$2" sum="$3" cached
  if [[ -n "$cache_dir" ]]; then
    cached="$cache_dir/$(basename "$dest")"
    if [[ -f "$cached" ]] && verify "$cached" "$sum" 2>/dev/null; then cp "$cached" "$dest"; return; fi
  fi
  curl --fail --location --silent --show-error --retry 6 --retry-delay 20 --retry-all-errors "$url" -o "$dest"
  verify "$dest" "$sum"
  if [[ -n "$cache_dir" ]]; then mkdir -p "$cache_dir"; cp "$dest" "$cache_dir/$(basename "$dest")"; fi
}
fetch "https://github.com/dbeaver/dbeaver/releases/download/26.2.4/$file" "$archive_dir/$file" "$checksum"

case "$RUNNER_OS" in
  Linux)
    tar -xzf "$archive_dir/$file" -C "$stage"
    dbeaver="$stage/dbeaver"
    ;;
  macOS)
    mount="$(mktemp -d)"
    hdiutil attach "$archive_dir/$file" -readonly -nobrowse -mountpoint "$mount"
    trap 'hdiutil detach "$mount"' EXIT
    ditto "$mount/DBeaver.app" "$stage/DBeaver.app"
    dbeaver="$stage/DBeaver.app/Contents/Eclipse"
    ;;
  Windows)
    # The windows-2025 image no longer has unzip on the Git Bash path; 7-Zip is preinstalled.
    7z x -bso0 -bsp0 -o"$(cygpath -w "$stage")" "$(cygpath -w "$archive_dir/$file")"
    dbeaver="$(cygpath -am "$stage/dbeaver")"
    ;;
esac

maven=https://repo.maven.apache.org/maven2
sqlite="$archive_dir/sqlite-jdbc-3.54.1.0.jar"
fetch "$maven/org/xerial/sqlite-jdbc/3.54.1.0/sqlite-jdbc-3.54.1.0.jar" "$sqlite" f8dce420a6016278497f4f0560f65602b9db858de141b541cf91a4644ebe4639
if [[ "$RUNNER_OS" == Windows ]]; then sqlite="$(cygpath -am "$sqlite")"; fi

test -d "$dbeaver/plugins"
{
  printf 'DBEAVER_DIR=%s\n' "$dbeaver"
  printf 'SQLITE_JAR=%s\n' "$sqlite"
} >> "$GITHUB_ENV"
