#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
case "${1:-}" in
  "") ;;
  --offline) ;;
  *) echo "Usage: $0 [--offline]" >&2; exit 2 ;;
esac
if [[ "$#" -gt 1 ]]; then
  echo "Usage: $0 [--offline]" >&2
  exit 2
fi
mkdir -p build/dependencies
# Git Bash on Windows has sha256sum but no shasum.
sum256() { if command -v shasum >/dev/null 2>&1; then shasum -a 256 -c; else sha256sum -c; fi; }
while read -r checksum artifact; do
  artifact=${artifact%$'\r'}
  destination="build/dependencies/${artifact##*/}"
  if [[ ! -f "$destination" ]]; then
    if [[ "${1:-}" == --offline ]]; then
      echo "Offline dependency missing: $destination. Run bash packaging/fetch-dependencies.sh while online." >&2
      exit 1
    fi
    curl -fsSL --retry 6 --retry-delay 20 --retry-all-errors --connect-timeout 10 --max-time 90 "https://repo.maven.apache.org/maven2/$artifact" -o "$destination.part"
    printf '%s  %s\n' "$checksum" "$destination.part" | sum256 >/dev/null
    mv "$destination.part" "$destination"
  fi
  printf '%s  %s\n' "$checksum" "$destination" | sum256 >/dev/null
done < packaging/dependencies.lock
