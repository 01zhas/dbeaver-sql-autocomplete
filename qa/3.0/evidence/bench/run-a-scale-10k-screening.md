# Slow-database benchmark, Run A — screening only (2026-12-05)

PostgreSQL catalog `sqlghost_scale_10k` (10,053 objects: 50 schemas, 1,001 relations, 9,002 columns) through Toxiproxy and the metaproxy, eight profiles, four arms (native DBeaver 26.2.4, stable 3.1.1, candidate = 3.2.5 development build `3.2.5.v202612051600-beta100` without the index, prototype = the same with the experimental index), one cold and five warm repetitions of seven cases per arm and profile, 2 CPUs per instance. Command: `qa/slowdb/bench.sh build/release/3.1.1/sql-ghost-text-3.1.1-p2.zip <beta100 portable zip> sqlghost_scale_10k gen_00049 "local remote moderate slow heavy critical flaky unavailable"`.

**Status: screening data, not a performance result.** Limitations that apply to every number below:

- Five warm repetitions: P95 is shown only where at least 20 samples exist and is not a tail estimate; no P99.
- Contaminated by other load: the release gates for 3.2.5 ran on the same machine from 1796450139 to 1796452234 (Unix time), overlapping the end of `local` and all of `remote`, `moderate` and the start of `slow`.
- Harness defects found by this run and fixed afterwards (they make the insertion and responsiveness columns empty here): the probe could not read the editor document (JDI `fieldByName` does not see private superclass fields, and the file-buffer document keeps a `CopyOnWriteTextStore`), so selection-to-insertion was not timed and all 12 responsiveness probes failed with "no editor document"; the request log was not copied because a missing responsiveness file stopped the script (copied afterwards from the still-running metaproxy). Return was still pressed on the chosen row, so later cases were typed after inserted text and the plug-in learned some glued statements; stage 2 uses reinstalled instances.
- The stable arm lists 6 attempts fewer: 3.1.1 has no saved-name case.

Screening observations to verify in stage 2 (not claims):

