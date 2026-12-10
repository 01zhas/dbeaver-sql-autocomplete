# Gate 10 corpus analytical-v1 re-run (3.3.0, 4.0.0-beta.5, local head)

Headless only (`AnalyticalReplay`, production engine path over SQLite, no installed DBeaver, no containers). Same Mac (arm64), same JVM
(openjdk 21.0.13), same harness class (compiled once per run from head `ed1d48a`), same corpus, same dependencies; the JAR is the only
variable. Raw harness output: `analytical-v1-rerun/{3.3.0,4.0.0-beta.5,head-ed1d48a}.txt` (open-test split, executions 0, 1, 2, 3, 5, 10, 50, 100).

Policy (owner ruling): G >= 0.25 is a desirable engineering objective, not a release blocker; G = 0.135 is a historical comparison point.
Nothing here was tuned or re-thresholded; the numbers are what the harness prints.

## Inputs

| Build | Artifact | sha256 |
|---|---|---|
| 3.3.0 | published ZIP `sql-ghost-text-3.3.0.zip`, plug-in JAR `dev.sqlghost.dbeaver_3.3.0.v202612062009.jar` | ZIP `8aecfe07…c7c5`, JAR `30f510eb…4b12` |
| 4.0.0-beta.5 | published ZIP, plug-in JAR `dev.sqlghost.dbeaver_4.0.0.v202612090745-beta5.jar` | ZIP `243c5472…3353` (matches SHA256SUMS), JAR `d103161e…0ff1` |
| local head | branch `feat/4.0-recommendation-engine` at `ed1d48a` (local; origin has `df62396`), built with `./build.sh`, not modified | JAR `ba041abb…fda44` |

Corpus (identical header line in all three runs): `analytical-v1 sha256=bc67326cec22cee640c6e6945fa12778c89c7d3ac5535b99973c6e7d6687d571`,
5,600 typing cases, family split 140/30/30, sealed=false, budget 20 ms; equals the sha recorded for the corpus in qa/3.0/PROGRESS (`bc67326c…d571`),
so the corpus is unchanged.

Frozen 2.0 reference (S2): taken from the committed `qa/3.0/evidence/analytical-v1-frozen-2.0.txt` (same corpus sha), not re-run now. Warm
(executions 1 and 2) open-test: correct 270, correctChars 4116 / 72042, S2 = 0.0571, precision 0.7500, coverage 0.3913. The harness
does not print G; G = (S3 - S2) / (1 - S2) is computed from the printed correctChars.

## Results, open-test (cold = executions 0, warm = executions 1 and 2; 1 and 2 are identical in every build)

| | 3.3.0 cold | 3.3.0 warm | beta.5 cold | beta.5 warm | head cold | head warm |
|---|---|---|---|---|---|---|
| eligible / forbidden | 690 / 150 | 690 / 150 | 690 / 150 | 690 / 150 | 690 / 150 | 690 / 150 |
| offers / correct | 30 / 30 | 570 / 570 | 30 / 30 | 570 / 570 | 30 / 30 | 570 / 570 |
| useful coverage | 0.0435 | 0.8261 | 0.0435 | 0.8261 | 0.0435 | 0.8261 |
| semantic precision | 1.0000 | 1.0000 | 1.0000 | 1.0000 | 1.0000 | 1.0000 |
| hallucinations | 0 | 0 | 0 | 0 | 0 | 0 |
| forbidden offers | 0 | 0 | 0 | 0 | 0 | 0 |
| correct chars / expected | 126 / 72042 | 10092 / 72042 | 126 / 72042 | 11382 / 72042 | 126 / 72042 | 11382 / 72042 |
| displayed savings S | 0.0017 | 0.1401 | 0.0017 | 0.1580 | 0.0017 | 0.1580 |
| mean correct length | 4.20 | 17.71 | 4.20 | 19.97 | 4.20 | 19.97 |
| useful tokens | 30 | 2760 | 30 | 3240 | 30 | 3240 |
| PREDICTED S (engine chained across lines) | 0.0017 | 0.2113 | 0.0017 | 0.2979 | 0.0017 | 0.2979 |
| wrong further lines (nextLinesWrong / nextLines) | 0 / 0 | 0 / 270 | 0 / 0 | 0 / 480 | 0 / 0 | 0 / 480 |

Frozen 2.0 for comparison, same split: cold precision 0.5000 / S 0.0017, warm precision 0.7500 / coverage 0.3913 / S 0.0571. All three builds
have precision and coverage above 2.0. The shared/newly covered/lost counters are not printed by this harness and were not recomputed.

## Gap closure G = (S3 - S2) / (1 - S2), S2 = 4116 / 72042

| Build | G displayed (warm) | G PREDICTED (warm, engine across lines) | G cold |
|---|---|---|---|
| 3.3.0 | 0.088 | 0.164 | 0.000 |
| 4.0.0-beta.5 | 0.107 | 0.255 | 0.000 |
| local head `ed1d48a` | 0.107 | 0.255 | 0.000 |

Historical G = 0.135 was measured on 3.1.0 dev `84117c1` with the multiline flag on (displayed S 0.1842; 0.088 with it off). The default
displayed line here is the comparable "multiline off" figure (3.3.0 reproduces 0.088, S 0.1401, so the harness is stable). The PREDICTED
line is an engine-only upper bound for what a multiline rendering could show; it is not a measurement of the installed editor. The harness has
no multiline-on rendering mode, so no like-for-like replacement for 0.135 is printed. beta.5 PREDICTED G 0.255 is above 0.25 as a
harness figure, but note it is a prediction chain, not displayed keystroke savings, and the displayed G is 0.107.

## Observations (no tuning, nothing changed)

- Head `ed1d48a` and beta.5 are byte-identical in every printed line (all executions 0 to 100): no engine change between them on this corpus.
- beta.5 over 3.3.0: warm displayed S +0.0179, mean correct length 17.71 to 19.97, further predicted lines 270 to 480; precision, coverage, hallucinations
  and forbidden offers unchanged. The gain is in the `revenue` (3822 to 4752 chars at exec 1) and window families.
- Positions with zero correct in every build (exec 1): changedSelect, renamedAlias, literal, siblingStatement; the abstention groups (comment,
  string, unboundQualifier, unknownRelation) offer nothing, as required.
- Not verified: installed-editor behaviour, rendering, timing (this is a headless engine replay; host was shared and timings were not recorded).
