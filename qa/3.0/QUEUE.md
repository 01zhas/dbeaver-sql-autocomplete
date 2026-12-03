# Active queue

Owner order 2026-12-03: beta pre-release first, then full acceptance after the owner approves the beta. Feature freeze: only corrections required by existing contracts. Gate status: [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md).

1. Phase 1–3 (active): freeze `3.0.0.beta1`, FAST/STANDARD, P2 ZIP and SHA256SUMS; repository redesign (README, visuals, INSTALL, CHANGELOG, release notes, templates, CONTRIBUTING, description, topics); merge to `main`, tag `v3.0.0-beta.1`, publish the pre-release; keep 2.0 releases and frozen artifacts.
2. Phase 4: install the exact beta into the owner's DBeaver (backup, headless p2 director, DBeaver closed by the owner); report and **stop until the owner approves the beta**.
3. Phase 5 (after approval only): Docker; real JDBC on PostgreSQL, MySQL, StarRocks; Linux/GTK/Xvfb editor acceptance and MUT-13/16; finish JMH (gate 12, issue #7 only on a gate violation), memory and soak (gate 13, CT-138); independent review of WIN-003/WIN-004; independent holdout ([HOLDOUT-PROTOCOL.md](HOLDOUT-PROTOCOL.md)); independent audit; fix confirmed findings; stable RC.
4. Phase 6: `v3.0.0` only after mandatory gates, the independent audit and explicit owner approval of the stable candidate. Stable Bundle-Version must sort after `3.0.0.beta1` in OSGi (DECISIONS).
5. GitHub issues in 3.0 acceptance: #2, #4, #5, #6, #9, #10 open until owner acceptance ([INSTALLED-ACCEPTANCE.md](INSTALLED-ACCEPTANCE.md)). Deferred: #3, #7 (unless gate 12 is violated), #8, #11.
6. Gate 10 warm coverage and length FAIL with documented ceiling; five independent users BLOCKED (no invented users).

Detailed acceptance criteria: [MASTER-PLAN.md](MASTER-PLAN.md). History and evidence: [PROGRESS.md](PROGRESS.md).
