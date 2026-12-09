# 4.0 measurements: document growth, learning, restart

Headless JVM on one Mac shared with other agents (load average about 5 on 11 CPUs): timings are indicative, not
performance evidence. Not covered: installed DBeaver, its partitioner and semantic model, JDBC, painting, PostgreSQL
partitions. Rerun: `./test.sh fast DocumentGrowthTest LearningReplayMeasurementTest` (`-Dsqlghost.stops=true` via
`JAVA_TOOL_OPTIONS` prints where replay stopped).

## Document growth (n=2000 per row, 1000 warm-up; caret at the end)

| Lines | Characters | P50 ms | P95 ms | P99 ms | Allocated per completion |
|---|---|---|---|---|---|
| 100 | 2 076 | 0.27 | 0.28 | 0.29 | 148 KB |
| 1 000 | 20 741 | 0.36 | 0.38 | 0.44 | 153 KB |
| 5 000 | 103 741 | 0.36 | 0.38 | 0.39 | 152 KB |
| 10 000 | 207 491 | 0.36 | 0.38 | 0.47 | 152 KB |
| 50 000 | 1 037 491 | 0.36 | 0.38 | 0.39 | 152 KB |

Caret in the middle is within the same range (P99 at most 0.82 ms). The per-keystroke path reads only
`caret ± 4096` characters (`GhostTextAddIn.editorSnapshot`), so it does not grow with the document. About 95% of the
allocation is the prediction pipeline.

Steps that do copy the whole document (n=200; 2.0 MB and P50 0.33 ms per copy at 50 000 lines):

- `PostgresPartitions.java:50`: copy on the UI thread when the PostgreSQL partition mirror is created, followed by a
  full partitioning on its worker (not measured). It is recreated after 1024 unconsumed edits (`:74`).
- `GhostTextAddIn.java:1431`, `:1486`, `:1492-1493`: accepting a snippet copies the document, and again for each of up to
  200 undo steps.

## Learning (exact history, multiline on, warm complete metadata)

A scripted user types one token at a time and accepts every ghost that matches the statement exactly. "Respelled" is a
ghost differing only in case or spacing; there were no other wrong ghosts after learning.

