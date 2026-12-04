# Isolated measurements — 3.2.0 Beta 1 (2026-12-05)

Disposable Docker instances only (`qa/isolated/`). DBeaver CE 26.2.4 Linux aarch64 on Xvfb, Temurin 21.0.13.1, 2 CPUs per arm, an `--internal` network and the PostgreSQL 16.16 fixture.
- Candidate: ZIP `f5b7fc11…af43`.
- Stable: 3.1.1, ZIP `2b6bfe28…5211`.
- Native: the same DBeaver with no plug-in.

## #27 Installed three-way latency: explicit list

**Method:** `qa/isolated/latency.sh <stable.zip> <candidate.zip> 20`.
- Three fresh arms. Repetition 0 is the first use after start; repetitions 1–20 are warm. The arm order rotates every repetition.
- The trigger is Ctrl+Space in native and Ctrl+Alt+G in both plug-in arms.
- The endpoint is the first JDI poll (about 2 ms) at which the open list's model contains the expected candidate. It is not a pixel paint.
- Input time is taken just before the xdotool key process starts. The fixed spawn cost is included equally in every arm.
- Native single-proposal auto-insert is off, so native always shows its list.
- Cases:
  - `sales.ord` → `orders`;
  - `o.cust` → `customer_id`;
  - select-list `f.even` → `event_ts`;
  - join `ON` → a `customer_id = …` condition;
  - `large_cat` → `zz_large_catalog_target`.
- 315 rows. Raw rows are in `build/isolated/latency.jsonl`; the reporter is `qa/installed-completion-report.py`.

| Warm (100 attempts per arm) | Useful | Top-1 | Top-5 | Keystrokes saved | P50 ms | P95 ms | P99 ms |
|---|---|---|---|---|---|---|---|
| Native SQL Assist | 100 | 60 | 100 | 1140 | 42 | 64 | 86 |
| Stable 3.1.1 | 80 | 60 | 80 | 860 | 63 | 79 | 80 |
| Candidate 3.2.0 Beta 1 | 100 | 80 | 100 | 1140 | 60 | 77 | 81 |

Paired, warm:
- Candidate minus native: P50 +17 ms, P95 +28 ms (n=100). Coverage is the same, and Top-1 is +20.
- Candidate minus stable: P50 −1 ms, P95 +9 ms (n=80). Coverage is +20 pp: the schema fragment, #68.

First use (5 attempts per arm):
- Native: P50 38 ms, P95 127 ms.
- Stable: P50 58 ms, P95 284 ms; 4 of 5 useful.
- Candidate: P50 57 ms, P95 336 ms. The worst case is the first schema-fragment scan, at 346 ms.

Per case, warm P50 in ms:

| Case | Native | Stable | Candidate |
|---|---|---|---|
| `sales.ord` | 44 | 65 | 65 |
| `o.cust` | 37 | 56 | 56 |
| `f.even` | 41 | 58 | 59 |
| join | 61 | 76 | 74 |
| `large_cat` | 38 | none | 53 |

**Verdict:**
- The ≤100 ms warm-list gate is met.
- The candidate is comparable to stable and fixes stable's schema-fragment miss.
- The candidate has a nearly constant ~17–19 ms overhead against native for the same endpoint, filed as #81.
- Not measured yet: automatic list, inline ghost text, F2 (#7), 1k/100k catalogs, 1 MB documents, CPU and JDBC counters.

## #24 Closed-editor retention

**Method:** `qa/isolated/retention.sh <arm> 20`. It opens 20 new scripts, types `SELECT * FROM sales.orders o WHERE o.`, empties and closes each one, forces two full GCs, then reads `GC.class_histogram`. Only the original editor tab remained open.

| Arm | SQLEditor before → after | StyledText before → after | GhostTextAddIn before → after |
|---|---|---|---|
| Native (no plug-in) | 1 → 21 | 2 → 22 | — |
| Candidate | 1 → 21 | 2 → 22 | 1 → 21 |

**Findings:**
- Stock DBeaver 26.2.4 keeps every closed SQL editor reachable, so the retention is upstream.
- The plug-in's editor registry (`HistoryCapture.editors`, a `WeakHashMap`) held only the one open editor, read live over JDI, so `uninstall` ran for every closed editor.
- All `dev.sqlghost` objects together used 139 KB with 21 retained editors. Most of that is the shared function-signature catalogue, not per-editor state.
- The retaining GC-root path was not extracted, because JDI referrer walks were too slow. No upstream DBeaver issue was found. Reporting one upstream is left to the owner.

## Cross-database checks (#30, #32, #68)

`ContextIntelligenceJdbcChecks` runs from `MySqlTest` and `StarRocksTest`. Every offer is executed on the server.
- #30: the day range before `""`, `AND f.flag` and `ORDER BY` must select the oracle rows (1,4 / 1 / 1,4). No range may be offered before `+ INTERVAL 1 DAY`.
- #68: a database name is found from a fragment in the middle, the exact match comes first, and a mixed-case name stays usable as inserted (`SHOW TABLES FROM <name>`).
- #32 (MySQL): index evidence on both sides of a declared key.

| Server | Driver | Result | Mutation (wrong range spelling) |
|---|---|---|---|
| MySQL 8.4.13 (`mysql:8.4`) | Connector/J 9.1.0 (SHA-1 matched Maven Central) | PASS | red |
| StarRocks 3.3.22 (`starrocks/allin1-ubuntu:3.3-latest`) | Connector/J 9.1.0 | PASS | red |

Run with the release JAR (`b6a2a361…`):
```
MYSQL_URL=... MYSQL_JDBC_JAR=... STARROCKS_URL=... STARROCKS_JDBC_JAR=... ./test.sh standard
```
