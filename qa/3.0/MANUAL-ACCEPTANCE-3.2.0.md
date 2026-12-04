# Manual GUI acceptance — 3.2.0 Context Intelligence (owner)

You run every check here yourself, in one session, on the candidate below. The agent never runs these checks, never controls the screen and never marks a check passed. For each **Result**, enter PASS, FAIL or BLOCKED with a short note. For a FAIL, record the exact SQL, the keys you pressed and what appeared. Issues #8, #30, #32, #38, #55 and #68 stay open until your results are in. A stable 3.2.0 needs your separate approval.

**Status:** Implementation complete → Automated tests passed → **Automated acceptance passed (isolated)**, Linux GTK, VA-01..06 ([evidence](evidence/isolated-acceptance-3.2.0-beta.1.md)) → **Pending owner GUI acceptance** (macOS).

## Candidate

| Item | Value |
|---|---|
| Version | `3.2.0.v202612041820-beta1` (pre-release `v3.2.0-beta.1`) |
| ZIP SHA-256 | `f5b7fc11b4c13f42fe70503c811f5e9d0a294710f11716c6eca858a9e28daf43` (the script downloads and checks it) |
| Upgrade baseline | published stable `3.1.1.v202612041344` (the upgrade copy) |

## Environment (Terminal, once)

Your own DBeaver is only read. Quit any open DBeaver Acceptance or DBeaver Upgrade window first. `full-reset` replaces the old acceptance folder, including the 3.1.1 copies, and loads the extended synthetic database.

```bash
cd ~/Projects/dbeaver-sql-autocomplete && git switch dev/3.0.0 && git pull && qa/acceptance/setup-acceptance.sh full-reset
```

```bash
qa/acceptance/setup-acceptance.sh start
```

**Never add `-clean`** (#72). The other commands (`check`, `update`, `rollback`, `reset-fixtures`, `stop`, `full-reset`) work as in 3.1.1; `rollback` now puts stable 3.1.1 into the acceptance copy.

The database is the 3.1.1 one plus 120 empty `bulk_001`…`bulk_120` schemas and `zz_large_catalog_target` (table `found_me`). `archive.orders` has no declared key to `archive.customer`.

### VA-00 · The environment is ready

`start` opens DBeaver Acceptance with a SQL editor bound to **Acceptance PostgreSQL**. **Help → Installation Information → Installed Software** lists SQL Ghost Text `3.2.0.v202612041820-beta1` once.

**Result:**

## Checks

### VA-01 · Virtual foreign keys (#8)

1. Type `SELECT * FROM archive.orders o JOIN archive.customer c ON ` and open the list (it may open by itself; otherwise ⌘⌥G). Expected: no *Foreign key* or *Virtual foreign key* row; a *Similar columns (check)* row may appear.
2. In DBeaver, define a virtual foreign key on `archive.orders`: column `customer_id` → `archive.customer` (`customer_id`). Use DBeaver's own editor for this ([DBeaver: Virtual keys](https://dbeaver.com/docs/dbeaver/Virtual-Keys/)).
3. Back in the SQL editor, type the statement from step 1 again on a new line. Expected:
   - A row `o.customer_id = c.customer_id` (or the reverse) labelled **Virtual foreign key**.
   - Enter inserts it.
4. Type `SELECT * FROM sales.orders o JOIN sales.customer c ON `. Expected: the declared key is labelled **Foreign key**, with its index note (#32).
5. Delete the virtual key in DBeaver and repeat step 3 on a new line. Expected: the virtual row is gone (allow a few seconds, or reopen the editor).

**Result:**

### VA-02 · Temporary tables (#38)

1. Execute `CREATE TEMP TABLE recent_orders (order_id integer, total numeric);` in the acceptance editor.
2. On a new line, type `SELECT * FROM rec`. Expected: `recent_orders` is listed.
3. Type `SELECT r. FROM recent_orders r` with the caret after `r.`. Expected: `order_id` and `total` are listed.
4. Open a second SQL editor for the same connection (**SQL Editor → New SQL script**) and type `SELECT * FROM rec`. Expected: `recent_orders` is **not** listed there.
5. Back in the first editor, execute `DROP TABLE recent_orders;`, then type `SELECT * FROM rec` again. Expected: it is no longer listed.
6. Optional: switch the connection to manual commit, create the table again, then roll back. Expected: it is no longer listed after the rollback.

**Result:**

### VA-03 · Date ranges keep the filter (#30)

1. Type `SELECT * FROM analytics.fact_order_events f WHERE f.event_ts >= `. Expected: the value list includes `CURRENT_DATE AND f.event_ts < CURRENT_DATE + 1`.
2. Type `SELECT * FROM analytics.fact_order_events f WHERE f.event_ts >=  + INTERVAL '1 day'` and put the caret right after `>= ` (before ` + INTERVAL`). Open the list. Expected: no `… AND f.event_ts < …` row; single values such as `now()` may appear.

**Result:**

### VA-04 · Columns after schema.table. (#55, formerly MC-01)

1. Type `SELECT * FROM reporting.customer WHERE reporting.customer.`. Expected:
   - The column list opens by itself with `customer_id`, `full_name` and `lifetime_revenue`.
   - No `email` (that column belongs to `sales.customer`).
2. Continue with `full_`, accept with Tab. Expected: only the column segment is completed (`reporting.customer.full_name`), and the text to the right is unchanged. Press ⌘Z once: `full_` is back.
3. Repeat step 2, accepting from the list with Enter. Expected: the same result.
4. Type `SELECT * FROM reporting.customer c WHERE reporting.customer.`. Expected: no column list (the alias hides the table name).

**Result:**

### VA-05 · A schema beyond the first page (#68)

1. Type `SELECT * FROM large_cat`. Expected: `zz_large_catalog_target` is listed, although 120 `bulk_…` schemas come before it.
2. Press Enter. Expected: `zz_large_catalog_target.` is inserted, and `found_me` is listed.

**Result:**

### VA-06 · Upgrade from stable 3.1.1, offline (at the end)

1. Quit DBeaver Acceptance. Run `open -n ~/SQLGhostAcceptance/DBeaver-Upgrade.app`, which has stable 3.1.1. Do not add `-clean`.
2. Optional: turn Wi-Fi off for this check (#76).
3. Install the candidate:
   1. **Help → Install New Software → Add… → Archive…**
   2. Choose `~/SQLGhostAcceptance/candidate/sql-ghost-text-3.2.0-beta.1-p2.zip`.
   3. Install, trust and restart.
4. Expected:
   - **Help → Installation Information → Plug-ins** shows exactly one `dev.sqlghost.dbeaver` (#65).
   - The installed software lists `3.2.0.v202612041820-beta1`.
   - `SELECT * FROM ` opens the table list by itself.

**Result:**

### Not covered here

- MySQL, StarRocks, Windows and Linux.
- The three-way installed latency comparison with native DBeaver and 3.1.1 (#27). It needs the Linux probe environment, which is blocked on this machine.
