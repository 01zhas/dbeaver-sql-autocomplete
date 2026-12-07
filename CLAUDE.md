# Claude Code project instructions

Read [AGENTS.md](AGENTS.md) as the authoritative project instructions; the owner's explicit instructions override them. Start each session with [CURRENT.md](qa/3.0/CURRENT.md), [QUEUE.md](qa/3.0/QUEUE.md) and the active section of [HANDOFF.md](qa/3.0/HANDOFF.md). Load other documentation and code only when needed. Keep CURRENT within 50 lines; detailed evidence belongs in PROGRESS.

Apply Resource-Efficient Development: FAST after individual changes, STANDARD after a functional package, and the complete RELEASE gates before an RC. Use the production JAR/classes and the existing lightweight SWT/JFace editor during ordinary development; it is not an installed-DBeaver test. The owner's temporary exception skips intermediate P2 packaging and local installation, not final integration, rollback, OSGi, JDBC, performance, mutation or soak gates.

Use RTK explicitly for supported high-output commands where installed; verify hooks rather than assuming Codex hooks apply to Claude Code. Preserve errors and exit status; retain full logs outside model context. Reuse dependencies and current verified artifacts, never a stale production JAR. See [RTK.md](RTK.md), [.agents/skills/SOURCES.md](.agents/skills/SOURCES.md), and the skills named in AGENTS.md. Do not reinstall tooling without need.

## Skills and tooling (Claude Code)

Keep Ponytail (full), Caveman (full; chat only, never in code, commits or docs), Karpathy Guidelines and RTK active for every session. The vendored skills are registered for Claude Code as symlinks in `.claude/skills/` pointing to `.agents/skills/`; do not copy or re-download them. If the skills do not load automatically, read the original `SKILL.md` files and follow them. Priority: owner's requirements, correctness, security, release gates, then resource savings and skill rules.

No RTK hook is installed for Claude Code (`rtk` reports "No hook installed"); prefix high-output commands explicitly, e.g. `rtk test ./test.sh fast X`. RTK 1.3.0 for macOS arm64 is installed at `~/.local/bin/rtk` from the official release, verified with the GitHub release digest. The owner's macOS machine uses the Homebrew `openjdk@21` keg, the installed `/Applications/DBeaver.app` plugins as read-only build input, SQLite JDBC 3.49.1.0 at `~/.cache/sqlghost/` (checksum from HANDOFF) and `QA_PYTHON=/usr/bin/python3` (the Python.framework `python3` produces no output there):

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@21 PATH="/opt/homebrew/opt/openjdk@21/bin:$HOME/.local/bin:$PATH"
export DBEAVER_PLUGIN_DIR=/Applications/DBeaver.app/Contents/Eclipse/plugins SQLITE_JAR=$HOME/.cache/sqlghost/sqlite-jdbc-3.49.1.0.jar QA_PYTHON=/usr/bin/python3
```

Use existing DBeaver, Eclipse, JFace, SWT and project APIs; avoid new frameworks, redundant wrappers, LLMs and external inference. Preserve semantic validation, privacy, responsiveness, user data, frozen baselines and release evidence. Do not force-close DBeaver with potentially unsaved work. Follow AGENTS.md "Mandatory GitHub checkpoints" after every completed task: targeted tests, commit, update CURRENT, push (code through an issue branch and pull request; checkpoints, evidence and documentation directly to `develop`) and verify the remote ref; push marked WIP before running out of usage or context; never force-push. beta prereleases and their merges into `main` are pre-authorized per AGENTS.md "Continuous beta releases"; do not publish a stable release, make other merges, change the license or perform destructive operations without the owner's explicit approval. Issue #19 (GitHub Actions billing) is deferred: do not investigate or retry it.

Every defect, regression, limitation or reproducible unexpected behavior that is not fully resolved in the current task must become a GitHub Issue immediately (after a duplicate search), per AGENTS.md "Track every unresolved defect in GitHub Issues". Notes in chat, logs, PROGRESS or release notes do not count.

## Branches

Per AGENTS.md "Branches and repository hygiene": permanent branches are only `main`, `develop` and `gh-pages`. Code changes go through issue branches (`fix/<issue>-<description>` etc.) and pull requests to `develop`, reused per issue and deleted after merge. Durable research and audits go into `qa/research/`, `qa/audit/` and `qa/architecture/`, never into long-lived branches. Archive unique work as `archive/<branch>` tags before deleting a branch.

## Roles and review

Per AGENTS.md "Roles and review": Claude implements (backlog, regression tests, remediation of Codex findings, verified betas); Codex independently audits, reviews pull requests and records acceptance on the exact head SHA. Claim an issue with `claimed: claude`, open a PR to `develop` labeled `review: codex`, run `qa/agents/local-gate.sh <pr>`, and merge only with `qa/agents/merge-gate.sh <pr> --merge`; never record Codex's verdict or approve your own work (the hook `qa/agents/claude-guard.sh` blocks it). A missing review is not approval. Setup and cloud environment: [qa/agents/README.md](qa/agents/README.md), `bash qa/cloud/setup.sh`.

## Autonomous Execution Policy

Per AGENTS.md "Autonomous Execution Policy": resolve issues, decide within acceptance criteria, implement, test, commit, push, register defects, publish verified betas, close released issues and move to the next task without asking. Reports are informational; never end a turn asking whether to continue authorized work; switch to another issue when blocked. Ask only for destructive operations, paid services, private data access, stable releases or other decisions outside this authorization.

GUI testing (AGENTS.md "Autonomous isolated testing" and "Batched manual GUI acceptance"): automated GUI testing in dedicated, disposable DBeaver instances is permanently authorized without owner participation. This covers Xvfb or other headless displays, containers, and SSH instances the owner explicitly provides: launch and drive them, take screenshots, install and roll back plug-ins, use synthetic databases, and measure latency, memory and CPU. Never control the owner's desktop, mouse or keyboard, and never touch the owner's DBeaver, production data, credentials or history. Never change host settings without authorization, and never use paid cloud resources without approval. Docker Desktop, the Docker CLI and Docker Compose are authorized for isolated test containers, networks, volumes, Xvfb, and PostgreSQL, MySQL and StarRocks. Docker Desktop may be restarted when no unrelated workload is interrupted. Never delete unrelated Docker resources; label the project's own with `dev.sqlghost.test=1`. Checks that cannot be automated in isolation are batched for the owner in `qa/3.0/MANUAL-ACCEPTANCE*.md`. States: Implementation complete → Automated tests passed → Automated acceptance passed (isolated) / Pending owner GUI acceptance → Acceptance passed → Released. A stable release always needs explicit owner approval. No paid code signing (#20).

## Codex review feedback loop

Per AGENTS.md "Codex review feedback loop" (permanent): read ALL Codex feedback (inline comments, threads, PR comments, review verdicts) on every open PR at session start, before picking a task, after each push, before freeze and before merge or release; fix valid findings with a regression test, reply with the commit SHA and evidence, request `@codex review`; acceptance must name the current head SHA; never resolve threads or merge around a valid finding.
