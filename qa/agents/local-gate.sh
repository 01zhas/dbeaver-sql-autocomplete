#!/usr/bin/env bash
# Claude's test evidence for a pull request while GitHub Actions is unavailable (#19): builds and tests the PR's exact
# head commit in a temporary worktree and records the result as commit status "local/standard" on that SHA.
# A later push changes the SHA, so the evidence never carries over to unreviewed code.
#
#   qa/agents/local-gate.sh <pr-number>        (environment as for ./test.sh standard: CLAUDE.md or qa/cloud/setup.sh)
#
# STANDARD exit 3 means the focus-dependent editor tier did not run (#21, or skipped on a desktop host, #109); it is
# recorded as success with "editor tier NOT run", so reviewers treat GUI behavior as unverified. Any other failure is recorded as failure.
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
# GitHub limits a status description to 140 characters.
status() { gh api -X POST "repos/$repo/statuses/$sha" -f state="$1" -f context=local/standard -f description="${2:0:140}" >/dev/null; }
# #109: never run the GUI editor tier on an interactive desktop (it takes keyboard focus); Xvfb or a container only.
if [[ -z "${DISPLAY:-}" || "$(uname -s)" == Darwin ]] && ! command -v xvfb-run >/dev/null; then export QA_SKIP_EDITOR=1; fi
status pending "build and STANDARD running"
set +e
( cd "$tree" && ./build.sh && \
  if [[ -n "${DISPLAY:-}" ]] || ! command -v xvfb-run >/dev/null; then ./test.sh standard; else xvfb-run -a -s "-screen 0 1600x1000x24" ./test.sh standard; fi ) >"$log" 2>&1
rc=$?
set -e
# Absent matches (build or STANDARD stopped early) must not abort under set -e: rc always reaches the status below.
ok=$(grep -oE "[0-9]+ tests successful" "$log" | head -1 | cut -d' ' -f1 || true); bad=$(grep -oE "[0-9]+ tests failed" "$log" | head -1 | cut -d' ' -f1 || true)
wrong=$(grep -oE "incorrect offers: [0-9]+/[0-9]+" "$log" | head -1 | cut -d' ' -f3 || true)
summary="JUnit ${ok:-?} ok/${bad:-?} failed; golden wrong offers ${wrong:-?}"
case $rc in
  0) status success "build+STANDARD ok: $summary" ;;
  # An omitted editor tier is blocked, never a pass (AGENTS.md: unavailable GUI = STANDARD blocked). merge-gate.sh needs state
  # success, so a skipped tier stays unmerged until an isolated (Xvfb/container) run records success on this SHA.
  3) if grep -q "^EDITOR TIER: SKIPPED" "$log"; then status error "BLOCKED: editor tier not run (no isolated display): $summary"
     else status success "build+STANDARD ok except known focus check #21: $summary"; fi ;;
  *) status failure "build or STANDARD failed (exit $rc): $summary" ;;
esac
echo "local/standard for $sha: exit $rc; log $log"
if (( rc == 3 )) && grep -q "^EDITOR TIER: SKIPPED" "$log"; then exit 3; fi
exit $(( rc == 3 ? 0 : rc ))
