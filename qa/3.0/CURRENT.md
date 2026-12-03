# Current checkpoint

- Branch: `dev/3.0.0`; identify the current commit with `git rev-parse HEAD` and verify `git ls-remote origin refs/heads/dev/3.0.0`.
- **Feature freeze** (owner, 2026-12-03): corrections to existing contracts only; gate status and GitHub issue triage in [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md). Golden 380, recall 219/221 (WIN-003/004 for semantic review), precision 100%; property, stateful, personalization PASS; frozen 2.0 comparison FAIL on warm coverage and length (rerun pending). Issues #2, #4 fixed headless; #5 15/17 gaps fixed.
- **Not release-ready.** Done this session (see PROGRESS 2026-12-03): right-context P0 validator fix (`RightContextTest`) and catalog/schema history isolation completing WIP `01ae8e7` (`ScopeIsolationTest`).
- STANDARD on the scope package: legacy suites, 28 Python, JUnit 463 passed / 1 skipped / 0 failed. Lightweight editor BLOCKED on macOS (focus; see PROGRESS); rerun `./test.sh editor` on Linux/Xvfb or a foreground macOS session.
- Right-context P0: the owner's exact single-keyword ` WHERE` was not reproduced headlessly; the general clause-duplication defect was reproduced and fixed. Open: confirm in installed DBeaver with mouse/keyboard caret moves and async refresh.
- Pre-2.0 journal rows (null scope) stay stored but are not used for scoped prediction.
- Owner's short script scenario confirmed working on installed `dev20261203c` (guard test added).
- Compact automatic picker updates in place; rapid typing tested only via SWT/JFace adapter. Native popup/Tab/focus, installed UI and standalone Parameter Info remain open.
- Open synthetic replay and its constraints are in HANDOFF and PROGRESS; not representative telemetry or a sealed holdout. The 50-vs-10 abstention is intended for equally recent mixed habits; a changed habit is offered (PROGRESS).
- macOS toolchain and RTK setup: CLAUDE.md. `./build.sh` rebuilds; `QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast X` runs FAST.
- Owner P0 automatic column list after `qualifier.` restored before history replay (`f517dcf`, `AutomaticColumnPickerTest`). Owner P1 literal value completion added (`LiteralValues`, `LiteralValuesTest`); STANDARD JUnit 465/1 skipped/0, editor BLOCKED. Contract change: values are stored locally by default (PROGRESS).
- Completion list redesigned (icons, typed-part bold, type on the right, adaptive 280–600 px × ≤8 rows; `PickerRowTest`); installed look unverified.
- Standalone Parameter Info popup above function calls (`ParameterInfoPopup`, `ParameterInfoTest`); overloads by clicking ‹ ›.
- F2 shows verified table/view metadata for table candidates (`ColumnInspector.readTable`).
- Installed builds for owner testing only (backups and rollback: PROGRESS). No independent audit, RC, merge or 3.0 release.
- Next: owner's installed check of dropdown and values (QUEUE 1), then QUEUE item 2 (short SQL-script regression) after installed confirmation of the right-context P0 when DBeaver access is available.
