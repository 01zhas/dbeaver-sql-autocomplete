# Repository instructions

Preserve existing user changes and release evidence. Keep release gate criteria intact. A prerelease requires owner approval and does not imply stable readiness. Merge only with owner approval.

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

After every completed independent change or functional task: run the appropriate targeted tests, commit with a descriptive message, update the compact `qa/3.0/CURRENT.md`, push immediately to `dev/3.0.0`, and verify with `git ls-remote origin refs/heads/dev/3.0.0` that the remote has the commit. Do not keep several completed tasks only locally or postpone pushes to the end of a session or release. When usage, context or resources run low, commit recoverable work as clearly marked WIP, push it, record which checks passed and which are unverified, and record the next executable action; never present WIP as a completed package. Never force-push or rewrite remote history. Never commit credentials, private SQL, learned literal values, private databases, user workspaces, caches or unnecessary binaries.

## Track every unresolved defect in GitHub Issues (permanent owner requirement)

Any defect, regression, technical limitation or reproducible unexpected behavior found during any activity (development, automated or manual testing, GIF or screenshot work, benchmarking, installation, migration, documentation, research, review, audit) that is not completely resolved in the current task gets a GitHub Issue at once, after searching for duplicates. Chat, logs, scratchpads, PROGRESS, release notes and known-limitations sections are not a tracker; they may link the issue. Write issues in English with: title, observed and expected behavior, reproduction steps, affected version and commit, environment, evidence, user impact, severity, acceptance criteria, verification status and suggested next investigation. Label the kind: confirmed defect (`bug`), suspected problem (`question`), intentional limitation, feature request (`enhancement`) or infrastructure blocker (`infrastructure`). Never fabricate evidence. Report security vulnerabilities privately (GitHub security advisory), not in public issues. Close an issue only after its acceptance criteria are met, the change is pushed and verified; say whether the fix is only in development or in a published release.

@RTK.md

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
