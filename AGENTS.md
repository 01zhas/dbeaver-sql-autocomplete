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

Never force-close DBeaver when SQL documents may contain unsaved edits. If a normal restart needs the user's help, report the blocker. Restore the previous working app or plugin if installation fails. Use a disposable workspace for runtime probes. Keep private SQL, credentials and raw private QA evidence out of public commits and release assets.

@RTK.md

## Agent workflow

- At the start of each session, read and apply `.agents/skills/ponytail/SKILL.md`, `.agents/skills/karpathy-guidelines/SKILL.md`, and `.agents/skills/caveman/SKILL.md`. Caveman defaults to `full`; keep technical facts, commands, paths, errors, and safety information clear and exact. The user's explicit instructions override these skills.
- For development, make the smallest complete change and touch only files required by the task. Reuse existing project code and DBeaver, Eclipse RCP, JFace, or SWT APIs before introducing classes, factories, or wrappers. Inspect relevant completion APIs and `plugin.xml` extension points when applicable; do not assume a particular API exists in the installed version.
- Use RTK for supported high-output commands: `rtk rg` / `rtk find`, `rtk git diff` / `rtk git log`, `rtk test`, and RTK's build-tool wrappers. Preserve exit status and test evidence. If RTK is missing, install the pinned user-level binary using `.agents/skills/SOURCES.md`; if installation is unavailable, a command is unsupported, or a filter omits needed evidence, use the native command and report the limitation. Do not hide failures. See `RTK.md` and `.codex/hooks.json` for Codex CLI integration.

## Project quick reference

SQL Ghost Text is a local Java 21 DBeaver/Eclipse plugin. `META-INF/MANIFEST.MF` declares the bundle version and dependencies; `plugin.xml` declares extensions; production sources are in `src/dev/sqlghost/`. The tested baseline is DBeaver CE 26.2.4. The root build uses `build.sh` and `packaging/package.py`; `tests/integration/pom.xml` is for integration tests rather than the plugin build.

Quick build: `DBEAVER_DIR=/path/to/dbeaver ./build.sh`. Standard checks: `DBEAVER_DIR=/path/to/dbeaver SQLITE_JAR=/path/to/sqlite-jdbc.jar rtk test ./test.sh standard`. An ECJ-based environment can additionally set `ECJ_JAR=/path/to/ecj.jar`. Keep `qa/3.0/PROGRESS.md` as the 3.0 development checkpoint.
