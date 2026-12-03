#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
printf '%s\n' 'Filesystem:'
df -h . "${TMPDIR:-/tmp}"
printf '%s\n' 'Build and retained libraries:'
du -sh build/dependencies build/qa-dependencies "${DBEAVER_PLUGIN_DIR:-${DBEAVER_DIR:-/nonexistent}/plugins}" 2>/dev/null || true
if command -v rtk >/dev/null 2>&1; then rtk gain; fi
