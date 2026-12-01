# 3.0 progress

## 3A — IN_PROGRESS

- Scope: production pipeline audit, opt-in diagnostics, independent benchmark and frozen 2.0 baseline.
- Evidence: [pipeline audit](PIPELINE-AUDIT.md), [baseline](BASELINE.md), [machine-readable baseline](baseline.json), historical [Package I](../PACKAGE-I.md).
- Git: checkout started at `cf61ade3891b07cb7986b3b40d1a7a74e6dcc124` on `dev/3.0.0`; GitHub main matched this SHA when queried. No remote `dev/3.0.0` branch found. Original checkout contains user changes; untouched. Untracked `PredictionDiagnostics.java` predates this work and is incomplete; preserved.
- Findings: blank current line prevents automatic prediction; inline rendering and normal automatic prediction require end of line. These are code-path observations, not measured prevalence or proof of the reported multiline root cause.
- Frozen candidate JAR and ZIP SHA-256 match Package I; JSON syntax validated. Initial documentation only; runtime unchanged.
- Blockers: comparable benchmark, diagnostics and installed observations not yet completed. `./test.sh standard` without environment configuration stops at missing `DBEAVER_DIR`; configure DBeaver, JDK 21 and SQLite driver before rerunning. Independent sealed holdout requires separate auditor.
- Next: reproduce blank-line behavior through actual editor delivery and add a privacy-safe trace across all early exits; create independent fixtures and run both exact frozen beta artifact and current instrumented candidate on identical workloads. Do not use historical public replay as independent holdout.
- Commit: pending.

## 3B–3I — TODO

No implementation or acceptance claimed. See MASTER-PLAN.md for scope and acceptance. Preserve existing 2.0 gate and unresolved CT-138, platform, migration and long-soak evidence.
