| Catalog | Profile | Arm | Useful | First n | First P50 ms | First P95 ms | Warm n | Warm P50 | Warm P95 | Warm P99 | Insert P50 | Inserted right | Saved rows | Meta req/attempt | Meta KB/attempt | Warm hits |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| sqlghost_scale_100k | slow | native | 93/105 | 23 | 536 | 4998 | 70 | 40 | 105 | - | 18 | 93/93 | 0 | 1.6 | 6.7 | 63/70 |
| sqlghost_scale_100k | slow | stable | 100/105 | 30 | 703 | 10429 | 70 | 57 | 84 | - | 19 | 100/100 | 0 | 5.2 | 11.5 | 17/70 |
| sqlghost_scale_100k | slow | candidate | 100/105 | 30 | 61 | 10437 | 70 | 56 | 78 | - | 19 | 100/100 | 8 | 4.9 | 11.2 | 24/70 |
| sqlghost_scale_100k | slow | prototype | 100/105 | 30 | 62 | 10666 | 70 | 58 | 89 | - | 19 | 100/100 | 8 | 4.9 | 11.2 | 23/70 |
| sqlghost_scale_100k | critical | native | 96/105 | 28 | 8010 | 25364 | 68 | 35 | 79 | - | 19 | 86/96 | 0 | 1.6 | 7.3 | 66/70 |
| sqlghost_scale_100k | critical | stable | 95/105 | 25 | 9458 | 26948 | 70 | 62 | 10715 | - | 24 | 95/95 | 0 | 5.1 | 9.2 | 17/70 |
| sqlghost_scale_100k | critical | candidate | 95/105 | 25 | 6776 | 22804 | 70 | 54 | 4069 | - | 26 | 94/95 | 8 | 4.5 | 8.7 | 24/70 |
| sqlghost_scale_100k | critical | prototype | 94/105 | 24 | 6490 | 29676 | 70 | 54 | 3339 | - | 27 | 94/94 | 8 | 4.5 | 8.7 | 22/70 |

| Catalog | Profile | Pair | n | Δ P50 ms | Δ P95 ms |
|---|---|---|---|---|---|
| sqlghost_scale_100k | slow | prototype − candidate | 100 | 0.2 | 131.3 |
| sqlghost_scale_100k | slow | candidate − native | 90 | 16.5 | 10162.5 |
| sqlghost_scale_100k | slow | candidate − stable | 100 | -2.1 | 9.9 |
| sqlghost_scale_100k | critical | prototype − candidate | 94 | -0.2 | 1239.2 |
| sqlghost_scale_100k | critical | candidate − native | 88 | 17.9 | 9175.7 |
| sqlghost_scale_100k | critical | candidate − stable | 95 | -2.2 | 852.2 |

| Profile | Arm | Statement | Keys lost | Key P50 ms | Key P95 ms | Key max ms | Key after request ms | Escape closed ms | Late popup |
|---|---|---|---|---|---|---|---|---|---|
| critical | native | `SELECT * FROM sales.orders o…` | 0/41 | 18 | 19 | 20 | 18 | 22 | yes |
| critical | native | `SELECT * FROM analytics.fact…` | 0/37 | 18 | 20 | 20 | 18 | 16 | yes |
| critical | native | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 20 | 21 | 18 | 24 | yes |
| critical | native | `SELECT * FROM analytics.fact…` | 0/37 | 18 | 21 | 21 | 18 | 16 | yes |
| critical | native | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 21 | 22 | 19 | 26 | yes |
| critical | native | `SELECT * FROM analytics.fact…` | 0/37 | 18 | 22 | 24 | 17 | 18 | yes |
| critical | native | `SELECT * FROM sales.orders o…` | 0/41 | 18 | 20 | 30 | 19 | 23 | yes |
| critical | native | `SELECT * FROM analytics.fact…` | 0/37 | 18 | 22 | 22 | 22 | 24 | yes |
| critical | native | `SELECT * FROM sales.orders o…` | 0/41 | 18 | 22 | 23 | 28 | 43 | yes |
| critical | native | `SELECT * FROM analytics.fact…` | 0/37 | 18 | 21 | 21 | 18 | 17 | yes |
| critical | stable | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 28 | 37 | list | 20 | no |
| critical | stable | `SELECT * FROM analytics.fact…` | 0/37 | 20 | 48 | 70 | list | 19 | no |
| critical | stable | `SELECT * FROM sales.orders o…` | 0/41 | 23 | 62 | 121 | list | 63 | no |
| critical | stable | `SELECT * FROM analytics.fact…` | 0/37 | 20 | 31 | 35 | list | 25 | no |
| critical | stable | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 27 | 29 | list | 19 | no |
| critical | stable | `SELECT * FROM analytics.fact…` | 0/37 | 19 | 31 | 34 | list | 19 | no |
| critical | stable | `SELECT * FROM sales.orders o…` | 0/41 | 21 | 32 | 60 | list | 17 | no |
| critical | stable | `SELECT * FROM analytics.fact…` | 0/37 | 20 | 26 | 49 | list | 20 | no |
| critical | stable | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 30 | 34 | list | 17 | no |
| critical | stable | `SELECT * FROM analytics.fact…` | 0/37 | 23 | 64 | 77 | list | 18 | no |
| critical | candidate | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 31 | 58 | list | -1 | no |
| critical | candidate | `SELECT * FROM analytics.fact…` | 0/37 | 19 | 39 | 49 | list | 17 | no |
| critical | candidate | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 28 | 50 | list | 55 | no |
| critical | candidate | `SELECT * FROM analytics.fact…` | 0/37 | 20 | 35 | 44 | list | 18 | no |
| critical | candidate | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 30 | 51 | list | 52 | no |
| critical | candidate | `SELECT * FROM analytics.fact…` | 0/37 | 19 | 31 | 32 | list | 42 | no |
| critical | candidate | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 31 | 42 | list | 18 | no |
| critical | candidate | `SELECT * FROM analytics.fact…` | 0/37 | 18 | 30 | 35 | list | 16 | no |
| critical | candidate | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 25 | 28 | list | 19 | no |
| critical | candidate | `SELECT * FROM analytics.fact…` | 0/37 | 22 | 84 | 101 | list | 22 | no |
| critical | prototype | `SELECT * FROM sales.orders o…` | 0/41 | 19 | 29 | 36 | list | 49 | no |
| critical | prototype | `SELECT * FROM analytics.fact…` | 0/37 | 19 | 34 | 46 | list | 17 | no |
| critical | prototype | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 29 | 31 | list | 59 | no |
| critical | prototype | `SELECT * FROM analytics.fact…` | 0/37 | 20 | 26 | 28 | list | 18 | no |
| critical | prototype | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 38 | 58 | list | 60 | no |
| critical | prototype | `SELECT * FROM analytics.fact…` | 0/37 | 19 | 39 | 48 | list | 18 | no |
| critical | prototype | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 42 | 49 | list | 54 | no |
| critical | prototype | `SELECT * FROM analytics.fact…` | 0/37 | 20 | 27 | 28 | list | 18 | no |
| critical | prototype | `SELECT * FROM sales.orders o…` | 0/41 | 20 | 34 | 40 | list | 19 | no |
| critical | prototype | `SELECT * FROM analytics.fact…` | 0/37 | 22 | 48 | 61 | list | 18 | no |

