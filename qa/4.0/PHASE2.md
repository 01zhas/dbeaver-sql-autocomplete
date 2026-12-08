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
