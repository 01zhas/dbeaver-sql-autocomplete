---
name: dbeaver-plugin-dev
description: >
  Build, change, test, document and release DBeaver (Eclipse RCP) plug-ins of the
  01zhas ecosystem (SQL Ghost Text, Workspace Tabs, Data Profiler, Multi-Caret,
  JSON Tools, Platypus). Seven modes: new-plugin, feature, bugfix, ui-ux, test,
  readme, release. Use on any task in a dbeaver-* repository.
argument-hint: "[new-plugin|feature|bugfix|ui-ux|test|readme|release]"
---

# DBeaver plug-in development (ecosystem skill)

One skill, seven modes. Pick the mode from the task, read only that mode's section plus "Always".
Facts below come from the six repositories as of 2026-12-14; verify against the current repo before relying on a detail.

## Always (every mode)

**Companion skills, keep active in every session** (vendored in `.agents/skills/`, linked into `.claude/skills/`; sources and commits in `SOURCES.md`):
- `ponytail` (full): smallest complete change, search the codebase and DBeaver API before writing.
- `karpathy-guidelines`: think first, surgical changes, verifiable success criteria.
- `caveman` (full): terse chat replies only. Never in code, commits, README or docs. The owner reads Russian: chat in Russian.
- Superpowers (https://github.com/obra/superpowers, MIT; install in Claude Code: `/plugin install superpowers@claude-plugins-official`; not vendored here). If it is installed, use its `brainstorming` and `writing-plans` before a new plug-in or large feature, `test-driven-development` and `systematic-debugging` for bugs, `verification-before-completion` before saying "done", `requesting-code-review` before a PR. If it is not installed, follow the same discipline from this file; do not pretend it ran.
- Priority when they conflict: owner's requirements, correctness, security, release gates, then brevity.

**Engineering rules**
1. Use what exists first: DBeaver and Eclipse APIs, JFace, SWT, the repo's own helpers, then the sibling repos (see "Reuse"). No new framework, no shared library only for unification, each plug-in installs and releases independently.
2. Native look: SWT/JFace controls, colors and fonts from the active DBeaver theme (light and dark), no hard-coded colors, no custom widget toolkit.
3. Nothing slow or blocking on the UI thread: Jobs for I/O, parsing, metadata; cancel on selection change; no SQL, row fetch or LOB load from passive UI (hover, preview, search).
4. Privacy: no network calls, no telemetry, nothing from user data in logs, commits or issues. Never run tests against the owner's DBeaver, workspace or databases.
5. Root cause, not symptom. A bug fix ships with a test that failed before the fix.
6. When a systemic bug appears in one plug-in, check the other five for the same bug and open an issue for each hit.
7. Every unresolved defect or limitation found on the way becomes a GitHub Issue (search duplicates first); notes in chat or docs do not count.
8. Report outcomes honestly: say which checks ran and which did not. Do not claim a fix without evidence (test output, screenshot, log).
9. Git: work on the branch the session names, push there, no force-push, no merges or releases without the owner's approval unless the repo's AGENTS.md pre-authorizes them. SQL Ghost Text has its own stricter `AGENTS.md` (issue branches, Codex review gate): read it there.

## Repository anatomy (what a plug-in repo contains)

- `plugin/` (OSGi bundle: `META-INF/MANIFEST.MF`, `plugin.xml`, `src/`), `feature/` (feature.xml, the p2 unit users install), `test/` (JUnit, pure-Java logic first), `itest/` (live DBeaver tests), `tools/` (`fetch-junit.sh`, `package.sh`, `p2-smoke.py`, `release.py`), `build.sh` (`compile|test|package`), `docs/`, `.github/` (workflows, issue templates, PR template), `LICENSE` (Apache-2.0), `CHANGELOG.md`, `CONTRIBUTING.md`, `SECURITY.md`.
- Build input is a pinned DBeaver CE (currently 26.2.4, `dbeaver-ce-26.2.4-linux-x86_64.tar.gz` from the dbeaver/dbeaver GitHub release) via `DBEAVER_PLUGIN_DIR=<dbeaver>/plugins` or `DBEAVER_DIR`. Nothing from DBeaver is vendored.
- The bundle manifest is the single version source; the build appends a timestamp qualifier (`1.2.3.202612142359`). Never reuse a published version.
- Put the domain logic in plain Java classes with no SWT/OSGi imports (e.g. `WorkspaceModel`, `JsonTree`, `JsonPath`, `SqlDialect`); keep UI classes thin. That is what makes fast unit tests possible.

## Reuse (before writing anything)

There is no shared library, by decision. Reuse by copying small proven pieces and keeping a source note in the copy:
- `tools/fetch-junit.sh` (use `repo1.maven.org`; `repo.maven.apache.org` returned HTTP 429 on CI runners), `tools/p2-smoke.py` (install, uninstall, reinstall the built site into a pinned DBeaver on Ubuntu, macOS, Windows), `tools/package.sh` (native p2 publisher when `DBEAVER_DIR` is set, no Docker), `tools/release.py`, the `ci.yml` pattern of Workspace Tabs / Data Profiler, issue and PR templates, `SECURITY.md`.
- "Report issue" Help-menu entry: copy-only box (no network), as in Workspace Tabs, Data Profiler, Multi-Caret, JSON Tools and SQL Ghost Text. Copy the existing implementation.
- Platypus is the suite installer: a plug-in joins it by an `<includes>` in Platypus `feature.xml` plus a URL in `channels.json`, only after that plug-in has a published update site.
- If a helper is wanted by a third repo, open an issue proposing extraction; extract only when three repos need it unchanged.

## Mode: new-plugin

1. Brainstorm first (Superpowers `brainstorming` if present): user, problem, smallest first release, what DBeaver already offers (search the DBeaver sources and extension points, e.g. `org.jkiss.dbeaver.resultset.panel`, editor and handler extension points, before inventing UI). Write the result as a 1-page design in `docs/DESIGN.md` (SQL Ghost Text uses a `DESIGN.md` with omitted-sections front matter: colors, typography and spacing are owned by the host theme).
2. Create the repo from the anatomy above, copying templates from the closest sibling. Apache-2.0, `SECURITY.md`, `CONTRIBUTING.md`, `CHANGELOG.md`, issue and PR templates, `build.sh`, `tools/`.
3. Write the logic as plain Java with tests first, then the thinnest UI, then an `itest/` smoke that starts a real DBeaver.
4. CI from day one: `./build.sh test`, `tools/package.sh`, p2 smoke on three OSes. Pin the DBeaver version and its SHA-256.
5. Bundle `Bundle-RequiredExecutionEnvironment: JavaSE-21`. Declare `Require-Bundle`/`Import-Package` ranges loosely enough for the next DBeaver patch release; state the tested DBeaver version in README and `docs/COMPATIBILITY.md` (Data Profiler has one).
6. Release as `-beta.N` / `-rc.N` first. README per the `readme` mode before the first public release.
7. Add a Platypus entry only after an update site exists. Add the repo to the project memory list.

## Mode: feature

1. State acceptance criteria in 3-5 lines before coding (GitHub Issue or PR description). Check what the repo already does (grep first) and what DBeaver offers.
2. Smallest complete change. Settings only if the default cannot be right; place them on the plug-in's own preference page, with defaults that need no configuration.
3. Keyboard first: check every new key binding against DBeaver, Eclipse and the other five plug-ins' `plugin.xml`. Avoid bindings that are AltGr on non-US Windows layouts (Ctrl+Alt+letter or digit) and Option+letter on macOS (types a character). Provide `Cmd` variants for macOS.
4. Unit test the logic, add or extend an itest if behavior is visible in the UI. Run the `test` mode FAST tier, then STANDARD before the PR.
5. Update README features table, keyboard table, CHANGELOG. Screenshots or GIFs if UI changed (see `readme`).

## Mode: bugfix

1. Reproduce first, ideally in the real DBeaver rig (below), and record the exact steps and version.
2. Write the failing test; confirm it fails for the right reason; fix the root cause; confirm it passes (Superpowers `systematic-debugging` if present).
3. Check the other plug-ins for the same bug class (rule 6). Known recurring classes: UI thread blocking, modal dialogs (first-run Welcome dialogs are app-modal and swallow synthetic keys), stale async results after selection change, state file corruption (use atomic write + backup + quarantine), key-binding conflicts.
4. If you cannot fix it now, open an issue with observed/expected, steps, version, environment, severity, acceptance criteria. Never fabricate evidence.
5. A claim "fixed" needs the failing-then-passing test or a before/after capture.

## Mode: ui-ux

Principles (Eclipse UI Guidelines + the owner's ecosystem rules):
- Native and quiet: platform widgets, theme colors via `JFaceResources`/`Display.getSystemColor`/DBeaver's theme; test light and dark.
- Discoverability: every feature reachable from a menu or context menu with its shortcut shown; one cheat-sheet in README.
- Honest states: empty, loading, error, NULL, not-JSON, no results, cancelled: each has a short plain message and a next step. No raw exceptions in dialogs.
- Cancel only while something runs; long work is a Job with progress; UI never freezes.
- Compact by default; layouts survive narrow panels (check about 280 px and 200% scale) and long names (ellipsize, tooltip with full text).
- Destructive actions are undoable or confirmed; deleting a container never closes user content silently.
- One visual identity: single-color SVG mark per plug-in (see `docs/media/*-mark.svg`), same icon proportions, same README header.
- Accessibility: full keyboard path, visible focus, no information by color alone.

Procedure: change, run the live rig (below), screenshot (`scrot -o file.png`; without `-o` you read a stale file), inspect the image yourself, then attach to the PR. Do not touch another thread's owned files (Platypus WelcomeDialog/Mascot belong to the Platypus redesign work unless told otherwise).

## Mode: test

Tiers (SQL Ghost Text `test.sh` is the model; smaller repos use a subset):
- FAST: unit tests of the changed logic. Run after every change.
- STANDARD: all unit tests plus the lightweight SWT/JFace editor tests under Xvfb. Run before a PR.
- ACCEPTANCE / INTEGRATION: real DBeaver in a disposable workspace; PostgreSQL/MySQL/SQLite via disposable containers or JDBC jars; Docker only in isolated, labeled test containers.
- RELEASE: install the exact built p2 archive into a pristine pinned DBeaver, check version, JAR SHA-256, activation, upgrade and rollback, preferences and data survive; performance numbers measured, not claimed.
- A lightweight editor is not installed-DBeaver evidence. Disclose what was not run.

Real DBeaver rig in the cloud container (no Docker; the Docker daemon is not reachable there):
1. `apt-get update` then `apt-get install -y xdotool x11-utils openbox scrot xvfb`.
2. Download the pinned CE tarball from the GitHub release; verify SHA-256; unpack to `/tmp/rig/dbeaver`.
3. In `dbeaver.ini` under `-vmargs` add `-Dproduct.config.disable=true` and `-Duser.home=/tmp/rig/home` (Java ignores `$HOME`, otherwise the workspace lands in `/root`).
4. `Xvfb :77 -screen 0 1600x900x24 &`, `openbox &`, `DISPLAY=:77`, maximize with `xdotool`. Check `pgrep` before restarting; background processes sometimes die when the shell call ends.
5. Install the built update site with the bundled JRE: `java -jar plugins/org.eclipse.equinox.launcher_*.jar -application org.eclipse.equinox.p2.director -repository file:<unzipped site> -installIU <feature>.feature.group -destination <dbeaver> -profile DefaultProfile`. Do not pass `-roaming`. To swap a plug-in, uninstall and install in separate calls; with Platypus installed, uninstall Platypus too (it requires the others, a lone swap silently no-ops).
6. Drive with `xdotool` one key at a time, `sleep 1.5` between (the UI is laggy), then `scrot -o`.
7. First run of a fresh profile shows stacked dialogs (product configuration, Platypus Welcome, SQL Ghost Text Welcome). Dismiss them or seed their preferences before sending keys; SGT's `welcomeSeen`, `providerPrompted`, `completionProvider=ghost` prefs avoid its dialog in harnesses.
8. A JSON test database: SQLite file with a JSON column plus the SQLite JDBC jar and a `data-sources.json` in the rig workspace.

Test hygiene: no sleeps as synchronization where an event or poll works; tests deterministic and offline; `--network none` for containers that run SQL; keep the full log outside the chat, report counts and the failing names; re-run only failed tests while fixing.

## Mode: readme

Reference: SQL Ghost Text README. Order and rules:
1. Centered header: 64-96 px SVG mark, `<h1>` name, one-line promise, 3-4 badges (latest release, DBeaver version, stars, downloads), a nav row (Install, Demos, Keyboard, Roadmap, Docs).
2. One paragraph in plain words: what it does, what it does not, where the data goes ("everything runs locally").
3. Status callout (`> [!NOTE]`) with the current stable/beta and honest known limitations linked to issues.
4. **Install** first: update-site URL in a code block, the 5 clicks, offline ZIP (Standard vs Portable), `SHA256SUMS.txt`, uninstall/rollback link.
5. **See it work**: 1-3 short GIFs/PNGs (recorded in the real DBeaver rig; GIF under about 3 MB, width 850), each with alt text describing the behavior.
6. Features table, Keyboard table, Compatibility (tested DBeaver versions and OSes, with unverified ones marked as such), Quality (what is tested and how, numbers with environment), Privacy, Roadmap, Documentation links.
7. Every claim is true on the released version; "verified on Linux only" is stated when so. No marketing adjectives; measurements with environment.
8. README is English; CHANGELOG uses "Keep a Changelog" headings. Keep all six READMEs consistent: same header, same section names, same badge style, same install block shape.

## Mode: release

1. Preconditions: STANDARD green on the exact candidate commit; no known critical correctness, privacy, install or data-loss defect; open issues triaged; CHANGELOG and README updated for changed capabilities only.
2. Version: bump the bundle manifest and feature; OSGi ordering must stay increasing (`1.0.0.beta` style qualifiers sort wrongly: verify with an upgrade install from the previous release).
3. Build: `tools/package.sh` gives the p2 site; produce **Standard** ZIP (adds the update site) and **Portable** ZIP (offline, adds nothing) plus `SHA256SUMS.txt`.
4. Verify: `tools/p2-smoke.py` on three OSes (CI), install-upgrade-rollback in a pristine DBeaver, JAR checksum matches the asset.
5. Publish: GitHub prerelease first. Update sites live on `gh-pages` under `update/` (`stable/`, `beta/`, immutable per-release directories). Never overwrite or move a published artifact or tag. `publish-site.yml` is manual (workflow_dispatch).
6. Stable releases and merges to `main` need the owner's explicit approval, except where a repo's AGENTS.md pre-authorizes betas.
7. After release: close issues with commit SHA, evidence, version and URL; update Platypus `channels.json` if the plug-in is part of the suite.

## Done checklist

- [ ] Acceptance criteria met, with evidence (test output, screenshot, log)
- [ ] Tests run and named; skipped ones disclosed
- [ ] Other plug-ins checked if the bug or pattern is systemic
- [ ] Docs and CHANGELOG updated; no stale claims
- [ ] Unresolved findings are GitHub Issues
- [ ] Pushed to the named branch; remote ref verified