- Warm P50 with a useful row is 55–65 ms for all plug-in arms and 35–40 ms for native in every profile: the per-request work is local, the difference is the plug-in's own list path.
- First useful row after a restart grows with metadata delay for every arm; at `critical` (+5 s per metadata query) native needed 8.8 s, candidate 18.4 s, prototype 3.8 s (one cold sample per case, n = 6–7).
- Metadata requests: plug-in arms issue about 3.4 requests per attempt against 0.4–0.9 for native; under `heavy` only 1–4 of 35 warm attempts needed no request. The repeats are JDBC `DatabaseMetaData` column, imported-key and index queries of the plug-in's join and column lookups, which refresh after 10 minutes while a profile pass takes 11–18 minutes; native answers from DBeaver's navigator cache.
- `flaky` (20 % of metadata connections fail): stable 3.1.1 found the useful row in 6 of 42 attempts, the 3.2.5 builds in 32–33 of 42 (#99), native in 30 of 42.
- `unavailable`: no arm returns metadata rows (expected); see responsiveness in stage 2.

## Report

| Catalog | Profile | Arm | Useful | First useful ms | Warm P50 | Warm P95 | Warm P99 | Insert P50 | Insert P95 | Inserted right | Saved rows | Meta req/attempt | Meta KB/attempt | Warm hits |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| sqlghost_scale_10k | local | native | 42/42 | 40 | 39 | 62 | - | - | - | 0/42 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | local | stable | 36/42 | 61 | 57 | 84 | - | - | - | 0/36 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | local | candidate | 42/42 | 59 | 57 | 174 | - | - | - | 0/42 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | local | prototype | 42/42 | 58 | 56 | 96 | - | - | - | 0/42 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | remote | native | 41/42 | 37 | 58 | 510 | - | - | - | 0/41 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | remote | stable | 36/42 | 58 | 59 | 91 | - | - | - | 0/36 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | remote | candidate | 42/42 | 57 | 56 | 102 | - | - | - | 0/42 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | remote | prototype | 42/42 | 59 | 64 | 128 | - | - | - | 0/42 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | moderate | native | 41/42 | 40 | 36 | 251 | - | - | - | 0/41 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | moderate | stable | 36/42 | 51 | 57 | 96 | - | - | - | 0/36 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | moderate | candidate | 41/42 | 54 | 58 | 98 | - | - | - | 0/41 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | moderate | prototype | 41/42 | 56 | 56 | 179 | - | - | - | 0/41 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | slow | native | 39/42 | 39 | 40 | 59 | - | - | - | 0/39 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | slow | stable | 35/42 | 694 | 59 | 80 | - | - | - | 0/35 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | slow | candidate | 41/42 | 463 | 56 | 75 | - | - | - | 0/41 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | slow | prototype | 41/42 | 584 | 57 | 76 | - | - | - | 0/41 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | heavy | native | 39/42 | 4356 | 37 | 79 | - | - | - | 0/39 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | heavy | stable | 34/42 | 1847 | 58 | 4164 | - | - | - | 0/34 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | heavy | candidate | 39/42 | 3068 | 58 | 3801 | - | - | - | 0/39 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | heavy | prototype | 40/42 | 1619 | 59 | 3662 | - | - | - | 0/40 | 2 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | critical | native | 40/42 | 8765 | 35 | 134 | - | - | - | 0/40 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | critical | stable | 35/42 | 18163 | 58 | 8270 | - | - | - | 0/35 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | critical | candidate | 38/42 | 18367 | 57 | 6895 | - | - | - | 0/38 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | critical | prototype | 38/42 | 3767 | 58 | 7894 | - | - | - | 0/38 | 3 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | flaky | native | 30/42 | 42 | 42 | 62 | - | - | - | 0/30 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | flaky | stable | 6/42 | 73 | 64 | 66 | - | - | - | 0/6 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | flaky | candidate | 32/42 | 506 | 59 | 1335 | - | - | - | 0/32 | 0 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | flaky | prototype | 33/42 | 1141 | 56 | 70 | - | - | - | 0/33 | 1 | 0.0 | 0.0 | 35/35 |
| sqlghost_scale_10k | unavailable | native | 0/7 | - | - | - | - | - | - | 0/0 | 0 | 0.0 | 0.0 | - |
| sqlghost_scale_10k | unavailable | stable | 1/7 | 56 | - | - | - | - | - | 0/1 | 0 | 0.0 | 0.0 | - |
| sqlghost_scale_10k | unavailable | candidate | 0/7 | - | - | - | - | - | - | 0/0 | 0 | 0.0 | 0.0 | - |
| sqlghost_scale_10k | unavailable | prototype | 0/7 | - | - | - | - | - | - | 0/0 | 0 | 0.0 | 0.0 | - |

| Catalog | Profile | Pair | n | Δ P50 ms | Δ P95 ms |
|---|---|---|---|---|---|
| sqlghost_scale_10k | local | prototype − candidate | 42 | -0.0 | 15.7 |
| sqlghost_scale_10k | local | candidate − native | 42 | 18.5 | 39.4 |
| sqlghost_scale_10k | local | candidate − stable | 36 | -1.1 | 93.2 |
| sqlghost_scale_10k | remote | prototype − candidate | 42 | 1.0 | 44.9 |
| sqlghost_scale_10k | remote | candidate − native | 41 | 15.5 | 46.8 |
| sqlghost_scale_10k | remote | candidate − stable | 36 | 0.2 | 24.9 |
| sqlghost_scale_10k | moderate | prototype − candidate | 41 | 1.0 | 86.2 |
| sqlghost_scale_10k | moderate | candidate − native | 40 | 17.7 | 59.4 |
| sqlghost_scale_10k | moderate | candidate − stable | 35 | -0.3 | 23.2 |
| sqlghost_scale_10k | slow | prototype − candidate | 41 | -0.3 | 118.1 |
| sqlghost_scale_10k | slow | candidate − native | 39 | 16.5 | 34.6 |
| sqlghost_scale_10k | slow | candidate − stable | 35 | -1.0 | 11.0 |
| sqlghost_scale_10k | heavy | prototype − candidate | 39 | -1.6 | 1311.3 |
| sqlghost_scale_10k | heavy | candidate − native | 36 | 19.0 | 8215.2 |
| sqlghost_scale_10k | heavy | candidate − stable | 33 | 0.5 | 2481.8 |
| sqlghost_scale_10k | critical | prototype − candidate | 36 | 0.7 | 7843.0 |
| sqlghost_scale_10k | critical | candidate − native | 36 | 17.2 | 18174.3 |
| sqlghost_scale_10k | critical | candidate − stable | 33 | 1.5 | 6844.9 |
| sqlghost_scale_10k | flaky | prototype − candidate | 30 | -2.1 | 366.8 |
| sqlghost_scale_10k | flaky | candidate − native | 22 | 18.5 | 1311.7 |
| sqlghost_scale_10k | flaky | candidate − stable | 6 | 1.6 | 433.8 |

| Catalog | Profile | Arm | RSS MB | Heap used MB | CPU s (cumulative) | Index KB |
|---|---|---|---|---|---|---|
| sqlghost_scale_10k | local | native | 392 | 81 | 76 | 0 |
| sqlghost_scale_10k | local | stable | 396 | 76 | 85 | 0 |
| sqlghost_scale_10k | local | candidate | 411 | 82 | 93 | 0 |
| sqlghost_scale_10k | local | prototype | 405 | 72 | 96 | 228 |
| sqlghost_scale_10k | remote | native | 381 | 69 | 103 | 0 |
| sqlghost_scale_10k | remote | stable | 399 | 91 | 119 | 0 |
| sqlghost_scale_10k | remote | candidate | 408 | 81 | 118 | 0 |
| sqlghost_scale_10k | remote | prototype | 404 | 97 | 126 | 204 |
| sqlghost_scale_10k | moderate | native | 398 | 83 | 102 | 0 |
| sqlghost_scale_10k | moderate | stable | 401 | 67 | 123 | 0 |
| sqlghost_scale_10k | moderate | candidate | 393 | 84 | 134 | 0 |
| sqlghost_scale_10k | moderate | prototype | 407 | 64 | 126 | 216 |
| sqlghost_scale_10k | slow | native | 424 | 94 | 92 | 0 |
| sqlghost_scale_10k | slow | stable | 407 | 84 | 97 | 0 |
| sqlghost_scale_10k | slow | candidate | 407 | 79 | 107 | 0 |
| sqlghost_scale_10k | slow | prototype | 406 | 72 | 102 | 284 |
| sqlghost_scale_10k | heavy | native | 394 | 86 | 90 | 0 |
| sqlghost_scale_10k | heavy | stable | 395 | 65 | 131 | 0 |
| sqlghost_scale_10k | heavy | candidate | 410 | 68 | 127 | 0 |
| sqlghost_scale_10k | heavy | prototype | 427 | 107 | 118 | 216 |
| sqlghost_scale_10k | critical | native | 396 | 55 | 103 | 0 |
| sqlghost_scale_10k | critical | stable | 408 | 76 | 128 | 0 |
| sqlghost_scale_10k | critical | candidate | 400 | 83 | 124 | 0 |
| sqlghost_scale_10k | critical | prototype | 477 | 68 | 119 | 204 |
| sqlghost_scale_10k | flaky | native | 418 | 102 | 76 | 0 |
| sqlghost_scale_10k | flaky | stable | 402 | 69 | 100 | 0 |
| sqlghost_scale_10k | flaky | candidate | 408 | 70 | 101 | 0 |
| sqlghost_scale_10k | flaky | prototype | 461 | 87 | 102 | 208 |
| sqlghost_scale_10k | unavailable | native | 387 | 76 | 64 | 0 |
| sqlghost_scale_10k | unavailable | stable | 380 | 72 | 67 | 0 |
| sqlghost_scale_10k | unavailable | candidate | 381 | 66 | 72 | 0 |
| sqlghost_scale_10k | unavailable | prototype | 437 | 60 | 71 | 60 |
