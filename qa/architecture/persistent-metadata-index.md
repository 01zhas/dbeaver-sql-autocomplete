# Persistent adaptive metadata working set

## ADR-001 · Proposed · 2026-12-05

**Decision.** Prototype an opt-in SQLite B-tree working set behind the existing completion cache. Persist names only after verified meaningful use. Begin with LRU, bounded scope-local substring scans and demand-driven refresh. Reserve FTS5, new drivers, automatic display and background refresh for separately measured decisions.

**Why.** The million-object simulation recovered 1,000 active names within a 1,500-row cap. SQLite B-tree queried even a one-million-row synthetic index with sub-millisecond exact/prefix P95. Broad trigram search reached 54.77 ms P95 on the same rows. A FastUtil-only design would need a durable format and crash-safe updates. These measurements support a small durable working set and do not establish a production latency result.

**Scope.** No automatic full-catalog indexing or refresh, recursive discovery, prefetch without a verified use signal, or polling inactive connections. No production changes or release dates in this proposal. Claude Code owns implementation. [Experimental milestone](https://github.com/01zhas/dbeaver-sql-autocomplete/milestone/11) · [Epic #82](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/82)

## Current architecture and baseline

Research baseline: dev a1959f32581d3f49768575715f9423ace6d2b56a, stable 3.1.1 and 3.2.0 Beta 1. The existing installed comparison has 100 warm explicit-list attempts per arm. Its endpoint is the first JDI poll at which the list model contains the expected result. A true useful-paint comparison is still pending. The dev first-use P95 of 336 ms is from only five attempts. The paired warm P50 offset of +17 ms against native is tracked in #81. Profile fixed picker overhead independently of metadata before attributing gains to L2.

| Arm | Useful / 100 | Top-1 / 100 | Warm P50 / P95 / P99 |
| --- | ---: | ---: | --- |
| Stock DBeaver 26.2.4 | 100 | 60 | 42 / 64 / 86 ms |
| Stable 3.1.1 | 80 | 60 | 63 / 79 / 80 ms |
| Dev 3.2.0 Beta 1 | 100 | 80 | 60 / 77 / 81 ms |
| Proposed architecture | NOT RUN | — | — |

[Installed baseline](https://github.com/01zhas/dbeaver-sql-autocomplete/blob/a1959f3/qa/3.0/evidence/isolated-measurements-3.2.0-beta.1.md) · [#27](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/27) · [#81](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/81)

| Current component | Reuse | Limitation |
| --- | --- | --- |
| [CompletionCache](../../src/dev/sqlghost/CompletionCache.java) | L1 bounded pages, coalescing, TTL, invalidation and completion flag. | Volatile pages and process-local TTL/context IDs cannot establish durable ownership or a complete catalog. |
| [MetadataSuggestions](../../src/dev/sqlghost/MetadataSuggestions.java) / [JdbcNames](../../src/dev/sqlghost/JdbcNames.java) | Existing scoped queries, dialect quoting, prefix/fragment buckets and #68 refinement. | Some JDBC drivers buffer more rows than the client consumes. Page misses and truncation cannot prove absence. |
| [SchemaGraph](../../src/dev/sqlghost/SchemaGraph.java) / [PredictionPipeline](../../src/dev/sqlghost/PredictionPipeline.java) | Live semantic evidence, completion ranking and existing scope validation. | Keep graph edges and semantic claims live-only. Never upgrade durable hints to verified names in this path. |
| [HistoryCapture](../../src/dev/sqlghost/HistoryCapture.java) / [HistoryFile](../../src/dev/sqlghost/HistoryFile.java) | Success, reset, context and workspace-private state hooks. | Parsed history carries user intent, not metadata proof. No SQL goes into the index. |
| [TempRelations](../../src/dev/sqlghost/TempRelations.java) / [ColumnInspector](../../src/dev/sqlghost/ColumnInspector.java) | Session-local visibility, details and explicit samples. | Details are lazy, separate and bounded. Temporary objects never enter L2. [#38](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/38) · [#7](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/7) |
| DBeaver metadata | Reuse already populated narrow metadata with verified provenance. | Native legacy and semantic paths can enumerate container children. Profile the actual execution path. A cache getter that triggers broad discovery is ineligible for speculative use. |

[Schema discovery #68](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/68) · [DBeaver SQL Assist](https://dbeaver.com/docs/dbeaver/SQL-Assist-and-Auto-Complete/) · [Native semantic context](https://github.com/dbeaver/dbeaver/blob/26.2.4/plugins/org.jkiss.dbeaver.model.sql/src/org/jkiss/dbeaver/model/sql/semantics/completion/SQLQueryCompletionContext.java)

## Precedents and alternatives

| Precedent | Adaptation and limit |
| --- | --- |
| Everything | Compact names, persistent index and event-driven catch-up. NTFS has a USN Journal that persists while the app is stopped. Server catalogs and permission changes have no portable equivalent. [Indexes](https://www.voidtools.com/support/everything/indexes/) · [FAQ](https://www.voidtools.com/faq/) |
| DataGrip / IntelliJ | Choose introspection scope and depth. Treat the local index as derived, versioned data. JetBrains index APIs depend on its platform; use the policy without taking that dependency. [Introspection](https://www.jetbrains.com/help/datagrip/introspection.html) · [File-based indexes](https://plugins.jetbrains.com/docs/intellij/file-based-indexes.html) |
| DBeaver | Use session scope and suitable native metadata already available. Host cache ownership, invalidation and traversal vary by driver; do not treat a native cache as a durable cross-role store. [SQL Assist](https://dbeaver.com/docs/dbeaver/SQL-Assist-and-Auto-Complete/) |
| clangd / LSP | Overlay current context on a durable background index and lazily resolve selected details. No language server dependency required. [clangd index](https://clangd.llvm.org/design/indexing) · [LSP completion resolve](https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_completion) |
| Database catalogs | Reuse the server's projected, filtered lookups. Optional dialect change hooks need permission and explicit deployment. Portable baseline assumes no extension, server schema changes or DBA rights. [PostgreSQL event triggers](https://www.postgresql.org/docs/current/event-trigger-definition.html) · [pg_trgm](https://www.postgresql.org/docs/current/pgtrgm.html) |

| Store | Search | Startup, resources, writes and recovery | License and deployment |
| --- | --- | --- | --- |
| **SQLite B-tree** | Exact and prefix range. Bounded per-scope substring scan. | Lazy open, page cache, batch transactions, short concurrent readers and one WAL writer. Measured reopen and process crash recovery. | SQLite public domain, Xerial driver Apache-2.0. Native library and OSGi qualification required. Existing QA driver only. Preferred L2. [SQLite WAL](https://sqlite.org/wal.html) · [Xerial](https://github.com/xerial/sqlite-jdbc) |
| **SQLite + FTS5 trigram** | B-tree exact/prefix plus ≥3-character substring. Retain canonical and scope filters. | More disk and posting writes; selective fragment wins in some large scopes, broad matches can cost more. | Same driver if FTS5 enabled on all targets. Gate on scoped benefit and transactionally synchronized index parity. [FTS5](https://sqlite.org/fts5.html#the_trigram_tokenizer) |
| **FastUtil + sorted strings** | Hash exact, binary-search prefix, substring scan. | Fast lookup, rising Java heap, rebuild on each process, no atomic durable recovery on its own. | Existing Apache-2.0 lib. Suitable for L1 only if profiling warrants. [FastUtil](https://github.com/vigna/fastutil) |
| **Apache Lucene** | Terms/prefixes and explicit n-gram fields, filtered ranking. | Mature commit and concurrent readers, delete/add updates and segment merges. Higher tuning cost and possible mmap/file-release complications. | Apache-2.0, pure Java, extra core/analysis modules with version, JDK and OSGi review. Richer text search would need proven value. [IndexWriter](https://lucene.apache.org/core/9_12_3/core/org/apache/lucene/index/IndexWriter.html) |
| **MapDB** | Ordered B-tree map with exact and range; substring requires bounded scans or separate token data. | Embedded storage and transactions, but query, crash and mapping configuration need explicit testing. | Apache-2.0. Added JVM dependencies and OSGi qualification. Little benefit for this schema. [MapDB](https://github.com/jankotek/mapdb) |
| **Eclipse/DBeaver state and preferences** | Existing settings and manifest support. | A scalable durable query index, format and transaction/recovery semantics would be custom. | No new runtime dependency; use workspace state for settings and location. |

Persist using deliberately pinned SQLite JDBC only after offline native extraction, loading, checksums, OSGi and notices work on supported platforms. Never depend on a customer's optional SQL connection driver or access Maven at runtime. If the adapter cannot qualify on a platform, use the existing L1+remote flow there.

## Measured feasibility

Linux x86_64, AMD EPYC 9V74, JDK 21.0.13, SQLite JDBC 3.49.1.0, FastUtil 8.5.16, tmpfs, 40 warmups plus 200 lookups per cell. The benchmark fills **synthetic component instances** to compare capacity. That procedure is not part of production admission. The first 20 results plus continuation sentinel matched in all 25 size/scope/query cells by checksum.

| Store / objects / scopes | Build | DB file | Retained Java heap delta | Exact / prefix P95 | Rare / broad substring P95 |
| --- | ---: | ---: | ---: | ---: | ---: |
| FastUtil / 100k / 32 | 129 ms | — | 13.76 MiB | 0.011 / 0.009 ms | 0.50 / 0.04 ms |
| SQLite / 100k / 32 | 428 ms | 8.49 MiB | 3.51 MiB | 0.047 / 0.100 ms | 0.57 / 0.07 ms |
| SQLite FTS / 100k / 32 | 890 ms | 19.76 MiB | 3.53 MiB | 0.037 / 0.043 ms | 1.14 / 6.59 ms |
| FastUtil / 1M / 32 | 802 ms | — | 93.50 MiB | 0.003 / 0.009 ms | 1.77 / 0.03 ms |
| SQLite / 1M / 32 | 2.29 s | 84.90 MiB | 3.50 MiB | 0.036 / 0.049 ms | 4.40 / 0.15 ms |
| SQLite FTS / 1M / 32 | 8.68 s | 184.23 MiB | 3.51 MiB | 0.040 / 0.097 ms | 1.65 / 54.77 ms |

At 100k in one scope rare substring P95 was 12.61 ms SQLite or 1.01 ms FTS; broad substring was 0.10 or 6.98 ms. The scan stops once enough ordered results are found, whereas the FTS probe sorts more candidates. Warm same-process reopen and first read took 2.16–3.95 ms at 100k–1M. At 1M, 100 replacements in one trial took 1.61 ms SQLite or 2.67 ms FTS; a second reader saw the previous committed value during the write. An abrupt-process test kept a committed row and discarded the uncommitted row. These are component experiments on tmpfs, with no power-loss, SSD tail, OSGi or installed UI result. Peak/live RSS, misses, WAL and P50/P99 are in the raw output.

**Selective simulation.** Logical source of one million objects, 100/500/1,000 active names; search-only browsing exposes 64 transient names, none persisted. Virtual RTTs were 120 ms, 300 ms and 5 s, with 2 s timeout. Payload counters model 256 bytes per reply and do not measure JDBC traffic. The same SQLite file was reopened between phases.

| Replay | Observed result |
| --- | --- |
| LRU, 100 active, cap 750 | 100 rows after learning; 1,724/1,724 local hits after restart. |
| LRU, 500 active, cap 750 | 500 rows after learning; 1,690/1,690 local hits after restart. Habit change yielded 500 new active rows in 750 total and 7,960/8,467 local hits during the transition. |
| Simple decaying frequency, 500 active, cap 750 | 343 new active rows in 750 and 4,506/8,467 local hits on the same transition. Past popularity delayed the new working set. |
| LRU, 1,000 active, cap 750 vs 1,500 | Learned 750 vs 998. Restart local hits 1,304 vs 1,689 out of 1,690. At cap 1,500 the changed 1,000-name working set was fully covered. |
| Slow 5 s server | 20 timeouts over 1,200 scheduled visits and one maximum in flight; automatic requests remained within the rolling cap. A local hit can be provisional. |
| External DDL | At 500 active, 13 hits still within TTL diverged from the synthetic version oracle after restart. Live validation is required even for recently saved names. |
| 31 days idle | Zero rows retained and zero remote requests; the SQLite file still occupies reusable free pages. Idle compact or remove the shard locally. |

A bounded frequency sketch such as TinyLFU can reduce cache pollution, and W-TinyLFU adds a recency window. The experiment tested a simpler score and **did not test Caffeine or TinyLFU**. Verified-use admission already excludes browsing pollution. Start with LRU. Bring a mature [Caffeine W-TinyLFU](https://github.com/ben-manes/caffeine/wiki/Efficiency) implementation into the comparison only if verified admission still produces harmful churn.

[Reproduction, raw CSV and pinned digests](../research/persistent-metadata/) (in the repository; originally published at [`72ddba6`](https://github.com/01zhas/dbeaver-sql-autocomplete/tree/72ddba6ecbdf4136dc73e8f84e063185615a4fff/qa/research/persistent-metadata), kept by tag `archive/research/persistent-metadata-probes`)

## Layers and editor contract

~~~mermaid
flowchart LR
  E[Editor input and revision] --> R[Resolve SQL slot and scope]
  R --> H[L1 hot pages]
  H --> P[Existing picker]
  R --> I[L2 off-thread names]
  I --> P
  R --> Q[Foreground request gate]
  Q --> M[L3 scoped live metadata]
  M --> H
  M --> V[Semantic authority]
  M --> A[Verified object and qualifying use]
  A --> W[Single bounded L2 writer]
  P --> S[Confirm saved selection]
  S --> Q
~~~

Capture editor revision, connection epoch, resolved slot, relation/scope and deadline. Return L1 and local SQL symbols promptly. Read L2 off the SWT thread on a relevant scoped miss or saved-items request. L3 finds unseen names, refreshes stale entries or confirms a selected identity. Reuse current ranking and dialect quoting. Preserve selection by canonical identity on refresh, and do not recreate the popup to deliver a partial page. A local miss or sentinel keeps coverage incomplete; it must not suppress the existing explicit remote refinement route.

An L2 result always has SAVED_NAME_ONLY grade, even if recently checked. It cannot prove relation existence, column types, FK uniqueness, NULL behavior, SQL scope or candidate safety. Keep semantic validation and Ghost Text on current verified evidence. First experiment exposes saved hints through the explicit picker with age and a verification affordance, under opt-in and verified live identity only. The exact live selection check uses current permissions before inserting. Use a visible pending indicator and commit only if the selection and revision are still current when verified. Timeout, typing, Escape, editor close and connection changes cancel the pending edit. No display on disconnected or unauthenticated identities. Automatic popup integration follows measured UX evidence.

~~~text
ScopeIdentity = source UUID + verified server/database + effective principal/role + relevant settings
ObjectKey     = catalog + schema + parent + kind + exact canonical name
lookup(scope, slot, revision, query, deadline) -> names, evidence grade, truncated
observe(scope, epoch, object, useEvent, currentProof) -> bounded write admission
reconcile(scope, epoch, filterBoundary, coverage, proof, rows) -> atomic update
invalidate(scope, epoch, optionalObject, reason) -> revoke reads/writes and refresh on demand
~~~

These are integration contracts. Reuse existing cache, insert and scheduling shapes where their tests can enforce the contract.

## Identity and privacy

Use workspace datasource UUID and verified DB server/catalog identity, driver and dialect rules, session principal/effective role, exact schema and significant settings such as search path and quoting/case policy. A datasource display name, configured username or process-local context ID alone never authorizes reuse. A reconnect validates the live scope before opening a shard. A pooled or default metadata connection must match the verifying identity and catalog. Otherwise skip L2 and use existing scope-safe behavior. Use physical context only for session-local L1, never as a persistent ID. Keep temporary relations, temporary schemas, CTE names, uncommitted objects and aliases out of L2.

Store digests with a workspace-local salt instead of raw endpoints; digests do not encrypt the DB or names. Use workspace-private plugin state, POSIX 0700 directory/0600 files, and validated restrictive Windows ACLs. Apply the same checks to WAL, SHM and temp sidecars. Deny symlink/reparse or shared/network paths whose ownership cannot be enforced. V1 permits one workspace writer and disables L2 if exclusivity is unavailable. Keep only names, kinds and minimal bounded metadata. Never persist credentials, SQL text, rows, literal values or descriptions. Use bound local/remote queries and existing dialect quoting. Publish aggregated telemetry only with no database names.

Opt-in per datasource, with disable, per-connection clear and global reset. Disable and reset advance epoch, cancel all work, close handles, remove shard and sidecars and prevent late results from recreating them. Known permission change, role change, catalog switch or reconnect invalidates old authorization immediately. A GRANT/REVOKE issued elsewhere may remain invisible until revalidation. For an opted-in identity that has been reverified, normal mode may display saved names as labelled hints before checking per-object permission. Strict privacy requires live per-object authorization before display, or L2 disabled. Acceptance always uses live authorization. Unknown identity fails closed.

### StarRocks identity (measured on StarRocks 3.3.22, 2026-12-07)

| Part | Source and finding |
| --- | --- |
| Server | `current_version()` (StarRocks only; MySQL fails, so the identity stays unknown) plus the driver's connected `host:port` without user information or parameters. No unprivileged cluster identifier exists (`SHOW FRONTENDS` needs admin rights, no `@@hostname`); an extra part can only split scopes. |
| Principal | `current_user()`, the matched `'user'@'host'` (not `user()`, which carries the client address). The value must have that shape. `EXECUTE AS user WITH NO REVERT` changes it in the session, so `EXECUTE AS` now counts as a session change. |
| Roles | `current_role()`, the active roles (`NONE` without any), sorted: `SET ROLE ALL` lists them as `r2, r1`. `SET ROLE` changes the shard. |
| Catalog, database | `catalog()` (default or external catalog) and `database()` (unqualified resolution, like `search_path`). `USE` and `SET CATALOG` change the shard. Saved names carry the database as their JDBC catalog. |

**Server defect.** A `SELECT` of several session functions returns blanks or one function's value in every column, e.g. `SELECT current_user(), current_role()` returned the role name as the user. Each part is read by its own statement (five bounded statements, one budget permit per epoch and session).

**Sessions.** DBeaver can read metadata on a separate connection from the editor's, and a reconnect opens a new one. Each JDBC session is verified before its names count as proof or its editor reads saved names; a session that differs from the epoch's identity contributes and reads nothing until the next epoch. A verdict holds for one server session, read locally without a statement (pgjdbc backend PID, Connector/J connection id): `autoReconnect` keeps the Connection object but changes that id (measured 118 → 119), so the session is unverified again. A driver that exposes no id gets no identity. A proof is bound to the epoch taken before its load and to a session verified to the scope; saved-name results are cached per verified scope.

**Revocation.** `REVOKE role FROM USER` elsewhere leaves `current_role()` of open sessions unchanged, so the identity cannot see it; the live check before insertion does. It uses `SHOW TABLES FROM db LIKE` with escaped wildcards and an exact, case-sensitive match. `information_schema.tables` is not usable: it lists tables that only an inactive role can read.

## Data model, lifecycle and freshness

Use one SQLite shard per approved datasource/identity. An object also carries exact catalog/schema/parent ownership. Scope rows use normalized structural IDs so columns cannot cross parents. Separate original spelling from the normalized search key. Never deduplicate quoted variants through case folding. Use on-disk integer IDs to deduplicate catalog/schema/parent strings. No dependency on remote OID stability across server reconfiguration.

| Record | Fields and access paths |
| --- | --- |
| meta | Format version, generation, identity digest, quota policy, supported flags. Use SQLite user_version and reject unknown major formats. |
| scope | Stable local scope ID, catalog ID, canonical schema, adapter flags, last meaningful use. |
| object | Object local ID, scope, non-null parent ID (0 root), kind, canonical name, folded search key, last verification/use, compact usage bin and provenance. Unique scope/parent/kind/canonical. Search B-tree on scope/parent/kind/search_key/object_id. Index last_used for eviction. |
| coverage | Exact object, filtered boundary or verified complete container with epoch, coverage and checked time. V1 keeps negative records in bounded L1 only. |
| detail | Future separate quota and shorter TTL for explicitly inspected details. Omitted from v1. |

Exact and prefix use the B-tree in the declared binary normalization. Compute a correct Unicode upper bound for prefix ranges and test cases where no successor exists. Scoped substring uses a strict scan cap and returns first 20 plus sentinel. Remote refine remains available if the cap is reached. Two-character fragment scanning is disabled by default; existing exact/prefix still work. A later FTS external-content table must update atomically with the object row and pass rank and scope parity tests.

Lifecycle: opt in → verify identity → lazy open header → serve names off-thread → apply bounded writes → idle prune/close. Full migration from volatile pages or history is unnecessary. Unknown versions and corruption disable the shard and rebuild lazily from verified future use after safe quarantine. Rollback disables or ignores newly versioned files. Busy, full, unsafe path or unavailable native library falls back to the current flow with privacy-safe aggregated status; never triggers bulk fetch.

### Admission and eviction

- Search results, shown rows and speculative candidates remain transient. Admission requires accepted completion, explicit inspection or successful use tied to a currently verified **permanent** name in the right scope.
- Successful SQL can supply a use event for names already resolved against authoritative metadata. Do not query all names from a script, infer catalog truth from a parse, or duplicate SQL history. If proof is missing, retain at most a small bounded in-memory pending signal until a qualifying narrow discovery.
- Repeated references require two distinct activity turns or confirmed executions in 24h plus live evidence. Keep at most 256 pending counters per identity. Continued typing counts as a single intent.
- Explicit pre-indexing, if later needed, applies to a selected list of named objects only. Use same quotas and stop when inactive. No recursive fetch across schemas or full replication.
- Evict by meaningful-use recency and prune to 85% low-water mark. Expire unused names after 30 days. Remove superseded versions, expired negatives and unused details first; discard orphan shards on datasource removal. Age and popularity are separate: stale but regularly used names are worth refreshing on demand. Empty shards can be removed; compact large free space only locally with idle handles and room for temporary files.

### Freshness and refresh

Default soft TTL 15 min, adaptive 2–60 min based on observed churn and usefulness. Hard cutoff for saved display 24h; retention remains independent. No expiry-driven scan. Consume successful DDL and supported DBeaver invalidation events to mark the precise scope suspect. Ambiguous events invalidate a narrow scope rather than guessing deletions. Apply committed DDL after transaction visibility is established; rollback preserves prior objects and forces revalidation if window was ambiguous. Externally executed DDL is detected by demand verification, complete authoritative narrow refresh or optional trusted dialect token, since a portable journal is unavailable.

A truncated, partial, timed-out, failed or permission-denied lookup cannot remove objects. Exact authorized absence may tombstone the precise object, and authoritative complete reconciliation may replace its named boundary in one transaction. Permission failure quarantines visibility without asserting deletion. Use generation checks at source, store and presentation. Use short exact-negative TTL (30 s), invalidate after related successful events and never persist authentication failures. If remote fails, exponential backoff 10–300 s with jitter and no auto retry on an inactive datasource. A fresh authoritative response resets backoff; request budgets still apply.

## Concurrency and provisional resource envelopes

The v1 scheduler has no speculative background work. Active foreground discovery and exact selection use a small priority queue, coalescing on epoch, scope, query and coverage. Allow one pending latest request per editor revision; obsolete entries are cancelled or replaced. Optional idle refresh is a later low priority lane, only for recently used objects in an active opted-in connection. Foreground displaces queued idle work. If the driver cannot cancel an in-flight statement, keep counting its permit and suppress additional calls until it ends. Use a single L2 writer and short read transactions. Batch up to 64 names or 250 ms. Pin bounds for close/shutdown so no widget or editor survives through pending store work.

| Resource | Pilot acceptance and enforcement |
| --- | --- |
| Request limits | Per datasource/pool, ≤12 automatic metadata requests per rolling minute. Identity confirmation counts. Future background uses ≤2 of 12, default 0. At most one metadata call in flight per datasource, three globally, queue ≤32. Manual explicit retry capped separately at 2/min and shares concurrency. No idle requests. |
| Time and rows | Discovery ≤2 s at server/driver for enabled adapters; explicit details ≤3 s separately. Names server-side limit 96 + one sentinel and narrow fields. A driver that cannot bound/cancel the underlying operation cannot do automatic L2 refresh. |
| Payload | Bound projected UTF-8 field size at server where available (names ≤512 bytes/field), account returned rows and cap decoded metadata ≤64 KiB/request and ≤512 KiB/min per connection. Cancel or fail closed if bounds cannot be established. Transport bytes need wire counters and include framing; JDBC cannot portably enforce a hard network byte cap. Disable unattended refresh on buffering/unbounded paths. |
| Heap and process memory | Additional L1 saved-hint memory ≤2 MiB weighted. Pilot incremental Java heap ≤4 MiB with 1,000 active names and incremental RSS ≤20 MiB matched process. Limit SQLite cache to 2 MiB per reader/writer and two open shards; no mmap in v1. Measure as an acceptance gate. |
| Disk | ≤5,000 names per identity, ≤2,000 per exact catalog/schema/parent scope, ≤8 MiB per shard including WAL; workspace ≤30k names / 64 MiB. SQLite page cap plus WAL/SHM accounting, bounded batches and checkpoint headroom. Pause writes when accounting cannot guarantee the limit. Compact or remove locally, preserve user history. |
| Local latency | Exact/prefix P50/P95/P99 ≤1/5/15 ms and scoped substring ≤2/10/25 ms including scheduling. Lazy warm reopen P95 ≤50 ms on representative SSD; no synchronous startup index work. 100-row batch update P95 ≤100 ms on that SSD. Engine P95 <30 ms and warm list P95 <100 ms remain. |

These are proposed envelopes. The one-million-name SQLite stand-in measured ~85 MiB, larger than the intended identity budget. Selective replay at cap 1,500 used ≤64 KiB for simplified integer records; real identifier strings, indices, SQLite native page cache, sidecars and filesystem behavior need measurement.

## Implementation handoff and acceptance

| Order | Engineering issue | Complete when |
| --- | --- | --- |
| 1 | [#83 Identity and controls](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/83) | Scope and epoch contract, permissions, default off, reset and safe fallback. |
| 2 | [#84 Storage/admission](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/84) | B-tree and bounded scans, no browse-only writes, restart/atomicity and row/disk caps. |
| 3 | [#85 Foreground-first refresh](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/85) | PostgreSQL first, then StarRocks after identity and caps are proven. Verify permissions, DDL, budgets and overload. |
| 4 | [#86 Picker integration](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/86) | Explicit picker and exact revalidation with no stale insertions or focus/Undo regression. |
| 5 | [#87 Installed comparison](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/87) | Four same-endpoint arms under the existing #27 infrastructure. Independent owner review determines rollout. |

Regression oracles cover same-label connections, users/roles, catalog/schema and search-path changes, delayed callbacks and datasource close, committed/rolled-back DDL, permissions, temp object shadowing, incomplete pages, wrong target match, cache corruption/full, concurrent workspace open, offline distribution, F2, Escape and Undo. Assert zero cross-scope storage/result leakage and zero stale authorization. Qualify real PostgreSQL and StarRocks with offline install/restart on Linux, macOS and Windows. Other dialects use current completion until their capability contract passes.

Benchmark stock DBeaver, exact stable, current dev and prototype on identical JVM, equipment, drivers and snapshots. Reuse qa/isolated/latency.sh and the existing reporter, extending the acquisition path to true useful paint with matching endpoints. Keep explicit/automatic and inline/F2 rows separate. Vary schemas/tables/views/columns independently at 1k/10k/100k and practical 1M, with 100–1,000 used names. Measure real cold, partial, warm and restart, habit shifts, RTT profiles 0/120/300/2000+ ms and failing/loaded databases. Report wall and CPU time, P50/P95/P99, useful/top-1/top-5 coverage, wrong or missing offers, verified vs saved hits, keystrokes, memory, disk/WAL, JDBC rows and bytes, cache hits, stall and queue delay, plus freshness lag after demand. Include every eligible attempt and show unavailable endpoints explicitly.

Promotion requires unchanged semantic gates and zero cross-identity leakage. Propose ≥90% useful saved-name hits after convergence, ≥30% lower useful-paint P95 and ≥50% fewer repeated metadata calls than current dev on matched remote/restart workloads with prior use. Demonstrate practical benefit over stock on the same workloads. For low RTT and no meaningful history, predeclare allowable P95 change as max(5 ms, 10%) with equivalent relevant coverage and investigate larger tails. Keep warm dropdown P95 <100 ms and engine P95 <30 ms. These are provisional engineering thresholds, not measured gains. #81's fixed popup cost remains separately attributable. A failed gate leaves the experimental option off by default and blocks expansion.

No version commitment for this milestone. Stage behind opt-in, starting after 3.2.0 scope. Promote FTS, details, auto-popup and speculative refresh only when their own measured benefits justify their cost.
