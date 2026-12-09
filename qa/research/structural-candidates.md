# Structural candidates for PostgreSQL and StarRocks (workstreams F/G; #152)

`SqlStructures` offers what a half-written construct asks for next: `AS (` and the main `SELECT` of a CTE, `ALL`/`SELECT`
of a set operation, CAST and `::` types, `THEN`/`WHEN`/`ELSE`/`END`, window frame words and the running frame,
`FULL JOIN` (once `F` is typed) and the PostgreSQL upsert assignments built from the INSERT column list. List rows for
all; Ghost Text only where one word is left, never for the upsert. No other dialect changes. Identifiers come only from
the statement. The one derived artifact is the order of the type names (training side of `partition()`).

## Method and result

Cold `EvalHarness` replay (0 executions, synthetic metadata, headless; not installed, no server). Development side of the
partition (400 statements per dialect), public BIRD development, the two dialect workloads. The evaluation side was run
once after the configuration was fixed. No sealed holdout was read. Recall / Ghost Text right-wrong, before -> after:

| set | PostgreSQL | StarRocks |
|---|---|---|
| development | .449 -> .459 / 1992-623 -> 2064-634 | .433 -> .449 / 2446-825 -> 2704-897 |
| BIRD development | .653 -> .655 / 1922-441 -> 1991-441 | .653 -> .653 / 1922-441 -> 1994-441 |
| dialect workload | .606 = / 23-0 -> 26-1 | .302 -> .333 / 9-2 -> 13-2 |
| evaluation | .363 -> .372 / 1622-536 -> 1675-561 | .417 -> .432 / 2463-799 -> 2702-804 |
| BIRD evaluation | .658 -> .660 / 2727-549 -> 2827-554 | .658 = / 2727-549 -> 2827-554 |

r@1 and MRR rose on every set except the PostgreSQL workload (r@1 .530 -> .515: a longer row now precedes the single
word at two probes).

Of the 72 new wrong StarRocks development offers, 59 are `va` -> `varchar` where the regression test writes `VARIANT`.

## Largest misses left (development side)

Commas, brackets and literals; column and alias names before `FROM` is written; `=` after a join column; function names
that only a server catalog supplies.

## Snippet work already open (assessed, not duplicated)

PR #138 (supersedes the conflicting #126) adds explicit-list, linked-field templates that *start* a construct (CTE,
conditional SUM, CAST, running frame, grouped and joined query, date and JSON), with installed evidence on four engines
recorded on the PR. It conflicts with this line in `GhostTextAddIn.java` only. This change continues constructs already
under way and adds no template or linked editing.
