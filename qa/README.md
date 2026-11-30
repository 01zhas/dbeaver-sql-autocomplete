# Release evidence

Use Java 21, Python 3.9+ and the DBeaver installation as DBEAVER_DIR. Set SQLITE_JAR for the Java suites. The existing test.sh with no arguments still runs legacy checks.

- `./test.sh smoke` runs typing, context and gate tests.
- `./test.sh standard` adds legacy regression, JUnit acceptance and jqwik properties. `./test.sh acceptance` runs just the latter two.
- `QA_ARTIFACT=/path/candidate.zip ./test.sh acceptance` checks classes and bundled dependencies extracted from that p2 ZIP. It does not launch the p2/SWT product.
- `./test.sh integration` requires isolated PostgreSQL, MySQL and StarRocks test databases and their configured drivers. SQLite is always tested. `./test.sh integration --containers` uses Maven and Docker to provision PostgreSQL and MySQL. Set QA_INTEGRATION_SCOPE=full to add a pinned StarRocks container or use a separate StarRocks test database via STARROCKS_URL and STARROCKS_JDBC_JAR.
- `./test.sh performance`, `./test.sh memory`, `./test.sh mutation`, and `./test.sh soak` run separate diagnostics. Set SQL_GHOST_SOAK_SECONDS to 1800 or 7200 for the shorter profiles. The default RC soak duration is 28800 seconds.
- `python3 qa/record-preview.py --artifact /path/candidate.zip` runs open checks on the provided ZIP and writes candidate-bound evidence to test-results. Use `--diagnostics /path/results.json` to attach supporting metrics by report key. Diagnostics cannot promote a blocked check to PASS.
- `./test.sh release --artifact /path/candidate.zip --evidence /path/evidence.json` writes the gate decision and reports. It reuses archived evidence for the same commit and checksum. It exits 0 for READY, 1 for valid but incomplete/failed evidence, and 2 for invalid, missing or mismatched input.

Evidence is a JSON object with schemaVersion (1), targetRelease, commit (full Git hash), artifactSha256, tests, suites, invariants and reports. All test and suite entries use the ID and a row with status, evidence source and optional detail. Reports embed observed metrics or nested result rows under compatibility, performance, memory, quality, mutation, holdout, migration, soak, userAcceptance and defects. See the runnable complete fixture in [test_release_gate.py](../tests/unit/test_release_gate.py) and the policy in [release-manifest.json](release-manifest.json). The fixture's inputs are fictional and used only to exercise the READY branch.

A release run requires an independently reviewed evidence file from trusted QA. Evidence producers keep complete logs and mark missing results BLOCKED. The gate checks the current clean commit, archive checksum and its actual Bundle-Version. It does not authenticate a person who writes an evidence JSON file. The preview bundle version always blocks publication as 2.0.0.

The compatibility settings deliberately require all 12 OS/database combinations, with exact DBeaver and Java versions. For manual runs, record OS, scaling, theme, schema fixtures, driver version, entire SQL and caret result, and capture a sanitized log or recording per test ID. Collect only anonymized participant identifiers. A hosted CI p2 smoke check does not imply UI, migration, or user acceptance. Review limitations in [BASELINE.md](BASELINE.md).

## Independent replay

A reviewer keeps the corpus outside the development checkout. Collect at least 1,000 typing positions, label related variants with the same stable SQL template family ID, and keep original ordering. A record in the corpus JSONL looks like this:

```json
{"id":"090-4","family":"shipment-lookup","time":1780000000000,"context":"history-replay","expected":"hipment_id","allowed":["hipment_id"],"nextToken":"hipment_id"}
```

`expected` is the actually typed continuation. For an explicit abstention case it is empty. `allowed` contains independently verified safe continuations, including the expected one when present. A nonempty prefix of an allowed continuation counts as semantically valid. Use `learned-alias`, `history-replay`, `normalized-template` and `cold-start-function` for recall scenarios. Use the contexts in the manifest for coverage floors. Label signature cases with an ordered array of canonical permissible overloads in `signature`.

`python3 qa/quality-evaluator.py --corpus /private/corpus.jsonl --output /private/split-plan.json` splits 70/15/15 by family and checks timestamp separation at both boundaries. Keep all holdout inputs and split details private. Choose configurations with training and validation only. For every version and observation budget, create a fresh runtime and replay only events preceding each typing position. Compute independent allowed continuations from the structural fixture, including both sides of the caret. Record nested scope and connection/schema isolation in the fixture. Keep chronological history, SQL, schema fixtures and capture instructions alongside the corpus checksum under reviewer control.

