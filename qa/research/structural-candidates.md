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

## Precision pass (fix/4.0-structural-precision; owner ruling: no recall for wrong Ghost Text)

The 83 new wrong development ghosts of the table above (PostgreSQL +11, StarRocks +72), grouped by structure class
(`-Dsqlghost.ghosts=true` prints every ghost; baseline = same sources with `SqlStructures.offers` returning nothing):

| class | new wrong | verdict | change |
|---|---|---|---|
| CAST/`::` type, typed letters | 63 (59 `va`->varchar, 4 `ti`->tinyint, 4 PG `timestamp`->`timestamptz`) | a guess: VARIANT, VARBINARY, TIMESTAMP, TIME are valid; `timestamp` is already a complete type | list row kept; no ghost when another type name (known ordinary scalar types added) starts with the letters or they already spell one. Lost right ghosts: 30 StarRocks (`va` 25, `bi` 5), 0 PostgreSQL |
| `)` of a CTE, then `SELECT` (PostgreSQL) | 5 (0 right) | invalid for the statement: a data-modifying or VALUES CTE feeds INSERT, UPDATE, MERGE, or a comma follows | no ghost in PostgreSQL (list row stays); StarRocks unchanged (46 right, 0 wrong) |
| `WITH name`, `AS (` | 2 | `(column list)` or `MATERIALIZED` may come first | PostgreSQL: not certain after a bare name; ghosts only the word `AS`. StarRocks keeps it (24 right, 0 wrong) |
| `ELSE f(x)` then `END` | 4 (2 right) | an operator may follow a call or cast | list row only after `)`; after a plain operand unchanged (StarRocks 14 right, 0 wrong; BIRD 17 and 0) |
| `WHEN ... THEN` | 3 | `<` `>` of `ARRAY<...>` counted as comparison; earlier `=` counted for a later `AND f(x)` | comparison must stand outside brackets in the last condition |
| `UNION ALL` + `(` | 2 | the left operand is bracketed, so is the right | list row only |
| phrase ghosts (`CURRENT ROW`) | 1 (PG workload) | another valid continuation (`AS MATERIALIZED (`, `FULL OUTER JOIN`) exists beyond the first word | ghost is the next word only |

Development side, recall / Ghost Text right-wrong / keys saved, base -> structural (ac9825e) -> after the precision pass:

| set | PostgreSQL | StarRocks |
|---|---|---|
| development | .449 -> .459 -> .459 / 1992-623 -> 2064-634 -> 2062-623 / 6383 -> 6489 -> 6479 | .433 -> .449 -> .449 / 2446-825 -> 2704-897 -> 2661-825 / 5873 -> 6525 -> 6313 |
| BIRD development | .653 -> .655 -> .655 / 1922-441 -> 1991-441 -> 1991-441 | .653 -> .653 -> .653 / 1922-441 -> 1994-441 -> 1994-441 |
| dialect workload | .606 = = / 23-0 -> 26-1 -> 27-0 (r@1 .530 -> .515 -> .530) | .302 -> .333 = / 9-2 -> 13-2 -> 13-2 |

Ghost precision (right / (right+wrong)): PostgreSQL development 76.2% -> 76.8%, StarRocks 74.8% -> 76.3%, BIRD 81.3% -> 81.9%.
No ghost turned from right to wrong or from none to wrong on any set. Every remaining new ghost class is 100% right on
these sets (type names 42/0, FULL JOIN 19/0, CASE words 72/0, CTE `AS`/`SELECT` 72/0, set operation `SELECT` 55/0). The
evaluation side was not run again: it was read once by the first measurement and is not used to choose rules.
