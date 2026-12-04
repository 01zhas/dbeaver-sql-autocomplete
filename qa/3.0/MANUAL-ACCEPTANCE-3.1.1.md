# Manual GUI acceptance — 3.1.1 identifier discovery hotfix (owner)

You run every check here yourself, in one session, on the candidate below. The agent never runs these checks, never controls the screen and never marks a check passed. Fill in each **Result** with PASS, FAIL or BLOCKED and a short note; for a FAIL record the exact SQL, the keys you pressed and what appeared. The issues (#33, #35, #54, #68, #69) stay open until your results are in.

Reference behavior: DataGrip's automatic completion ([docs](https://www.jetbrains.com/help/datagrip/auto-completing-code.html)): the list opens by itself while you type names, filters as you type, keeps focus in the editor, and inserts only on Enter or Tab.

**Status of every item:** Implementation complete → Automated tests passed → **Pending owner GUI acceptance**.

## Candidate

| Item | Value |
|---|---|
| Version | `3.1.1.v202612041254-beta1` (pre-release `v3.1.1-beta.1`) |
| ZIP SHA-256 | `1ccfd7f1df6427a2d5669748e8d0732d21880ce247bef84ced486b8a7552604b` (the setup script downloads and checks it) |
| Upgrade baseline | published stable `3.1.0.v202612041202` (the upgrade copy) |

## Setup (Terminal)

If `~/SQLGhostAcceptance` exists from an earlier session, quit its copies and delete it first. Your own DBeaver is only read.

```bash
cd ~/Projects/dbeaver-sql-autocomplete && git fetch && git switch hotfix/3.1.1 && git pull && qa/acceptance/setup-acceptance.sh
```

```bash
open -n ~/SQLGhostAcceptance/DBeaver-Acceptance.app --args -clean
```

Connect to **Acceptance Music**, open a new SQL editor on it, and check **Preferences → SQL Ghost Text → Suggestions** is **Automatic**. Do not press ⌘⌥G or Ctrl+Space in this session unless a step says so. History is empty at the start.

## Checks

### DC-01 · Tables and schemas open by themselves

1. Type `SELECT * FROM ` (with the space). Expected: a list opens without any shortcut, with tables (table icon) and the schema `main` (schema icon). Focus and caret stay in the editor; you can keep typing.
2. Type `Al`. Expected: the same list narrows to `Album` (and anything else starting with `Al`); no flicker or reopening per key.
3. Backspace twice, then type `voice`. Expected: `Invoice` and `InvoiceLine` (found by fragment) are listed.
4. Press Down, then Enter. Expected: only `voice` is replaced by the selected name.
5. New line: type `SELECT * FROM ma`, select `main` and press Tab. Expected: `SELECT * FROM main.` and a list of the tables of `main` opens by itself; type `Tr` and accept `Track`.

**Result:**

### DC-02 · JOIN and right context

1. Type `SELECT * FROM Album al JOIN Ar`. Expected: the list opens with `Artist`; Enter inserts it.
2. Type `SELECT  FROM Track t` and put the caret between `SELECT` and `FROM` (after the first space). Type `Na`. Expected: the column list opens with `Name` even though SQL follows the caret; Enter gives `SELECT Name FROM Track t` with ` FROM Track t` unchanged.

**Result:**

### DC-03 · Columns without a dot, and by fragment

1. Type `SELECT * FROM Invoice WHERE Bill`. Expected: the list opens by itself with `BillingCountry`.
2. Replace `Bill` with `date`. Expected: `InvoiceDate` is listed (fragment).
3. Type `SELECT * FROM Customer c WHERE c.name`. Expected: `FirstName` and `LastName` are listed (fragment after a qualifier).
4. Type `SELECT * FROM Invoice WHERE Total`. Expected: `Total` (the exact name) is the first row.

**Result:**

### DC-04 · Keys, Escape and Undo

1. With a list open (for example at `SELECT * FROM Invoice WHERE Bill`), press Up/Down: the selection moves, the text does not change.
2. Press Escape. Expected: the list closes, nothing is inserted, and it does not come back by itself (wait a few seconds).
3. Type one more letter. Expected: the list opens again for the new name.
4. Accept a name with Tab, then press ⌘Z once. Expected: exactly the typed text before acceptance is back.
5. Type a space or `,` after a name while a list is open. Expected: the space or comma is typed normally and the list closes; nothing is inserted.

**Result:**

### DC-05 · History and Ghost Text together

1. Execute twice: `SELECT * FROM Album al WHERE al.ArtistId = 1;`
2. On a new line type `SELECT * FROM Al`. Expected: the table list opens (history must not hide it). Accept `Album`, type a space: grey Ghost Text may now continue the remembered statement; Tab accepts it.
3. Expected throughout: Tab and Enter go to the list while it is open, and to Ghost Text only when no list is open.

**Result:**

### DC-06 · Native completion and no unwanted lists

1. Type `SELECT * FROM Album WHERE Title = 'Al` (inside a string) and `-- FROM Al` (in a comment). Expected: no list.
2. Press Ctrl+Space at `SELECT * FROM Al`. Expected: DBeaver's own list; at most one popup handles each key.
3. Type `SELECT * FROM Album WHERE Ti` and keep typing quickly to `Title = 1`. Expected: no list stays open or reappears after the name is finished.

**Result:**

### DC-07 · Upgrade from stable 3.1.0 (at the end)

Quit the acceptance copy, then `open -n ~/SQLGhostAcceptance/DBeaver-Upgrade.app --args -clean` (stable 3.1.0). Connect, execute `SELECT g.Name FROM Genre g ORDER BY g.Name;`, then **Help → Install New Software → Add… → Archive…**, choose `~/SQLGhostAcceptance/candidate/sql-ghost-text-3.1.1-beta.1-p2.zip`, install, trust and restart. **Help → Installation Information → Plug-ins** shows exactly one `dev.sqlghost.dbeaver` (#65) and the installed software lists `3.1.1.v202612041254-beta1`; DC-01 step 1 works; typing `SELECT g.Name FROM Genre g ` still offers `ORDER BY g.Name`.

**Result:**

### Not covered here

Several real schemas and same-named tables across schemas need PostgreSQL or MySQL (no server available; covered headlessly with an attached SQLite database). StarRocks, Windows and Linux are not tested.
