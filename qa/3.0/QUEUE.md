# Active queue

The GitHub milestones are the source of truth for release scope ([ROADMAP.md](../../ROADMAP.md)); this file only orders the work. Claude owns implementation, testing and releases; Codex owns roadmap research and files new proposals, which are triaged before they expand a release. Transferred Codex packages: [CODEX-HANDOFF.md](CODEX-HANDOFF.md).

Regression baseline: the stable 3.0.0 artifact ([release-3.0.0.md](evidence/release-3.0.0.md)).

1. **3.0.1 — Reliability & Bug Fixes:** #43 (R2, sibling column at exec ≥ 3) → #17 (learned values missing) → #7 (metadata scheduling, PR #49 evidence) → #24 (CT-138 heap evidence, disposable DBeaver).
2. **3.1.0 — Prediction Engine:** #6, #23, #33, #34, #50, #54.
3. **3.2.0 — Context Intelligence:** #8, #30, #32, #38 (needs PostgreSQL), #55.
4. **3.3.0 — Multiline & Snippets:** #44 (PR #46, opt-in flag), #28 (PR #47, experimental).
5. **Continuous QA:** #21 (Linux GTK when Docker works), #22 (independent reviewer, not Claude or Codex), #27 (installed latency vs SQL Assist, PR #48). #19 deferred.

Each milestone ends with one integrated beta candidate and one batched owner checklist in [MANUAL-ACCEPTANCE.md](MANUAL-ACCEPTANCE.md). Blocked work is documented in its issue; continue with the next item. Detailed acceptance criteria: [MASTER-PLAN.md](MASTER-PLAN.md). History: [PROGRESS.md](PROGRESS.md).
