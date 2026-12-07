#!/usr/bin/env bash
# The only way an agent merges a pull request into develop. Checks, for the PR's current head SHA:
#   - target develop, issue-scoped branch name, linked issue ("Closes #N" or "Refs #N") that is still open; or the one
#     consolidated integration PR integration/<x.y.z> -> develop (AGENTS.md "Integration branch"), whose tracking
#     issue ("Refs #N") is still open and which is merged with a merge commit so the branches' history survives;
#     or a release PR develop -> main (RELEASING.md), which needs no issue link;
#   - tests: GitHub Actions "SQL Ghost QA" checks succeeded, or commit status local/standard is success
#     (qa/agents/local-gate.sh) while Actions is unavailable (#19);
#   - independent acceptance: commit status codex/acceptance is success on this SHA (qa/agents/codex-accept.sh), or an
#     APPROVED review on this SHA by the configured Codex reviewer login (CODEX_REVIEWER, default
#     chatgpt-codex-connector[bot]); a missing verdict is never approval;
#   - no CHANGES_REQUESTED review, no unresolved review thread, no open issue labeled "blocking" that names this PR;
#   - mergeable.
# Prints every failed condition. With --merge, squash-merges pinned to the checked SHA (a newer push aborts it).
#
#   qa/agents/merge-gate.sh <pr-number> [--merge]
set -euo pipefail
PR=${1:?usage: merge-gate.sh <pr-number> [--merge]} MERGE=${2:-}
CODEX_REVIEWER=${CODEX_REVIEWER:-chatgpt-codex-connector[bot]}
# CODEX_STATUS_CREATOR: the GitHub login Codex posts statuses with (a separate machine account, qa/agents/README.md).
# When set, a codex/acceptance status from any other account does not count; unset, any writer's status counts.
CODEX_STATUS_CREATOR=${CODEX_STATUS_CREATOR:-}
repo=$(gh repo view --json nameWithOwner --jq .nameWithOwner)
owner=${repo%/*} name=${repo#*/}
pr=$(gh pr view "$PR" --json headRefOid,headRefName,baseRefName,body,state,mergeable,title)
sha=$(jq -r .headRefOid <<<"$pr")
problems=()
fail() { problems+=("$1"); }

[[ $(jq -r .state <<<"$pr") == OPEN ]] || fail "PR is not open"
base=$(jq -r .baseRefName <<<"$pr") head=$(jq -r .headRefName <<<"$pr") issue=release
if [[ "$base" == main && "$head" == develop ]]; then
  : # release PR (RELEASING.md step 4): no issue link; tests and Codex acceptance of the release evidence still required
else
  [[ "$base" == develop ]] || fail "target is not develop (only develop -> main release PRs may target main)"
  [[ "$head" =~ ^(feat|fix|perf|docs|audit|test|refactor|chore)/[0-9]+-[a-z0-9-]+$ || "$head" =~ ^integration/[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "branch is not <type>/<issue>-<description> or integration/<x.y.z>"
  issue=$(jq -r .body <<<"$pr" | grep -oiE '(closes|fixes|resolves|refs) #[0-9]+' | head -1 | grep -oE '[0-9]+' || true)
  if [[ -z "$issue" ]]; then fail "no linked issue (Closes #N or Refs #N)"
  elif [[ $(gh issue view "$issue" --json state --jq .state 2>/dev/null) != OPEN ]]; then fail "linked issue #$issue is not open"; fi
fi
[[ $(jq -r .mergeable <<<"$pr") == MERGEABLE ]] || fail "not mergeable ($(jq -r .mergeable <<<"$pr"))"

statuses=$(gh api "repos/$repo/commits/$sha/statuses?per_page=100" --jq '[.[] | {context, state, creator: .creator.login}]')
status_of() { # newest status of a context (the API lists newest first), optionally only from one creator
  jq -r --arg c "$1" --arg who "${2:-}" '[.[] | select(.context == $c and ($who == "" or .creator == $who))][0].state // "missing"' <<<"$statuses"
}
checks=$(gh api "repos/$repo/commits/$sha/check-runs" --jq '[.check_runs[] | select(.name == "regression") | .conclusion]')
if [[ $(jq -r 'length' <<<"$checks") -gt 0 ]]; then
  [[ $(jq -r 'all(. == "success")' <<<"$checks") == true ]] || fail "GitHub Actions regression is not successful"
else
  [[ $(status_of local/standard) == success ]] || fail "tests: local/standard is $(status_of local/standard) on $sha (run qa/agents/local-gate.sh $PR)"
fi

reviews=$(gh api "repos/$repo/pulls/$PR/reviews" --jq '[.[] | {user: .user.login, state, commit_id}]')
codex_status=$(status_of codex/acceptance "$CODEX_STATUS_CREATOR")
codex_review=$(jq -r --arg u "$CODEX_REVIEWER" --arg s "$sha" '[.[] | select(.user == $u and .commit_id == $s)] | last | .state // "none"' <<<"$reviews")
if [[ "$codex_status" == failure || "$codex_review" == CHANGES_REQUESTED ]]; then fail "Codex requested changes on $sha"
elif [[ "$codex_status" != success && "$codex_review" != APPROVED ]]; then fail "no Codex acceptance on $sha (status $codex_status, review $codex_review)"; fi
[[ $(jq -r '[.[] | select(.state == "CHANGES_REQUESTED")] | length' <<<"$reviews") -eq 0 ]] || fail "a review requests changes"

unresolved=$(gh api graphql -f query='query($o:String!,$n:String!,$p:Int!){repository(owner:$o,name:$n){pullRequest(number:$p){reviewThreads(first:100){nodes{isResolved}}}}}' \
  -f o="$owner" -f n="$name" -F p="$PR" --jq '[.data.repository.pullRequest.reviewThreads.nodes[] | select(.isResolved | not)] | length')
[[ "$unresolved" -eq 0 ]] || fail "$unresolved unresolved review thread(s)"
blocking=$(gh issue list --state open --label blocking --search "#$PR in:body" --json number --jq '[.[].number] | join(",")')
[[ -z "$blocking" ]] || fail "open blocking finding(s): #$blocking"

if (( ${#problems[@]} )); then
  echo "MERGE GATE FAILED for PR #$PR at $sha:"; printf '  - %s\n' "${problems[@]}"; exit 1
fi
echo "MERGE GATE PASSED for PR #$PR at $sha (issue #$issue)"
if [[ "$MERGE" == --merge ]]; then
  if [[ "$head" == integration/* ]]; then gh pr merge "$PR" --merge --match-head-commit "$sha"  # keeps the branches' commits; the branch is deleted after the issues are verified
  elif [[ "$issue" == release ]]; then gh pr merge "$PR" --squash --match-head-commit "$sha"  # never delete develop
  else gh pr merge "$PR" --squash --delete-branch --match-head-commit "$sha"; fi
  echo "merged $sha"
fi
