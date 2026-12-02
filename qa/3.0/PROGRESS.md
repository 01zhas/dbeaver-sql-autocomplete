# 3.0 progress

## 3A — IN_PROGRESS

- Scope: production pipeline audit, opt-in diagnostics, independent benchmark and frozen 2.0 baseline.
- Evidence: [pipeline audit](PIPELINE-AUDIT.md), [baseline](BASELINE.md), [machine-readable baseline](baseline.json), historical [Package I](../PACKAGE-I.md).
- Git: checkout started at `cf61ade3891b07cb7986b3b40d1a7a74e6dcc124` on `dev/3.0.0`; GitHub main matched this SHA when queried. No remote `dev/3.0.0` branch found. Original checkout contains user changes; untouched. Untracked `PredictionDiagnostics.java` predates this work and is incomplete; preserved.
- Findings: blank current line prevents automatic prediction; inline rendering and normal automatic prediction require end of line. These are code-path observations, not measured prevalence or proof of the reported multiline root cause.
- Frozen candidate JAR and ZIP SHA-256 match Package I; baseline JSON syntax validated.
- Minimal diagnostic capture implemented: JVM opt-in `-Dsqlghost.predictionDiagnostics=true`, bounded 128-event in-memory buffer with nonblocking writes, no SQL or identifiers. Installation diagnostics shows last 10 events. Captures request ID/revision, selected source, first statistical ranking count and scores, timing, explicit blank-line, deadline, cancellation, stale result, delivery and painted events. Headless acceptance: 130 passed, 1 skipped, 0 failed (`build/3a-diagnostics-acceptance.log`). It does not yet capture all rejection reasons, scope, stage timings, safe-prefix classification or all UI paths; installed rendering and privacy verification remain open. Captured scores do not establish causes of rejection.
- Standard suite after diagnostic change: 130 passed, 1 skipped, 0 failed JUnit entries, 28 Python tests passed (`build/3a-diagnostics-standard.log`). No installed verification or artifact yet. `DELIVERED` means preview state was set, while `PAINTED` records the drawing call, not verified pixels.
- Test infrastructure: initial standard run had 128 successful, 1 failed and 1 skipped JUnit entry: temporary-directory cleanup raced the asynchronous final feedback save. The acceptance test now waits for worker termination; targeted run passed 1/1 and standard passed 129, failed 0, skipped 1, plus 28 Python tests. Logs: `build/3a-targeted.log`, `build/3a-standard.log` (local ignored artifacts). SQLite exercised; MySQL and StarRocks integration skipped. Environment: macOS ARM64, JDK 21.0.7, DBeaver CE 26.2.4 and SQLite JDBC 3.54.1.0. This does not establish installed UI behavior.
- Blockers: comparable benchmark, diagnostics and installed observations not yet completed. Independent sealed holdout requires separate auditor.
- Next: create compact independent fixtures against production paths and run frozen beta and instrumented candidate on identical workloads; reproduce blank-line and end-of-line behavior in an installed editor. Do not use historical public replay as independent holdout.
- Audit commit: `376724a1a26bc526d69b600f162930018e003441`. Test fix commit follows this entry.

## 3B–3I — TODO

No implementation or acceptance claimed. See MASTER-PLAN.md for scope and acceptance. Preserve existing 2.0 gate and unresolved CT-138, platform, migration and long-soak evidence.

## 3B — first implementation checkpoint

