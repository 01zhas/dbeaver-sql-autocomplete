# Manual GUI acceptance — 3.0.1 (owner)

You run every check here yourself, in one session of about 30 minutes. The agent never runs these checks, never controls the screen and never marks a check passed. Fill in each **Result** line with PASS, FAIL or BLOCKED and a short note, then send the results back by editing this file or pasting them into chat. For a FAIL, record the exact SQL, the keys you pressed and what appeared.

**Status of every item:** Implementation complete → Automated tests passed → **Pending owner GUI acceptance**. The 3.0.0 session is archived in [MANUAL-ACCEPTANCE.md](MANUAL-ACCEPTANCE.md).

## Candidate

| Item | Value |
|---|---|
| Version | `3.0.1.v202612041014-beta1` (published pre-release `v3.0.1-beta.1`) |
| ZIP | downloaded by the setup script from the GitHub release; SHA-256 `219a7c7c6d76e2c64b7fb96fe8570d253c502ba3e31ac4bb0327642587b96f2b` |
| Upgrade baseline | published stable `3.0.0.v202612040808`, SHA-256 `5951ec0e…6e60` |

## Phase 1 — Setup (Terminal)

Your own DBeaver is only read (copied). If `~/SQLGhostAcceptance` is left from the 3.0.0 session, quit its copies and delete that folder first.

```bash
cd ~/Projects/dbeaver-sql-autocomplete && git pull && qa/acceptance/setup-acceptance.sh
```

```bash
open -n ~/SQLGhostAcceptance/DBeaver-Acceptance.app --args -clean
```

Connect to **Acceptance Music** and open a SQL editor on it (**SQL Editor → New script**).

## Phase 2 — Acceptance copy (3.0.1-beta.1)

### MB-01 · Learned value after the first execution, block selection · #17

1. Execute once (Ctrl+Enter): `SELECT * FROM Customer c WHERE c.Country = 'Canada';`
2. On a new line type `SELECT * FROM Customer c WHERE c.Country = ` (with the trailing space). Expected: `'Canada'` appears as Ghost Text.
3. Press Esc and delete the line. Switch on block selection (**Edit → Toggle Block Selection**, ⌥⌘A). Type the same text. Expected: nothing is offered.
4. Switch block selection off and type the line again. Expected: `'Canada'` appears again.

**Result:**

### MB-02 · Competing column history · #43

1. Execute each statement three times, alternating them:
   - `SELECT t.Name FROM Track t WHERE t.Milliseconds > 0;`
   - `SELECT t.Name FROM Track t JOIN Album a ON a.AlbumId = t.AlbumId WHERE t.Composer = 'A. Composer';`
2. On a new line type `SELECT t.TrackId FROM Track t WHERE t.` Expected: no Ghost Text naming a column such as `Milliseconds` (the column list may open; pick nothing and press Esc).
3. Execute `SELECT t.Name FROM Track t WHERE t.Milliseconds > 0;` four more times, then type step 2 again. Expected: `Milliseconds` is now offered (Ghost Text or the first row of the list).

**Result:**

### MB-03 · Rapid selection with details open · #7

1. Type `SELECT w. FROM WideMetrics w` and put the caret right after `w.`; the column list opens (otherwise press ⌘⌥G).
2. Press F2 to show details. Hold ↓ for about two seconds so the selection runs past the 20th row, then release.
3. Expected: the selected row's details appear within about a second. No "Loading column details…" stays visible, no row other than the selected one is described, and no error dialog appears. Esc closes the list.

**Result:**

### MB-04 · Closed-editor memory checkpoint · #24

1. Close every SQL editor in the acceptance copy, then in Terminal:

   ```bash
   qa/acceptance/ct138-heap.sh 0
   ```

2. Twenty times: **SQL Editor → New script**, type `SELECT 1`, close the tab without saving.
3. Run the second checkpoint and paste both printed blocks into the result:

   ```bash
   qa/acceptance/ct138-heap.sh 20
   ```

**Result:**

## Phase 3 — Upgrade copy (3.0.0 → 3.0.1-beta.1), at the end

Quit the acceptance copy.

```bash
open -n ~/SQLGhostAcceptance/DBeaver-Upgrade.app --args -clean
```

### MB-05 · Upgrade keeps history

1. Connect to **Acceptance Music**, execute `SELECT g.Name FROM Genre g ORDER BY g.Name;`, then type `SELECT g.Name FROM Genre g ` and check that `ORDER BY g.Name` is offered. Press Esc.
2. **Help → Install New Software → Add… → Archive…**, choose `~/SQLGhostAcceptance/candidate/sql-ghost-text-3.0.1-beta.1-p2.zip`, install **SQL Ghost Text for DBeaver**, trust the unsigned content and restart.
3. **Help → Installation Information** lists `3.0.1.v202612041014-beta1`. Step 1's typing still offers `ORDER BY g.Name`.

**Result:**

### Not covered here

Installed latency against SQL Assist (#27), real JDBC beyond SQLite, Windows and Linux, and CI (#19) stay open in their issues.
