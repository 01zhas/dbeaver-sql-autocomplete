# SQL Ghost Text 3.0.0 — Claude Code handoff

## Identity and status

Repository: https://github.com/01zhas/dbeaver-sql-autocomplete; development branch `dev/3.0.0`. The last complete tested product commit before the current work is `32aa655eafba3a18d7442fb1f67a476437ae1ead`. The exact transferred **code WIP** is `01ae8e78898244fb8ed1163d0810f248062b28e8` (`WIP: isolate statistical history by catalog and schema`); the handoff documentation commit is the commit containing this file, obtainable exactly with `git log -1 --format=%H -- qa/3.0/HANDOFF.md`. The final branch SHA at the time of transfer is reported by the outgoing agent and can be verified with `git rev-parse HEAD` and `git ls-remote origin refs/heads/dev/3.0.0`. A commit cannot contain its own hash without changing that hash.

**Not functional-complete, not ready for independent audit, not an RC and not a stable release.** No merge or 3.0 public release is authorized. The owner authorized routine development and push, and temporarily waived intermediate P2 builds and DBeaver installations; full RC gates remain mandatory. Read [CURRENT.md](CURRENT.md), [QUEUE.md](QUEUE.md), [AGENTS.md](../../AGENTS.md), and the specific acceptance criteria in [MASTER-PLAN.md](MASTER-PLAN.md) when needed. Detailed historical evidence and constraints are in [PROGRESS.md](PROGRESS.md); existing 2.0 stable release requirements and upstream CT-138 remain open.

## Immediate WIP and next executable action

Before the handoff, a real cross-schema statistical-ranking leak was reproduced: training five observations in one catalog/schema made the same connection/dialect's ranking confident in a different schema. The pre-fix `PredictionEngineTest` failed with `History from another schema must not train this context` (`/tmp/sg-scope-red.log` in the originating machine only).

The WIP modifies `HistoryIndex` n-gram and prefix keys to carry catalog/schema, adds `PredictionEngine.scopedContext`, propagates scope through simulated contexts and stabilization, and uses it in `GhostTextAddIn`. The WIP adds a regression for matching, mismatching and unknown legacy scopes. It was deliberately left unfinished when the owner stopped development: its production sources compiled and targeted `PredictionEngineTest` passed, but **STANDARD, ingest/rebuild, migration, performance and installed UI are not verified**. In particular, the old `HistoryIndex.lookup` overload now chooses null/null scope; existing acceptance callers such as `LearningPipelineTest.modelObservations` use records with catalog/schema and need review. `latest` / `latestTemplates` still use an aggregate trie and filter defaults later: assess cross-scope top-N starvation. Null versus empty scopes and migration of existing journal entries are unresolved; do not attribute unknown legacy scope to a known database without evidence. Check catalog/schema isolation for exact, normalized, n-gram, graph and alias signals, scope-preserving simulations, switching, restart, bounded memory and performance. Do not weaken semantic validation or delete history to make tests pass.

Next commands, after restoring the dependencies below:

```bash
git status -sb
git show --stat 01ae8e78898244fb8ed1163d0810f248062b28e8
./build.sh
QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast PredictionEngineTest
# After completing the scoped-ingestion and migration regressions:
xvfb-run -a env QA_JAR=build/sql-ghost-text-experimental.jar ./test.sh standard
```

Do not reuse the old candidate JAR after source changes. FAST alone is not a package pass. Update CURRENT and PROGRESS and commit/push after each completed package. The most recent full STANDARD is for `32aa655`, not WIP: 463 JUnit passed, 1 skipped, 28 Python tests and the lightweight editor; MySQL and StarRocks integration were skipped.

## Owner's unresolved SQL Script regression — preserve exactly

The owner typed the following in a **single SQL Script**; square brackets are displayed-and-accepted Ghost Text, empty parentheses are positions with no suggestion:

```text
SEL[ECT * FROM] Al[bum] al

S()ELE()CT * [FROM] Al()bum al
```

The first query has **no semicolon** and a logically blank line separates the two. Similar `SEL` and `Al` prefixes in the second block lost useful predictions. The expected quality should not depend on independent earlier blocks when active context, metadata and learning state are equal. A related long-script boundary bug was reproduced and fixed, but this short intermittent owner scenario was **not** reproduced reliably and is still open. Compare frozen 2.0 and current candidate in the real SQL Script editor, character by character, with/without Tab, cold/warm metadata, LF/CRLF, semicolon/blank-line separation, different earlier aliases, and 1/10/100/1000/10000 prior statements. SQL Console comparison remains open. Do not call parser-only or lightweight fixtures installed-editor proof. One line break preserves context; one or more logically empty lines separate blocks outside strings, quoted identifiers and comments; never reset learning or metadata for that boundary.