- Branch: `codex/3.0.0-product`, based on remote `dev/3.0.0` at `da0f89c`. Original checkout was not changed; `/tmp/sqlghost-3a` was unavailable in this environment.
- Production change: allow automatic prediction scheduling on an empty or indented new line immediately after a nonblank, non-terminated preceding line. A preceding blank line and a semicolon remain suppressed. This fixes a confirmed UI gate; it does not establish that the prediction engine returns or paints a useful result on every such line.
- Regression: `EditorPredictionEligibilityTest` covers LF, CRLF, indentation, blank separator and semicolon; included in standard. Standard on Linux with DBeaver 26.2.4, OpenJDK 21.0.13 and SQLite: 130 JUnit passed, 1 skipped, 28 Python tests passed; MySQL and StarRocks skipped. The first standard attempt failed because this environment only supplied a JRE; a user-owned JDK overlay was used for the successful run. Log: `/tmp/sg-jdk/standard.log` (local, not committed).
- Remaining: test actual installed editor path, implement lexical blank-line boundary outside comments/literals, establish comparable frozen baseline and complete packages 3A–3I. The requested macOS `DBeaver Extensions.app` is unavailable in this Linux environment. Do not claim release readiness.
- Current commit: this checkpoint is committed with the production change; use `git rev-parse HEAD` for its exact SHA.
- Next executable action: add lexical boundary regression cases to `SqlCompletionContext.activeStatement`, implement boundaries without splitting literals/comments, run targeted and standard tests, then push the branch.

### Statement-boundary checkpoint

- Production: `activeStatement` treats whitespace-only blank lines as editor context boundaries while scanning only gaps between lexical tokens, so blank lines inside strings, quoted identifiers and block comments do not create a boundary. LF and CRLF are covered; explicit semicolons remain statement separators. Boundary detection does not erase stored history or metadata.
- Regression: `ContextTest` covers single newline, LF/CRLF blank separators, literals, block comments, semicolon, a cursor before the boundary and alias isolation across the boundary. Red test reproduced before the fix; targeted smoke passed afterward. Standard passed 130 JUnit, 1 skipped, 28 Python tests before the last two additional targeted assertions; the subsequent smoke including them passed. SQLite only; MySQL, StarRocks and installed UI remain unverified.
- Next: verify the full production editor flow and a comparable frozen 2.0 baseline. Test complex scopes, SQL to the right of the cursor, cancellation and long scripts before declaring 3B complete.

### Development candidate checkpoint

- Bundle `3.0.0.dev20261201a` is a development build, not an RC or release. P2 ZIP SHA-256 `cbe4ef93303f23b23d14dce81f3f969598826100498024717b0ffd0ef65a2bff`; packaged plugin JAR SHA-256 `4bacf440ce660a3d5f744e0b5e3c6ea449801b657b1ecbe2b503c82658516cc6`. ZIP path `build/sql-ghost-text-3.0.0.dev20261201a-p2.zip` (ignored/local). The earlier source-build JAR is not byte-identical to the packaged JAR because packaging rewrites the archive.
- Standard on Linux, OpenJDK 21.0.13, SQLite and DBeaver 26.2.4: 130 JUnit passed, 1 skipped; 28 Python tests passed; legacy scenarios passed. MySQL and StarRocks skipped. The interrupted run after environment restart was repeated to completion; `/tmp/sg-jdk/standard-dev.log` is local evidence.
- Installed macOS DBeaver Extensions.app and its backup/rollback are BLOCKED in this Linux environment; do not touch user workspace. Next: test the candidate in an isolated Linux DBeaver profile, obtain a matched 2.0 versus candidate production-path benchmark and continue 3B/3C. Exact current commit: `git rev-parse HEAD`.

### 2026-12-02 installed Linux probe and preliminary comparison

- p2 installed `3.0.0.dev20261201a` into `/tmp/sg3-probe/dbeaver`, an isolated Linux copy with disposable workspace. Its configured JAR SHA-256 matches packaged JAR `4bacf440ce660a3d5f744e0b5e3c6ea449801b657b1ecbe2b503c82658516cc6`. Startup log contains `Start [dev.sqlghost.dbeaver]`, but OSGi ACTIVE state has not been independently queried. The user's macOS application was not present or modified.
- After `SELECT * FROM Album a WHERE` and a newline, DBeaver's native completion popup appeared; `/tmp/sg3-probe/newline.png`. This observation does not establish that Ghost Text was delivered or painted. Installed A/B, native-popup conflict and owner workflow remain open.
- Re-downloaded frozen beta ZIP and verified both frozen ZIP and JAR checksums against Package I. Existing public ten-case synthetic headless replay on both bundles is documented in BASELINE.md; it is not independent, not installed, and does not exercise the new UI gate. No quality goal has been demonstrated.
- Current development HEAD is `3c855e7e31b360aac311e88182539b306b201738` before this documentation checkpoint. Next executable action: implement a production-path 3A benchmark and installed editor regression for the blank-line gate, then improve the measured coverage bottleneck. Full 3.0 development is not complete.

