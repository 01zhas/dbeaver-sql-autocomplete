# Manual GUI acceptance — 3.1.1 identifier discovery hotfix (owner)

You run every check here yourself, in one session, on the candidate below. The agent never runs these checks, never controls the screen and never marks a check passed. For each **Result**, enter PASS, FAIL or BLOCKED with a short note. For a FAIL, record the exact SQL, the keys you pressed and what appeared. Issues #33, #35, #54, #68 and #69 stay open until your results are in.

Reference behavior: DataGrip's automatic completion ([docs](https://www.jetbrains.com/help/datagrip/auto-completing-code.html)). The list opens by itself while you type names and filters as you type. Focus stays in the editor, and a name is inserted only on Enter or Tab.

**Status:** Implementation complete → Automated tests passed → Pending owner GUI acceptance → **Acceptance passed** (owner, 2026-12-04, overall) → Released as stable 3.1.1.

## Owner result (2026-12-04)

The owner tested 3.1.1 Beta 1 (`3.1.1.v202612041254-beta1`) in the preconfigured acceptance environment. Their words: "Everything works well. I accept the current implementation and authorize the stable 3.1.1 release."

This is an overall acceptance. The owner did not record individual results for DC-00..DC-07, so the **Result** fields below stay empty. No per-check PASS is claimed.

## Candidate

| Item | Value |
|---|---|
| Version | `3.1.1.v202612041254-beta1` (pre-release `v3.1.1-beta.1`) |
| ZIP SHA-256 | `1ccfd7f1df6427a2d5669748e8d0732d21880ce247bef84ced486b8a7552604b` (the script downloads and checks it) |
| Upgrade baseline | published stable `3.1.0.v202612041202` (the upgrade copy) |

## Environment (Terminal, once)

Your own DBeaver is only read. Everything else lives in `~/SQLGhostAcceptance`:
- two DBeaver copies, each with its own home, workspace, history and preferences;
- a private PostgreSQL 17 server on `127.0.0.1:55432` with synthetic data and no password;
- the cached JDBC drivers.

If a DBeaver Acceptance or DBeaver Upgrade window is open, quit it first. `full-reset` replaces the old acceptance folder; on the first run it simply creates it.

```bash
cd ~/Projects/dbeaver-sql-autocomplete && git fetch && git switch hotfix/3.1.1 && git pull && qa/acceptance/setup-acceptance.sh full-reset
```

```bash
qa/acceptance/setup-acceptance.sh start
```

**Never add `-clean`.** It deletes the installed plug-in from DBeaver's cache (#72). Before it opens DBeaver, `start` checks headlessly that exactly one `dev.sqlghost.dbeaver` 3.1.1-beta.1 is installed. It also checks that its JAR exists and resolves in OSGi, and that the SQL editor add-in is registered.

Other commands, all run from the repository:

| Command | What it does |
|---|---|
| `qa/acceptance/setup-acceptance.sh check` | Same runtime check as `start`, for both copies (quit them first), plus the database status. |
| `qa/acceptance/setup-acceptance.sh update [ZIP]` | Installs a newer candidate in place. Keeps the connections and history. |
| `qa/acceptance/setup-acceptance.sh rollback` | Puts stable 3.1.0 into the acceptance copy. |
| `qa/acceptance/setup-acceptance.sh reset-fixtures` | Reloads the synthetic databases. |
| `qa/acceptance/setup-acceptance.sh stop` | Stops the PostgreSQL server. |
| `qa/acceptance/setup-acceptance.sh full-reset` | Deletes everything in `~/SQLGhostAcceptance` and sets it up again. |

### DC-00 · The environment is ready

`start` opens DBeaver Acceptance. Expected:
- English UI.
- No product setup wizard, sample-database prompt, tip of the day, SQL Ghost welcome or driver download.
- A SQL editor for `Scripts/acceptance.sql`, bound to **Acceptance PostgreSQL**.

If the editor does not open by itself, open `Scripts → acceptance.sql` in the Projects or Database Navigator view, or select **Acceptance PostgreSQL** and press Ctrl+]. **Preferences → SQL Ghost Text → Suggestions** is **Automatic**. History is empty. Do not press ⌘⌥G or Ctrl+Space unless a step says so.

The database has these schemas:

| Schema | Contents |
|---|---|
| `public` | `app_user`, `settings`, `"Order"`, `"CamelCaseTable"` |
| `sales` | `customer`, `orders`, `order_line`, `product`; view `v_customer_orders` |
| `finance` | `invoice`, `payment`, `supplier`, `supplier_invoice` |
| `reporting` | `fact_supplier_invoice_daily_snapshot`, `sales_daily_summary`, `sales_by_region_monthly`, `customer`; view `v_invoice_aging` |
| `staging` | `customer`, `invoice_import`, `"Raw Events"` |
| `analytics` | `customer_lifetime_value`, `fact_order_events`; view `daily_active_customers` |
| `archive` | `orders`, `invoice`, `customer` |

**Result:**

## Checks

### DC-01 · Schemas and tables open by themselves

1. Type `SELECT * FROM ` (with the space). Expected:
   - A list opens without any shortcut.
   - It shows the tables of `public` (table icon) and the schemas `sales`, `finance`, `reporting`, `staging`, `analytics` and `archive` (schema icon).
   - Focus and caret stay in the editor, and you can keep typing.
