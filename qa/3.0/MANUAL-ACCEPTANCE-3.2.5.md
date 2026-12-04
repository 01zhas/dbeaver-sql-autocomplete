# Manual GUI acceptance — 3.2.5 (owner)

You run every check here yourself, in one session, on the candidate below. The agent never runs these checks, never controls the screen and never marks a check passed. For each **Result**, enter PASS, FAIL or BLOCKED with a short note. For a FAIL, record the exact SQL, the keys you pressed and what appeared. 3.2.5 contains all of 3.2.0, so this checklist replaces [MANUAL-ACCEPTANCE-3.2.0.md](MANUAL-ACCEPTANCE-3.2.0.md): run its VA-00..06 on this candidate, then the PV checks below. Issues #8, #30, #32, #38, #55, #68, #83, #86, #88 and #89 stay open until your results are in. A stable release needs your separate approval.

**Status:** Implementation complete → Automated tests passed → **Automated acceptance passed (isolated)**, Linux GTK ([evidence](evidence/release-3.2.5-beta.2.md)) → **Pending owner GUI acceptance** (macOS).

## Candidate

| Item | Value |
|---|---|
| Version | `3.2.5.v202612042304-beta2` (pre-release `v3.2.5-beta.2`) |
| ZIP SHA-256 | `2fe5325a7808a9963d5418a09aa5b139d290c64f1368cef9aed43ec8a39f64d8` (the script downloads and checks it) |
| Upgrade baseline | published stable `3.1.1.v202612041344` (the upgrade copy) |

## Environment

Same commands as in the 3.2.0 checklist (`full-reset`, then `start`); the script now downloads 3.2.5 Beta 2. **Never add `-clean`** (#72). In VA-00 and VA-06 read `3.2.5.v202612042304-beta2` and `sql-ghost-text-3.2.5-beta.2-p2.zip` instead of the 3.2.0 names.

## VA-00..06

Run [VA-00..06](MANUAL-ACCEPTANCE-3.2.0.md#va-00--the-environment-is-ready) on this candidate.

**Result:**

## PV checks (3.2.5)

### PV-01 · First start and welcome (#88)

1. On the first start with the candidate, a **SQL Ghost Text** welcome dialog appears once. It names the shortcuts and links to Preferences.
2. Restart DBeaver Acceptance. Expected: no welcome dialog.
3. **Settings → Editors → SQL Editor → SQL Ghost Text → Welcome…** opens it again.

**Result:**

### PV-02 · Exactly one completion provider (#89)

1. In the same preference page, **Completion provider** shows *SQL Ghost Text (recommended)* selected.
2. In a SQL editor, type `SELECT * FROM `. Expected: only the SQL Ghost Text list opens; DBeaver's own list does not open as well.
3. Select *Native DBeaver SQL Assist*, **Apply and Close**. Type the same on a new line. Expected: only DBeaver's own list; no Ghost Text.
4. Switch back to SQL Ghost Text. Expected: step 2 behaviour returns. Restart; the choice is kept.
5. **Restore Defaults** selects SQL Ghost Text; **Cancel** leaves the saved choice unchanged.

**Result:**

### PV-03 · Diagnostics on macOS (#84)

In the SQL Ghost Text preference page, click **Installation diagnostics…**. Expected: a line `Metadata index (experimental, off by default): ok SQLite 3.49.1`. This is the first check of the bundled SQLite native library on macOS arm64; the index itself stays off and is not tested here.

**Result:**

### PV-04 · Experimental metadata index (#83, #86)

1. In the preference page, **Experimental: persistent metadata index** lists **Acceptance PostgreSQL**, unchecked. Check it and click **Apply and Close**.
2. In the SQL editor, run `CREATE TABLE public.pv04_probe (id int)`. Then type `SELECT * FROM public.pv04`, open the list with ⌘⌥G and choose `pv04_probe`.
3. Run `DROP TABLE public.pv04_probe` and confirm. Type `SELECT * FROM public.pv04` on a new line and open the list with ⌘⌥G. Expected: a row `pv04_probe · Saved name (check)`, and no live table row.
4. Choose it. Expected: nothing is inserted, and the status line at the bottom says it no longer exists or is not accessible.
5. Uncheck the connection in Preferences and apply. Repeat step 3. Expected: no saved row.

**Result:**

## Not covered here

- Portable archives (#91): Linux only; verified in isolated Linux containers on aarch64 and x86_64. Windows and macOS portables are blocked (#94).
- The metadata index beyond PV-04: role and search-path separation, budgets and corruption are covered by automated tests only.
- Known limitations: a killed DBeaver can leave native auto-activation off (#92); a per-connection completion override is not handled (#93).
