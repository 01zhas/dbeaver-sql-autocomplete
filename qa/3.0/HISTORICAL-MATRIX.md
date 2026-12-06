# Historical milestone completion matrix

Live GitHub state, 2026-12-07, on `integration/3.3.0` (PR #122, tracking #121). Classes: **IMPL** implementation required, **PART** partially implemented, **AWAIT** implemented, awaiting verification, **VERIFIED** verified, awaiting closure, **BLOCKED** genuinely blocked (owner or upstream). Nothing is closed until the final gate (consolidated verification, Codex acceptance on the frozen SHA, merge, beta, owner decision on the sequencing conflict below).

| Milestone | Open | Class counts | Exact remaining actions |
|---|---|---|---|
| 3.0.1 Reliability & Bug Fixes | 2 (#7, #24) | #7 AWAIT, #24 BLOCKED (upstream) | #7: installed F2 P50/P95/P99 at 1/10/100 candidates (isolated harness). #24: owner decision on the upstream evidence (see below) |
| 3.1.0 Prediction Engine Improvements | 1 (#23) | #23 BLOCKED (target not met) | re-measure G with multiline now default; owner decision on the target (proposal below) |
| 3.2.0 Context Intelligence | 6 (#8 #30 #32 #38 #55 #73) | #8 #30 #32 #55 AWAIT, #38 AWAIT (VA-02 re-run needed), #73 AWAIT (new) | isolated acceptance on the final ZIP; owner macOS GUI checklist MANUAL-ACCEPTANCE-3.2.0 |
| 3.2.5 Exclusive Completion, Onboarding & Portable | 2 (#88, #89) | AWAIT | isolated acceptance on the final ZIP; owner checklist MANUAL-ACCEPTANCE-3.2.5 VA/PV |
| Persistent Metadata Index | 4 (#82 #83 #84 #87) | #82 #83 #84 AWAIT, #87 PART | #87: four-arm benchmark, critical passes 6-10 + drop checks, StarRocks arm blocked by #104; promotion criteria evaluation |
| Distribution & Installation | 2 (#72, #100) | #72 BLOCKED (upstream, documented), #100 AWAIT | #100: next release uses the two-asset contract; #72: owner decision (below) |
| Pre-3.3.0 Slow-Network | 6 (#68 #85 #86 #103 #112 #113) | #68 #85 #86 #103 #112 AWAIT, #113 PART (static audit only) | installed checks per issue; #113 stock-vs-candidate replay with injected delay |

## Continuous QA items that gate the above
| Issue | Class | Action |
|---|---|---|
| #106 #70 #109 | AWAIT | merged into the integration branch; verified by STANDARD |
| #19 | AWAIT | billing resolved; first Actions run of the Xvfb workflow is PR #122 |
| #21 | AWAIT | Linux editor tier now passes in the isolated image; MUT-13/16 mutation run in the container remains |
| #22 | BLOCKED | independent semantic review of WIN-003/WIN-004 is Codex's role (final audit) |
| #104 | PART | driver class-load cause fixed (POM closure seeded by `qa/isolated/seed-pom-closure.py`); the native probe on StarRocks still gets no proposals (connection context closes at once); needs a targeted look before the StarRocks arm |
| #101 #74 #61 #65 | not reproduced | evidence on the issues; close only with the owner or after the final repeat counts |
| #81 | PART | +17 ms fixed per-invocation overhead vs native; investigate cost, no gate failure |
| #27 | AWAIT | three-way benchmark exists; four-arm rerun is #87 |
| #105 #110 #115 #117 | BLOCKED/deferred | cloud and Codex-identity infrastructure (owner decisions, archived PR #116) |

## Items needing an owner decision (not silently closable)
1. **Sequencing.** Repository policy needs the owner's GUI acceptance (MANUAL-ACCEPTANCE-3.2.0/3.2.5) for several issues, and publication precedes issue closure. Proposal: the beta is published, then the owner runs the checklists on it, then issues close.
2. **#23 Gate 10.** G at 0.088 (default), 0.135 (multiline), 0.164 (engine-predicted, not displayed) versus the 0.25 target. The title records a measured ceiling of +9.9 % warm length. Proposal: keep the target unchanged until multiline-default is re-measured; if G stays below 0.25, either approve a lower, evidence-based target or keep the issue open as a documented research limit. No threshold is changed here.
3. **#24 editor retention.** Reproduced in stock DBeaver (SQLEditor 1 to 21 after 20 open/close cycles, no plug-in); plug-in objects hold 139 KB. Proposal: file or confirm an upstream DBeaver issue with the evidence, then close as upstream with the owner's approval.
4. **#72 `-clean`.** Root cause is DBeaver's P2 profile cache property. Mitigations shipped: warning, portable archive, INSTALL.md. A plug-in that rewrites DBeaver's installation was rejected as unsafe. Proposal: close as upstream once the owner accepts the documentation, or approve a separately designed dropins self-heal.
