#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/dependencies
while read -r checksum artifact; do
  destination="build/dependencies/${artifact##*/}"
  if [[ ! -f "$destination" ]]; then
    curl -fsSL --connect-timeout 10 --max-time 90 "https://repo.maven.apache.org/maven2/$artifact" -o "$destination.part"
    printf '%s  %s\n' "$checksum" "$destination.part" | shasum -a 256 -c >/dev/null
    mv "$destination.part" "$destination"
  fi
  printf '%s  %s\n' "$checksum" "$destination" | shasum -a 256 -c >/dev/null
done < packaging/dependencies.lock
