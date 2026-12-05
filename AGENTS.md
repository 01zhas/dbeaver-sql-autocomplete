# Repository instructions

Preserve existing user changes and release evidence. Keep release gate criteria intact. A prerelease does not imply stable readiness. Beta prereleases and the merges into `main` that they need are pre-authorized under "Continuous beta releases" below; a stable release and any other merge require explicit owner approval.

## Definition of Done

1. Run targeted tests for the change.
2. Run `./test.sh standard`.
3. Commit the completed change.
4. Push the commit to GitHub and verify the remote ref.
5. Build a P2 test archive with a distinct bundle version. Reuse a frozen archive when its exact bytes are explicitly required.
6. Back up the previous working local application or plugin and its P2 configuration for rollback.
7. Install the new plugin into the user's `DBeaver Extensions.app`. If the installed JAR already matches the intended candidate, verify it in place.
8. Verify the installed version, JAR SHA-256 and runtime activation. Check that the runtime resolved the candidate JAR.
9. Preserve the workspace, connections, preferences and learning history.
10. Provide manual testing scenarios along with the result and any blockers.

### Temporary 3.0 development exception

The owner has approved skipping intermediate P2 packaging and installation into DBeaver during 3.0 development. Run targeted and standard checks as appropriate, commit, push, and record evidence in `qa/3.0/PROGRESS.md`. Before an RC is declared ready for independent audit, build its uniquely versioned P2 archive, preserve rollback, and perform the installation, checksum, OSGi, JDBC, native-editor and platform checks in a suitable DBeaver environment. A lightweight editor is not installed-DBeaver evidence.

Never force-close DBeaver when SQL documents may contain unsaved edits. If a normal restart needs the user's help, report the blocker. Restore the previous working app or plugin if installation fails. Use a disposable workspace for runtime probes. Keep private SQL, credentials and raw private QA evidence out of public commits and release assets.

## Mandatory GitHub checkpoints (permanent owner requirement)

After every completed independent change or functional task: run the appropriate targeted tests, commit with a descriptive message, update the compact `qa/3.0/CURRENT.md`, push immediately to `develop`, and verify with `git ls-remote origin refs/heads/develop` that the remote has the commit. Do not keep several completed tasks only locally or postpone pushes to the end of a session or release. When usage, context or resources run low, commit recoverable work as clearly marked WIP, push it, record which checks passed and which are unverified, and record the next executable action; never present WIP as a completed package. Never force-push or rewrite remote history. Never commit credentials, private SQL, learned literal values, private databases, user workspaces, caches or unnecessary binaries.

## Branches and repository hygiene (owner order 2026-12-05, permanent)

