# Independent holdout protocol (gate 8)

Status: BLOCKED until an independent auditor controls the data. The implementation agent must never see, generate or tune on the holdout. The open golden set, property generators and the public replay corpus are development data, not a holdout.

## Roles

- **Auditor** (not the implementation agent): writes or selects the positions, seals them, runs the evaluation and publishes only aggregate results plus failing IDs.
- **Owner**: approves the auditor and the dataset source; confirms no private SQL, credentials or customer data are included.
- **Implementation agent**: supplies the runner and the exact RC artifact; receives aggregate results and failing IDs only after the RC is frozen.

## Dataset

1. At least 1,000 positions in the golden format (`qa/3.0/GOLDEN.md`), with MUST, ONE_OF, MAY, MUST_NOT and ABSTAIN expectations.
2. Coverage per category at least 30 positions: basic, case, multiline, boundaries, right context, aliases, nesting/CTE/set operations, joins, clauses, windows/expressions, history replay, functions, metadata cold/partial/warm, invalid input, Unicode/quoted, dialects (SQLite, PostgreSQL, MySQL, StarRocks).
3. Sources: synthetic schemas and SQL written for this purpose, or public sample databases. No owner workspace data.
4. Expectations are reviewed by a second person; ambiguous positions are rejected, not weakened.

## Sealing

1. The auditor stores the files outside this repository and publishes only their SHA-256 and count before evaluation.
2. The RC artifact SHA-256 and commit are recorded before the seal is opened.
3. No change to production code, thresholds or the runner between sealing and evaluation. A required change creates a new RC and a new holdout.

## Evaluation

```bash
# In a copy of the RC commit; the holdout directory replaces tests/golden for this run only.
./build.sh
cp -R /path/to/sealed/holdout/*.golden tests/golden/   # in a disposable checkout
QA_JAR=build/sql-ghost-text-experimental.jar ./junit.sh   # or the golden runner alone
```

Report: recall (MUST), semantic precision, incorrect offers, false abstention, required abstentions, hallucinations, determinism, and per-category counts, against the 3.0 targets (recall 100%, precision 100%, invalid 0, hallucinations 0, leakage 0, false abstention 0, determinism 100%). Targets are not moved. Failing IDs go back to the agent only as IDs and categories; their content stays sealed until the release decision.
