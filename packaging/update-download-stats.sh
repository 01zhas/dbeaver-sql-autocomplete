#!/usr/bin/env bash
# Local equivalent of .github/workflows/download-stats.yml (GitHub Actions blocked, #19): takes one snapshot of the
# public Releases API download counters into gh-pages/stats/ and pushes it. Run it at most a few times a day; the chart
# draws one point per UTC hour. Needs git push access to origin and Python 3; no other dependency.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/.." && pwd)
WORK=$(mktemp -d)
trap 'git -C "$REPO" worktree remove --force "$WORK/site" >/dev/null 2>&1 || true; rm -rf "$WORK"' EXIT
git -C "$REPO" fetch -q origin gh-pages
git -C "$REPO" worktree add -q --detach "$WORK/site" origin/gh-pages
GITHUB_TOKEN=${GITHUB_TOKEN:-$(gh auth token 2>/dev/null || true)} "${PYTHON:-python3}" "$REPO/packaging/download_stats.py" "$WORK/site"
git -C "$WORK/site" add stats
git -C "$WORK/site" commit -q -m "Download statistics snapshot"
git -C "$WORK/site" push -q origin HEAD:gh-pages
echo "pushed $(git -C "$WORK/site" rev-parse --short HEAD) to gh-pages"
