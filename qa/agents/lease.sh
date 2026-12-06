#!/usr/bin/env bash
# Execution lease for autonomous implementation sessions (hourly, independent cloud workers).
# One lease for the repository, stored as the git ref refs/leases/implementation on the remote. Every state change is a
# commit pushed with --force-with-lease against the exact SHA that was read, so git's ref update is the atomic
# compare-and-swap: of two overlapping acquire or takeover attempts exactly one push succeeds. No other service.
#
#   lease.sh acquire <session> [--issue N] [--phase TEXT]   take a free, handed-off or expired lease (or renew your own)
#   lease.sh heartbeat <session> [--issue N] [--phase TEXT] renew; refused if the lease was taken over or hit its cap
#   lease.sh release <session> done|handoff|blocked [--note TEXT]   give up ownership with the next action
#   lease.sh status                                          FREE|ACTIVE|INTERRUPTED|HANDOFF|BLOCKED|DONE plus details
#   lease.sh bench-active [dir]                              a benchmark process that is provably alive (not notes)
#   lease.sh prune-branches [--apply --session ID] [--keep BRANCH]  remove empty, closed-out cloud branches (ccr-*, claude/*)
#
# Exit codes: 0 ok; 3 lease held by another live session or lost race; 4 not the holder / hold cap reached; 5 remote
# unreachable; 2 usage. Environment: LEASE_REMOTE (origin), LEASE_TTL seconds per renewal (2700), LEASE_MAX_HOLD total
# seconds one session may hold (21600), LEASE_NOW epoch override (tests), LEASE_OPEN_PR_HEADS file of branch names with an
# open PR (tests; otherwise `gh api` is asked).
set -uo pipefail
REMOTE=${LEASE_REMOTE:-origin}
REF=refs/leases/implementation
TTL=${LEASE_TTL:-2700}
MAX_HOLD=${LEASE_MAX_HOLD:-21600}
now() { echo "${LEASE_NOW:-$(date -u +%s)}"; }
die() { echo "lease: $2" >&2; exit "$1"; }
EMPTY_TREE=$(git hash-object -t tree /dev/null)

remote_sha() {  # prints the SHA (or nothing when the ref does not exist); exit 5 on network failure
  local out; out=$(git ls-remote "$REMOTE" "$REF") || die 5 "remote $REMOTE unreachable"
  echo "${out%%[[:space:]]*}"
}
field() { sed -n "s/^$2=//p" <<<"$1" | head -1; }
body() { git fetch -q "$REMOTE" "$1" 2>/dev/null || die 5 "cannot fetch lease $1"; git log -1 --format=%B "$1"; }

# state: FREE | ACTIVE | INTERRUPTED | HANDOFF | BLOCKED | DONE
classify() {  # $1 = lease body or empty
  [[ -z "$1" ]] && { echo FREE; return; }
  local st; st=$(field "$1" state)
  case $st in
    released) case $(field "$1" reason) in handoff) echo HANDOFF;; blocked) echo BLOCKED;; *) echo DONE;; esac ;;
    active) if (( $(now) < $(field "$1" expires) )); then echo ACTIVE; else echo INTERRUPTED; fi ;;
    *) echo INTERRUPTED ;;
  esac
}
write() {  # write <old-sha-or-empty> <fields...>; pushes atomically; exit 3 if the ref moved
  local old=$1; shift
  local msg parent=() new
  msg=$(printf '%s\n' "$@")
  [[ -n "$old" ]] && parent=(-p "$old")
  new=$(GIT_AUTHOR_NAME=lease GIT_AUTHOR_EMAIL=lease@localhost GIT_COMMITTER_NAME=lease GIT_COMMITTER_EMAIL=lease@localhost \
        git commit-tree "$EMPTY_TREE" ${parent[@]+"${parent[@]}"} -m "$msg") || die 5 "cannot create lease commit"
  git push -q "$REMOTE" "$new:$REF" --force-with-lease="$REF:$old" 2>/dev/null \
    || die 3 "lost the race: the lease changed while updating (another session acted first)"
}

opts() { ISSUE=; PHASE=; NOTE=; while (( $# )); do case $1 in
    --issue) ISSUE=$2; shift 2;; --phase) PHASE=$2; shift 2;; --note) NOTE=$2; shift 2;; *) die 2 "unknown option $1";; esac; done; }