- Added production-component regression for `SELECT * FROM customers c WHERE\n    `: the same `PredictionEngine.context`, alias candidate generation and insertion validator used by the editor produce the safe continuation `c.` after a single newline. Full standard passed again: 130 JUnit passed, 1 skipped, 28 Python tests; SQLite only. This is not proof of installed Ghost Text painting or of the previous actual complaint's frequency.
- Current commit is obtained with `git rev-parse HEAD`. Next: add an installed editor test that verifies the plugin preview and accepted SQL without relying on the native DBeaver completion popup, then work on measured coverage/length.

- Added `MultilinePredictionContractTest` through the production statement parser, `PredictionEngine.context`, alias choice and insertion validator. Seven independently specified examples cover single-line, LF, CRLF, multi-line formatting and isolation after semicolon/blank line. Legacy and standard pass (130 JUnit, 1 skipped, 28 Python); only SQLite JDBC here. These are headless component contracts, not a UI or sealed holdout test.

### 3C — validated prefix at parser window limit

- Reproduced a production `PredictionEngine.predict` false abstention: after a candidate passed confidence, semantic and insertion checks, failure to construct the *next* context discarded that already-valid token. A synthetic 8,192-character SQL context demonstrated EMPTY at the parser window edge.
- Changed the loop to retain the checked token before attempting the next context. It still stops generation when the next context is unavailable; confidence and validation are unchanged. `PredictionEngineTest` adds the failing window-edge regression. This is one targeted correctness/coverage improvement, not evidence that overall coverage or length goals have been met.
- Standard on Linux: 130 JUnit passed, 1 skipped, 28 Python tests; SQLite; MySQL and StarRocks skipped. Log `/tmp/sg-jdk/standard-safe-prefix.log`. Baseline comparison on a broader independent corpus remains open.
- Next: compare the new edge contract against frozen 2.0 and this candidate, then build and verify a new unique dev artifact before further changes. Installed macOS application remains unavailable.

### 3C development build B and paired regression

- Commit `3788e9e336a4ccc874e4421b95d3444b63612575` fixes the discarded checked token. `PredictionEngineTest` compiled once and run against the verified frozen 2.0 JAR fails the new 8,192-character window-edge assertion with EMPTY; the identical test passes against the modified engine. This is one controlled scenario, not overall coverage or latency evidence.
- Bundle `3.0.0.dev20261202b` built after full standard: 130 JUnit passed, 1 skipped, 28 Python passed; MySQL and StarRocks skipped. ZIP SHA-256 `33f226e485e512db4590568b3ec3c3ddebb20541d97ae33e200424ad37b13185`; packaged JAR `bdc3f1c8a637914c850a4104690b839eb5592d3625782465acbc0fa51178d80f`.
- In isolated `/tmp/sg3-probe/dbeaver`, backed up previous configuration and p2 to `/tmp/sg3-probe/backup-b`, then p2 updated build A to B. `bundles.info` names B and its installed JAR hash matches. This did not alter the user's macOS app or workspace. B runtime activation, installed editor flow and rollback remain unverified.
- Next: run B in a separate disposable runtime configuration, verify OSGi activation and editor behavior, test rollback and build independent coverage corpus. Continue 3B–3I; no 3.0 completeness or release readiness claim.

### 2026-12-02 — newline following a comment
- Fixed the editor eligibility gate incorrectly treating a semicolon at the end of a line comment as a statement terminator. The lexer remains responsible for actual statement isolation; eligible empty lines do not themselves imply an offered completion.
- Reproduced the old gate in `EditorPredictionEligibilityTest`; legacy suite now passes, including the existing statement-isolation contracts. SQLite is available; MySQL and StarRocks remain skipped. Installed editor behavior remains unverified.
- Next action: exercise comment and actual terminator behavior through the production prediction context, then run standard and produce a new identifiable development build.
- Follow-up production-component contract confirms the alias remains available after `WHERE -- trailing ;` and newline; existing contracts cover real semicolon isolation. Standard passed: 130 JUnit, 1 skipped, 28 Python; SQLite exercised, MySQL and StarRocks unavailable. No installed UI acceptance is implied.
- Current development branch includes the eligibility fix at `f298d47`; next action: produce a uniquely versioned dev build and verify it in the disposable DBeaver installation, then continue prediction coverage work.

