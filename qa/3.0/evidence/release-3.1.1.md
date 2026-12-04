# Release evidence — SQL Ghost Text 3.1.1 (stable, published 2026-12-04)

| Item | Value |
|---|---|
| Label | `3.1.1` (stable) |
| Bundle-Version | `3.1.1.v202612041344` |
| Built tree | `ee8929a` on `hotfix/3.1.1`. Later commits up to the tag change only documentation and evidence. |
| ZIP | `sql-ghost-text-3.1.1-p2.zip`, SHA-256 `2b6bfe28a4c1af1e765559475d1c05b0ad87cf50aa7a3f2ff922691667b25211` |
| Plug-in JAR | SHA-256 `a6186df5220d15d6f7b9fcbd30ff6691e514c1226fc7c614b0899dcca90a278d` |

## Authorization and acceptance

The owner tested 3.1.1 Beta 1 in the preconfigured acceptance environment (PostgreSQL 17, seven schemas). On 2026-12-04 they accepted it overall and authorized the stable release: "Everything works well. I accept the current implementation and authorize the stable 3.1.1 release." No individual DC-00..DC-07 results were recorded, and none are claimed ([MANUAL-ACCEPTANCE-3.1.1.md](../MANUAL-ACCEPTANCE-3.1.1.md)). The owner limited publication to the minimum mandatory release checks. The plug-in code is unchanged since Beta 1; only the version changed.

## Mandatory checks (macOS arm64, JDK 21, DBeaver CE 26.2.5 plug-ins)

- **STANDARD with the exact ZIP:** exit 0.
  - JUnit 490/0.
  - Automatic trace set 40/40, 0/21 unsolicited.
  - Editor tier passed: `DiscoveryEditorTest` ran 56 checks with warm P95 23.2 ms, now relying on the default suggestion mode.
  - Golden summary identical to 3.1.0: recall 218/219, 0/254 incorrect, 1496 useful characters.
- **P2 in a throwaway DBeaver copy:** 3.1.1 Beta 1 → 3.1.1 (local ZIP), rc=0. Exactly one `dev.sqlghost.dbeaver` bundle; the installed JAR equals the ZIP's JAR. A headless OSGi console start showed the bundle resolved from that JAR and the SQL editor add-in registered.

## #65 (stays open)

- 31 director swaps between 3.1.0 and 3.1.1-beta.1 (one-call and separate forms) each left exactly one bundle in bundles.info and in the profile. The owner stopped the run after 31 swaps.
- With both versions written into bundles.info by hand, only 3.1.1 resolved; 3.1.0 stayed `Installed` because of the singleton rule. One add-in was registered.
- No runtime harm was shown, so it does not block the release (owner decision).

## Not verified

MySQL, StarRocks, Windows, Linux, CI (#19). Known limitations: #72 (`-clean`), #73 (quoted names), #74 (one cold-start miss).

## Publication

- [PR #75](https://github.com/01zhas/dbeaver-sql-autocomplete/pull/75) (`hotfix/3.1.1` → `main`) was merged as `7617ad3`. The Actions check fails at start-up (#19, deferred).
- Code is identical to the built tree: `git diff ee8929a 7617ad3 -- src META-INF build.sh packaging` is empty.
- Annotated tag `v3.1.1`. The GitHub release is marked **Latest**, with the exact ZIP and `SHA256SUMS.txt`; the downloaded assets pass `shasum -c`.
- `gh-pages` commit `a043b4d` adds `update/releases/3.1.1/`:
  - `update/stable/` now lists 3.0.0, 3.0.1, 3.1.0 and 3.1.1;
  - `update/beta/` lists every release, 3.1.1 included;
  - no published release directory changed.
- The hosted JAR equals the ZIP's JAR (`a6186df5…278d`).
- Issues #69, #33, #35, #54 and #68 are closed, and milestone 3.1.1 is closed. #65, #70, #72, #73 and #74 stay open.
