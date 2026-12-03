# Current checkpoint

- Branch: `dev/3.0.0`; identify the current commit with `git rev-parse HEAD` and verify `git ls-remote origin refs/heads/dev/3.0.0`.
- **WIP, not release-ready:** code commit `01ae8e78898244fb8ed1163d0810f248062b28e8` partially scopes statistical history by catalog/schema. Preserve it; see [HANDOFF.md](HANDOFF.md).
- WIP production compiled and `PredictionEngineTest` passed FAST; STANDARD, migration, performance and installed DBeaver were not run against WIP. Last STANDARD on its parent `32aa655`: 463 passed, 1 skipped, 28 Python tests and lightweight editor.
- Next: inspect WIP diff, add and run scope/legacy-migration and actual ingestion tests, update callers/tests, run FAST then STANDARD; resolve failures before further product work. Do not assume legacy records with unknown scopes are safely attributable.
- Owner's short repeated-script regression is still open; preserve its exact scenario in HANDOFF.
- Compact automatic picker updates in place; rapid typing was tested only using a SWT/JFace adapter, not production `GhostTextAddIn`. Native popup/Tab/focus, installed UI and standalone Parameter Info remain open.
- Open synthetic replay and its constraints are in HANDOFF and PROGRESS; it is not representative production telemetry or a sealed holdout. The 50-vs-10 confidence abstention remains open.
- `./build.sh` rebuilds production; `QA_JAR=build/sql-ghost-text-experimental.jar ./test.sh fast PredictionEngineTest` runs FAST. STANDARD requires `SQLITE_JAR` and X11/Xvfb. Set `DBEAVER_PLUGIN_DIR` or `DBEAVER_DIR`; see HANDOFF for recovery.
- The dev H archive was accidentally regenerated; the original archive checksum cannot be recovered. Frozen 2.0 remains preserved in its public release.
- No owner installation, independent audit, RC, merge or 3.0 release. Follow AGENTS.md's temporary development exception and full final release gates.
