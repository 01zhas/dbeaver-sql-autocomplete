# Release evidence — SQL Ghost Text 3.1.0 (stable, published 2026-12-04)

| Item | Value |
|---|---|
| Label | `3.1.0` (stable) |
| Bundle-Version | `3.1.0.v202612041202` |
| Built tree | `5f4edf2` on `dev/3.0.0`; later commits up to the tag change documentation only (`git diff 5f4edf2 v3.1.0 -- src META-INF build.sh packaging` is empty) |
| ZIP | `sql-ghost-text-3.1.0-p2.zip`, SHA-256 `dd36c8f7e16b9cd0db05f615e78e435128451cfdb07ad605851bbe5167fe8214` |
| Plug-in JAR | SHA-256 `6301f0383c8c1992c8f265ccafd237a6f3af77de3d0bd0c49fe8f5fa159e772b` |

## Authorization

The owner explicitly authorized enabling value replay (#50) by default with a Preferences switch, the CT-044 revision (#64) and the publication of stable 3.1.0 on 2026-12-04 ([DECISIONS.md](../DECISIONS.md)). 3.1.0 Beta 2 was prepared but never published. The consolidated owner GUI checklist ([MANUAL-ACCEPTANCE-3.1.0.md](../MANUAL-ACCEPTANCE-3.1.0.md), MC-01..MC-05) runs on this release; its results were not available at publication.

## Verification (macOS arm64, JDK 21, DBeaver CE 26.2.5 plug-ins, no concurrent load)

- STANDARD with the plug-in JAR from the exact ZIP: exit 0; JUnit 490/0; golden recall 218/219, 0/254 incorrect offers, useful characters 1496; automatic trace set 40/40, 0/21 unsolicited; contested replay; editor tier (cold warm-up 16 ms) and picker probe passed.
- Golden against 3.0.1: only the #64 changes — HIS-002, HIS-003, HIS-014 and HIS-021 abstain, HIS-015 offers `Title` (statistical) instead of the contested `ArtistId =`; HIS-003/HIS-015 were revised to MUST_NOT under the owner's CT-044 revision. Recall 220/221 → 218/219 (two revised scenarios no longer mandatory), useful characters 1553 → 1496.
- public-v1 (extended replay, 20 ms budget) with the ZIP's JAR: open-test identical to 3.0.1 / Beta 4.
- Analytical-v1, frozen configuration (value learning off): identical to the #50 run except 50 executions: correct characters 10842 → 10840, displayed savings 0.1505 unchanged. **Value learning on (reported separately, not the frozen baseline):** identical to the #50 run, warm displayed savings 0.1438.
- Gate 10 (warm displayed savings, G = (S − 0.0571)/(1 − 0.0571)): G 0.088 by default, 0.092 with values — **not met** (target ≥ 0.25, #23 open).
- Personalization benchmark (#6, #64): [personalization-ranking-6.txt](personalization-ranking-6.txt); timed mode Top-1/wrong 70/30 0.572/0.418 → 0.450/0.216, three-way 0.400/0.590 → 0.094/0.124, changed habit 0.980/0.010 → 0.810/0.020.
- Literal replay matrix (#50): [literal-replay-50.md](literal-replay-50.md), now under the default configuration.
- Headless P2 in a disposable DBeaver copy (uninstall + install form, local ZIP): 3.0.1 → 3.1.0, rollback 3.1.0 → 3.0.1, 3.0.1 → 3.1.0 (ZIP + public stable channel); each rc=0 with exactly one `dev.sqlghost.dbeaver` bundle; installed JAR = ZIP JAR.
- History compatibility: history written by 3.0.1 is restored in full by 3.1.0 (11/11) and the reverse (rollback); the files both write are byte-identical. `HistoryFile`, `PredictionHistoryFile` and `SqlHistory` are unchanged since 3.0.1; the FeedbackCollector change is in memory only; the one new preference key (`replayLearnedValues`, default true) is additive and ignored by 3.0.1.

## Not verified

Owner GUI checklist results, installed F2 timings (#7), CT-138 memory checkpoints (#24), installed latency (#27), real JDBC beyond SQLite (#21), Windows and Linux, CI (#19), the #61 timeout (not reproduced).

## Publication

- Annotated tag `v3.1.0` on `709728a` (in `main` via PR #66; `main` = `f07d431`); GitHub release `v3.1.0`, not a pre-release, marked Latest, with the exact ZIP and `SHA256SUMS.txt` from `build/release/3.1.0/` (no rebuild). Downloaded assets: `shasum -c` OK.
- PR #66 merged with the GitHub Actions check failing at start-up (billing, #19, deferred); verification is the local evidence above.
- `gh-pages` `b134918`: `update/releases/3.1.0/` added; `update/stable/` = 3.0.0, 3.0.1, 3.1.0; `update/beta/` = every release. No existing release directory changed. Hosted JAR SHA-256 = ZIP JAR (`6301f038…772b`).

## Post-publication channel verification (public URLs, disposable DBeaver copy)

- `update/stable/` offers 3.0.0, 3.0.1, 3.1.0 (no pre-releases); `update/beta/` offers 3.1.0.v202612041202 above 3.1.0.v202612041042-beta1 and 3.0.1.
- 3.1.0 → 3.0.1 rollback from the stable channel; 3.0.1 → stable channel latest = 3.1.0; beta channel latest = 3.1.0. Each rc=0 with exactly one `dev.sqlghost.dbeaver` bundle.
