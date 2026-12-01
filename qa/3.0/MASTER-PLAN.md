# 3.0 development plan

Owner authorized development; merge and public release still require separate approval. Preserve the 2.0 release gate and evidence. Execute packages in order; record actual evidence and blockers in PROGRESS.md. A package is PASS only when its requested acceptance criteria are met, not when a subset passes.

| Package | Scope and acceptance | Status |
|---|---|---|
| 3A | Audit production delivery; privacy-preserving opt-in inspector; independent fixtures and production runner; comparable frozen 2.0 and instrumented baseline with defined metrics. | IN_PROGRESS |
| 3B | Confirm and repair multiline behavior; define blank-line boundary; test scope, cursor, isolation, formatting and scale. | TODO |
| 3C | Benchmark-driven safe continuation and coverage improvements without semantic regression. | TODO |
| 3D | Evaluate reliable learning signals, isolation, bounded storage, opt-out and scoped reset against learning curves. | TODO |
| 3E | Research native completion; implement and verify compact accessible editor UX on installed runtime. | TODO |
| 3F | Verify advanced SQL and supported dialects against real databases and metadata. | TODO |
| 3G | Measure quality, latency and resources together; optimize measured bottlenecks. | TODO |
| 3H | Golden, property, editor replay, mutation and installed integration evidence; independent holdout protocol. | TODO |
| 3I | Versioned candidate, installation and rollback, documentation, PR and independent audit handoff. No merge or public release. | TODO |

For each independent change: reproduce, test, implement, run targeted and regression checks, commit. Each functional package additionally requires standard suite, push, distinct artifact, rollback and installed activation verification. Do not claim unavailable environments or independent review as passed.