cmd_acquire() {
  local s=${1:?session id}; shift; opts "$@"
  local sha body state prev= t acquired; t=$(now); acquired=$t
  sha=$(remote_sha) || exit $?; body=; if [[ -n "$sha" ]]; then body=$(body "$sha") || exit $?; fi
  state=$(classify "$body")
  case $state in
    ACTIVE) if [[ $(field "$body" session) != "$s" ]]; then
              die 3 "ACTIVE: held by $(field "$body" session) until $(field "$body" expires) (issue ${ISSUE:-$(field "$body" issue)}); not starting a second implementation"
            fi; acquired=$(field "$body" acquired) ;;
    INTERRUPTED) [[ $(field "$body" session) == "$s" ]] && acquired=$(field "$body" acquired)  # same session: the hold cap keeps running
                 prev="took over interrupted $(field "$body" session) (last heartbeat $(field "$body" heartbeat), phase: $(field "$body" phase))" ;;
    HANDOFF|BLOCKED|DONE) prev="resumed from $state of $(field "$body" session): $(field "$body" note)" ;;
  esac
  (( t - acquired < MAX_HOLD )) || die 4 "hold cap of ${MAX_HOLD}s reached for $s; release with handoff, a new session continues"
  local exp=$((t+TTL)) cap=$((acquired+MAX_HOLD)); (( exp > cap )) && exp=$cap
  write "$sha" state=active session="$s" acquired="$acquired" heartbeat="$t" expires="$exp" issue="$ISSUE" phase="$PHASE" note="$prev"
  echo "ACQUIRED $s (was $state)${prev:+: $prev}"
}

cmd_heartbeat() {
  local s=${1:?session id}; shift; opts "$@"
  local sha body t=$(now)
  sha=$(remote_sha) || exit $?; [[ -n "$sha" ]] || die 4 "no lease; acquire first"
  body=$(body "$sha") || exit $?
  [[ $(field "$body" state) == active && $(field "$body" session) == "$s" ]] || die 4 "not the holder (state $(classify "$body"), session $(field "$body" session)); stop work and hand off what is pushed"
  (( t - $(field "$body" acquired) < MAX_HOLD )) || die 4 "hold cap of ${MAX_HOLD}s reached; release with handoff"
  local exp=$((t+TTL)) cap=$(( $(field "$body" acquired) + MAX_HOLD ))
  (( exp > cap )) && exp=$cap
  write "$sha" state=active session="$s" acquired="$(field "$body" acquired)" heartbeat="$t" expires="$exp" \
        issue="${ISSUE:-$(field "$body" issue)}" phase="${PHASE:-$(field "$body" phase)}" note="$(field "$body" note)"
  echo "RENEWED $s until $exp"
}

cmd_release() {
  local s=${1:?session id} reason=${2:?done|handoff|blocked}; shift 2; opts "$@"
  case $reason in done|handoff|blocked) ;; *) die 2 "reason must be done, handoff or blocked";; esac
  local sha body
  sha=$(remote_sha) || exit $?; [[ -n "$sha" ]] || { echo "no lease"; return 0; }
  body=$(body "$sha") || exit $?
  [[ $(field "$body" state) == active && $(field "$body" session) == "$s" ]] || die 4 "not the holder; nothing released"
  write "$sha" state=released session="$s" acquired="$(field "$body" acquired)" heartbeat="$(now)" expires=0 reason="$reason" \
        issue="${ISSUE:-$(field "$body" issue)}" phase="$(field "$body" phase)" note="$NOTE"
  echo "RELEASED $s ($reason)"
}

cmd_status() {
  local sha body; sha=$(remote_sha) || exit $?; body=; if [[ -n "$sha" ]]; then body=$(body "$sha") || exit $?; fi
  echo "$(classify "$body") session=$(field "$body" session) issue=$(field "$body" issue) heartbeat=$(field "$body" heartbeat) expires=$(field "$body" expires) phase=$(field "$body" phase) note=$(field "$body" note)"
}

