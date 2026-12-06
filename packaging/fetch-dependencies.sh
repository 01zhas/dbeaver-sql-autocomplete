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
while read -r checksum artifact; do
  artifact=${artifact%$'\r'}
  destination="build/dependencies/${artifact##*/}"
  if [[ ! -f "$destination" ]]; then
    if [[ "${1:-}" == --offline ]]; then
      echo "Offline dependency missing: $destination. Run bash packaging/fetch-dependencies.sh while online." >&2
      exit 1
    fi
    curl -fsSL --connect-timeout 10 --max-time 90 "https://repo.maven.apache.org/maven2/$artifact" -o "$destination.part"
    printf '%s  %s\n' "$checksum" "$destination.part" | shasum -a 256 -c >/dev/null
    mv "$destination.part" "$destination"
  fi
  printf '%s  %s\n' "$checksum" "$destination" | shasum -a 256 -c >/dev/null
done < packaging/dependencies.lock
