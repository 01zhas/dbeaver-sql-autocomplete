# 4.0 next engineering phase (owner brief, 2026-12-08)

Starts after 4.0.0-beta.3 is published. Goal: architectural maturity and measurable recommendation intelligence for
Epic #152, not isolated fixes or new features. A green test suite or a published beta is not completion.

Immediate priority (owner, beta.3 approval): #170, #172, #179, remaining #152 criteria, cold-start generation and
generalization, independent evaluation and Codex review.

| Workstream | Scope |
|---|---|
| A Context intelligence | incremental L0-L3 Context Engine and production Orchestrator: statement, document, session working set, persistent knowledge; reuse DBeaver semantics; no reparsing of unchanged content in large documents |
| B Adaptive knowledge | #158: parameterized patterns, contextual aliases, joins, aggregation/window patterns, frequent predicates, frequency/recency/context evidence; measure memorization, generalization, composition, persistence, adaptation separately |
| C Recommendation intelligence | classify each public-development miss: context, generation, validation, ranking, presentation; recall before ranking; calibrated signals, Bayesian smoothing, expected editing utility only with evidence; no heavy ML |
| D Incremental performance | #172 rest (reuse provider batches, analysis, pools, metadata requests independently), #164; cold, warm, slow, critical, unavailable database; keep type labels, no redundant queries |
| E Reliability and acceptance | #157, #169, #170; installed verification and intermittent failures; stateful, differential, mutation, holdout tests; compare native DBeaver, 3.3.0, beta.3, latest candidate on identical workloads |

Rules: parallel subagents with explicit ownership; reuse before writing. For every substantial algorithm change:
baseline, failure mechanism, alternatives, smallest sufficient change, measurement, keep or revert on evidence. Hard
architecture or algorithm decisions go to ChatGPT as focused consultations (the owner relays them). Verified
intermediate betas are published as experimental pre-releases under the existing gates; 3.3.0 stays latest stable; no
unreviewed code into main; the sealed holdout belongs to the auditor.

## Workstream F: dialect intelligence and smart snippets (owner addition, 2026-12-08)

Order: StarRocks first, then PostgreSQL and Oracle. SQLite, MySQL and generic JDBC must not regress.

1. Knowledge packs: audit and extend `DatabaseCapabilities`, `SqlSyntax`, `SqlSnippets`, existing packs and DBeaver
   integration. Version-aware grammar and clause order, functions and overloads with argument and return types,
   operators, casts, literals, quoting, aggregate/window/JSON/array/temporal expressions, analytical, DDL, DML and
   administrative statements, dialect extensions and restrictions. Sources: docs.starrocks.io, postgresql.org/docs,
   docs.oracle.com. Reuse catalogs, runtime introspection and existing grammars; do not recreate them. Record documented
   and server-verified capabilities separately. Take facts from the documentation; do not copy its text, and check the
   licence of any grammar or corpus before vendoring it.
2. Semantic snippets: context activation, metadata-aware typed placeholders, alias resolution, linked fields, nesting,
   completion of partly written constructs, multiline, dialect variants, correct cursor and one-step Undo. Patterns:
   window functions, deduplication, CTEs and recursion, conditional aggregation, JSON, date/time, rolling metrics,
   top-N per group, joins, array expansion, MERGE/upsert where supported, partition-aware queries.
3. Learned snippets: typed-placeholder structures from successful executions, generalized across compatible tables,
   columns and aliases within dialect, authorization and scope; frequency, recency, context and acceptance evidence.
4. Integration: same candidate pool and shared ranker for Ghost Text and list; no separate engine, no LLM; local
   knowledge never waits for JDBC.
5. Validation: documentation-derived, permitted public and synthetic workloads; incomplete SQL at every relevant
   position; syntax, function/overload recall, arguments, snippet applicability, placeholders, cross-dialect false
   positives, versions, generalization, latency, keystrokes. State for each result: installed, real database, or unit
   only. No Oracle instance exists yet in the test environment.

## Workstream G: offline dialect pretraining (owner addition, 2026-12-08; #152, #158)

Goal: useful dialect knowledge before the first execution. Build on the Knowledge Engine, statistical engine, packs and
evaluation harness; StarRocks, PostgreSQL, Oracle first.

Sources named by the owner:
- StarRocks: github.com/StarRocks/starrocks `test/sql` and `docs`; StarRocks/BenchmarkTool; docs.starrocks.io TPC-DS 99
- PostgreSQL: postgres/postgres `src/test/regress/sql`; gregrahn/join-order-benchmark
- Oracle: oracle/oracle-bird, oracle/oracle-sparc, oracle-samples/oracle-db-examples, oracle-samples/db-sample-schemas,
  peterbaile/beaver
- Cross-dialect: tobymao/sqlglot `tests`; huggingface zhangxiang666/DS-NL2SQL; existing Spider, BIRD, SParC

Pipeline: check licences, pin revisions, keep provenance; separate valid statements from intentional errors; parse and
normalize per dialect (evaluate SQLGlot, offline only); deduplicate structures; extract patterns, clause transitions,
n-grams, function and argument use, snippets; smoothed probabilities (regression-test frequency is not user frequency);
compile compact, deterministic, version-aware packs; feed the existing pool and ranker; combine with personal evidence.

Constraints: no LLM or Python in the installed plug-in; no corpus identifiers or literals in recommendations; never run
downloaded SQL outside disposable databases; no cross-dialect or version-incompatible syntax; bundle raw or derived
data only if its licence permits redistribution.

