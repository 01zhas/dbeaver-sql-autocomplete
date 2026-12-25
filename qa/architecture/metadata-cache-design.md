# Metadata cache: one scheme for Ghost Text and Search Everywhere

Status: first step implemented (table list), rest proposed. Measured on 2026-12-24.

## Problem

Olzhas: the first suggestion should come on the first word and every next word, always under one second, also with
several databases, many tables and a slow network. Reality on StarRocks: five seconds or more, and the cache seems
forgotten after a restart or in a new script.

## Test stand (reproducible)

* StarRocks 3.3 (`starrocks/allin1-ubuntu`, `min_file_descriptor_number = 1000` in `be.conf` because the sandbox
  limits file descriptors to 20 000), four databases: 1500 + 3 x 800 tables.
* DBeaver CE 26.2.4 with its StarRocks module (generic provider, catalog `default_catalog`, schema = database).
  The StarRocks JDBC driver is not on Maven Central, so the stand uses the MySQL driver in a small wrapper that
  reports the StarRocks shape (catalog `default_catalog`, schema = database). Behaviour of the real driver may differ.
* A TCP proxy adds a fixed delay per packet and direction (round trip 200 ms and 600 ms), "Open separate connection
  for each editor" on, typing letter by letter with xdotool, queries counted in the StarRocks audit log.

## Findings

1. A page of names is capped at 96, and a page is keyed by the typed prefix (two letters, then the whole word). In a
   schema with more than 96 tables every new bucket is a new request (and up to three more for other letter cases).
   Typing `tbl_12` therefore waits for the server again and again; local `known()` names from a shorter prefix are only
   the first 96 and do not contain the table.
2. Saved names (disk) were keyed by the same buckets. After a restart only the exact buckets typed in the previous
   session were available, so a new prefix started from nothing.
3. The function catalog (`SHOW FULL BUILTIN FUNCTIONS`) is asked once per two-letter bucket and is the same full dump
   every time. Not fixed yet.
4. Search Everywhere keeps its own names-only snapshot per source, separate from the Ghost lookup store: the same
   table names are stored twice and refreshed separately. Not merged yet.

## Scheme

Stable key, no editor or connection object in it: `(datasource id, catalog, schema)`.

| tier | what | latency |
|---|---|---|
| 0 | keywords, history, names of the current script | 0 |
| 1 | whole table list of the schema in memory (<= 20 000 names), filtered by prefix | microseconds |
| 2 | the same list saved on disk (names only), shown as hints after a restart | one file read, off the typing thread |
| 3 | live request, in the background only; the answer replaces tier 1 and 2 | network |

Rules: typing never waits for tier 3; one listing per schema instead of one request per prefix; a list longer than the
cap falls back to pages; stale lists are still served while they are refreshed (stale-while-revalidate); structure
changes (DDL, refresh, login change) drop the list; the list is written as one entry of the existing lookup store
(bucket empty), so deleting saved names deletes it too.

Next steps (not done): function catalog as one list; columns of a relation as one list per relation; Search Everywhere
reads the same list for the active connection instead of its own snapshot; background preload of the active and the
most used schemas at connection time; default settings tuned on the measured set.

## Measurements (cell: first list / list stops changing, DB queries)

Query text `select * from tbl_12`, new script after the first one in the same session unless noted.

| scenario | before (develop 7c239d2 + #229) | after |
|---|---|---|
| round trip 200 ms, first script | 1.5 s / 2.2 s, 15 | 1.9 s / 2.6 s, 16 |
| round trip 200 ms, new script | 0.1 s, 1 | 0.1 s, 1 to 2 |
| round trip 200 ms, after restart | 0.12 s / 1.8 s, 17 | 0.12 s / 1.7 s, 17 |
| round trip 600 ms, first script | 6.8 s / 8.5 s, 20 | 4.3 s / 6.1 s, 16 |
| round trip 600 ms, after restart, new script | 4.2 s / 9.4 s, 22 | 0.1 s / 6.1 s, 17 |

The first start on a database never seen before cannot be fast: the names must come over the network (one round trip
for the list plus the connection itself), so about 1 to 2 seconds at 200 ms and 4 seconds at 600 ms. The aim there is
that the editor does not freeze and that everything after it is instant.

### Round 2 (develop after #233; StarRocks 3.3 stand, round trip 600 ms, "Open separate connection for each editor" on)

| scenario | result |
|---|---|
| typing 4 s after the script opened, `select * from ` | list at 0.2 s |
| typing at once after the script opened | list at 9.6 s: DBeaver opens the editor's own connection first (the plug-in is not called before it is up, the first lookup is a cache hit); not fixable in the plug-in |
| `select * from sales.sales_t12` (second database), first script | 9.0 s with the stand's driver wrapper (a request without a schema walked every database); 1.7 s after the wrapper was fixed; real driver not checked |
| `select * from tbl_1 x where x.c`, develop | 8.9 s, 20 queries; after restart 8.8 s, 20 |
| same, function list read once per connection | 7.0 to 7.6 s, 19 queries; after restart 7.0 s, 19 |

What is left in the 7 s: about 15 requests one after another on the single connection (list verify, function dump,
columns, then keys, DDL, indexes and partition key of the table), each one round trip. Next: columns of the caret's
relation first, the rest after; the keys/DDL/index reads only when a join is being suggested.

### Round 3: stand run of `qa/stand/scenarios.sh` (develop after #235, round trip 600 ms)

| scenario | measured | threshold |
|---|---|---|
| second and third script of a session | 0.3 / 0.36 s, 1 / 2 queries | 0.6 s, 4 |
| new script after a restart | 4.4 s, 12 queries | 8 s, 20 |
| table of a second database, first script | 3.4 s | 4.5 s |
| columns after `alias.` | 7.2 s | 9 s |
| plug-in time per keystroke (27 samples) | p95 58 ms, worst 64 ms | 100 / 300 ms |

The thresholds are guards against going back, set above what was measured, not targets. Typing in the model test
(`bigSchemaTyping`, 20 000 tables): p95 below 25 ms, worst below 250 ms.

### Round 4: first suggestion and the aim of 1 second (stand, round trip 600 ms)

Frames of the editor show what the numbers mean. After a restart the right table list is on screen at 0.35 s (from the
saved list); the 4.4 s the earlier run printed is the server check that only changes the row label "Table" to "table".
Columns were the real gap: they are read when the caret reaches `alias.`, so after `from tbl_1 x` and a pause of 3 s the
first column still took 2.4 s (3.05 s after a restart, with "Loading metadata..." shown meanwhile). Now the relations
already written are read at once.

| scenario | first suggestion before | after |
|---|---|---|
| new script 2 / 3 | 0.15 / 0.31 s | 0.14 / 0.16 s |
| new script after a restart (saved list) | 0.30 s | 0.16 s |
| second database, first script | 0.47 s | 0.46 s |
| columns after `alias.`, first script, pause after `from tbl x` | 2.39 s | 0.47 s |
| columns after `alias.`, after a restart | 3.05 s | 0.43 s |

The first list of a table never read, typed without any pause, still waits for the network (2 to 3 round trips), and the
editor's own connection opens before the plug-in is called at all (about 9 s when typing at once).