# A benchmark counts as running only with a marker <dir>/*.running naming a live pid on this host (written by the
# benchmark driver). Notes in CURRENT.md or PROGRESS are history, never proof.
cmd_bench_active() {
  local dir=${1:-build/slowdb/bench} f pid host
  for f in "$dir"/*.running "$dir"/*/*.running; do
    [[ -f $f ]] || continue
    pid=$(sed -n 's/^pid=//p' "$f"); host=$(sed -n 's/^host=//p' "$f")
    if [[ -n $pid && $host == "$(hostname)" ]] && kill -0 "$pid" 2>/dev/null; then echo "ACTIVE $f pid=$pid"; return 0; fi
  done
  echo "NONE"; return 1
}

open_pr_heads() {
  if [[ -n ${LEASE_OPEN_PR_HEADS:-} ]]; then cat "$LEASE_OPEN_PR_HEADS"; return; fi
  local repo  # REST only (GraphQL is refused in cloud sessions): owner/name from the remote URL
  repo=$(git remote get-url "$REMOTE" | sed -E 's#^(https?://[^/]*/|git@[^:]*:|ssh://[^/]*/)##; s#\.git$##; s#^.*/([^/]+/[^/]+)$#\1#')
  [[ $repo == */* ]] || return 1
  gh api "repos/$repo/pulls?state=open&per_page=100" --jq '.[].head.ref'
}

# Removes only cloud-generated branches whose tip is already contained in the default branch (no unique commits), that
# have no open PR and are older than an hour by commit date (a heuristic; the lease-holder rule is what protects a new branch). Deletion is pinned to the SHA that was checked (a branch that moved is kept), only by the live lease holder.
cmd_prune() {
  local apply=0 keep= session=; while (( $# )); do case $1 in --apply) apply=1; shift;; --keep) keep=$2; shift 2;; --session) session=$2; shift 2;; *) die 2 "unknown option $1";; esac; done
  local base=${LEASE_BASE:-develop} heads b sha age lsha lbody
  if (( apply )); then  # deleting needs the live lease: no other implementation session can be mid-push (prune BEFORE release)
    [[ -n $session ]] || die 2 "--apply needs --session <id> of the live lease holder"
    lsha=$(remote_sha) || exit $?; [[ -n $lsha ]] || die 4 "no lease; acquire first"
    lbody=$(body "$lsha") || exit $?
    [[ $(classify "$lbody") == ACTIVE && $(field "$lbody" session) == "$session" ]] || die 4 "not the live lease holder; refusing to delete"
  fi
  git fetch -q "$REMOTE" "+refs/heads/*:refs/remotes/$REMOTE/*" || die 5 "fetch failed"
  heads=$(open_pr_heads) || die 5 "cannot list open pull requests; refusing to prune"
  while read -r sha ref; do
    b=${ref#refs/heads/}
    [[ $b == ccr-* || $b == claude/* ]] || continue
    [[ $b == "$keep" ]] && { echo "keep  $b (current session)"; continue; }
    grep -qxF "$b" <<<"$heads" && { echo "keep  $b (open PR)"; continue; }
    git merge-base --is-ancestor "$sha" "$REMOTE/$base" 2>/dev/null || { echo "keep  $b (unique commits)"; continue; }
    age=$(( $(now) - $(git log -1 --format=%ct "$sha") ))
    (( age >= ${LEASE_PRUNE_MIN_AGE:-3600} )) || { echo "keep  $b (younger than grace)"; continue; }
    if (( apply )); then ${LEASE_TEST_BEFORE_DELETE:+eval "$LEASE_TEST_BEFORE_DELETE"}  # test seam: simulates a push racing the delete
      git push -q "$REMOTE" --delete "$b" --force-with-lease="refs/heads/$b:$sha" 2>/dev/null && echo "pruned $b" || echo "KEPT $b (moved or delete refused)"; else echo "would prune $b"; fi
  done < <(git ls-remote --heads "$REMOTE")
}

c=${1:-}; shift || true
case $c in
  acquire) cmd_acquire "$@";; heartbeat) cmd_heartbeat "$@";; release) cmd_release "$@";; status) cmd_status;;
  bench-active) cmd_bench_active "$@";; prune-branches) cmd_prune "$@";;
  *) sed -n '2,17p' "$0"; exit 2;;
esac