| Statement | 0 runs | 1, 2 or 5 runs | After restart | Respelled |
|---|---|---|---|---|
| aggregate (180 chars) | 4 | 116 (3 accepts, all multiline) | same | 10 (#155) |
| JSON report (254) | 5 | 144 (11, 2 multiline) | same | 5 |
| CTE with window (237) | 4 | 151 (8, 2 multiline) | same | 2 |

- One execution gives everything; repetitions add nothing. Restart keeps replay unchanged (`prediction-history.tsv`).
- Where replay stops: #156.
- Line store (`learned-sql.tsv`, explicit list only): lines following the first line with a quote or digit are not
  persisted (`SqlHistory.java:67`, deliberate privacy rule).
- The observed-join graph is not rebuilt from the journal on start (`FeedbackCollector.java:61` restores history only).
  By code reading; not measured.

Statements are not learned when: not a successful user execution or recording is off (`HistoryCapture.java:64`, `:241`,
`:245`); longer than 8192 characters (`FeedbackCollector.java:75`, asserted); more than 4096 tokens or containing an
inner `;` (`HistoryIndex.java:313`). History is scoped by connection, dialect, catalog and schema.

## Installed replay, 10 rounds (`bc5d49a` against v3.3.0)

VA-WL in a disposable DBeaver, local StarRocks, one run per version. This replay was used for tuning.

| | v3.3.0 | 4.0 |
|---|---|---|
| Useful of 240 | 154 | 230 (229 with list rank <= 10) |
| Missed | 86 | 10 |
| Later rounds, list p50 / p95 / p99 ms | 22 / 44 / 48 | 2 / 46 / 47 |
| Later rounds, ghost p50 / p95 / p99 ms | 1 / 23 / 32 | 1 / 21 / 25 |
| First round, list p50 / max ms (n = 7 and 13) | 24 / 192 | 21 / 231 |

Latencies cover only opportunities that got a suggestion, so the two versions' samples differ. First-round samples are
too few for percentiles. Nothing here measures a slow or remote database.

## Slow database (300 ms added to every server reply, `e505ef0` against v3.3.0)

VA-WL, StarRocks through a latency proxy, one run per version, 3 rounds: 41 -> 65 of 72 useful. First round alone
10 -> 19 of 24, but 4.0 is later on the cold schema name and misses the first table list after `schema.` and the first
columns after `alias.`, which v3.3.0 shows after 1.0 and 1.3 s. This is a regression. Critical and unavailable database
profiles are not measured.

## Unresponsive database (`dabd341` against v3.3.0)

VA-WL, one round on a working StarRocks, then one round in the same DBeaver with every server reply held back
indefinitely; one run per version. Useful of 24: v3.3.0 10 warm / 16 stalled, 4.0 23 / 23, 4.0 maximum 55 ms while
stalled. Each version's DBeaver log had one line mentioning `dev.sqlghost`; its content was not captured. A stall
shorter than the cache lifetime only: a database unavailable from startup is not measured.

## Second holdout (VA-H2, `0d3e7b4` against v3.3.0)

CTE, subquery shapes and a mixed-case table, one run per version, plug-in not changed afterwards. Useful of 51:
v3.3.0 33, 4.0 37 (misses 18 -> 14, 1.3x). A first attempt was discarded because the harness typed invalid SQL
(DBeaver's auto-closed bracket). Missed by 4.0 in every round: the mixed-case table by a lowercase fragment (#159) and
a CTE's output column after its alias. The two holdouts (1.3x and 1.4x) do not support a 5x claim.

## Large document in an installed DBeaver (10,000 lines, `ff23e7b` against v3.3.0)

Script prefilled while DBeaver was stopped, VA-WL typed at its end, 2 rounds, one run per version. Useful of 48: 17 and
39. First round after opening: suggestions missing or 0.4-2.3 s late for the first steps in both versions; the second
round is back to about 1-160 ms. The same restart with a small script showed no such delay. Cause not established.

## Wired recommendation engine (2026-12-08, installed disposable DBeaver 26.2.4)

| Check | Pre-wiring | Wired |
|---|---|---|
| Acceptance set (12) | 12 pass (1e29b94) | 11 pass at 5b8edc1 (VA-139 failed), 12 pass after the case fold |
| VA-WL useful of 72 | 69 | 69 (5b8edc1) |
| VA-HO useful of 54 (spent holdout) | 53 | 53; expected name often rank 2 behind a learned continuation after round 1 |
| STANDARD | pass | pass (5b8edc1) |

One run each; shared host, so latencies are not performance evidence.

## Slow connection and server-side requests (2026-12-08, 2a2fc77)

VA-WL, 3 rounds, one run per arm, StarRocks audit log. Statement counts include DBeaver's own queries.

| | v3.3.0 | 4.0 |
|---|---|---|
| Direct: statements / information_schema / SHOW | 238 / 12 / 169 | 209 / 13 / 130 |
| 300 ms per reply: statements / information_schema / SHOW | 218 / 13 / 136 | 200 / 13 / 96 |
| 300 ms per reply: useful of 72 | 41 | 67 |
| First table list after `schema.` | 1.0 s | 3.2 s (9 s wait run) |
| First `lower(` ghost | 0.5 s | 2.0 s |

SHOW statements fell 23-29%; no 5x reduction. #162 stays open: the single lane is still running or holding lookups for the
half-typed word when the schema's listing is requested. The log also repeats identical exact-name lookups.

## After the #162 and #167 fixes (2026-12-08, 093a065, installed, one run, shared host)

| | before | after | v3.3.0 |
|---|---|---|---|
| 300 ms: first table list after `schema.` | 3.2 s | 1.08 s | 1.0 s |
| 300 ms: first `lower(` ghost | 2.0 s | 0.53 s | 0.5 s |
| 300 ms: useful of 72 / SHOW statements | 67 / 96 | 68 / 84 | 41 / 136 |
| Direct: useful of 72 | 69 | 69 | 39 |

STANDARD pass; installed acceptance 12/12 (#168 did not recur).

## Headless evaluation baseline (`EvalHarness`, 30 synthetic groups written by an agent: not an independent holdout)

| dev split | candidate recall | recall@1 | MRR | inline correct / wrong |
|---|---|---|---|---|
| no history | 0.534 | 0.349 | 0.391 | 0.204 / 0.067 |
| after 1 execution | 0.887 | 0.861 | 0.871 | 0.770 / 0.036 |

The inline gate and case-fold fixes (6b82373) change no metric on this corpus.

## #164: where the time goes after opening a 10,000-line script (2026-12-08)

Disposable DBeaver 26.2.4 and StarRocks, the 10,000 one-line statements above (no string, comment or quoted name),
restart, JFR `profile` inside the container. One run per arm. "Pair" is two keys sent back to back, timed until the
second is in the document, so it includes the editor's work for the first (40 pairs per phase).

| Pair latency, median / P90 / max (ms) | Stock DBeaver | With the plug-in (`4094207`) |
|---|---|---|
| Script as opened | 93 / 420 / 2173 | 106 / 401 / 1460 |
| String literal typed on the caret's line | 105 / 109 / 110 | 123 / 135 / 271 |
| The same literal now on an earlier line | 16 / 25 / 27 | 14 / 23 / 28 |

- UI-thread samples are dominated by `FastPartitioner.documentChanged2` -> DBeaver's `SQLPartitionScanner` on every
  keystroke, with and without the plug-in (stock: 1117 of 1358 samples). In the plug-in VA-WL run 33 of 1729 UI-thread
  samples have a plug-in frame (about 20 of them `Familiarity.words`).
- It is not tied to the first minute: it lasts until a literal or comment exists on a line shortly before the edit.
  Only literals directly before the edit were measured; one far above it would, by the same inference, not help. VA-WL types
  its first literals in round 1, which is why round 2 looked normal. That the scanner restarts from the top of the file
  without such a partition is inferred from the timings, not read in DBeaver's source.
- Control, same script plus a last line `SELECT 'x';`, VA-WL with the plug-in, same restart: after the first three steps
  (937 ms ghost, 1977 ms parameter information on a cold start) round 1 shows its suggestions in 1-232 ms; without that
  line, steps 4-10 (FROM keyword to alias columns) showed nothing.

Owner of the delay: DBeaver's editor. No plug-in change and no fix claimed.

## #164: the plug-in's own share per key, 1k / 10k / 30k lines (2026-12-09, `55d3746`)

Installed disposable DBeaver 26.2.4, one run per arm, shared host (indicative only). Script restarted with the caret at
the end, one warm-up statement, then typing under JFR (`jdk.ExecutionSample#period=1ms`, stack depth 512). Counts are
Java CPU samples with a `dev.sqlghost` frame (one sample is about 1-2 ms; native painting is not sampled). "literal" has
a string literal every 20th line and just above the caret; "plain" has none.

| StarRocks, 153 keys | UI thread, all | UI, plug-in | Worker, plug-in |
|---|---|---|---|
| 1k literal / plain | 118 / 540 | 36 / 31 | 17 / 19 |
| 10k literal / plain | 140 / 3961 | 32 / 28 | 19 / 18 |
| 30k literal / plain | 195 / 10440 | 30 / 23 | 24 / 26 |

- Plug-in cost does not grow with the document: about 0.2 samples per key on the UI thread, 0.1-0.2 on the worker.
  The rest of the growth is DBeaver's partition scanner and line tracking.
- PostgreSQL (132 keys), literal scripts: UI plug-in 29-31 of 125-151, partition mirror 3-8 samples. Plain 1k: mirror
  752 samples beside 948 on the UI thread. Plain 10k and 30k: the UI thread was still behind the keys, so no completion
  ran and the plug-in's share of a completion was not measured there; the mirror used 1864 samples at 10k.
- PostgreSQL, plain, 30 keys sent in 3.3 s, until the UI thread is idle (its CPU time), stock / plug-in:
  10k 10.0 / 10.1 s (CPU 8.7 / 9.1 s), 30k 29.8 / 30.0 s (CPU 27.8 / 28.0 s). The stall is DBeaver's.
- Unchanged content: the plug-in reads `caret ± 4096` characters (statement and analysis, off the UI thread) and, per
  list refresh, `Familiarity` rescans up to 80 KiB on the UI thread. Headless: 0.8-1.2 ms and 0.7-0.9 MB per call, the
  same at 1k, 10k and 30k lines. It is the largest single plug-in item on the UI thread (4-15 of its samples).
  Both are bounded, so no cache was added.
- PostgreSQL only: `PostgresPartitions` copies the whole document once and then partitions its own mirror off the UI
  thread, repeating DBeaver's scan cost on a second core in plain scripts.
