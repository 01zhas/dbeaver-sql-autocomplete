# Current checkpoint

- Branch: `dev/3.0.0`. Obtain the current commit with `git rev-parse HEAD`; verify the remote ref before resuming.
- 3.0.0 is not ready for independent audit or release.
- Active work: update the automatic picker in place with safe selection and cancellation; the conflicting-acceptance entropy abstention remains open; validate native popup/Tab coordination during final installed DBeaver integration.
- FAST: `QA_JAR=build/sql-ghost-text-experimental.jar ./test.sh fast TypingFlowTest` after rebuilding changed production sources.
- STANDARD: `./test.sh standard` requires a working X11 `DISPLAY`; it includes the lightweight editor.
- Library-only setup: set `DBEAVER_PLUGIN_DIR` to the retained DBeaver/Eclipse JAR directory. SQLite JDBC is required for STANDARD.
- Lightweight editor uses production context, ranking and keyboard policy, but its editor adapter, fixture metadata and function signatures are test-only. It does not instantiate `GhostTextAddIn` or prove installed-DBeaver behavior.
- Remaining product scope and test gates: `QUEUE.md`. Detailed evidence and incidents: `PROGRESS.md`.
- A production key-policy change gives Tab to active native completion; tested headless and in the lightweight adapter, not yet in installed DBeaver. Automatic picker is compact and is reopened for unquoted column-prefix edits; the production editor event path and native focus behavior still require installed verification.
- The earlier dev H archive was accidentally regenerated; original archive checksum could not be recovered. Frozen 2.0 remains preserved.
- No owner DBeaver installation, independent audit, release or merge has been performed for 3.0.
