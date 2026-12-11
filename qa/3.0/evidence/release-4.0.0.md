# 4.0.0 release evidence

Product candidate `e21493032bd9e9d5e25c920076608ba52ae1b25b`; later commits change only CI, mutation tests and documents. Portable ZIP sha256 `745920a9a9c9cbb77399df43800bd5fc03c078dfc389fca1027f4eb590c61e29`. Published without Codex review (DECISIONS 2026-12-11, #128).

| Check | Result |
|---|---|
| FAST, packaging unit tests | passed |
| STANDARD (isolated) | 494 passed, 0 failed; 0 incorrect offers of 255 |
| CI nightly run 48769725931 | acceptance, database integration, PIT, memory, 30 min soak, 2 h soak passed; fixed mutation set failed (below) |
| Installed acceptance, PostgreSQL (fresh instances) | 5 of 5 all checks; recording opt-out check passed |
| Installed Delete Line matrix and host indents | 65 combinations without failure |
| Role isolation, synthetic replay (69 of 72), StarRocks dialect and learning checks | passed |
| Flicker and recomputation checks | 5 of 5 runs 84/0 |
| Upgrade and rollback, from 4.0.0-beta.6 and 3.3.0 | passed |
| Headless JMH against 3.3.0 | parity; exact replay about 5-8% slower at 0.02 ms, about 3% more allocation |

Mutation set, 68 mutations: MUT-23 and MUT-29 had no passing control and MUT-55 no longer applied in the nightly; after test-only fixes (31fc4ee) all three are killed. MUT-27, MUT-48, MUT-49 survive (equivalent by inspection, as for 3.3.0, #132). MUT-13, 16, 67, 68, 69 need a real editor oracle and did not run (#21).

Not run: Windows and macOS installed UI beyond the install smoke, SQL Server, Oracle server, independent review.
