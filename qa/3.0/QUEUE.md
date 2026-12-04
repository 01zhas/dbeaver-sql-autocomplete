# Active queue

**Final Codex handoff (owner order 2026-12-04): Claude owns everything.** Transferred packages, in order: PR #49 (#7), PR #46 (#44, opt-in flag), PR #48 (#27), PR #47 (#28, experimental); plus #21 and #22. Evidence and next steps: [CODEX-HANDOFF.md](CODEX-HANDOFF.md).

Owner order 2026-12-04: autonomous engineering loop. Beta 1 is published; no owner install, no waiting for manual acceptance, no new publication without authorization. GitHub Issues are the defect backlog (AGENTS.md); gate status: [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md).

Priority order: correctness/security/privacy/data loss → failed mandatory gates → user-facing regressions → high-impact issues → performance → integration → debt → enhancements → docs.

1. Gate 12: engine matrix done headless (`ba4eaa2`); installed latency comparison (#27) needs the GUI.
2. Defects: #13 (installed check), #17 (reproduce learned-value miss), #14 (non-Latin layout shortcut), #15 (Parameter Info click).
3. Docker (owner-authorized): real JDBC on PostgreSQL, MySQL, StarRocks (gate 14, `tests/integration`); Linux/GTK/Xvfb editor tier and MUT-13/16 (#21); installed-editor checks for #2, #3, #4, #9, #10, #11, #13, #16, #18, #29, #30, #33, #34 in a disposable DBeaver; run #18/#29/#30 against PostgreSQL/MySQL/StarRocks fixtures.
4. Gate 13: memory probe and soak (2–8 h, idle machine); CT-138 (#24).
5. Gate 9/10: WIN-003/WIN-004 independent review (#22); length criterion needs owner decision (#23).
6. Enhancements after defects: #33 remainder (ambiguous columns need a prefix-replacing insertion, empty slot, measurements), #30 remainder (day range, SQLite storage), #6 baseline/Top-1, #7, #8 (virtual keys; API verified, needs a running DBeaver), #28 (experimental branch only). Done in development: #3, #11, #16, #18, #29, #34 GROUP BY.
7. External: independent holdout ([HOLDOUT-PROTOCOL.md](HOLDOUT-PROTOCOL.md)), independent audit, five users, Actions billing (#19).
8. Stable: **3.0.0 released 2026-12-04** on explicit owner approval (DECISIONS.md); open gates and remainders are in milestone `post-3.0.0`. A later stable needs a new owner approval.

Detailed acceptance criteria: [MASTER-PLAN.md](MASTER-PLAN.md). History and evidence: [PROGRESS.md](PROGRESS.md).
