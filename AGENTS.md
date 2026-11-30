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
