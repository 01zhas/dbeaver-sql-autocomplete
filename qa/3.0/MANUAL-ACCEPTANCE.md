# Manual GUI acceptance session (owner)

> **Current session: [3.0.1](MANUAL-ACCEPTANCE-3.0.1.md).** This file is the archived 3.0.0 session; its setup commands now prepare the 3.0.1 candidate.

> **Owner decision 2026-12-04:** the owner manually tested this candidate and accepted it as the final 3.0.0 release ([DECISIONS.md](DECISIONS.md)). The acceptance was given as a whole; the individual **Result** lines below were not returned, and the agent has not filled them in. Items move from "Pending owner GUI acceptance" to "Acceptance passed (owner, overall)". Their technical gates outside this session are listed at the end and stay open.

You run every check in this file yourself, in one session. The agent never runs these checks, never controls the screen and never marks a check passed.

**How to record a result**
- Fill in each **Result** line with PASS, FAIL or BLOCKED and a short note.
- For a FAIL, record the exact SQL, the caret position, the keys you pressed and what appeared. A screenshot helps.
- Send the results back by editing this file or pasting them into chat.

**Status of every item:** Implementation complete → Automated tests passed → **Pending owner GUI acceptance**.

The session runs in seven phases, in order:
1. Setup, in Terminal.
2. Lists, keyboard and metadata, with no history and the multiline flag off.
3. Semantic checks that work without history.
4. History seed and replay checks.
5. Multiline Ghost Text, with the flag on and the dark theme.
6. Clearing learned values.
7. Upgrade, rollback and uninstall in a second copy.

The work needs two DBeaver restarts and one script run (run twice). The destructive steps all happen at the end, in a separate copy.

## Candidate

| Item | Value |
|---|---|
| Version | `3.0.0.v202612041500-accept1` (bundle `dev.sqlghost.dbeaver`), built from `da78c50` |
| ZIP | `/Users/im01zhas/Projects/dbeaver-sql-autocomplete/build/accept1/sql-ghost-text-3.0.0.v202612041500-accept1-p2.zip` (local only, not published) |
| SHA-256 | `5f329cd31cf58c96442629bef03a1bb68dff62189f455e96dfd06bfef433323f` |
| Automated evidence on this exact ZIP | STANDARD exit 0: JUnit 481 passed, 0 failed; golden 0/258 incorrect offers; editor tier passed. Public-v1 replay identical to Beta 4. Fixture expectations probed headlessly with this JAR. |

Any other installed version makes the session BLOCKED.

## Phase 1 — Setup (Terminal, about 5 minutes, about 1.5 GB of disk)

Run this once:

```bash
cd ~/Projects/dbeaver-sql-autocomplete && qa/acceptance/setup-acceptance.sh
```

**What it does:**
1. Refuses to run if `~/SQLGhostAcceptance` already exists.
2. Checks the candidate ZIP and the SQLite JDBC 3.49.1.0 driver against their SHA-256 values.
3. Downloads the published Beta 6 ZIP and checks its SHA-256.
4. Copies `/Applications/DBeaver.app` twice, reading it only:
   - `DBeaver-Acceptance.app` (candidate, connections "Acceptance Music" and "Acceptance Warehouse");
   - `DBeaver-Upgrade.app` (Beta 6, for phase 7).
5. Gives each copy its own bundle id, its own `-Duser.home` (workspace, connections, history and preferences) and its own P2 profile.
6. In each copy only, removes the SQL Ghost `3.0.0.dev20261203d` inherited from your DBeaver, then installs the copy's version with the P2 director (headless, no window).
7. Creates the synthetic SQLite fixtures, registers the bundled driver, and copies `seed-history.sql` and `upgrade-history.sql` into `~/SQLGhostAcceptance/`.

Your own DBeaver, `~/Library/DBeaverData`, your workspace and your history are not touched. Your DBeaver may keep running.

**Expected final output:**
- `DBeaver-Acceptance.app: SQL Ghost 3.0.0.v202612041500-accept1 ; multiline flag OFF`
- `DBeaver-Upgrade.app: SQL Ghost 3.0.0.v202612040645-beta6 ; multiline flag OFF`

