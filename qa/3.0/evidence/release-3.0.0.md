# Release evidence — SQL Ghost Text 3.0.0

| Item | Value |
|---|---|
| Tag / label | `v3.0.0` / `3.0.0` (stable, not a pre-release) |
| Bundle-Version | `3.0.0.v202612040808` |
| Release commit (tested tree) | `1de9c26` on `dev/3.0.0`; production sources identical to the accepted candidate `da78c50` (`git diff da78c50 1de9c26 -- src` is empty) |
| ZIP | `sql-ghost-text-3.0.0-p2.zip`, SHA-256 `5951ec0e67b67341f0d0fb75ffc847fa22b4da91b0ec6577f2a30b5d886a6e60` |
| Plug-in JAR in the ZIP | `dev.sqlghost.dbeaver_3.0.0.v202612040808.jar`, SHA-256 `7d22b18d8550f3970a43862901ab4eae21c32167ee3a1b5df9ade83d918a0464` |
| Channel | the ZIP metadata names `update/stable/`; the release directory is `update/releases/3.0.0/` |

## Owner acceptance

On 2026-12-04 the owner manually tested the acceptance candidate `3.0.0.v202612041500-accept1` (ZIP SHA-256 `5f329cd3…323f`) and accepted it as the final release. The owner explicitly authorized the stable publication. The acceptance was given as a whole. The individual MA-xx results were not returned and are not recorded as passed. In the owner's words, the approval is "an explicit product release approval, not evidence that every remaining technical gate has passed." See [DECISIONS.md](../DECISIONS.md) and [MANUAL-ACCEPTANCE.md](../MANUAL-ACCEPTANCE.md).

## Automated verification on the exact artifact (macOS arm64, JDK 21, DBeaver CE 26.2.5 plug-ins)

- **STANDARD:** `QA_ARTIFACT=<release ZIP> ./test.sh standard` exited 0.
  - JUnit: 481 passed, 0 failed.
  - Golden: incorrect offers 0/258; mandatory recall 220/221.
  - Lightweight SWT editor tier: passed.
- **Public-v1-extended replay** (`PublicAutomationReplay`, 20 ms budget) with the JAR from the ZIP: the `open-test` lines are identical to beta 4.
- **Headless P2, disposable DBeaver 26.2.5 copies** (not the owner's installation):
  - update from the published beta 6 (installed JAR `abeabaa1…34c3`) to 3.0.0 from the ZIP;
  - fresh installation after removing the inherited plug-in.
  - In both, director rc=0, exactly one `dev.sqlghost.dbeaver,3.0.0.v202612040808` in `bundles.info`, and the installed JAR equals the ZIP's JAR (`7d22b18d…0464`).
- **Beta 6 data compatibility** (the published beta 6 JAR from the release, checksum verified, against the final code):
  - learned history written by beta 6 is restored in full by 3.0.0 (11/11 entries), and the reverse holds for rollback;
  - the history files written by the two versions are byte-identical;
  - `HistoryFile`, `PredictionHistoryFile`, `SqlHistory` and `FeedbackCollector` are unchanged since beta 6;
  - the preference store id and keys are unchanged.

## Not verified, or failed (carried to the post-3.0.0 backlog)

The following are not met and are not claimed:
- gate 8 (independent holdout);
- gate 10, criterion 6 (G = 0.083 by default, 0.135 with experimental multiline, against a target of ≥ 0.25);
- gate 12, installed latency (#27);
- gate 13, memory and soak (#24);
- gate 14, real JDBC beyond SQLite;
- gate 15, Windows and Linux;
- gate 16 (five users);
- gate 18 (independent audit);
- CI (#19).

Details are in [ACCEPTANCE-MATRIX.md](../ACCEPTANCE-MATRIX.md) and [RELEASE-NOTES.md](../../../RELEASE-NOTES.md#300).

## Publication (filled after publishing)
