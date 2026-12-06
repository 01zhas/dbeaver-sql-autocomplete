#!/usr/bin/env bash
# Claude's test evidence for a pull request while GitHub Actions is unavailable (#19): builds and tests the PR's exact
# head commit in a temporary worktree and records the result as commit status "local/standard" on that SHA.
# A later push changes the SHA, so the evidence never carries over to unreviewed code.
#
#   qa/agents/local-gate.sh <pr-number>        (environment as for ./test.sh standard: CLAUDE.md or qa/cloud/setup.sh)
#
# STANDARD exit 3 means only the known focus-dependent editor check could not run (#21); it is recorded as success
# with that note, matching the release procedure. Any other failure is recorded as failure.
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
PR=${1:?usage: local-gate.sh <pr-number>}
repo=$(gh repo view --json nameWithOwner --jq .nameWithOwner)
sha=$(gh pr view "$PR" --json headRefOid --jq .headRefOid)
tree=$REPO/build/gate/$sha log=$REPO/build/gate/$sha.log
git -C "$REPO" fetch -q origin "pull/$PR/head"
[[ "$(git -C "$REPO" rev-parse FETCH_HEAD)" == "$sha" ]] || { echo "PR head moved while fetching; rerun" >&2; exit 1; }
rm -rf "$tree"; git -C "$REPO" worktree add -q --detach "$tree" "$sha"
trap 'git -C "$REPO" worktree remove --force "$tree" >/dev/null 2>&1 || true' EXIT
status() { gh api -X POST "repos/$repo/statuses/$sha" -f state="$1" -f context=local/standard -f description="$2" >/dev/null; }
status pending "build and STANDARD running"
set +e
( cd "$tree" && ./build.sh && \
  if [[ -n "${DISPLAY:-}" ]] || ! command -v xvfb-run >/dev/null; then ./test.sh standard; else xvfb-run -a -s "-screen 0 1600x1000x24" ./test.sh standard; fi ) >"$log" 2>&1
rc=$?
set -e
summary=$(grep -E "tests (successful|failed)|incorrect offers|Mandatory recall" "$log" | tr -s ' ' | tr '\n' ';' | cut -c1-120)
case $rc in
  0) status success "build+STANDARD passed: $summary" ;;
  3) status success "build+STANDARD passed except known focus check #21: $summary" ;;
  *) status failure "build or STANDARD failed (exit $rc): $summary" ;;
esac
echo "local/standard for $sha: exit $rc; log $log"
exit $(( rc == 3 ? 0 : rc ))