Later commands:
- `qa/acceptance/setup-acceptance.sh multiline on|off` toggles the flag (quit the Acceptance copy first).
- `qa/acceptance/setup-acceptance.sh status` shows the state.
- Clean-up after the session: quit both copies, then delete `~/SQLGhostAcceptance` yourself.

### Fixture (synthetic, `~/SQLGhostAcceptance/fixtures-a/`)

- **Acceptance Music:**
  - `Artist`, `Album`, `Track`, `Genre` and `MediaType`;
  - `Customer`, with `State` = SP, QC, CA, NULL, NY;
  - `Invoice` and `InvoiceLine` (several lines per invoice);
  - declared foreign keys and `IFK_*` indexes;
  - `WideMetrics`, with 42 columns: `MetricId`, `Label`, `Value01`..`Value40`.
- **Acceptance Warehouse:** `Warehouse` and `Stock` (no `Album`).

### Conventions

- **Two-line preparation ("prep"):**
  1. Paste the two lines given (for example `SELECT` and `FROM Album a`).
  2. Press Esc, press ↑, then Cmd+→. The caret is now at the end of the `SELECT` line.
  3. Type what the step says, starting with a space.
- **New editor:** select the connection in the Database Navigator, then SQL Editor → New SQL script (Ctrl+]).
- **Clear editor:** Cmd+A, then Delete.
- **Suggestion list:** ⌘⌥G opens SQL Ghost's list. Ctrl+Space opens DBeaver's native completion.
- **Every keyboard check:** exactly one UI reacts, and no examples query runs unless the step asks for one.

## Phase 2 — Acceptance copy: lists, keys, metadata (no history, flag off)

Start the copy with:

```bash
open -n ~/SQLGhostAcceptance/DBeaver-Acceptance.app  # never add -clean: it removes the installed plug-in (#72)
```

Decline the sample-database offer. Use the light theme.

### MA-01 · Fresh install and diagnostics · gate 15 (I-1)
- **Steps:**
  1. Read the SQL Ghost welcome dialog, then close it.
  2. Open Help → About DBeaver → Installation Details → Plug-ins, and filter for `sqlghost`.
  3. Open Preferences → SQL Ghost Text.
- **Expected:**
  - the dialog shows version `3.0.0.v202612041500-accept1`;
  - exactly one `dev.sqlghost.dbeaver` is listed, at that version;
  - the preferences page opens.
- **Fail if:** there is another version, two bundles, or an error dialog.
- **Result:**

### MA-10 · Labels without opening details · #7
This is the first SQL of the session, so metadata is cold.
- **Steps:**
  1. Open a new editor on Acceptance Music.
  2. Prep `SELECT` / `FROM WideMetrics w`, then type ` w.`. The automatic list opens with 42 columns.
  3. Wait 2 s. Scroll the list with the mouse wheel to the bottom and back.
- **Expected:**
  - the list appears at once;
  - within about 2 s, the first 20 rows in list order show `name · type` (for example `Value05  ·  REAL`) without F2;
  - rows 21–42 show the name only;
  - the editor accepts typing at all times.
- **Fail if:** the list is delayed, the UI freezes, a label belongs to another row, rows jump while labels arrive, or rows past 20 load by themselves.
- **Result:**

### MA-11 · F2 details and delayed Shift+Tab · #7
- **Steps:**
  1. In the same list, use the arrow keys to select a row past 20 (for example the last `Value…` row). Press F2.
  2. Press F2 again.
  3. With the details hidden, select `Label`, then immediately press Shift+Tab.
- **Expected:**
  - step 1: the details show `Column: WideMetrics.<name>`, `Type: REAL`, `NULL: Yes`, and that row's label gains `· REAL`;
  - step 2: the details hide;
  - step 3: the details open and the examples (`metric 1`, `metric 2`, `metric 3`) load exactly once, for `Label` only.
- **Fail if:** details or examples belong to another column, or examples load twice or never.
- **Result:**