- Exactly three permanent branches: `main` (stable releases only, squash-merged from `develop`), `develop` (development, integration, betas and RC preparation; the default target of work and pushes) and `gh-pages` (website, P2 update sites, download statistics). No permanent branches per product version, research or audit. Version history is immutable tags (`vX.Y.Z`, `vX.Y.Z-beta.N`) and GitHub Releases; never delete or move a release tag.
- Temporary branches only when a change needs review or isolation, always tied to an issue: `feat/`, `fix/`, `perf/`, `docs/`, `audit/`, `test/`, `refactor/` or `chore/` + `<issue>-<description>`, for example `fix/101-provider-probe-window`. Reuse an existing branch for the same issue instead of opening another. State its purpose and removal condition in the PR.
- Keep PRs focused and independently reviewable. After integration the branch is deleted (GitHub deletes merged PR branches automatically; delete abandoned ones after preserving their content).
- Durable knowledge lives in the repository, never in a branch: experiments and research evidence in `qa/research/`, independent audits in `qa/audit/`, ADRs in `qa/architecture/`, isolated test infrastructure in `qa/isolated/`, release evidence in `qa/3.0/evidence/`. Keep existing evidence paths stable.
- Before deleting any branch, compare its content (not only ancestry) with `develop` and `main`; preserve unique work by merging it or with an annotated tag `archive/<branch>`. Never delete a branch with unpreserved work or one used by a running process. Never force-push or rewrite shared history.
- `main`, `develop` and `gh-pages` are protected against deletion and force pushes (no required checks while Actions is unavailable, #19). Stable releases still need the owner's explicit approval.
- Periodically (at least at each release) list remote branches and worktrees, and report any temporary branch older than its purpose or with unintegrated unique work.

## Track every unresolved defect in GitHub Issues (permanent owner requirement)

Any defect, regression, technical limitation or reproducible unexpected behavior found during any activity (development, automated or manual testing, GIF or screenshot work, benchmarking, installation, migration, documentation, research, review, audit) that is not completely resolved in the current task gets a GitHub Issue at once, after searching for duplicates. Chat, logs, scratchpads, PROGRESS, release notes and known-limitations sections are not a tracker; they may link the issue. Write issues in English with: title, observed and expected behavior, reproduction steps, affected version and commit, environment, evidence, user impact, severity, acceptance criteria, verification status and suggested next investigation. Label the kind: confirmed defect (`bug`), suspected problem (`question`), intentional limitation, feature request (`enhancement`) or infrastructure blocker (`infrastructure`). Never fabricate evidence. Report security vulnerabilities privately (GitHub security advisory), not in public issues. Close an issue only after its acceptance criteria are met, the change is pushed and verified; say whether the fix is only in development or in a published release.

@RTK.md

## Continuous beta releases (owner order 2026-12-04)

GitHub Issues are the primary backlog. Refresh open issues and comments before each task. For each issue: read requirements and acceptance criteria, verify the current code, reproduce, make the minimum fix, add regression tests, verify, commit, push, comment with evidence, ship it in the next beta, then close it as completed once every acceptance criterion is met and the fix is published. Track status with labels (backlog, in progress, implemented awaiting verification, verified awaiting release, blocked, completed and released). Close only genuinely resolved issues; blocked, partial and rejected work stays open or is closed with the matching reason. A closing comment gives the solution, commit SHA, test evidence, release version and URL and remaining limitations.

Publish coherent packages of verified changes as sequential prereleases of the next milestone version (`v3.0.1-beta.1`, `-beta.2`, …; no further 3.0.0 betas) without asking for approval each time. For each beta: STANDARD on the exact candidate; the relevant installed and integration checks that the environment allows (disclose the rest); no known critical correctness, privacy, installation or data-loss defect; OSGi version ordering preserved; P2 ZIP and checksums; merge into `main` through the normal PR path respecting branch protection; GitHub prerelease; public beta P2 channel through `packaging/release.py`; verify hosted artifacts and the in-place update path; CHANGELOG and release notes listing resolved issues and disclosing unavailable CI and incomplete stable gates; README only for changed capabilities. Never overwrite a published artifact, never publish experiments or incomplete implementations, never publish stable without separate owner approval. After a beta, close the completed issues and continue the loop; do not wait for owner acceptance. Issue #19 (Actions billing lock) is deferred: do not investigate or retry it, use local tests and the manual publication script, never fake CI results.

## Autonomous Execution Policy (owner order 2026-12-04)

Standing authorization, without asking first: select and resolve actionable GitHub Issues; make reasonable technical and UX decisions within their acceptance criteria; implement, test, refactor, commit and push; register newly discovered defects; publish verified beta releases; close completed and released issues; proceed immediately to the next task. Progress reports are informational, not approval checkpoints. Never end a turn by asking whether to proceed with already authorized work; execute it. If a task is blocked, switch to another actionable issue automatically. Ask for owner input only for a consequential decision outside this authorization: destructive operations, paid services, access to private data, stable release publication (and the other limits in this file and CLAUDE.md, such as license changes and the owner's DBeaver).

## Ownership (owner order 2026-12-04, final Codex handoff)

Claude Code owns the entire actionable GitHub backlog, including the packages Codex transferred: PR #49 (#7 lazy metadata), PR #46 (#44 multiline Ghost Text), PR #48 (#27 installed completion benchmark), PR #47 (#28 SQL snippets), and #21 and #22. Codex has stopped active development; do not wait for it. Handoff evidence and the integration order (#49, #46, #48, #47) are in [qa/3.0/CODEX-HANDOFF.md](qa/3.0/CODEX-HANDOFF.md). Transferred branches may be modified, rebased by merge (never force-pushed), completed and integrated once verified. Never blindly merge an unfinished experiment: opt-in experimental features keep their flags until their acceptance criteria pass.

## Batched manual GUI acceptance (owner order 2026-12-04, supersedes earlier GUI-testing orders)

The owner's own desktop and DBeaver are off-limits: never request screen control or Computer Use, never take control of the owner's screen, mouse or keyboard, and never launch or modify the owner's personal DBeaver. Interactive checks that cannot be automated in an isolated instance (see "Autonomous isolated testing") remain the owner's. Continue autonomously with implementation, unit/integration/regression/mutation tests, headless and automated SWT/OSGi tests where possible, screen-free benchmarks, code review, packaging and documentation; pending manual checks never stop development.

Accumulate every pending manual check in [qa/3.0/MANUAL-ACCEPTANCE.md](qa/3.0/MANUAL-ACCEPTANCE.md). Each test has an ID, related issue/PR, required build version, preconditions and fixture database, exact SQL to paste, step-by-step keyboard and mouse actions, expected behavior, failure conditions and a PASS / FAIL / BLOCKED field. Consolidate overlapping tests. When the actionable batch is implemented: prepare one integrated acceptance candidate, run all automated tests, package it, give installation/update instructions, present the checklist, let the owner run it in one session, then process the results, fix defects and prepare targeted retests.

Status vocabulary: Implementation complete → Automated tests passed → Pending owner GUI acceptance → Acceptance passed → Released. Never report a manual test as passed, close an unverified issue or bypass a mandatory release gate. Signing: no paid certificates; unsigned betas with documented trust prompt and SHA-256 verification (#20).

## Autonomous isolated testing (owner order 2026-12-04, permanent)

The agent may programmatically control dedicated, disposable DBeaver test instances without the owner's participation:
- launch, restart and terminate them;
- drive test editors: typing, shortcuts and completion acceptance;
- inspect SWT/JFace widgets, editor state, popups and focus, and capture screenshots of the instance;
- install, update, uninstall and roll back plug-ins inside them;
- create synthetic databases and large catalogs;
- collect performance, memory, CPU, JDBC and UI-latency measurements;
- run automated acceptance tests.

Allowed environments are Linux Xvfb or other headless displays, containers, and dedicated Linux instances, including one reached over SSH when the owner explicitly provides it.

Restrictions:
- Never control the owner's personal desktop, mouse or keyboard, and never interact with the owner's personal DBeaver.
- Never access production databases, credentials, connections or SQL history.
- Do not change host system settings without authorization.
- Docker Desktop, the Docker CLI and Docker Compose are authorized for isolated testing (owner order 2026-12-04). The agent may create and manage dedicated test containers, networks, volumes, Linux/Xvfb environments and PostgreSQL, MySQL and StarRocks instances. Docker Desktop may be restarted when that does not interrupt unrelated running workloads. Never delete unrelated Docker resources; label the project's own with `dev.sqlghost.test=1`.
- Keep every simulated interaction inside the isolated environment.
- Do not provision paid cloud resources without approval.

Prefer established automation tools and the existing test infrastructure (`tests/ui/SwtLifecycleProbe.java`, the acceptance scripts).

An automated check that passed in an isolated instance on the exact artifact counts as automated acceptance; record it as "Automated acceptance passed (isolated)", with the artifact SHA-256 and the evidence. Publishing a stable release still requires the owner's explicit approval.

## Agent workflow

- Resource-Efficient Development: on resume read `qa/3.0/CURRENT.md`, the relevant queue item in `qa/3.0/QUEUE.md`, and only the affected code. Architecture is in `qa/3.0/ARCHITECTURE.md`, decisions in `qa/3.0/DECISIONS.md`, and detailed evidence in `qa/3.0/PROGRESS.md`. Keep `CURRENT.md` within 50 lines.
- FAST after a change: compile production from source with `./build.sh`, then run `QA_JAR=build/sql-ghost-text-experimental.jar ./test.sh fast TestClass`. Multiple class names are supported. `QA_CLASSES` may point to verified current compiled production classes. Never reuse a stale JAR or classes after source changes; no general incremental Java compiler is assumed.
- STANDARD after a functional package: `./test.sh standard` runs headless checks and the lightweight SWT/JFace editor. Set `DISPLAY` or start Xvfb; unavailable GUI means STANDARD is blocked, not passed. `./test.sh editor` runs the editor tier alone. `DBEAVER_PLUGIN_DIR` can point to retained DBeaver/Eclipse JARs without a full application; `DBEAVER_DIR` remains supported.
- RELEASE before an RC: full DBeaver installation and P2/OSGi/JDBC/native-editor/platform checks, performance, memory, mutation, soak and all existing release gates. Do not treat headless or lightweight-editor results as installed-DBeaver evidence.
- Keep full logs outside model context and inspect short summaries; use RTK for supported commands, preserving failures and exit status. Reuse libraries and test builds only when their source identity is known. Record measured resource use and disclose unavailable baseline data; do not infer token savings from output truncation.
- At the start of each session, read and apply `.agents/skills/ponytail/SKILL.md`, `.agents/skills/karpathy-guidelines/SKILL.md`, and `.agents/skills/caveman/SKILL.md`. Caveman defaults to `full`; keep technical facts, commands, paths, errors, and safety information clear and exact. The user's explicit instructions override these skills.
- For development, make the smallest complete change and touch only files required by the task. Reuse existing project code and DBeaver, Eclipse RCP, JFace, or SWT APIs before introducing classes, factories, or wrappers. Inspect relevant completion APIs and `plugin.xml` extension points when applicable; do not assume a particular API exists in the installed version.
- Use RTK for supported high-output commands: `rtk rg` / `rtk find`, `rtk git diff` / `rtk git log`, `rtk test`, and RTK's build-tool wrappers. Preserve exit status and test evidence. If RTK is missing, install the pinned user-level binary using `.agents/skills/SOURCES.md`; if installation is unavailable, a command is unsupported, or a filter omits needed evidence, use the native command and report the limitation. Do not hide failures. See `RTK.md` and `.codex/hooks.json` for Codex CLI integration.

## Project quick reference

SQL Ghost Text is a local Java 21 DBeaver/Eclipse plugin. `META-INF/MANIFEST.MF` declares the bundle version and dependencies; `plugin.xml` declares extensions; production sources are in `src/dev/sqlghost/`. The tested baseline is DBeaver CE 26.2.4. The root build uses `build.sh` and `packaging/package.py`; `tests/integration/pom.xml` is for integration tests rather than the plugin build.

Quick build: `DBEAVER_DIR=/path/to/dbeaver ./build.sh`. Standard checks: `DBEAVER_DIR=/path/to/dbeaver SQLITE_JAR=/path/to/sqlite-jdbc.jar rtk test ./test.sh standard`. An ECJ-based environment can additionally set `ECJ_JAR=/path/to/ecj.jar`. Keep `qa/3.0/PROGRESS.md` as the 3.0 development checkpoint.