## Implemented, partial and open

- Implemented in development commits: bounded logical-blank statement context, PostgreSQL unfinished dollar-quote fallback using DBeaver partitioning, local metadata and history-aware prediction, scoped alias learning, deterministic keyword continuations, PostgreSQL `IS [NOT] DISTINCT FROM`, MySQL predicate isolation, and limited `LIMIT` completion. The previous long-literal PostgreSQL installed probe passed in a disposable Linux DBeaver **dialect-only** environment with no live PostgreSQL datasource; see PROGRESS.
- Partial UI: compact SWT picker, F2 details, optional on-demand examples, in-place list updates with stale acceptance/navigation blocked, focus and selection handling, and Tab/Escape native coordination. Parameter rows display verified signatures, active argument, return type and overload count, but standalone automatic Parameter Info is unfinished. Native DBeaver conflicts and event races are unverified for recent changes. The lightweight fixture exercises real production components and SWT/JFace, but its adapter, metadata and function fixtures are test-only; it does **not** instantiate the production `GhostTextAddIn` or establish installed UI behavior.
- Partial personalization: execution/acceptance history, alias learning and normalized replay exist. Confirmation events can remain pending until execution, a new independent observation or editor cleanup; immediate-feedback behavior, schema/catalog migration and learning curves require work. A controlled 50-new-versus-10-old acceptance fixture ranked the new keyword first at about 0.83334 but abstained because normalized entropy about 0.65002 exceeded 0.65. Do not globally lower thresholds based on this single artificial example; compare competing intents and false positives first.
- Unfinished: broad useful coverage, multi-token length and realistic top-1 ranking; full complex SQL/dialect support; automatic Parameter Info and polished quick documentation; reproducible real JDBC matrix; memory, performance, mutation, soak and installed/platform gates; real demo recordings; RC, rollback, documentation, draft PR and independent-audit handoff. Owner's previously reported short script bug remains open.

## Environment recovery

These `/tmp` paths existed only on the outgoing Linux machine and must **not** be assumed on another machine: DBeaver 26.2.4 plugin jars `/tmp/sg-2624/dbeaver/plugins`, JDK launcher overlay `/tmp/sg-jdk/bin`, ECJ `/tmp/sg-build/ecj.jar`, SQLite JDBC `/tmp/sg-build/sqlite.jar`, Xvfb `/tmp/sg-build/xvfb`, and frozen files `/tmp/sg-jdk/sql-ghost-text-2.0.0-beta.1-p2.zip`, `/dev/shm/sg-bool-compare/frozen.jar`. Raw `/tmp/sg-*.log` files are ephemeral; committed PROGRESS contains the evidence summaries. Do not publish private SQL or private QA data.