### 2026-12-02 — comment regression and dev build C
- `MultilinePredictionContractTest` also verifies that the production parser and alias validation retain the alias after a line comment ending with `;`. Legacy and standard passed after the fix: 130 JUnit passed, 1 skipped, 28 Python passed; SQLite exercised, MySQL and StarRocks skipped.
- Built `3.0.0.dev20261202c`: P2 ZIP `build/sql-ghost-text-3.0.0.dev20261202c-p2.zip`, SHA-256 `30ad86b29fa562b09bf2d47eb0381552e1feea8aa9f5f3291f5c50e032a5ffef`; packaged JAR SHA-256 `96cdd1450db30305a111a207e4aded8f1a4a0bf2fd9c0164c1bcaa5769f02145`. Version C is not installed or runtime-verified. The Linux disposable install still contains version B; the owner's macOS installation is inaccessible. Available filesystem space is approximately 30 MB, insufficient to safely back up and update the disposable installation.
- Next action: make sufficient space without removing user data, back up version B and install C into the disposable copy; confirm activation and exercise editor behavior. Continue product coverage and full 3.0 scope independently of installed testing.

### 2026-12-02 — P0 repeated script regression
- Replayed typing in actual disposable SQLite SQL Script editors under Xvfb with installed frozen 2.0 (`Start [dev.sqlghost.dbeaver]`, packaged JAR SHA-256 `24bad0340ac935f2acb7f86ebf58e69479fa41d4009de922871188496bfd6d8c`) and dev B. For a short first `SELECT * FROM Album al`, blank line, and second `SEL`/`Al`, both displayed inline `ECT`/`bum` in this run; the native DBeaver popup also opened. Screenshots locally in `/tmp/sg3-probe/{frozen-first-sel,frozen-second-sel,frozen-first-al,frozen-second-al,second-sel2-b,second-al-b}.png`. This does not reproduce the owner's exact degradation; no claim is made about his environment, cold metadata, or SQL Console.
- Confirmed a related cause in frozen 2.0 by running the same `ScriptPositionRegressionTest` class against its verified JAR: in a long script with blank-separated previous statements, 4,096-character editor-window cropping leaves old statements in the active context and `SEL` has no opening choice. The existing 3.0 blank-line-boundary fix passes that contract. The test exercises production parser, opening choice, metadata candidate ranking and validation, not editor event handling, and covers 0/1/10/100/1000/10000 prior statements with semicolon, LF and CRLF blank separators. This evidence is not proof of the owner's shorter-case root cause.
- Dev C legacy and standard pass: 130 JUnit passed, 1 skipped, 28 Python, plus script-position contract. SQLite fixture only. MySQL, StarRocks, cold metadata, SQL Console, detailed provider/confidence/deadline tracing, full installed replay, and exact owner case remain open. No production changes in this checkpoint; existing dev C build is unchanged.
- Disk space: removed only reproducible earlier local dev A/B ZIP copies; retained their recorded checksums, source commits, installed B JAR and dev C ZIP. A selective backup of the disposable B install's p2 registry and bundles list is at `/tmp/sg3-probe/backup-frozen`; frozen 2.0 was installed into the disposable test application and run under a separate configuration. The actual user installation and workspace were not changed.
- Next executable action: restore or update the disposable installation from frozen 2.0 to dev C using its versioned ZIP; verify checksum and activation, then add installed editor replay with diagnostics for `S`, `SE`, `SEL`, `Al`, Tab, metadata warm/cold, prior-statement counts and DBeaver Console. Investigate remaining differences without clearing history. Continue the 3.0 master scope.
