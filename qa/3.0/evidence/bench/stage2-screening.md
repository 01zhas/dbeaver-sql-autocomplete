# Slow-database benchmark, stage 2 screening (2026-12-05)

Released **3.2.5** (`sql-ghost-text-3.2.5-portable.zip`, as "candidate" and, with the experimental index on, "prototype") against stable 3.1.1 and native DBeaver 26.2.4, PostgreSQL catalogs of 1,013 / 100,203 / 1,000,503 objects, profiles `local` and `heavy` (RTT 200 ms, +3 s per metadata query, concurrent workload), one cold and one warm repetition per case, freshly created instances (2 CPUs each), probe with the fixes of `0edb988` and `b857e42`. Commands: `BENCH_OUT=build/slowdb/bench/stage2-screen/<db> qa/slowdb/bench.sh build/release/3.1.1/sql-ghost-text-3.1.1-p2.zip build/release/3.2.5/sql-ghost-text-3.2.5-portable.zip <db> <gen_NNNNN> "local heavy" 1`.

**Status: screening.** n = 5–7 per arm and profile: medians only, no tail estimates. Purpose: find where repeated measurement is worth it.

Observations:

- **Catalog size barely matters** for any arm between 1k and 1M objects: warm P50 35–41 ms native, 50–70 ms plug-in; cold `local` 39–61 ms. All lookups are scoped to the typed schema or relation.
- **First useful row under `heavy`** (+3 s per metadata query): plug-in arms 2.2–2.7 s on 1k and 1M, native 4.4–4.9 s; on 100k the 3.2.5 arms took 4.9–5.3 s (n = 5, one cold sample per case). To be measured repeatedly (stage 2, `slow` and `critical` ×10).
- **Selection to insertion** (Return until the document changed): 19–26 ms locally for every arm; 38–57 ms for plug-in arms under `heavy` (native ~20 ms).
- **Metadata requests per attempt**, cold / warm: native 2.3–4.9 / 0.0; 3.1.1 8.6–18.1 / 2.3–3.0; 3.2.5 8.9–12.9 / 2.6–3.4. The warm requests are column-detail lookups of the automatically selected row: per new column one column query plus three table-level queries re-read every time (#103, root cause and proposed fix there).
- **Responsiveness under `heavy`:** no lost keys in any arm (key-to-document P50 about 19–24 ms; the plug-in's P95 up to 83 ms under 1M). After Ctrl+Alt+G the SQL Ghost list opens at once in a loading state and holds the keyboard (the next key goes to its filter, by design); the screening probe still counted that as a failure, corrected in `b857e42`. **Native DBeaver showed its completion list again after Escape** ("late popup") in every PostgreSQL `heavy` run; no plug-in arm did.
- **StarRocks** could not be measured: the isolated DBeaver cannot load the StarRocks JDBC driver offline (#104).

## Report

| Catalog | Profile | Arm | Useful | First n | First P50 ms | First P95 ms | Warm n | Warm P50 | Warm P95 | Warm P99 | Insert P50 | Inserted right | Saved rows | Meta req/attempt | Meta KB/attempt | Warm hits |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| sqlghost_scale_100k | local | native | 14/14 | 7 | 41 | - | 7 | 41 | - | - | 20 | 14/14 | 0 | 4.1 | 20.7 | 7/7 |
| sqlghost_scale_100k | local | stable | 12/14 | 6 | 58 | - | 6 | 59 | - | - | 21 | 11/12 | 0 | 25.1 | 34.8 | 5/7 |
| sqlghost_scale_100k | local | candidate | 14/14 | 7 | 55 | - | 7 | 60 | - | - | 24 | 14/14 | 0 | 20.8 | 36.4 | 4/7 |
| sqlghost_scale_100k | local | prototype | 14/14 | 7 | 57 | - | 7 | 62 | - | - | 21 | 14/14 | 0 | 25.2 | 49.0 | 4/7 |
| sqlghost_scale_100k | heavy | native | 12/14 | 5 | 4382 | - | 7 | 38 | - | - | 19 | 10/12 | 0 | 4.7 | 21.6 | 7/7 |
| sqlghost_scale_100k | heavy | stable | 11/14 | 5 | 2280 | - | 6 | 59 | - | - | 57 | 11/11 | 0 | 11.6 | 37.8 | 1/7 |
| sqlghost_scale_100k | heavy | candidate | 12/14 | 5 | 5314 | - | 7 | 52 | - | - | 56 | 12/12 | 0 | 11.7 | 40.4 | 1/7 |
| sqlghost_scale_100k | heavy | prototype | 12/14 | 5 | 4920 | - | 7 | 52 | - | - | 38 | 12/12 | 0 | 11.7 | 40.5 | 1/7 |
| sqlghost_scale_1k | local | native | 14/14 | 7 | 41 | - | 7 | 40 | - | - | 20 | 14/14 | 0 | 3.4 | 13.2 | 7/7 |
| sqlghost_scale_1k | local | stable | 12/14 | 6 | 55 | - | 6 | 63 | - | - | 23 | 11/12 | 0 | 29.8 | 29.4 | 5/7 |
| sqlghost_scale_1k | local | candidate | 14/14 | 7 | 55 | - | 7 | 57 | - | - | 21 | 14/14 | 0 | 23.6 | 24.8 | 4/7 |
| sqlghost_scale_1k | local | prototype | 14/14 | 7 | 58 | - | 7 | 57 | - | - | 21 | 14/14 | 0 | 24.4 | 25.2 | 4/7 |
| sqlghost_scale_1k | heavy | native | 12/14 | 5 | 4886 | - | 7 | 49 | - | - | 20 | 10/12 | 0 | 7.3 | 29.1 | 7/7 |
| sqlghost_scale_1k | heavy | stable | 11/14 | 5 | 2672 | - | 6 | 56 | - | - | 39 | 11/11 | 0 | 17.6 | 51.6 | 0/7 |
| sqlghost_scale_1k | heavy | candidate | 12/14 | 5 | 2466 | - | 7 | 70 | - | - | 38 | 12/12 | 0 | 17.4 | 58.0 | 1/7 |
| sqlghost_scale_1k | heavy | prototype | 12/14 | 5 | 2527 | - | 7 | 61 | - | - | 28 | 12/12 | 0 | 17.4 | 58.0 | 1/7 |
| sqlghost_scale_1m | local | native | 14/14 | 7 | 39 | - | 7 | 41 | - | - | 20 | 14/14 | 0 | 2.1 | 13.9 | 7/7 |
| sqlghost_scale_1m | local | stable | 12/14 | 6 | 52 | - | 6 | 59 | - | - | 20 | 11/12 | 0 | 12.4 | 21.8 | 5/7 |
| sqlghost_scale_1m | local | candidate | 14/14 | 7 | 54 | - | 7 | 57 | - | - | 26 | 14/14 | 0 | 10.9 | 20.9 | 4/7 |
| sqlghost_scale_1m | local | prototype | 14/14 | 7 | 61 | - | 7 | 59 | - | - | 21 | 12/14 | 0 | 12.9 | 28.1 | 4/7 |
| sqlghost_scale_1m | heavy | native | 14/14 | 7 | 4926 | - | 7 | 35 | - | - | 20 | 12/14 | 0 | 2.2 | 14.2 | 7/7 |
| sqlghost_scale_1m | heavy | stable | 11/14 | 5 | 2302 | - | 6 | 50 | - | - | 50 | 11/11 | 0 | 5.9 | 26.1 | 0/7 |
| sqlghost_scale_1m | heavy | candidate | 12/14 | 5 | 2455 | - | 7 | 64 | - | - | 43 | 12/12 | 0 | 5.7 | 11.1 | 1/7 |
| sqlghost_scale_1m | heavy | prototype | 12/14 | 5 | 2245 | - | 7 | 57 | - | - | 47 | 12/12 | 0 | 5.8 | 21.2 | 1/7 |

| Catalog | Profile | Pair | n | Δ P50 ms | Δ P95 ms |
|---|---|---|---|---|---|
| sqlghost_scale_100k | local | prototype − candidate | 14 | 1.2 | - |
| sqlghost_scale_100k | local | candidate − native | 14 | 15.2 | - |
| sqlghost_scale_100k | local | candidate − stable | 12 | -4.5 | - |
| sqlghost_scale_100k | heavy | prototype − candidate | 12 | -0.9 | - |
| sqlghost_scale_100k | heavy | candidate − native | 10 | 15.2 | - |
| sqlghost_scale_100k | heavy | candidate − stable | 11 | 1.5 | - |
| sqlghost_scale_1k | local | prototype − candidate | 14 | 0.9 | - |
| sqlghost_scale_1k | local | candidate − native | 14 | 16.5 | - |
| sqlghost_scale_1k | local | candidate − stable | 12 | 2.7 | - |
| sqlghost_scale_1k | heavy | prototype − candidate | 12 | -6.2 | - |
| sqlghost_scale_1k | heavy | candidate − native | 10 | 21.0 | - |
| sqlghost_scale_1k | heavy | candidate − stable | 11 | 1.9 | - |
| sqlghost_scale_1m | local | prototype − candidate | 14 | 1.2 | - |
| sqlghost_scale_1m | local | candidate − native | 14 | 15.9 | - |
| sqlghost_scale_1m | local | candidate − stable | 12 | -2.0 | - |
| sqlghost_scale_1m | heavy | prototype − candidate | 12 | 1.5 | - |
| sqlghost_scale_1m | heavy | candidate − native | 12 | 20.0 | - |
| sqlghost_scale_1m | heavy | candidate − stable | 11 | 4.5 | - |

| Profile | Arm | Statement | Keys lost | Key P50 ms | Key P95 ms | Key max ms | Key after request ms | Escape closed ms | Late popup |
|---|---|---|---|---|---|---|---|---|---|
| heavy | native | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 21 | 23 | 19 | 24 | yes |
| heavy | native | `SELECT * FROM analytics.fact…` | 0/37 | 19 | 22 | 23 | 18 | 19 | yes |
| heavy | native | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 21 | 23 | 19 | 22 | yes |
| heavy | native | `SELECT * FROM analytics.fact…` | 0/37 | 20 | 23 | 34 | 20 | 18 | yes |
| heavy | native | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 26 | 30 | 20 | 23 | yes |
| heavy | native | `SELECT * FROM analytics.fact…` | 0/37 | 20 | 25 | 28 | 18 | 19 | yes |
| heavy | stable | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 28 | 32 | list | 44 | no |
| heavy | stable | `SELECT * FROM analytics.fact…` | 0/37 | 19 | 26 | 27 | -1 | 39 | no |
| heavy | stable | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 23 | 23 | list | 39 | no |
| heavy | stable | `SELECT * FROM analytics.fact…` | 0/37 | 18 | 24 | 27 | -1 | 41 | no |
| heavy | stable | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 32 | 35 | list | 40 | no |
| heavy | stable | `SELECT * FROM analytics.fact…` | 0/37 | 20 | 36 | 38 | list | 46 | no |
| heavy | candidate | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 34 | 38 | list | 21 | no |
| heavy | candidate | `SELECT * FROM analytics.fact…` | 0/37 | 21 | 35 | 56 | -1 | 41 | no |
| heavy | candidate | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 34 | 53 | list | 41 | no |
| heavy | candidate | `SELECT * FROM analytics.fact…` | 0/37 | 24 | 73 | 77 | -1 | 44 | no |
| heavy | candidate | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 29 | 30 | list | 18 | no |
| heavy | candidate | `SELECT * FROM analytics.fact…` | 0/37 | 21 | 37 | 91 | -1 | 40 | no |
| heavy | prototype | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 35 | 60 | list | 90 | no |
| heavy | prototype | `SELECT * FROM analytics.fact…` | 0/37 | 19 | 50 | 58 | -1 | 40 | no |
| heavy | prototype | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 43 | 50 | list | 41 | no |
| heavy | prototype | `SELECT * FROM analytics.fact…` | 0/37 | 24 | 83 | 108 | -1 | 41 | no |
| heavy | prototype | `SELECT * FROM sales.orders o…` | 0/41 | 23 | 66 | 83 | list | 40 | no |
| heavy | prototype | `SELECT * FROM analytics.fact…` | 0/37 | 22 | 64 | 69 | -1 | 43 | no |

| Catalog | Profile | Arm | RSS MB | Heap used MB | CPU s (cumulative) | Index KB |
|---|---|---|---|---|---|---|
| sqlghost_scale_1k | local | native | 366 | 72 | 31 | 0 |
| sqlghost_scale_1k | local | stable | 398 | 64 | 37 | 0 |
| sqlghost_scale_1k | local | candidate | 389 | 78 | 39 | 0 |
| sqlghost_scale_1k | local | prototype | 391 | 65 | 37 | 132 |
| sqlghost_scale_1k | heavy | native | 460 | 151 | 49 | 0 |
| sqlghost_scale_1k | heavy | stable | 385 | 65 | 65 | 0 |
| sqlghost_scale_1k | heavy | candidate | 388 | 59 | 63 | 0 |
| sqlghost_scale_1k | heavy | prototype | 421 | 65 | 62 | 188 |
| sqlghost_scale_100k | local | native | 377 | 59 | 31 | 0 |
| sqlghost_scale_100k | local | stable | 392 | 80 | 38 | 0 |
| sqlghost_scale_100k | local | candidate | 386 | 83 | 38 | 0 |
| sqlghost_scale_100k | local | prototype | 391 | 87 | 38 | 128 |
| sqlghost_scale_100k | heavy | native | 420 | 100 | 48 | 0 |
| sqlghost_scale_100k | heavy | stable | 392 | 93 | 61 | 0 |
| sqlghost_scale_100k | heavy | candidate | 396 | 65 | 67 | 0 |
| sqlghost_scale_100k | heavy | prototype | 405 | 84 | 68 | 188 |
| sqlghost_scale_1m | local | native | 384 | 65 | 32 | 0 |
| sqlghost_scale_1m | local | stable | 394 | 66 | 41 | 0 |
| sqlghost_scale_1m | local | candidate | 394 | 74 | 39 | 0 |
| sqlghost_scale_1m | local | prototype | 384 | 69 | 38 | 132 |
| sqlghost_scale_1m | heavy | native | 451 | 71 | 53 | 0 |
| sqlghost_scale_1m | heavy | stable | 400 | 65 | 68 | 0 |
| sqlghost_scale_1m | heavy | candidate | 390 | 79 | 65 | 0 |
| sqlghost_scale_1m | heavy | prototype | 403 | 69 | 67 | 176 |
