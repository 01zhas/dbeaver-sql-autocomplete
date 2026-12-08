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