Use a full **JDK 21**, Python 3, shell tools (`curl`, `unzip`, `shasum`), Git and Linux GTK/X11/Xvfb for the fixture. Install DBeaver CE 26.2.4 and point `DBEAVER_PLUGIN_DIR` to its `plugins` directory, or set `DBEAVER_DIR` to the installation root. The GitHub official Linux x86-64 release asset is [dbeaver-ce-26.2.4-linux-x86_64.tar.gz](https://github.com/dbeaver/dbeaver/releases/download/26.2.4/dbeaver-ce-26.2.4-linux-x86_64.tar.gz), GitHub release digest SHA-256 `a0dce46bb01cd2447c2d51388a39d3cda7ac58930fc558ebf3945aca5b859360`; use the [official release](https://github.com/dbeaver/dbeaver/releases/tag/26.2.4) for other OS/architectures and verify their published digests. Do not modify the owner's application or workspace while setting up ordinary tests.

Set `SQLITE_JAR` to [SQLite JDBC 3.49.1.0](https://repo.maven.apache.org/maven2/org/xerial/sqlite-jdbc/3.49.1.0/sqlite-jdbc-3.49.1.0.jar), SHA-256 `5c8609d2ca341deb8c6f71778974b5ba4995c7d32d7c7c89d9392a3e72c39291`. An optional compiler when a full JDK is unavailable is [ECJ 3.41.0](https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.41.0/ecj-3.41.0.jar), SHA-256 `47bda183cd94a8bdb704f5b35690224f75b7d2fb563c8b8f9bbcfab987c3029b`, exported as `ECJ_JAR`; the STANDARD harness also requires `javac`/JDK 21. Those SHA-256 values were calculated on the outgoing local JARs, whose SHA-1 matched Maven Central's published SHA-1. Verify any downloads. `./build.sh` fetches pinned Maven dependencies verified by [packaging/dependencies.lock](../../packaging/dependencies.lock); JUnit/jqwik and JMH pins are in [qa/junit-dependencies.lock](../junit-dependencies.lock) and [qa/benchmark-dependencies.lock](../benchmark-dependencies.lock). RTK setup, source revisions, license notices and checksum are in [.agents/skills/SOURCES.md](../../.agents/skills/SOURCES.md); do not assume Codex hooks run in Claude Code.

Example variables for a normal JDK installation:

```bash
export DBEAVER_PLUGIN_DIR=/path/to/dbeaver/plugins
export SQLITE_JAR=/path/to/sqlite-jdbc-3.49.1.0.jar
./build.sh
QA_JAR=build/sql-ghost-text-experimental.jar rtk test ./test.sh fast PredictionEngineTest
xvfb-run -a env QA_JAR=build/sql-ghost-text-experimental.jar ./test.sh standard
```

On an existing desktop use its `DISPLAY` instead of `xvfb-run`. `./test.sh editor` runs only the lightweight editor; `integration`, `performance`, `mutation`, `memory`, `soak`, and `release` are separate tools/gates. See [AGENTS.md](../../AGENTS.md), [test.sh](../../test.sh) and [qa/benchmark.sh](../benchmark.sh). Never invoke `packaging/package.py --help` expecting a read-only help command: it executed packaging and overwrote an earlier dev H ZIP.

## Frozen 2.0 recovery

The public frozen release is [v2.0.0-beta.1](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v2.0.0-beta.1), commit `8a0c814a4f6227f200c77e2b57964964e498aeb1`. Download the [P2 ZIP](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v2.0.0-beta.1/sql-ghost-text-2.0.0-beta.1-p2.zip); its SHA-256 is `b2c484031bea6e98a3733347ebbbb179b90cd2d12ffcc400664ce9c3381abd13`. Extract `plugins/dev.sqlghost.dbeaver_2.0.0.jar`; its SHA-256 is `24bad0340ac935f2acb7f86ebf58e69479fa41d4009de922871188496bfd6d8c`. Verify the ZIP against the release [SHA256SUMS.txt](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v2.0.0-beta.1/SHA256SUMS.txt) and the extracted JAR against [baseline.json](baseline.json). Never mutate the published artifact.

```bash
curl -fL https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v2.0.0-beta.1/sql-ghost-text-2.0.0-beta.1-p2.zip -o /tmp/sqlghost-frozen-2.0.zip
printf '%s  %s\n' b2c484031bea6e98a3733347ebbbb179b90cd2d12ffcc400664ce9c3381abd13 /tmp/sqlghost-frozen-2.0.zip | sha256sum -c -
unzip -p /tmp/sqlghost-frozen-2.0.zip plugins/dev.sqlghost.dbeaver_2.0.0.jar > /tmp/sqlghost-frozen-2.0.jar
printf '%s  %s\n' 24bad0340ac935f2acb7f86ebf58e69479fa41d4009de922871188496bfd6d8c /tmp/sqlghost-frozen-2.0.jar | sha256sum -c -
```

On macOS use `shasum -a 256 -c`. Previous dev H ZIP was accidentally overwritten: original SHA-256 `0c8828023044eaf81e6150e84a03858d85317f8c594889c233d2ebab2b585656` could not be recovered. Its regenerated archive has SHA-256 `a39ed8fba93ab2a9470a54e6cccb6f9c7e117d8bb3adfa6f1302bb4e3c33c937`; it is not the original or the frozen release. The old disposable runtime and local rollback are not portable; establish a new backup before any RC installation.

## Benchmark evidence and reproduction

The optional extended [PublicAutomationReplay.java](../../tests/dev/sqlghost/PublicAutomationReplay.java) uses the production prediction engine, exact/template/statistical order, 200 synthetic object families, 30 scenario patterns (6,000 generated positions), four-column fixtures and cold/warm metadata variants. Corpus SHA-256 `fbf159bcf4929ec921f1d03eabbb56ab07c6a67a8aceac862fcbd6cda2975c98`; frozen JAR as above. With `SQL_GHOST_REPLAY_EXTENDED=1 SQL_GHOST_REPLAY_BUDGET_MS=20`, one sequential pair of Linux/JDK 21 runs, open-test split of 30 families: **690 expected continuation and 210 abstention cases**. At zero training executions, frozen/current produced 300/690 and 510/690 expected-prefix matches; candidate empties were 150 at the initial confidence gate and 30 with no candidate. At two repeated executions they produced 540/690 and 690/690. No divergent offers were observed in these controlled open-test samples. On common groups, mean useful inserted characters were identical: 7.54 over 300 cold offers and 14.71 over 510 trained offers; the benchmark did **not** demonstrate improvement in continuation length on shared scenarios. One frozen open-test deadline was observed; startup/validation deadlines occurred in both runs. These measurements predate the WIP and are not its results.

The open corpus repeats templates and training queries, uses tiny fixture metadata and omits parts of the editor path. Some no-history oracle aliases/columns cannot be inferred and safe abstention is not a false rejection. It is **not representative real-user telemetry, a sealed independent holdout, a full production UI pipeline, or proof of zero hallucinations**. The default public-v1 data/output were kept unchanged. No true user-workload distribution was available; do not infer most-common real-world failure causes from these samples. Full aggregate synthetic logs are committed: [frozen](evidence/open-replay-20ms-frozen.txt) (SHA-256 `b53793fcab60fc55ab89b83f6caaaaad991a9826942e010fe668077a43c7bb82`) and [candidate](evidence/open-replay-20ms-candidate.txt) (SHA-256 `3237f6fe1695e79540cf2d0d6ed6ead92af1de3864dc9c647e6aa760e0fe609d`). See PROGRESS for earlier hashes, grouping and evidence.

To rerun after a verified build, compile the existing replay against the candidate and DBeaver/dependency JARs, then run separately with exactly **one plugin JAR** in each classpath (never include the candidate JAR in the frozen runtime classpath):

```bash
mkdir -p /tmp/sqlghost-replay
CP="$DBEAVER_PLUGIN_DIR/*:build/dependencies/*"
javac --release 21 -cp "build/sql-ghost-text-experimental.jar:$CP" -d /tmp/sqlghost-replay tests/dev/sqlghost/PublicAutomationReplay.java
SQL_GHOST_REPLAY_EXTENDED=1 SQL_GHOST_REPLAY_BUDGET_MS=20 java -cp "/tmp/sqlghost-replay:/tmp/sqlghost-frozen-2.0.jar:$CP" dev.sqlghost.PublicAutomationReplay frozen-2.0
SQL_GHOST_REPLAY_EXTENDED=1 SQL_GHOST_REPLAY_BUDGET_MS=20 java -cp "/tmp/sqlghost-replay:build/sql-ghost-text-experimental.jar:$CP" dev.sqlghost.PublicAutomationReplay candidate-3.0
```

## Decisions, failed approaches and remaining gates

Use local deterministic and history/metadata-based prediction; no LLM, external inference or cloud learning. Prefer existing DBeaver lexer, SQL APIs, JFace and SWT; no general custom SQL parser, internal framework or speculative caches. Keep confidence, intention, semantic validity and cost distinct. Diagnostics are opt-in, bounded, local and must not expose SQL/literals/credentials/identifiers by default. Do not reimplement prediction inside fixtures.

A blanket native completion listener that hid ghost text suppressed ordinary suggestions; that experiment was removed. An earlier automatic six-row popup overlapped native completion and intercepted F2 in disposable DBeaver; the recent in-place implementation is only lightweight-tested and must be retested in the installed editor. The user previously had a broken Windows p2 profile after upgrading DBeaver; hand-editing/copying a `bundles.info` delta caused a crash because the file can replace the full bundle list. Do not prescribe or repeat that workaround. The root cause is a profile/runtime installation mismatch, not a generic Windows-versus-Linux implementation difference; preserve workspace and obtain a safe rollback before any repair.

For RC, build a unique 3.0.0 development artifact/P2 ZIP and SHA-256; safely back up the existing installation and p2 configuration, use a disposable workspace, verify install/uninstall/reinstall, actual bundle location, version, checksum and OSGi ACTIVE, then test real JDBC and native SQL editor on the supported platform/theme/HiDPI matrix. Verify preferences/history migration, user data preservation, focus, stale results, keyboard workflows, resource/performance/memory/mutation/soak requirements and the old 2.0 stable gates. Update README, CHANGELOG, INSTALL, real screenshots/demo and release manifest; prepare a PR and a genuinely independent audit. Do not claim RC/audit readiness while any required gate is missing. Owner approval is required for merge, public release and license changes.
