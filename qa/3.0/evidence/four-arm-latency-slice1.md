# #87 four-arm installed latency — slice 1 (fixture catalog)

**Date:** 2026-12-05. **State:** slice 1 of #87; the catalog-scale and restart/slow/churn rows are still open (see "Not covered").

## Arms and setup

| Arm | What runs |
|---|---|
| native | stock DBeaver 26.2.4, native SQL Assist, Ctrl+Space |
| stable | SQL Ghost Text 3.1.1 (published stable ZIP), Ctrl+Alt+G |
| candidate | dev build `3.2.5.v202612051800-beta97` (`dev/3.0.0` after 30610f3 plus the harness changes), index off |
| prototype | the same ZIP, metadata index opted in for the connection, identified, one accepted table saved before measuring (`optin` probe: PASS) |

- Harness: `PROTOTYPE=1 qa/isolated/latency.sh <stable> <candidate> 10` (fresh isolated instances, 2 CPUs each).
- Fixture: PostgreSQL 16 with `postgres-fixture.sql` (140 schemas).
- Workload: five explicit-list cases, the same typing trace for every arm, arm order rotated each repetition; repetition 0 is the first use, 1–10 are warm.
- Endpoint: the first paint of a list that contains the expected row.
- Raw rows: [data/four-arm-latency-slice1.jsonl](data/four-arm-latency-slice1.jsonl) (220 rows). Summary: [data/four-arm-latency-slice1-summary.jsonl](data/four-arm-latency-slice1-summary.jsonl).

## Results (ms, useful paint after the shortcut)

| Metadata | native | stable 3.1.1 | candidate | prototype | prototype − candidate (paired) |
|---|---|---|---|---|---|
| first (n=5 per arm) | 5/5 useful, P50 37.0, P95 61.7 | 4/5, P50 63.1, P95 215.8 | 5/5, P50 57.4, P95 76.2 | 5/5, P50 62.8, P95 72.5 | P50 −1.3, P95 +5.8 |
| warm (n=50 per arm) | 50/50, P50 41.1, P95 63.2 | 40/50, P50 63.2, P95 77.8 | 50/50, P50 61.0, P95 76.3 | 50/50, P50 61.1, P95 76.8 | P50 +0.4, P95 +6.8 |

- With the index on, the explicit list adds no measurable latency at P50 and about 7 ms at P95. Warm list P95 stays under 100 ms in every arm.
- Stable 3.1.1 never finds `schema_fragment` (#68, fixed in 3.2.0). That is its only non-useful case.
- The fixed overhead against native (about 20 ms) is #81 and unchanged.

## Not covered (still open in #87)

- Catalogs of 1k/10k/100k objects and a practical 1M, with 100–1,000 active objects.
- Restart, slow-server and churn rows.
- Bytes, request counts and memory/disk per arm.
- Saved-hint usefulness: in this fixture the live list is complete, so no saved row is ever needed. Saved names help only when live lookups are slow, failing or truncated, and the slow and churn rows will measure that.
- Engine P95 <30 ms is covered by STANDARD (unchanged), not by this run.