### MA-12 · Rapid selection, dismissal, tab and connection switching · #7
- **Steps:**
  1. Press F2 to show details. Hold ↓ through 10 or more rows, then release.
  2. Press Esc to close the list.
  3. Press Backspace (deleting the `.`) and type `.` again to reopen the list. Click another editor tab (open a second editor first if needed), then come back.
  4. With the list open, switch this editor's active connection to **Acceptance Warehouse** using the main toolbar's connection selector.
  5. Clear the editor. Prep `SELECT` / `FROM Stock s`, then type ` s.`.
- **Expected:**
  - after release, the details match the selected row;
  - no details from a row you passed are shown;
  - no error dialog at any step;
  - the text is unchanged;
  - step 5 lists `StockId`, `WarehouseId`, `Sku` and `Quantity`, with nothing from WideMetrics.
- **Fail if:** details are stale, an exception appears, the editor text changes, or names from the other connection appear.
- **Result:** (switch the connection back to Acceptance Music afterwards)

### MA-06 · Lists, Enter/Tab and Shift+Tab ownership · #2 (K-5..K-9)
- **Steps:**
  1. Clear the editor. Prep `SELECT` / `FROM Album a`, then type ` a.`. Use ↓ to select `Title` and press Enter.
  2. Clear the editor. Repeat step 1, but press Tab instead of Enter.
  3. Clear the editor. Press Tab once (to indent the line), then type `SELECT * FROM A`. The table list shows `Album` and `Artist`. Press Shift+Tab.
  4. Clear the editor. Prep `SELECT` / `FROM Album a`, then type ` a.`. Select `Title` and press Shift+Tab.
  5. Preferences → SQL Ghost Text: disable column examples, then Apply. Repeat step 4.
  6. Re-enable examples. At the same position, press ⌘⌥G. In the list, press Shift+Tab, then F5, then F2 twice.
- **Expected:**
  - steps 1–2: the result is `SELECT a.Title` / `FROM Album a`;
  - step 3: DBeaver's outdent runs (the indentation is removed) and nothing is inserted;
  - step 4: the details open and the examples load once;
  - step 5: DBeaver's Shift+Tab runs, and the hint shows no examples shortcut;
  - step 6: Shift+Tab and F5 each load examples once; F2 hides, then shows, the details.
- **Fail if:** a key is swallowed with no effect, examples load repeatedly, or a hint names a key that does nothing.
- **Result:**

### MA-13 · Automatic list for unqualified columns and tables · #33
- **Steps:**
  1. Clear the editor. Type `SELECT * FROM A`, then `l`. Press Esc.
  2. Clear the editor. Prep `SELECT` / `FROM Album al`, then type ` Ti` and press Enter.
- **Expected:**
  - step 1: the list shows `Album` and `Artist`, then filters to `Album` in the same popup;
  - step 2: `Title` is offered, and the result is `SELECT Title` / `FROM Album al`.
- **Fail if:** no list appears, a column name is invented, or the qualifier is changed.
- **Result:**

### MA-14 · Fragment search · #35
- **Steps:** clear the editor. Prep `SELECT` / `FROM Customer c`, then type a space and press ⌘⌥G. Type `cust id` into the list's filter.
- **Expected:** `CustomerId` is listed. Search in column descriptions is not testable on SQLite (it has no remarks).
- **Fail if:** `CustomerId` is missing.
- **Result:**

### MA-21 · Letter case of loaded examples · #11
- **Steps:** clear the editor. Prep `SELECT` / `FROM Customer c`, then type ` c.`. Select `State` and press Shift+Tab.
- **Expected:**
  - the examples show SP, QC, CA, NULL and NY;
  - the summary reads `Examples: 4 uppercase` (NULL is not counted);
  - no second query runs.
- **Fail if:** the summary is missing or contradicts the rows.
- **Result:**

### MA-09 · Parameter Info overloads · #3, #15
- **Steps:**
  1. Clear the editor. Type `SELECT substr(`.
  2. Press ⌥↓, then ⌥↑.
  3. Click › and ‹ in the popup with a physical mouse click.
