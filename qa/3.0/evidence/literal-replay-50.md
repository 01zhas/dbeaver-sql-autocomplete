# #50 — value replay: evidence

> **3.1.0 update:** on the owner's authorization the JVM flag was removed; value replay is on by default in 3.1.0 behind the Preferences switch `replayLearnedValues` ("Continue remembered statements past a value…") and value learning. The matrix below runs in that default configuration, and with the switch off it confirms the original abstention. Release evidence: [release-3.1.0.md](release-3.1.0.md).

Production code: `PredictionEngine.replay` continues at a `STRING`/`NUMBER` placeholder of exact history only with the single learned value for that comparison, learned at or after the remembered statement's latest run (`singleValue`). Gated by `-Dsqlghost.experimental.valueReplay=true` **and** value learning; off by default, so the original literal-abstention contract is unchanged unless the flag is set. Templates never replay values. Real literals pass `validatedInsertion` only in a replay that inserted a resolved value; placeholder words never do.

## Owner verification list → tests

All through production ingestion (`FeedbackCollector`, journal, restart) and `PredictionPipeline`: `tests/acceptance/LiteralReplayAcceptanceTest.java`; unit cases in `LiteralValuesTest.literalReplay`.

| Requirement | Test |
|---|---|
| Learning disabled, cleared history | `learningDisabledAndClearedHistory`: run without learning, `setLearnValues(false)` (deletes values), connection clear |
| Connection, schema, column isolation | `connectionSchemaAndColumnIsolation` |
| Sensitive-value exclusions | `sensitiveStatementsNeverReplayValues` (`password` column) |
| Conflicting and stale values | `conflictingAndStaleValues`: two values; value older than the statement's latest run |
| Quoting and escaping | `quotingAndNumbers`: `'O''Brien'`, numeric `3` |
| Existing right context | `rightContextAndChangedOperators`: `ORDER BY` on the next line is not duplicated |
| Changed operators | same test: `<>`, `!=`, `>`, `LIKE`, `IN (` never get the `=` value |
| Persistence and restart | `persistsAcrossRestartAndForgetting` |
| Flag off / learning off | `singleValueContinuesOnlyWhenEnabled` |

Found while testing: a statement executed while value learning was off could still have its values learned if learning was switched on before the queued statement was stored. Fixed: `FeedbackCollector` captures the setting at execution time and requires it still on when storing.

## Regression (flag off, the shipped default)

FAST rc=0; full acceptance 489/0 (twice); golden report identical to `golden-base`; public-v1 extended `open-test` lines identical to beta 4. Frozen analytical-v1 (values off): identical to the frozen baseline on every shared line.

## Value learning on, flag on — reported separately, not the frozen baseline

`SQL_GHOST_REPLAY_VALUES=1` (the harness learns values as production does), final code `9bdcba4` with the recency tie; identical to the earlier run without the tie. analytical-v1 open-test, 690 eligible and 150 forbidden positions:

| executions | displayed savings off → on | predicted savings off → on | offers / correct (on) | forbidden offers | hallucinations |
|---|---|---|---|---|---|
| 1 | 0.1401 → 0.1438 | 0.2113 → 0.2348 | 570 / 570 | 0 | 0 |
| 3 | 0.1505 → 0.1542 | 0.2217 → 0.2452 | 630 / 630 | 0 | 0 |
| 10 | 0.1505 → 0.1542 | 0.2217 → 0.2452 | 630 / 630 | 0 | 0 |
| 100 | 0.1505 → 0.1542 | 0.2217 → 0.2452 | 630 / 630 | 0 | 0 |

Precision stays 1.000. The gain is small (+0.0037 displayed savings at n ≥ 3) and is not used as Gate 10 (#23) progress.