After freezing the candidate, capture the validation and holdout predictions from the three pinned artifacts. Reuse the adapters in `tests/dev/sqlghost/PublicAutomationReplay.java` for open diagnostics and for cases their headless inputs can represent. Use an installed runtime for actual keyboard, signature, or rendering observations. Do not copy public corpus cases into the private sample. Verify the expected learning counts (0, 1, 2, 3, 5, 10) from the replayed history. The trace file names are `1.6.3.jsonl`, `preview.jsonl`, and `candidate.jsonl`. Put one header and then one observation per case and count:

```json
{"version":"candidate","commit":"<full Git SHA>","corpusSha256":"<input SHA-256>","artifactSha256":"<exact ZIP SHA-256>"}
{"id":"090-4","executions":2,"observedThrough":1779999999999,"suggestion":"hipment_id","ranked":["hipment_id"],"nextToken":"hipment_id","acceptedNextToken":"hipment_id","frames":["hipment_id","hipment_id"]}
```

Use `observedThrough` for the latest event in the model before that case. `ranked` is the ordered visible list. Record an empty list for a measured empty list. Record `nextToken` and `acceptedNextToken` from the prediction and actual acceptance path respectively. `frames` contains successive rendered suggestions at the same editor revision. `signature` contains the observed canonical overload list. Omit fields that the instrumentation cannot observe. A missing metric remains null. A divergent suggestion that passes the independent oracle still counts against precision. Offline keystroke savings charge one Tab for a correct suggestion and ignore incorrect suggestions. Actual acceptance and editing costs require user evidence.

Run the scorer with the three artifact paths and candidate commit:

```sh
python3 qa/quality-evaluator.py --corpus /private/corpus.jsonl --traces /private/traces \
  --baseline-jar /private/1.6.3.jar --preview-zip /private/preview.zip \
  --candidate-zip /private/candidate.zip --candidate-commit "$candidate_commit" \
  --output /private/quality-evaluation.json
```

The report includes per-context results, the learning curve and paired by-family bootstrap intervals with 2,000 samples. A reviewer still needs to verify the traces, matched coverage, and holdout isolation before signing release evidence. For a public smoke run, set `SQL_GHOST_REPLAY_TRACE=1` on `./test.sh public-quality`, save stdout, and pass `--public-trace <log>` in place of the corpus and traces. The public synthetic results cannot attest a sealed holdout.

## SWT mutation evidence

Run `tests/ui/SwtLifecycleProbe.java` with Java 21 on a disposable Linux Xvfb DBeaver CE 26.2.4 runtime. Install the exact control ZIP via p2 and use fresh workspaces for the control and each mutant. Enable a JVM JDWP listener on loopback only. Do not attach to a production editor or reuse the release artifact for the mutation build.

Open one writable SQL editor containing `SELECT` in the first row. Launch the probe on the same display with `java --add-modules jdk.jdi tests/ui/SwtLifecycleProbe.java 5005 cancel` followed by the same command with `listeners`. The probe uses real X11 key events. It stops only the prediction thread at a breakpoint to make supersession reproducible. Its debugger reads check the abandoned task and the actual Eclipse preference listener list. The display click assumes the first SQL row at x357/y164, as in the unmaximized Xvfb workbench. Record the passing control and exact installed ZIP SHA. In separate source copies apply the patches in `qa/mutation.py`, compile, and package each variant. Run `listeners` for MUT-13 and `cancel` for MUT-16, saving output and exit status.

Keep the resulting paths relative to one evidence JSON file. Use the current full commit and candidate ZIP checksum in the header.

```json
{
  "commit": "<full Git SHA>",
  "artifactSha256": "<candidate ZIP SHA-256>",
  "mutations": {
    "MUT-13": {
      "controlLog": "control-listeners.log",
      "mutantLog": "mutant13-listeners.log",
      "mutantArtifact": "mutant13.zip",
      "controlExit": 0,
      "mutantExit": 1
    }
  }
}
```

Pass the file through `./test.sh mutation --artifact /path/candidate.zip --swt-evidence /path/swt-mutations.json`. The runner compiles the original and mutants independently. It checks the control ZIP bytecode, the mutant ZIP bytecode, and the relevant assertions. Preserve the installed runtime logs and screenshots separately. Without the real probe evidence the two checks remain BLOCKED.
