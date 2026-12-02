# 3.0 baseline status

**INCOMPLETE.** The frozen 2.0 candidate is commit `8a0c814a4f6227f200c77e2b57964964e498aeb1`, bundle `2.0.0`, JAR SHA-256 `24bad0340ac935f2acb7f86ebf58e69479fa41d4009de922871188496bfd6d8c`, P2 ZIP SHA-256 `b2c484031bea6e98a3733347ebbbb179b90cd2d12ffcc400664ce9c3381abd13`. Historical identity and test environment are documented in [Package I](../PACKAGE-I.md). The JAR and ZIP in the original checkout's `build/qa-evidence/package-i/rc` were rehashed and match those recorded values.

Package I reports a 1,200-case synthetic public replay at two executions, and separate JMH and installed SWT measurements. Those results describe their original workloads and environment only; they are neither an independent holdout nor the requested matched 2.0 versus 3.0 comparison. The historical release gate is NOT READY. No current baseline values are asserted in `baseline.json`.

Before optimizing, define independent scenario contracts and denominators for semantic precision, intention accuracy, useful coverage, false abstention, incorrect suggestions, identifier hallucination, context leakage, useful token length and keystroke savings. Report each by scenario group, workload, sample count and artifact; record latency percentiles and allocations under the same environment. Collect refusal reasons only from instrumented runs and never attribute those traces to the original beta JAR. Capture limitations and non-observable values as unavailable, not zero.

## Linux comparison — preliminary headless replay, 2026-12-02

Frozen ZIP and extracted bundle were downloaded from `v2.0.0-beta.1` and SHA-256 matched the values above. On the same Linux environment with OpenJDK 21.0.13, DBeaver 26.2.4 libraries and SQLite, the existing `PredictionQualityTest` harness was compiled once and run with each bundle first in the classpath. It exercises production `PredictionEngine`, but duplicates part of editor orchestration in the harness and uses its existing public 10-case synthetic corpus. It is not an installed UI measurement or an independent/sealed holdout.

| Bundle | Correct / offered | Coverage (offered / total) | Incorrect / offered | Keystrokes saved / eligible | p95 / p99 |
|---|---:|---:|---:|---:|---:|
| Frozen 2.0.0 | 6/6 | 6/10 | 0/6 | 24/30 | 0.453 / 0.720 ms |
| 3.0.0.dev20261201a | 6/6 | 6/10 | 0/6 | 24/30 | 0.758 / 0.963 ms |

Latency is one sequential run per artifact, 1,000 timed invocations after 1,000 warmups; scheduling/order effects and environment differences are not controlled. It cannot establish a performance regression or an improvement. Full continuation length, false abstention, identifier hallucination, allocation and independent benchmark remain unmeasured. Both bundles have identical behavior on these ten existing cases; they do not exercise the editor's new blank-line gate. No 3.0 quality target is claimed satisfied by this result.