2. Type `rep`. Expected: the same list narrows to `reporting`, with no flicker or reopening on each key.
3. Press Enter. Expected:
   - The editor shows `SELECT * FROM reporting.`
   - The relations of `reporting` open by themselves.
   - `v_invoice_aging` has the view icon; the tables have the table icon.
   - No relation of another schema (for example `orders`) is listed.
4. Type `sales`. Expected: only `sales_daily_summary` and `sales_by_region_monthly` remain.
5. New line: type `SELECT * FROM reporting.invoice`. Expected: `fact_supplier_invoice_daily_snapshot` is listed (found by fragment). Press Down if needed, then Enter. Expected: only `invoice` is replaced by the selected name.

**Result:**

### DC-02 · JOIN and right context

1. Type `SELECT * FROM sales.orders o JOIN sales.cust`. Expected: the list opens with `customer`, and Enter inserts it.
2. Type `SELECT  FROM sales.orders o` and put the caret between `SELECT` and `FROM` (after the first space).
3. Type `ord`. Expected: the column list opens with `order_id` and `order_date`, even though SQL follows the caret.
4. Press Enter. Expected: the name is inserted and ` FROM sales.orders o` is unchanged.

**Result:**

### DC-03 · Columns without a dot, by fragment, and same-named tables

1. Type `SELECT * FROM finance.invoice WHERE date`. Expected: `invoice_date`, `due_date` and `payment_date` are listed by themselves (fragment).
2. Type `SELECT * FROM sales.orders o WHERE o.date`. Expected:
   - `order_date`, `created_date` and `shipped_date` are listed.
   - No `invoice_date` appears.
3. Type `SELECT * FROM reporting.customer c WHERE c.`. Expected:
   - `customer_id`, `full_name` and `lifetime_revenue` are listed.
   - No `email` appears; that column belongs to `sales.customer`.
4. Change the statement to `archive.customer`. Expected: `email` is listed and `full_name` is not.
5. Type `SELECT * FROM finance.invoice WHERE amount`. Expected: `amount` (the exact name) is the first row.

**Result:**

### DC-04 · Keys, Escape and Undo

1. With a list open (for example at `SELECT * FROM finance.invoice WHERE date`), press Up and Down. Expected: the selection moves and the text does not change.
2. Press Escape. Expected:
   - The list closes and nothing is inserted.
   - It does not come back by itself (wait a few seconds).
3. Type one more letter. Expected: the list opens again for the new name.
4. Accept a name with Tab, then press ⌘Z once. Expected: exactly the text you had typed before accepting is back.
5. While a list is open, type a space or `,` after a name. Expected:
   - The space or comma is typed normally.
   - The list closes and nothing is inserted.

**Result:**

### DC-05 · History and Ghost Text together

1. Execute this statement twice: `SELECT * FROM sales.orders o WHERE o.status = 'new';`
2. On a new line, type `SELECT * FROM sales.ord`. Expected: the relation list opens; history must not hide it.
3. Accept `orders` and type a space. Expected: grey Ghost Text may now continue the remembered statement, and Tab accepts it.
4. Throughout this check, Tab and Enter go to the list while it is open, and to Ghost Text only when no list is open.

**Result:**

### DC-06 · Native completion, quoting and no unwanted lists

1. Type `SELECT * FROM sales.orders WHERE status = 'ne` (inside a string) and `-- FROM sales.or` (in a comment). Expected: no list.
2. Press Ctrl+Space at `SELECT * FROM sales.or`. Expected: DBeaver's own list appears, and only one popup handles each key.
3. Type `SELECT * FROM sales.orders WHERE stat` and keep typing quickly to `status = 1`. Expected: no list stays open or reappears after the name is finished.
4. Type `SELECT * FROM staging."R`. Expected: `"Raw Events"` is listed, and Enter completes it.

   Known limitation (#73): names that need quoting are listed only after you type `"`.

**Result:**

### DC-07 · Upgrade from stable 3.1.0 (at the end)

1. Quit DBeaver Acceptance. Run `open -n ~/SQLGhostAcceptance/DBeaver-Upgrade.app`, which has stable 3.1.0. Do not add `-clean`.
2. Connect to **Acceptance Music (SQLite)** and execute `SELECT g.Name FROM Genre g ORDER BY g.Name;`.
3. Install the candidate:
   1. **Help → Install New Software → Add… → Archive…**
   2. Choose `~/SQLGhostAcceptance/candidate/sql-ghost-text-3.1.1-beta.1-p2.zip`.
   3. Install, trust and restart.
4. Expected:
   - **Help → Installation Information → Plug-ins** shows exactly one `dev.sqlghost.dbeaver` (#65).
   - The installed software lists `3.1.1.v202612041254-beta1`.
   - `SELECT * FROM ` opens the table list by itself.
   - Typing `SELECT g.Name FROM Genre g ` still offers `ORDER BY g.Name`.

**Result:**

### Not covered here

- An unqualified name is searched only in the connection's current schema (`public`). Search across all schemas is not part of 3.1.1.
- MySQL, StarRocks, Windows and Linux are not tested.
- The SQLite connection (Acceptance Music) stays available for comparison. With SQLite, several schemas exist only as attached databases.