Evaluation: freeze training, development and evaluation partitions by schema and normalized query structure **before**
training (Spider, SParC and BIRD splits already used for tuning must not leak into training). Compare existing engine,
+ n-gram priors, + structural patterns, + personal knowledge: candidate recall, top-1/5, MRR, syntax correctness,
snippet usefulness, keystrokes, generalization, memory, latency. Keep only what measurably helps unseen SQL.

## Workstream H: adaptive recommendation and low-latency optimization (owner addition, 2026-12-08)

Starts after F (dialect intelligence) and G (pretraining). Most useful recommendation with the least computation,
metadata access and typing.

1. Cascade L0 validated reuse, L1 incremental filtering and Backspace restore, L2 local retrieval, L3 full pipeline,
   L4 asynchronous metadata. Fast paths only with established correctness, scope, coverage and ranking equivalence; one
   ranker, semantic safety never bypassed.
2. Evaluate, keep only measured wins: memoization with dependency invalidation, incremental ranking, cached invariant
   features, top-K, prefix/fragment indexes, provider reuse, bounded caches, score-bound early exit, speculation.
3. Personalization: MRU, MFU, frecency with decay, document and session working sets, per-clause use. Lexical match,
   semantics, authorization and scope stay above popularity.
4. Aliases: observed, user conventions, name fragments, initials, camel/underscore splits, join role; no collisions or
   reserved words; table, subquery, CTE, expression; learned from acceptance and execution.
5. Proactive: next clause, predicates, typed functions/operators, joins, GROUP BY/ORDER BY, patterns, date filters,
   partition/index awareness, next table. Bounded, cancellable, lower priority, no extra remote traffic.
6. Learning: pretrained priors plus user evidence per datasource, dialect, principal, context and working set; separate
   ignored from manually typed; no single-execution overfit; rejected suggestions cannot dominate.
7. Measure: ranker and pipeline calls, parser and provider executions, reuse and cache hit ratios, P50/P95/P99, JDBC
   requests, CPU, allocations, top-1/5, MRR, coverage, keystrokes, personalization after 1/5/10/50/100 executions,
   prolonged use and restart. Ablations per mechanism; compare incremental answers with fresh ones where equivalence is
   claimed.
8. Study established algorithms and open-source/IDE techniques first; group findings into issues under #152; highest
   impact first; consult ChatGPT on hard trade-offs.

## Order after beta.5 (owner, 2026-12-09)

1. Structural SQL corpus learning, semantic snippets and Oracle dialect intelligence.
2. Workstream H: adaptive ranking, frequently used objects, automatic aliases, cascading low-latency execution.

The pretrained prior only reorders the list; the next work generates new candidates, in the list and as Ghost Text.
For #164 prepare a minimal reproducible upstream DBeaver bug report; no invasive editor patches.

## Definitive roadmap (owner, 2026-12-09)

The "Final 4.0.0 closure roadmap" section of Epic #152 is the single execution and acceptance index; the workstreams
above are read through it. No scope beyond it without an owner decision. Stop condition: a verified release candidate
ready for independent audit and the owner's approval of stable 4.0.0.

| Phase | Content | State |
|---|---|---|
| 0 | beta.5, baseline, 293-row reconciliation, holdout, Gate 10 | beta.5 gates running; reconciliation started (docs/4.0-reconciliation); holdout belongs to the auditor |
| 1 | session scope safety, editing reliability, metadata labels | safety started (fix/4.0-session-scope); the rest open |
| 2 | incremental context and durable learning (A-E) | open |
| 3 | dialects, snippets, corpora (F, G) | started (feat/4.0-oracle, feat/4.0-structural-candidates) |
| 4 | adaptive relevance, latency (H), #164 report | #164 report started (docs/4.0-164-upstream); the rest open |
| 5 | release candidate QA and parity | open; independent review blocked on Codex (#128) |
| 6 | stable release and stop | open; needs owner authorization |

## Owner rulings and priorities (2026-12-10)

- Gate 10: the mandatory G >= 0.25 threshold stays retired (2026-12-07); it is not a stable-release blocker. G = 0.135 is kept as a
  historical comparison point and G >= 0.25 as a desirable engineering objective. Re-run analytical-v1 and report keystroke savings,
  useful coverage and semantic precision. The 5x missed-suggestion reduction objective remains active.
- Priorities: #186 including its 20/20 fresh-instance criterion; #170 without keyboard or dropdown regressions; incorrect Ghost Text
  from structural learning (correctness over recall); 293-row reconciliation; a legally permitted Oracle test environment;
  structural learning, snippets and Workstream H; independent review, sealed holdout and platform gates stay.
- No force-push, no weakened assertions, no unreproduced defect closed as fixed.

## Release blocker (owner, 2026-12-10)

#148 (automatic dropdown must close when the typed identifier leaves no actionable alternative) and #189 (phantom line after Delete Line
with multiline Ghost Text visible) block the next beta. It is fixed
and verified installed before publication; the issue closes only after publication.

## Next beta requirements (owner, 2026-12-10)

Blockers #148 (immediate local dismissal, measured), #186 (remaining intermittent VA-152C, mechanism and 20/20), #189 (ownership-safe,
bounded cleanup, no full-document scan; installed matrix incl. 10k/30k/100k lines). Strict flicker 84/0 repeated on a quiet host;
role and scope isolation; FAST and STANDARD on the exact integrated candidate; install, upgrade, rollback. Installed verification is
serialized across agents (lock directory in the scratchpad). Ownership: #148 picker close path, #186 acceptance/selection path,
#189 multiline reservation code. Shared lifecycle causality is established before any architectural change.
