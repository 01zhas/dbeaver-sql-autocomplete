# Automated acceptance (isolated) — 3.2.0 Beta 1

**State:** Automated acceptance passed (isolated), 2026-12-04. Owner GUI acceptance of the macOS checks in [MANUAL-ACCEPTANCE-3.2.0.md](../MANUAL-ACCEPTANCE-3.2.0.md) is still pending. A stable 3.2.0 needs the owner's approval.

## Artifact and environment

| Item | Value |
|---|---|
| Candidate | `3.2.0.v202612041820-beta1`, published ZIP SHA-256 `f5b7fc11b4c13f42fe70503c811f5e9d0a294710f11716c6eca858a9e28daf43` |
| Baseline | stable `3.1.1.v202612041344`, ZIP SHA-256 `2b6bfe28a4c1af1e765559475d1c05b0ad87cf50aa7a3f2ff922691667b25211` |
| DBeaver | CE 26.2.4 Linux aarch64, tarball SHA-256 `e64f2b4265097c0501db9141234b62f979cb14eda993df3c592b70cc166f01c6`, fresh per instance, plug-in installed by DBeaver's own P2 director |
| Runtime | Temurin 21.0.13.1+2 (for JDWP; the bundled JRE has none), GTK 3 on Xvfb 1600×1000, openbox |
| Database | PostgreSQL 16.16 container with `qa/acceptance/postgres-fixture.sql` (120 bulk schemas, `zz_large_catalog_target`) |
| Network | Docker `--internal` network: no route and no DNS to the internet (checked from the instance). JDBC drivers come from a pre-seeded DBeaver Maven cache whose 15 JARs matched Maven Central's SHA-1. |
| Harness | `qa/isolated/isolated.sh` (image `sqlghost-isolated:1`), probe `tests/ui/IsolatedAcceptanceProbe.java` (JDI on loopback + real X11 keys via xdotool) |

## Results

| Check | Issue | Candidate, fresh (2 runs) | Upgraded 3.1.1 → candidate, offline | Rolled back to 3.1.1 | Stable 3.1.1 (negative control) |
|---|---|---|---|---|---|
| VA-01 virtual key row + declared key | #8, #32 | PASS ×2 | PASS | FAIL (expected) | FAIL (expected) |
| VA-02 temp table only in its session, gone after DROP | #38 | PASS ×2 | PASS | FAIL (expected) | FAIL (expected) |
| VA-03 day range only before a finished expression | #30 | PASS ×2 | PASS | FAIL (expected) | FAIL (expected) |
| VA-04 `schema.table.` columns, Tab, one Undo, alias negative | #55 | PASS ×2 | PASS | FAIL (expected) | FAIL (expected) |
| VA-05 schema after 120 others, then its table | #68 | PASS ×2 | PASS | FAIL (expected) | FAIL (expected) |
| VA-06 in-place upgrade: exactly one `dev.sqlghost.dbeaver` | #65, #76 | — | PASS (bundles.info: only 3.2.0) | PASS (only 3.1.1; its add-in active) | — |

The negative control and the rollback fail exactly the five defects that 3.2.0 fixes (for example VA-01 shows only "Similar columns" rows, VA-03 offers the range before `+ INTERVAL`), so the probe distinguishes the versions.

## Method notes

- The director has no update verb: installing a second version conflicts. The upgrade is one provisioning plan, `-uninstallIU` + `-installIU` in a single director call, which is the plan Install New Software resolves an update to. The rollback stops DBeaver, uninstalls, installs 3.1.1 and restarts (as `setup-acceptance.sh rollback`).
- DBeaver 26.2.4 ignored a pre-written `drivers.xml` library entry and opened its driver-download dialog, so the harness seeds DBeaver's own Maven cache instead.
- DBeaver converts keyword case while typing, so document comparisons ignore case. Metadata rows arrive after the first list paint, so the probe waits for the expected row.

## Not covered

- macOS Cocoa specifics (the owner's checklist), MySQL and StarRocks (#30/#32/#68 cross-database), the three-way benchmark (#27), F2 latency (#7) and memory retention (#24): separate tasks.

Logs: `build/isolated/{run1,run2,upgrade,rollback,base}.log` and screenshots under `build/isolated/<instance>/` (not committed).