| Catalog | Profile | Arm | RSS MB | Heap used MB | CPU s (cumulative) | Index KB |
|---|---|---|---|---|---|---|
| sqlghost_scale_100k | slow | native | 380 | 68 | 46 | 0 |
| sqlghost_scale_100k | slow | stable | 413 | 82 | 58 | 0 |
| sqlghost_scale_100k | slow | candidate | 405 | 82 | 54 | 184 |
| sqlghost_scale_100k | slow | prototype | 400 | 86 | 59 | 156 |
| sqlghost_scale_100k | slow | native | 381 | 74 | 49 | 0 |
| sqlghost_scale_100k | slow | stable | 393 | 81 | 51 | 0 |
| sqlghost_scale_100k | slow | candidate | 399 | 91 | 53 | 144 |
| sqlghost_scale_100k | slow | prototype | 409 | 87 | 52 | 144 |
| sqlghost_scale_100k | slow | native | 390 | 82 | 53 | 0 |
| sqlghost_scale_100k | slow | stable | 402 | 86 | 58 | 0 |
| sqlghost_scale_100k | slow | candidate | 406 | 79 | 57 | 144 |
| sqlghost_scale_100k | slow | prototype | 402 | 78 | 58 | 144 |
| sqlghost_scale_100k | slow | native | 384 | 72 | 37 | 0 |
| sqlghost_scale_100k | slow | stable | 394 | 90 | 46 | 0 |
| sqlghost_scale_100k | slow | candidate | 405 | 78 | 46 | 144 |
| sqlghost_scale_100k | slow | prototype | 439 | 119 | 46 | 144 |
| sqlghost_scale_100k | slow | native | 369 | 87 | 35 | 0 |
| sqlghost_scale_100k | slow | stable | 410 | 89 | 47 | 0 |
| sqlghost_scale_100k | slow | candidate | 404 | 64 | 46 | 144 |
| sqlghost_scale_100k | slow | prototype | 396 | 63 | 46 | 144 |
| sqlghost_scale_100k | critical | native | 376 | 66 | 62 | 0 |
| sqlghost_scale_100k | critical | stable | 397 | 79 | 70 | 0 |
| sqlghost_scale_100k | critical | candidate | 410 | 94 | 70 | 144 |
| sqlghost_scale_100k | critical | prototype | 400 | 86 | 70 | 140 |
| sqlghost_scale_100k | critical | native | 379 | 55 | 60 | 0 |
| sqlghost_scale_100k | critical | stable | 403 | 65 | 74 | 0 |
| sqlghost_scale_100k | critical | candidate | 395 | 80 | 74 | 212 |
| sqlghost_scale_100k | critical | prototype | 402 | 95 | 73 | 212 |
| sqlghost_scale_100k | critical | native | 373 | 87 | 65 | 0 |
| sqlghost_scale_100k | critical | stable | 405 | 90 | 77 | 0 |
| sqlghost_scale_100k | critical | candidate | 416 | 94 | 79 | 172 |
| sqlghost_scale_100k | critical | prototype | 398 | 70 | 81 | 172 |
| sqlghost_scale_100k | critical | native | 377 | 80 | 60 | 0 |
| sqlghost_scale_100k | critical | stable | 399 | 99 | 76 | 0 |
| sqlghost_scale_100k | critical | candidate | 399 | 71 | 77 | 172 |
| sqlghost_scale_100k | critical | prototype | 411 | 93 | 77 | 172 |
| sqlghost_scale_100k | critical | native | 397 | 87 | 55 | 0 |
| sqlghost_scale_100k | critical | stable | 409 | 81 | 79 | 0 |
| sqlghost_scale_100k | critical | candidate | 401 | 81 | 74 | 172 |
| sqlghost_scale_100k | critical | prototype | 398 | 63 | 78 | 172 |
