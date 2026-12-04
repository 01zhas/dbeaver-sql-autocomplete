# Manual GUI acceptance — 3.1.0 (owner)

You run every check here yourself, in one session. The agent never runs these checks, never controls the screen and never marks a check passed. Fill in each **Result** line with PASS, FAIL or BLOCKED and a short note; for a FAIL record the exact SQL, the keys you pressed and what appeared. Checks are added here as 3.1.0 work lands; run the session when the milestone's final beta is announced.

**Status of every item:** Implementation complete → Automated tests passed → **Pending owner GUI acceptance**. Earlier sessions: [3.0.1](MANUAL-ACCEPTANCE-3.0.1.md), [3.0.0](MANUAL-ACCEPTANCE.md).

## Candidate

| Item | Value |
|---|---|
| Version | `3.1.0.v202612041042-beta1` (pre-release `v3.1.0-beta.1`) |
| ZIP SHA-256 | `c24fe7b9d84c7a9831055197b443a568d57c707837d7691986472195e6a57b81` (the setup script downloads and checks it) |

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

### MC-03 · Experimental history replay past a single learned value · #50

Value learning must be on (the default: **Preferences → SQL Ghost Text → Learn literal values**).

1. Default (flag off). Execute twice: `SELECT * FROM Customer c WHERE c.Country = 'Canada' ORDER BY c.Email;` On a new line type `SELECT * FROM Customer c WHERE ` Expected: the Ghost Text stops at `c.Country =` (no value).
2. Quit the acceptance copy and turn the experiment on:

   ```bash
   printf '%s\n' '-Dsqlghost.experimental.valueReplay=true' >> ~/SQLGhostAcceptance/DBeaver-Acceptance.app/Contents/Eclipse/dbeaver.ini
   ```

   Start it again (`open -n ~/SQLGhostAcceptance/DBeaver-Acceptance.app`) and type step 1's line. Expected: `c.Country = 'Canada' ORDER BY c.Email` (Tab accepts; nothing is executed).
3. Execute `SELECT * FROM Customer c WHERE c.Country = 'Brazil' ORDER BY c.Email;` and type the line again. Expected: it stops at `c.Country =` (two values; pick one from the value list).
4. Judge whether this should become default behavior; the experiment stays off until you decide.

**Result:**

### MC-04 · Quoted column prefix with two tables · #33

1. Type `SELECT "Art FROM Album al JOIN Artist ar ON ar.ArtistId = al.ArtistId` and put the caret right after `"Art` (if the editor auto-closed the quote, leave it). Press ⌘⌥G.
2. Expected: the list shows `al."ArtistId"` and `ar."ArtistId"`. Choose `ar."ArtistId"`: the line becomes `SELECT ar."ArtistId" FROM …` with one closing quote, and one Undo restores `SELECT "Art`.

**Result:**

### Not covered here

Server dialects (PostgreSQL, MySQL) for both features need Docker (gate 14); installed latency (#27); Windows and Linux.
