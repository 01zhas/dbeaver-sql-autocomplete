# Release evidence: SQL Ghost Text 3.3.0 (stable)

Frozen candidate: `1868cef9ace83a771ae8e3c5ffc57c39042b096c` on `integration/3.3.0` (PR #122, tracking #121). Product code is identical to `067a9b4`; `1868cef` adds only tests, the MUT-40 oracle and the invariant matrix. Published on the owner's one-time exception recorded in `DECISIONS.md` (2026-12-07). Results are listed as PASS, FAIL, NOT RUN and BLOCKED separately; nothing not run is claimed as passed.

## PASS

| Check | Head | Evidence |
|---|---|---|
| Actions `regression` (smoke, STANDARD under Xvfb, acceptance) | `1868cef`, `067a9b4`, `fa104c6`, `545c1f8` | success |
| Release install smoke on ubuntu-24.04, windows-2025, macos-15: candidate built from the ref, asset contract, install/uninstall/reinstall, SHA-256 check, in-place upgrade from v3.2.5 | `1868cef`, `067a9b4`, `fa104c6` | success on all three |
| Nightly: acceptance (2000 jqwik tries), PIT, memory, soak 30 min, soak 2 h | `628cb52` (run 47698380231) | all steps success; PIT 82 % of 77 mutations killed, test strength 84 % |
| Isolated STANDARD (Linux/Xvfb container, no network) | `f9a81e0`, `bf7ceae` | 492 JUnit 0 failed; golden 0/254 incorrect; recall 218/219; Linux editor tier passed |
| Integration containers (PostgreSQL 16, MySQL 8.2), local | after `8dba6fa` | passed (CI failure on `628cb52` was the test environment: no temporal fixture, MySQL user without catalog rights) |
| Mutation MUT-40 (#127) | `1868cef` | killed by `PredictionEngineTest` (deterministic recency oracle) |
| TempRelations invariant matrix (operation x autocommit/commit/rollback x permanent/temporary; session and schema isolation) | `1868cef` | `TempRelationsTest.matrix` passes, no new defect found |
| Quoting by driver quote string; window snippets by clause | `067a9b4` | `StorageTest`, `SqlSnippetsTest` |

## FAIL or surviving (ticketed, accepted)

- Nightly `./test.sh mutation` exits 1 on `628cb52`: MUT-27, MUT-48, MUT-49 (equivalent by code inspection, not proven: #131) and MUT-40 (fixed, #127).
- Nightly integration step failed on `628cb52` (environment, fixed in `8dba6fa`).

## NOT RUN

- Independent Codex review of the final candidate (quota exhausted since 2026-12-07T00:07Z; last review on `4fa0de9`, round-5 fixes unreviewed): #128.
- Final-SHA nightly and benchmark rerun on the frozen candidate (cancelled on the owner's order): #129. Round 1-5 changes touch metadata quoting, the temporary-relation registry and snippet choice, none of them the prediction hot path measured below.
- Installed-DBeaver desktop acceptance on macOS and Windows 11 (waived historical sessions; 3.3.0 desktop checklist not run): #133.
- Stock-vs-candidate replay with injected delay (#113): not run, #113 stays open.
- Persistent-index promotion criteria evaluation with the StarRocks arm (#87, #104): not run, issues stay open.

## Benchmark (stale for the final code, labelled with its source)

`benchmark-3.3.0-scale100k.md`: 100k-table catalog, native DBeaver versus stable 3.2.5 versus candidate 3.3.0 portable ZIPs built from `c4d0e94` (before `d066030`), 5 passes of `slow`, 5 of `critical`, 2 warm repetitions, 3 drop checks, no concurrent local workload. A rerun on `1868cef` artifacts was started and cancelled (#129).

| Profile | Arm | Useful | First P50 ms | Warm P50 ms | Warm P95 ms | Meta req/attempt |
|---|---|---|---|---|---|---|
| slow | native | 93/105 | 536 | 40 | 105 | 1.6 |
| slow | stable 3.2.5 | 100/105 | 703 | 57 | 84 | 5.2 |
| slow | candidate | 100/105 | 61 | 56 | 78 | 4.9 |
| critical | native | 96/105 | 8010 | 35 | 79 | 1.6 |
| critical | stable 3.2.5 | 95/105 | 9458 | 62 | 10715 | 5.1 |
| critical | candidate | 95/105 | 6776 | 54 | 4069 | 4.5 |

Typing under a critical metadata server: 0 lost keys in every arm; no late popup after Escape for the candidate. Warm P50 is 14 to 16 ms above native (#81). StarRocks arm unavailable (#104).

## Release artifacts (published, built from `main` 3eb74a4, `Bundle-Version` 3.3.0.v202612062009)

| File | SHA-256 |
|---|---|
| `sql-ghost-text-3.3.0.zip` | `8aecfe077343683652bfe0025c7067fb232e33f0a49b4601044f3ceb7e80c7c5` |
| `sql-ghost-text-3.3.0-portable.zip` | `a717f9ffa80cc0c47071275102877819aa8ca48f4bb06b30d31e7335ee8962ad` |

Release: https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.3.0 (stable, exactly these two ZIPs and `SHA256SUMS.txt`; downloaded back and checked with `release.py assets` and `shasum -c`). Stable update channel lists 3.3.0 (publish workflow run 47740475029). The benchmarked and smoke-tested ZIPs were built from earlier commits of the same product code (`1868cef`: ZIP hashes differ only by build time).

## Waived by the owner (DECISIONS 2026-12-07)

Historical owner manual acceptance sessions (MANUAL-ACCEPTANCE-3.2.0, 3.2.5 and earlier). Residual unverified scenarios: interactive picker and ghost text on real desktops, Retina rendering, IME, multi-monitor input.

## Accepted limitations

- #23 Gate 10 target G >= 0.25 retired; achieved G = 0.135 (not a passed gate).
- #24 editor retention reproduces in stock DBeaver (upstream).
- #72 `-clean` drops P2-installed plug-ins (upstream profile cache); mitigations shipped.
- StarRocks benchmark coverage accepted as is (#104 open).
- Permanent-hint registry forgets on any rollback (#130 differential test, #132 savepoint).

## Open after 3.3.0

#19 #21 #22 #27 #61 #65 #74 #81 #87 #101 #104 #105 #110 #113 #115 #117 #125 #124 #123 #128 #129 #130 #131 #132 #133 and the unrelated future-version issues; no historical milestone item was moved to a future milestone.
