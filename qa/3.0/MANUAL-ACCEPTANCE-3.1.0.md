# Manual GUI acceptance — 3.1.0 (owner)

You run every check here yourself, in one session. The agent never runs these checks, never controls the screen and never marks a check passed. Fill in each **Result** line with PASS, FAIL or BLOCKED and a short note; for a FAIL record the exact SQL, the keys you pressed and what appeared. This is the consolidated 3.1.0 session: run it on stable 3.1.0 (published under the owner's release authorization; your results still count as its acceptance).

**Status of every item:** Implementation complete → Automated tests passed → **Pending owner GUI acceptance**. Earlier sessions: [3.0.1](MANUAL-ACCEPTANCE-3.0.1.md), [3.0.0](MANUAL-ACCEPTANCE.md).

## Candidate

| Item | Value |
|---|---|
| Version | `3.1.0.v202612041202` (stable `v3.1.0`) |
| ZIP SHA-256 | `dd36c8f7e16b9cd0db05f615e78e435128451cfdb07ad605851bbe5167fe8214` (the setup script downloads and checks it) |
| Upgrade baseline | published stable `3.0.1.v202612041024`, SHA-256 `d244bebc…7201` (the upgrade copy) |

## Setup (Terminal)

If `~/SQLGhostAcceptance` exists from an earlier session, quit its copies and delete it first. Your own DBeaver is only read.

```bash
cd ~/Projects/dbeaver-sql-autocomplete && git pull && qa/acceptance/setup-acceptance.sh
```

```bash
open -n ~/SQLGhostAcceptance/DBeaver-Acceptance.app --args -clean
```

Connect to **Acceptance Music** and open a SQL editor on it.

## Checks

### MC-01 · Table fragment search · #54

1. Type `SELECT * FROM voice` and open the list if it is not open (⌘⌥G). Expected: `Invoice` and `InvoiceLine` are listed; they replace `voice` when chosen.
2. Press Esc. Replace the line with `SELECT * FROM line` and open the list. Expected: `InvoiceLine` is listed. Choose it with Enter: the line reads `SELECT * FROM InvoiceLine`, and one ⌘Z restores `SELECT * FROM line`.
3. Type `SELECT * FROM line i WHERE i.InvoiceId = 1`, put the caret right after `line` and open the list. Choose `InvoiceLine`. Expected: only `line` is replaced; ` i WHERE i.InvoiceId = 1` is unchanged.
4. Type `SELECT * FROM Invoice WHERE BillingCountry = 'voice` — no list or Ghost Text with table names appears inside the string.
5. Expected throughout: no table fragment ever appears as grey Ghost Text, only in the list.

**Result:**

### MC-02 · Output aliases in HAVING and without AS · #34

1. Type `SELECT BillingCountry AS country, SUM(Total) AS revenue FROM Invoice GROUP BY BillingCountry HAVING ` and open the list. Expected: `country` and `revenue` are offered as output aliases; complete `revenue > 1` and execute: it runs.
2. Type `SELECT COUNT(*) n, BillingCountry FROM Invoice GROUP BY BillingCountry ORDER BY ` and open the list. Expected: `n` is offered as an output alias.
3. Native baseline (#34): at the same `ORDER BY ` position press DBeaver's own completion (Ctrl+Space) and note whether DBeaver itself lists `n`.

**Result:**

### MC-03 · History replay past a single learned value (default on) · #50

Value learning must be on (the default: **Preferences → SQL Ghost Text → Learn literal values**).

1. Execute twice: `SELECT * FROM Customer c WHERE c.Country = 'Canada' ORDER BY c.Email;` On a new line type `SELECT * FROM Customer c WHERE ` Expected: `c.Country = 'Canada' ORDER BY c.Email` (Tab accepts; nothing is executed).
2. **Preferences → SQL Ghost Text**, clear **Continue remembered statements past a value when only one value was learned for it**, apply, and type the line again. Expected: the Ghost Text stops at `c.Country =` (no value). Select the option again.
3. Execute `SELECT * FROM Customer c WHERE c.Country = 'Brazil' ORDER BY c.Email;` and type the line again. Expected: it stops at `c.Country =` (two values; pick one from the value list).

**Result:**

### MC-04 · Quoted column prefix with two tables · #33

1. Type `SELECT "Art FROM Album al JOIN Artist ar ON ar.ArtistId = al.ArtistId` and put the caret right after `"Art` (if the editor auto-closed the quote, leave it). Press ⌘⌥G.
2. Expected: the list shows `al."ArtistId"` and `ar."ArtistId"`. Choose `ar."ArtistId"`: the line becomes `SELECT ar."ArtistId" FROM …` with one closing quote, and one Undo restores `SELECT "Art`.

**Result:**

### MC-05 · Upgrade from stable 3.0.1 keeps history (at the end)

Quit the acceptance copy, then `open -n ~/SQLGhostAcceptance/DBeaver-Upgrade.app --args -clean` (it has stable 3.0.1).

1. Connect to **Acceptance Music**, execute `SELECT g.Name FROM Genre g ORDER BY g.Name;`, then type `SELECT g.Name FROM Genre g ` and check that `ORDER BY g.Name` is offered. Press Esc.
2. **Help → Install New Software → Add… → Archive…**, choose `~/SQLGhostAcceptance/candidate/sql-ghost-text-3.1.0-p2.zip`, install **SQL Ghost Text for DBeaver**, trust the unsigned content and restart.
3. **Help → Installation Information** lists `3.1.0.v202612041202`. Step 1's typing still offers `ORDER BY g.Name`.

**Result:**

### Not covered here

Server dialects (PostgreSQL, MySQL) for both features need Docker (gate 14); installed latency (#27); Windows and Linux.
