#!/usr/bin/env bash
# CODEX ONLY. Records Codex's independent verdict on a pull request's exact head commit: commit status
# "codex/acceptance" (success = accepted, failure = changes required) plus a PR comment with the summary. Claude must
# never run this (AGENTS.md "Roles and review"; blocked by the Claude Code hook in .claude/settings.json).
#
#   qa/agents/codex-accept.sh <pr-number> accept|reject "<summary: what was verified, findings>"
#
# Acceptance is bound to the SHA: any later push needs a new verdict. Accept only when every acceptance criterion of
# the linked issue is verified and no blocking finding remains open.
set -euo pipefail
PR=${1:?usage: codex-accept.sh <pr> accept|reject "<summary>"} VERDICT=${2:?accept|reject} SUMMARY=${3:?summary required}
repo=$(gh repo view --json nameWithOwner --jq .nameWithOwner)
sha=$(gh pr view "$PR" --json headRefOid --jq .headRefOid)
case "$VERDICT" in accept) state=success label="Accepted" ;; reject) state=failure label="Changes required" ;; *) exit 2 ;; esac
gh api -X POST "repos/$repo/statuses/$sha" -f state="$state" -f context=codex/acceptance \
  -f description="$(printf '%s' "$label: $SUMMARY" | cut -c1-138)" >/dev/null
gh pr comment "$PR" --body "**Codex independent audit — $label** for \`$sha\`

$SUMMARY"
[[ "$VERDICT" == accept ]] && gh pr edit "$PR" --remove-label "review: codex" >/dev/null 2>&1 || true
echo "codex/acceptance=$state on $sha"
