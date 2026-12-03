# Golden scenarios

Runner: `tests/acceptance/GoldenScenarioAcceptanceTest.java` (part of `./test.sh acceptance` and STANDARD). Fixtures: `tests/golden/*.golden`. Report: `test-results/golden-report.txt`.

## Production path

For each scenario the runner builds a fresh state and runs it twice (determinism):

1. History events go through `SqlHistory.remember` and `FeedbackCollector.confirmed` as DBeaver execution and acceptance events do; acceptances are finished per editor. Each event gets its own millisecond, in fixture order, so recency is defined. Literal-value learning is off.
2. The caret must end the line and pass `EditorPredictionEligibility.mayPredict`, as in the editor.
3. `PredictionPipeline.statement` resolves the active statement, `SqlCompletionContext.analyzeStatement` analyses it.
4. `PredictionPipeline.opening` and `rule` apply the keyword opening rule; otherwise `PredictionPipeline.predict` runs exact replay, normalized templates, verified functions and the statistical model, the same code the editor's background worker calls.

Metadata is the fixture's tables and columns: warm (complete), partial (listed names, loading not complete) or cold (nothing known). Keywords and comment syntax come from DBeaver's own SQLite, PostgreSQL and MySQL dialect classes (MySQL for StarRocks), generic SQL otherwise. Deadline is unlimited: latency is measured separately.

Not covered: learned-alias, WHERE-alias and dialect-template rules, literal values, the completion list, DBeaver semantic analysis (`SemanticAliases`), dialect-specific DBeaver keyword sets and installed-editor timing.

## Format

Blank lines separate scenarios; `#` starts a comment. `@key: value` lines set file defaults (`dialect`, `schema`, `catalog`, `conn`, `metadata`); `@table: schema.Name = col, col` declares metadata.

```
id: ALS-003 alias              # unique id and category
sql: SELECT * FROM Album al WHERE al.|   # | is the caret (a || operator is not); \n, \r, \t escapes
metadata: cold                 # warm (default), partial or cold
table main.Extra: A, B         # optional per-scenario table
history: exec*2 [schema=archive] SELECT ...   # exec | accept | manual, *N repeats, optional scope
expect: MUST "Title"           # insertion starts with the text
expect: ONE_OF "a" "b"         # starts with one of them
expect: MAY "x"                # empty, or starts with the text; several MAY lines are alternatives
expect: MUST_NOT "y"           # never starts with the text
expect: ABSTAIN                # no suggestion
known: DEFECT-ID               # expected failure, tracked; the test fails when it starts passing
```

Every offer is also checked for identifiers and string literals that appear nowhere in the document, history, metadata or dialect keywords (hallucination). Scenarios are development regression data, not an independent holdout.