- **Expected:**
  - the standalone Parameter Info shows a counter such as `1/2`;
  - ⌥↓ and ⌥↑ switch the overload while the caret stays in the editor;
  - a click switches the overload and the popup stays open (#15).
- **Fail if:** the popup closes on click, or the keyboard cannot switch.
- **Result:**

### MA-08 · Shortcut with a non-Latin layout · #14
- **Steps:**
  1. Clear the editor. With the English layout, type `SELECT * FROM Album a JOIN Artist r ON `.
  2. Switch the macOS input source to Russian and press ⌘⌥G. Switch back to English afterwards.
- **Expected:** the SQL Ghost list opens and shows the ArtistId predicate.
- **Fail if:** nothing happens.
- **Result:**

### MA-07a · Native completion precedence · #9 (K-10)
- **Steps:** clear the editor. Type `SELECT * FROM Al` and press Ctrl+Space (native popup). Press Tab, Enter and Esc in turn, reopening the native popup each time.
- **Expected:** the native popup owns all three keys, and Ghost Text inserts nothing.
- **Fail if:** both UIs react, or Ghost Text is inserted.
- **Result:**

## Phase 3 — Semantics without history (same session)

### MA-19 · FK predicate, CTE, evidence and row multiplication · #18, #29, #32, #37
- **Steps:**
  1. Clear the editor. Type `SELECT * FROM Album a JOIN Artist r ON ` and wait.
  2. Clear the editor. Type `WITH x AS (SELECT 1) SELECT * FROM Album a JOIN Artist r ON ` and wait.
  3. Clear the editor. Type `SELECT SUM(i.Total) FROM Invoice i JOIN InvoiceLine l ON ` and press ⌘⌥G.
- **Expected:**
  - step 1: Ghost Text offers the predicate equating `a.ArtistId` and `r.ArtistId`, with no history. DBeaver's SQLite dialect may quote the column names; record the exact text.
  - step 2: the same predicate after the CTE;
  - step 3: the list offers the predicate on `InvoiceId`, and its label includes `one i row can match several l rows; SUM over i columns counts each i row once per match` and `indexed on both sides`.
- **Fail if:** the columns are wrong, there is no offer in the CTE, or the multiplication or index note is missing.
- **Result:**

### MA-17 · No template in a WITH main query · #43
- **Steps:**
  1. Clear the editor. Type `WITH ranked AS (SELECT 1 AS rn)`, press Return, then type `SELECT `.
  2. Clear the editor. Type `SELECT `.
- **Expected:**
  - step 1: no `* FROM ` Ghost Text;
  - step 2 (empty editor): `* FROM ` is offered.
- **Fail if:** `* FROM ` appears after the CTE, or is missing in step 2.
- **Result:**

### MA-18 · GROUP BY from the projection · #36
- **Steps:**
  1. Clear the editor. Type `SELECT c.Country, c.City, COUNT(*) FROM Customer c GROUP BY `.
  2. Then type `c.Country, `.
- **Expected:**
  - step 1 offers `c.Country, c.City`;
  - step 2 offers only `c.City`.
- **Fail if:** `COUNT(*)` is offered, or an expression is offered twice.
- **Result:**

### MA-16a · Output alias at ORDER BY, no history · #34
- **Steps:** clear the editor. Type `SELECT SUM(i.Total) AS revenue FROM Invoice i ORDER BY r`.
- **Expected:** `revenue` is offered first, as Ghost Text `evenue` or at the top of the list after ⌘⌥G.
- **Fail if:** `revenue` is missing, or appears after typing `WHERE r` in place of `ORDER BY r`.
- **Result:**

### MA-20 · Dates on SQLite abstain · #30
- **Steps:** clear the editor. Type `SELECT * FROM Invoice i WHERE i.InvoiceDate = `.
- **Expected:** no temporal expression is offered. SQLite storage cannot be verified from metadata, so this is by design. PostgreSQL and MySQL offers are covered by automated tests.
- **Fail if:** `CURRENT_DATE`, `LOCALTIMESTAMP` or a typed date literal is offered.
- **Result:**

### MA-33 · No column from the wrong UNION arm · gate 15 (F-7)
- **Steps:** clear the editor. Paste `SELECT a.Ti` / `FROM Artist a UNION ALL SELECT a.Title FROM Album a`. Put the caret after `a.Ti` and wait.
- **Expected:** no `tle` / `Title` suggestion. `Artist` has no Title column.
- **Fail if:** `Title` is offered for the Artist alias.
- **Result:**

## Phase 4 — History seed and replay (same session, flag off)

**Seed:**
1. Open a new editor on Acceptance Music.
2. File → Open File… → `~/SQLGhostAcceptance/seed-history.sql`. Attach it to Acceptance Music if asked. Pasting its contents also works.
3. Run the whole script with Alt+X. Run it again with Alt+X.
4. Close the result tabs. Open a new, empty editor on Acceptance Music for the following checks.

If a replay check shows nothing, select that one statement in the seed, run it twice with Cmd+Enter, retry, and note it.

### MA-05 · Ghost Text keys · #9 (K-1..K-4)
- **Steps:**
  1. Type `SELECT a.Title, r.Name FROM Album a JOIN Artist r ON ` and press Tab.
  2. Press Cmd+Z, then Shift+Cmd+Z.
  3. Clear the editor. Type the same text and press → repeatedly.
  4. Clear the editor. Type the same text and press Esc.
- **Expected:**
  - Tab inserts the whole predicate;
  - Undo removes it in one step and Redo restores it;
  - → inserts one SQL token per press (alias, `.`, column, `=`), each with correct spacing;
  - Esc hides the ghost and leaves the text unchanged.
- **Fail if:** text is partly inserted, the spacing is wrong, Undo takes several steps, or Esc changes the text.
- **Result:**

### MA-15 · Forward aliases, commas and brackets · #50
- **Steps:** clear the editor. Type `SELECT t.Name` and wait, then press Tab.
- **Expected:**
  - Ghost Text starts with `, t.Milliseconds`, with no space before the comma;
  - Tab gives exactly `SELECT t.Name, t.Milliseconds FROM Track t ORDER BY t.Name`.
- **Fail if:** there is no ghost, a space before the comma, or a doubled `,` or `)`.
- **Result:**

### MA-16 · Remembered output alias · #50, #34
- **Steps:**
  1. Clear the editor. Type `SELECT a.ArtistId, COUNT(*) AS tracks FROM Album a GROUP BY a.ArtistId ORDER BY `.
  2. Clear the editor. Type the same text with `AS n` in place of `AS tracks`.
- **Expected:**
  - step 1: Ghost Text `tracks DESC`;
  - step 2: `tracks` is not offered.
- **Fail if:** `tracks` is offered after the rename.
- **Result:**

### MA-31 · GROUP BY continuation · gate 15 (F-5)
- **Steps:** clear the editor. Type `SELECT t.AlbumId, COUNT(*) FROM Track t`.
- **Expected:** Ghost Text ` GROUP BY t.AlbumId`.
- **Fail if:** there is no ghost, the spacing is wrong, or the column is wrong.
- **Result:**

### MA-32 · Continuation after a literal · gate 15 (F-6)
- **Steps:** clear the editor. Type `SELECT * FROM Album al WHERE al.Title = 'Polar Night'`.
- **Expected:** Ghost Text starts with ` AND al.ArtistId`, with exactly one leading space.
- **Fail if:** there is a missing or double space, or another column.
- **Result:**

### MA-34 · Right context is not duplicated · gate 15 (F-9)
- **Steps:**
  1. Clear the editor. Paste `SELECT * FROM Album al WHERE al.ArtistId = 1`.
  2. Put the caret right after `al` (before ` WHERE`). Type a space and wait.
- **Expected:** no Ghost Text repeats `WHERE …`.
- **Fail if:** a clause already present to the right is offered again.
- **Result:**

### MA-07b · Fast typing and editor switching · #9 (K-11, K-12)
- **Steps:**
  1. Clear the editor. Type `SELECT a.Title FROM Album a WHERE a.` quickly, without pausing.
  2. Clear the editor. Type `SELECT t.Name` until the ghost shows. Click another editor tab, then come back.
- **Expected:**
  - no stale suggestion is inserted or flashes;
  - after switching back, no stale ghost.
- **Fail if:** an old suggestion appears, or two UIs react.
- **Result:**

### MA-24 · Multiline flag off stays single-line · #44
- **Steps:** clear the editor. Type `SELECT a.Title`, press Return, type two spaces and `FROM `.
- **Expected:**
  - only a single-line ghost `Album a`;
  - the line spacing in the editor never changes.
- **Fail if:** a second ghost line appears, or lines move.
- **Result:**

### MA-25 · Imported linked-editing templates · #28
- **Pre:** Preferences → Editors → SQL Editor → Templates → Import… → `~/Projects/dbeaver-sql-autocomplete/qa/experiments/sql-snippets.xml`. The templates are not part of the plug-in.
- **Steps:**
  1. Clear the editor. Type `SELECT `, then `sgcase`, press Ctrl+Space and choose `sgcase`.
  2. Type a condition, Tab, a result, Tab, a fallback, Tab.
  3. Repeat; inside a field press Shift+Tab, then Esc.
  4. Press Cmd+Z until the template is gone.
  5. Repeat steps 1–2 with `sgrow`.
- **Expected:**
  - `CASE WHEN … THEN … ELSE … END` with linked fields;
  - Tab and Shift+Tab move between fields;
  - Esc leaves linked mode and keeps the text;
  - Undo returns the editor to its state before the template;
  - Ghost Text does not take Tab inside the fields.
- **Fail if:** the fields do not link, Ghost Text takes Tab, or Undo is broken.
- **Note:** count the keystrokes compared with typing the same SQL by hand (for #28).
- **Result:**

## Phase 5 — Multiline Ghost Text (flag on, dark theme)

**Switch to this phase:**
1. Preferences → User Interface → Appearance: choose the Dark theme. If DBeaver asks to restart, answer No.
2. Quit the copy (Cmd+Q). Then run:
   ```bash
   cd ~/Projects/dbeaver-sql-autocomplete && qa/acceptance/setup-acceptance.sh multiline on
   ```
3. Start it again with `open -n ~/SQLGhostAcceptance/DBeaver-Acceptance.app`. The history is kept.

### MA-04 · Themes and display · gate 15 (I-5)
- **Steps:**
  1. In the dark theme, repeat MA-10 step 2 and MA-15 briefly.
  2. If available, move the window to a second or HiDPI display and repeat.
- **Expected:**
  - the ghost, the list and the details are readable;
  - the popup sits at the caret;
  - the light theme was already covered in phases 2–4.
- **Fail if:** text is unreadable, or a popup is detached or off-screen.
- **Result:**

### MA-22 · Multiline continuation with indentation · #44
- **Steps:**
  1. Clear the editor. Type `SELECT a.Title`, press Return, two spaces, `FROM `.
  2. Look at the ghost, then press Tab.
  3. Press Cmd+Z.
- **Expected:**
  - Ghost Text `Album a`, plus a second ghost line `  WHERE a.ArtistId IS NOT NULL` indented by two spaces (not four);
  - no overlap with existing text;
  - Tab inserts both lines with that indentation;
  - one Undo removes the whole insertion.
- **Fail if:** the indentation is doubled, lines overlap, or Undo takes several steps.
- **Result:**

### MA-23 · SQL below, wrap, scrolling, Right Arrow, closing · #44
- **Steps:**
  1. Paste `SELECT 1;` on a line below, then repeat MA-22 step 1 above it.
  2. Toggle word wrap (Alt+Shift+Y) and repeat. Toggle it back.
  3. Scroll while the ghost is visible.
  4. Press → token by token across the line break.
  5. Close the editor while the ghost is visible, then open a new editor.
- **Expected:**
  - the SQL below moves down for the preview and returns exactly when the ghost hides;
  - with wrap, the ghost falls back to one line, without overlap;
  - scrolling leaves no leftover drawing;
  - → accepts the line break and indentation as one step;
  - after closing, no error, and no lingering line spacing.
- **Fail if:** text overlaps, line spacing stays changed, or an exception appears.
- **Result:**

### MA-26 · Folding · #44
- **Pre:** Preferences → Editors → SQL Editor → Code Editor: folding enabled.
- **Steps:**
  1. Clear the editor. Paste this below line 1:
     ```sql
     SELECT a.Title
       FROM Album a
       WHERE a.ArtistId IS NOT NULL;
     ```
     Fold it with the ruler's fold control.
  2. On line 1, repeat MA-22 step 1 so the preview shows directly above the folded block.
  3. Press Esc. Unfold the block.
- **Expected:**
  - the folded block moves down as a unit and is not drawn over;
  - after Esc the block is back in place and still folded;
  - unfolding shows its text unchanged.
- **Fail if:** there is overlap, the fold is lost or damaged, or the text changes.
- **Result:**

### MA-27 · Zoom · #44
- **Steps:** with the MA-22 preview visible, press Cmd+= twice, then Cmd+- twice (text zoom).
- **Expected:**
  - the preview either re-renders at the new size or hides;
  - nothing overlaps;
  - after Esc the line spacing matches the zoom level with no extra gap.
- **Fail if:** there is overlap, or a leftover gap or squeezed line remains.
- **Result:**

### MA-28 · Window resize · #44
- **Steps:**
  1. With the preview visible, drag the window edge to make the editor much narrower, then wider.
  2. Repeat with the editor split or a side panel opened, if convenient.
- **Expected:**
  - the preview stays aligned with the caret, falls back to one line, or hides, without overlap;
  - after Esc the spacing is restored.
- **Fail if:** there is overlap, or the spacing is not restored.
- **Result:**

### MA-29 · Cancellation paths restore the editor · #44
For each action (a)–(f), first bring back the MA-22 preview (clear, type, Return, two spaces, `FROM `), with `SELECT 1;` on the line below. Then:
- (a) type one more character;
- (b) press Esc;
- (c) click elsewhere in the text;
- (d) press Cmd+Z;
- (e) switch to another editor tab and back;
- (f) press Cmd+Enter to execute.

- **Expected:** in every case:
  - the preview disappears;
  - the line below returns to its exact original position, with no leftover blank space;
  - the text contains only what you typed.
- **Fail if:** any case leaves extra spacing, leftover drawing or changed text.
- **Result (a–f):**

## Phase 6 — Clear learned values (end of the Acceptance copy)

### MA-30 · Clear learned values · #10 (F-3, F-4)
- **Steps:**
  1. Clear the editor. Type `SELECT * FROM Album al WHERE al.Title = ` and check that `'First Light'` is offered.
  2. Preferences → SQL Ghost Text → History → Clear learned values… → Cancel. Repeat step 1.
  3. Repeat the Clear action and confirm it. Repeat step 1.
  4. Clear the editor. Type `SELECT t.Name`.
  5. Quit the copy, start it again, and repeat steps 3 and 4.
- **Expected:**
  - step 1: `'First Light'` is offered;
  - after Cancel nothing changes, and the value is still offered;
  - after Confirm a success message appears, and the value is no longer offered;
  - step 4: statements and aliases are kept (`, t.Milliseconds` is still offered);
  - step 5: the same results after the restart.
- **Fail if:** Cancel changes anything, values come back, or statement history is lost.
- **Result:**

Quit the Acceptance copy. Optionally run `qa/acceptance/setup-acceptance.sh multiline off`.

## Phase 7 — Upgrade, rollback, uninstall (separate copy; destructive steps last)

Start the upgrade copy with:

```bash
open -n ~/SQLGhostAcceptance/DBeaver-Upgrade.app  # never add -clean: it removes the installed plug-in (#72)
```

It holds Beta 6 and the connection "Acceptance Music".

### MA-02 · Update from Beta 6 keeps history and preferences · gate 15 (I-2)
- **Steps:**
  1. Help → About DBeaver → Installation Details: check that `3.0.0.v202612040645-beta6` is installed.
  2. Open `~/SQLGhostAcceptance/upgrade-history.sql` on Acceptance Music and run it twice with Alt+X.
  3. In a new editor type `SELECT g.Name FROM Ge`; `nre g ORDER BY g.Name` is offered.
  4. Preferences → SQL Ghost Text: set example rows to 7, then Apply.
  5. Help → Install New Software → Add… → Archive… → `~/SQLGhostAcceptance/candidate/sql-ghost-text-3.0.0.v202612041500-accept1-p2.zip`. Install it and restart.
  6. Repeat steps 1, 3 and 4 (read the setting without changing it).
- **Expected:**
  - after the restart, exactly one bundle, at `3.0.0.v202612041500-accept1`;
  - the ghost from step 3 is still offered;
  - example rows still reads 7.
- **Fail if:** history or preferences are lost, there are two bundles, or there is an install error.
- **Result:**

### MA-03 · Rollback and uninstall · gate 15 (I-3, I-4)
- **Steps:**
  1. Installation Details → Installation History: select the configuration from before the update → Revert. Restart.
  2. Check that the version is `…-beta6` and that step 3 of MA-02 still works.
  3. Installation Details → Installed Software: select SQL Ghost Text → Uninstall. Restart.
- **Expected:**
  - step 2: Beta 6 runs, and history is intact (not corrupted by the 3.0 candidate);
  - after uninstalling, DBeaver starts without SQL Ghost and shows no errors;
  - `~/SQLGhostAcceptance/home-b/Library/DBeaverData/workspace6/.metadata/.plugins/dev.sqlghost.dbeaver/` still exists (local history is left for the user).
- **Fail if:** the copy fails to start, an error appears, or history is lost or corrupted.
- **Result:**

Quit the upgrade copy. When all results are recorded, delete `~/SQLGhostAcceptance` yourself if you want.

## Not covered by this manual session

These items remain open. They are not part of the owner's GUI session, and they are tracked in GitHub issues and in [ACCEPTANCE-MATRIX.md](ACCEPTANCE-MATRIX.md).

### Automated tests and infrastructure
- **#21:** a pinned Linux GTK/Xvfb image for the editor tier, plus MUT-13/16, which need installed-editor oracles. The editor tier passes on macOS headless.
- **Gate 14:** real JDBC on PostgreSQL, MySQL and StarRocks. Blocked because the Docker engine hangs.
- **Gate 13:** memory and soak tests (2–8 h, 100k objects). Not run; CT-138 is an upstream leak (#24).
- **#19:** GitHub Actions is blocked by account billing (deferred).

### Performance
- **#27 and gate 12:** installed latency against DBeaver's native completion (P50/P95, popup ≤ 100 ms) needs instrumented, revision-correlated SWT timing. A manual stopwatch cannot give it. Blocked.
- **#7:** installed cold/warm F2 traces at 1, 10 and 100 candidates. MA-10..MA-12 cover function only.

### Quality gates
- **Gate 10 (frozen 2.0 vs 3.0):** criteria 1–5 pass. Length gain G = 0.135 with the multiline flag and 0.083 without it, against a target of ≥ 0.25: **FAIL**. The thresholds are fixed (#23).
- **Gate 9:** recall 220/221.
- **#22:** WIN-004 needs independent semantic review; expectation changes need approval by someone other than the implementation agent.
- **#43 R2:** a wrong sibling column after an executed query, precision 0.950; no principled fix found yet.
- **#50 remainder:** functions unknown to the dialect, and literals.

### Requirements before an experiment can be promoted
- **#44 / PR #46 multiline (stays opt-in):**
  - phases 4–5 above must pass;
  - an installed render/update P95 must be measured;
  - a regression bound against single-line Ghost Text must be set;
  - analytical precision must be kept, with displayed output measured separately from the engine;
  - a decision is needed on JFace line-header mining for wrapped or styled text.
- **#28 / PR #47 snippets (stays an import-only experiment):** linked fields must offer verified in-scope columns, dialect and site guards are needed, and installed keystroke measurements must be taken.

### External people
- Gate 8: an independent holdout auditor.
- Gate 16: five external users.
- Gate 18: an independent audit.
- #20: code signing, which will stay unsigned by the owner's decision.

### Release
- Gate 17 (release candidate) and gate 19 (publication) wait for the gates above.
- A stable release needs the owner's approval.

### Not a GUI item
- #17: not reproduced. Report it if learned values go missing during the session.
- #6, #8, #38: measurement, API feasibility and DBeaver plus PostgreSQL items.
- F-8 (your own short script): run it only if you want; it uses private SQL, so it is not part of this file.
