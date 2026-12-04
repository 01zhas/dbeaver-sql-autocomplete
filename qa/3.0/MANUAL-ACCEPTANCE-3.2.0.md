# Manual GUI acceptance — 3.2.0 (owner)

You run every check here yourself, in one session, on the 3.2.0 candidate named below once it is published. The agent never runs these checks and never marks one passed. Fill in each **Result** with PASS, FAIL or BLOCKED and a short note.

**Status:** items accumulate during development: Implementation complete → Automated tests passed → **Pending owner GUI acceptance**. Earlier session: [3.1.0](MANUAL-ACCEPTANCE-3.1.0.md).

## Candidate

Not prepared yet (the setup script will be updated with the candidate's version and checksum).

## Checks

### MC-01 · Columns after a schema-qualified table · #55

Needs a connection with a second schema; on the SQLite acceptance database run once `ATTACH DATABASE ':memory:' AS reporting; CREATE TABLE reporting.daily_sales(sale_id INTEGER, gross_total REAL);` in the same editor.

1. Type `SELECT * FROM reporting.daily_sales WHERE reporting.daily_sales.` Expected: the column list opens by itself with `sale_id` and `gross_total`.
2. Continue with `gross_t`, accept with Tab (and once more with Enter from the list). Expected: only the column segment is completed (`reporting.daily_sales.gross_total`), text to the right unchanged; one Undo restores `gross_t`.
3. Type `SELECT * FROM reporting.daily_sales s WHERE reporting.daily_sales.` Expected: no column list (the alias hides the table name).

**Result:**
