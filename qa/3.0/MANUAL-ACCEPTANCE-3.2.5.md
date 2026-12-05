# Manual GUI acceptance — 3.2.5 (owner)

You run every check here yourself, in one session, on the release below. The agent never runs these checks, never controls the screen and never marks a check passed. For each **Result**, enter PASS, FAIL or BLOCKED with a short note. For a FAIL, record the exact SQL, the keys you pressed and what appeared. 3.2.5 contains all of 3.2.0, so this checklist replaces [MANUAL-ACCEPTANCE-3.2.0.md](MANUAL-ACCEPTANCE-3.2.0.md): run its VA-00..06 on this candidate, then the PV checks below. Issues #8, #30, #32, #38, #55, #68, #83, #86, #88 and #89 stay open until your results are in. You authorized publishing 3.2.5 as stable before this checklist; any FAIL becomes an issue and is fixed in a new version, never by replacing the published files.

**Status:** Implementation complete → Automated tests passed → **Automated acceptance passed (isolated)**, Linux GTK ([evidence](evidence/release-3.2.5.md)) → **Released** (stable `v3.2.5`, owner-authorized) → **Pending owner GUI acceptance** (macOS).

## Release

| Item | Value |
|---|---|
| Version | `3.2.5.v202612050555` (stable release `v3.2.5`) |
| ZIP SHA-256 | `930be7d95c565f93db32c6e1d2547ee96506f51cdbb142f8c041b43d024eab58` (P2 and portable ZIP are identical; the script downloads and checks it) |
| Upgrade baseline | published stable `3.1.1.v202612041344` (the upgrade copy) |

## Environment

Same commands as in the 3.2.0 checklist (`full-reset`, then `start`); the script now downloads the stable 3.2.5. **Never add `-clean`** (#72). In VA-00 and VA-06 read `3.2.5.v202612050555` and `sql-ghost-text-3.2.5-p2.zip` instead of the 3.2.0 names.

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

### PV-05 · Offline install from the portable ZIP (#91)

1. Download `sql-ghost-text-<candidate>-portable.zip` and `SHA256SUMS.txt` from the candidate's release page and run `shasum -a 256 -c SHA256SUMS.txt --ignore-missing`. Expected: both ZIPs OK.
2. Turn Wi-Fi off. In the acceptance copy: uninstall SQL Ghost Text, restart, then **Help → Install New Software… → Add… → Archive…** with the portable ZIP. Clear **Contact all update sites during install**. Finish, trust the Unsigned row, restart.
3. Expected: no installer hang or network error dialog; **Installed Software** lists the candidate version once; completion works in a SQL editor against the acceptance database.
4. Turn Wi-Fi on again.

**Result:**

### PV-06 · Force quit keeps native completion recoverable (#92)

1. With SQL Ghost Text as the provider, force-quit DBeaver Acceptance (⌥⌘Esc → Force Quit).
2. Start it again, uninstall SQL Ghost Text, restart.
3. Expected: DBeaver's own automatic completion appears while typing `SELECT * FROM ` (it was not left off).
4. Reinstall the candidate ZIP for the remaining checks.

**Result:**

### PV-07 · Connection override (#93)

1. Edit the acceptance connection → **Editors → SQL Editor → Code Completion**: enable **Datasource settings** and tick **Enable auto activation**. Save, reopen the SQL editor.
2. Expected: the status line says SQL Ghost Text is inactive in this editor because of the connection's own settings; only DBeaver's list opens. **Installation diagnostics…** names the connection.
3. Turn the datasource settings off again. Expected: SQL Ghost Text works again in that editor.

**Result:**

## Not covered here

- The portable offline ZIP is also verified automatically in isolated Linux containers with the Internet blocked (install, upgrade, rollback, restart). The standalone Linux "portable DBeaver" archives of Beta 1 and 2 are discontinued (#91 corrected scope; #94 closed).
- The metadata index beyond PV-04: role and search-path separation, budgets, slow and failing servers, restart with a populated index and corruption are covered by automated and isolated tests only.
