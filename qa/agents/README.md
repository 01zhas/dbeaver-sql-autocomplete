# Autonomous development and independent review

Claude Code implements; Codex audits and accepts; GitHub (issues, labels, pull requests, commit statuses) is the only coordination record. Rules: [AGENTS.md](../../AGENTS.md) "Roles and review" and "Review guidelines". Codex's checklist: [CODEX.md](CODEX.md).

| Piece | File | Who runs it |
|---|---|---|
| Environment (Linux, x86_64/aarch64) | [qa/cloud/setup.sh](../cloud/setup.sh), then `. build/cloud-env.sh` | both, once per machine |
| Capability check | [qa/cloud/verify.sh](../cloud/verify.sh) `[--isolated] [--slowdb]` | both |
| Test evidence on a PR's head SHA | [local-gate.sh](local-gate.sh) `<pr>` → status `local/standard` | Claude |
| Independent verdict on a PR's head SHA | [codex-accept.sh](codex-accept.sh) `<pr> accept\|reject "<summary>"` → status `codex/acceptance` | Codex only |
| Execution lease, heartbeat, handoff, stale-branch pruning | [lease.sh](lease.sh) `acquire\|heartbeat\|release\|status\|prune-branches\|bench-active` | Claude, every session |
| Merge | [merge-gate.sh](merge-gate.sh) `<pr> [--merge]` | Claude |
| Role guard | [claude-guard.sh](claude-guard.sh) via [.claude/settings.json](../../.claude/settings.json) | Claude Code hook |
| CI (once Actions works, #19) | [.github/workflows/qa.yml](../../.github/workflows/qa.yml) job `regression`; [p2-smoke.yml](../../.github/workflows/p2-smoke.yml) per release | GitHub |

Labels: `claimed: claude` (informational; the execution lease below is the lock), `review: codex` (PR awaits audit), `audit finding` (found by Codex), `blocking` (must be fixed before merge or release).

## Environment capabilities

`qa/cloud/setup.sh` installs, pinned by SHA-256: Temurin JDK 21.0.13.1+2, DBeaver CE 26.2.4 (build input and isolated-instance image), SQLite JDBC 3.49.1.0, PostgreSQL JDBC 42.7.14, DBeaver's driver cache for isolated instances (`qa/isolated/maven-cache.lock`, checked against Maven Central), and with root or sudo: Xvfb, xdotool, GTK, Python 3, jq, git, gh, Docker CLI. It ends with a report of what the machine can run.

| Gate | Needs | Claude Code cloud | Codex cloud | Linux machine with Docker |
|---|---|---|---|---|
| Build, FAST, Python unit tests, packaging | JDK, DBeaver plug-ins | yes | yes | yes |
| STANDARD (lightweight SWT editor) | Xvfb, GTK | if the image allows apt | if the image allows apt | yes |
| Installed DBeaver (`qa/isolated`), offline and upgrade checks | Docker daemon | not expected | not expected | yes |
| Slow databases (`qa/slowdb`: PostgreSQL, MySQL, StarRocks, Toxiproxy) | Docker daemon | not expected | not expected | yes (StarRocks blocked, #104) |
| Windows, macOS installs | runners | no | no | GitHub Actions `p2-smoke.yml` once #19 is fixed |

Hosted agent sandboxes usually have no Docker daemon; there `verify.sh` reports isolated and slow-database gates as UNAVAILABLE, and those checks run on a Docker host (today the owner's Mac through `qa/isolated`, or any Linux machine or VM the owner provides). Nothing is reported as passed that did not run. The macOS development setup (CLAUDE.md) keeps working unchanged.

## Owner setup (once)

1. **Claude Code cloud environment** (claude.ai/code → Environments, or a Claude Code session on any Linux machine): repository `01zhas/dbeaver-sql-autocomplete`; setup script `bash qa/cloud/setup.sh`; network access allowing github.com, objects.githubusercontent.com, repo.maven.apache.org and api.adoptium.net (or full). Start sessions with the prompt in "Worker prompts" below.
2. **Codex** (chatgpt.com/codex → Settings): connect the GitHub repository; create an environment with setup script `bash qa/cloud/setup.sh`; turn on **Code review** for the repository so that a PR comment `@codex review` (or automatic review, if you enable it) produces a review.
3. **Codex's verdict identity** — choose one:
   - *Preferred, enforceable:* create a free GitHub machine account for Codex (for example `<you>-codex`), invite it with **Write** access, create a fine-grained token for it limited to this repository with *Commit statuses: write*, *Pull requests: write*, *Issues: write*, *Contents: read*, and give it to Codex's environment as `GH_TOKEN` (an environment variable; Codex secrets are only available to setup scripts). Then set `CODEX_STATUS_CREATOR=<that login>` for Claude's sessions (environment variable), so `merge-gate.sh` accepts only that account's `codex/acceptance`.
   - *Minimal:* no token; Codex's verdict is its GitHub review. `merge-gate.sh` accepts an **Approve** review from `chatgpt-codex-connector[bot]` on the head SHA (override with `CODEX_REVIEWER`). If Codex only comments without approving, merges stay blocked; use the preferred option.
4. **Branch protection for `develop`** after step 3 works (the pilot in `qa/3.0/evidence/autonomy-bootstrap-2026-12-06.md` shows the state): require a pull request and the status checks `local/standard` and `codex/acceptance` (Settings → Branches → `develop`, or ask Claude to apply it with the API). Until then the gate is enforced by `merge-gate.sh` and the Claude hook, not by GitHub.
5. **GitHub Actions (#19)**: GitHub → Settings → Billing and plans → resolve the payment or spending-limit lock (a public repository's standard runners are free; the lock is account-level). Then run the `SQL Ghost QA` workflow once from the Actions tab, and add `regression` as a required check for `develop` and `main`. Until then `local/standard` stands in for it.
6. Optional: a Linux machine or VM with Docker that Claude or Codex may use over SSH, for the installed-DBeaver and slow-database gates in the cloud.

No step needs a paid API. Stable releases still need your explicit approval.

## Worker prompts

**Claude (implementation, hourly):** "Follow AGENTS.md 'Roles and review'. Run `qa/agents/lease.sh acquire <session-id>`; if it exits 3 report the live holder and stop. Otherwise recover state (`lease.sh status` note, qa/3.0/CURRENT.md, PRs labeled `review: codex`), answer open Codex findings first, then the next actionable issue, heartbeating every 15 minutes, until the stop condition or low resources. Finish with `lease.sh release <session-id> done|handoff|blocked --note <next action>` and `lease.sh prune-branches --apply --session <id> --keep <your branch>` (prune first, then release)."

**Codex (audit):** "Follow qa/agents/CODEX.md. Audit every open PR labeled `review: codex` and record a verdict on its head SHA; if none, run a system audit within the existing backlog. Do not implement production code."

## Stop and recovery

- Stop: AGENTS.md "Roles and review" — no actionable issue, no open finding or review thread. To stop agents at any time: run `lease.sh release <id> blocked` (or let a lease lapse) and pause the schedule; nothing is merged without the gate.
- Leases: the lock is the git ref `refs/leases/implementation`, updated only by compare-and-swap push (`--force-with-lease` on the SHA that was read), so overlapping hourly runs cannot both own it. TTL 45 min (`LEASE_TTL`), renewed by heartbeat, total cap 6 h (`LEASE_MAX_HOLD`). States: FREE, ACTIVE (live holder: others stop), INTERRUPTED (expired without release: next session takes over and resumes the pushed work, the old holder's late heartbeat is refused), HANDOFF and BLOCKED (released with a note), DONE. An open PR is pending review or resumable work, not a lock. A worst-case crash delays the next hourly run by at most one TTL; the run after it takes over.
- Branches: `lease.sh prune-branches` deletes only remote `ccr-*`/`claude/*` branches that are fully contained in `develop`, have no open PR, are older than an hour (commit date, a heuristic), are not the caller's, and are deleted pinned to the checked SHA only by the live lease holder (so run it before `release`); it fails closed when open PRs cannot be listed. Dry run without `--apply`.
- Benchmarks: `lease.sh bench-active` is true only for a `*.running` marker (`pid=`, `host=`) with a live pid on this host; notes are not evidence. The benchmark driver should write the marker (follow-up, not edited while a run is in progress).
- Recovery: an interrupted session left its work on its branch or as a WIP commit; the next session resumes from the lease note, `qa/3.0/CURRENT.md` and the open PRs.
- Undo a bad merge: revert commit through a normal PR (never force-push); a published release is never overwritten, a fix ships as the next beta.
