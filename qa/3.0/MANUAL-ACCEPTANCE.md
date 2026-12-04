# Manual GUI acceptance batch (owner)

The owner runs every check here in one session. The agent never runs them, never controls the screen and never marks them passed. Record each result in the **Result** line as PASS, FAIL or BLOCKED, with a short note. For a FAIL, record the exact SQL, the caret position, the keys pressed and what appeared (a screenshot helps).

State of every item below: Implementation complete → Automated tests passed → **Pending owner GUI acceptance**.

## Candidate and setup

- **Required build:** `3.0.0.v202612041500-accept1`, from commit `da78c50`. Check it in Help → Installation Details → Plugins (bundle `dev.sqlghost.dbeaver`). Any other version is BLOCKED.
  - Local file (not published): `build/accept1/sql-ghost-text-3.0.0.v202612041500-accept1-p2.zip`
  - SHA-256: `5f329cd31cf58c96442629bef03a1bb68dff62189f455e96dfd06bfef433323f`
  - Check it with `cd build/accept1 && shasum -c SHA256SUMS`.
- **Automated evidence on this exact ZIP:**
  - STANDARD exit 0: JUnit 481 passed, 0 failed; golden 0/258 incorrect offers; editor tier passed;
  - public-v1 replay identical to Beta 4.
- **Environment (recommended):** a separate copy of DBeaver CE 26.2.x with its own empty workspace, so your everyday workspace, history and connections are untouched:
  1. Finder: duplicate `/Applications/DBeaver.app` as `~/Applications/DBeaver-Acceptance.app`.
  2. Start it once with a fresh workspace:
     ```bash
     open -n ~/Applications/DBeaver-Acceptance.app --args -data ~/dbeaver-acceptance-workspace
     ```
  3. Accept DBeaver's offer to create the **sample database** (SQLite, Chinook: `Album`, `Artist`, `Track`, `Customer`, `Invoice`, `InvoiceLine`, …). All SQL below uses it.
  4. Help → Install New Software → Add → Archive → select the candidate ZIP → install → restart.
- **Multiline flag (only for the MA-20 group):** quit the copy. Add one line, `-Dsqlghost.spike.multiline=true`, after `-vmargs` in `~/Applications/DBeaver-Acceptance.app/Contents/Eclipse/dbeaver.ini`. Start it again. Remove the line again for the flag-off check MA-24.
- **"Execute twice":** put the statement in a SQL editor for the sample connection, run it with Ctrl/Cmd+Enter, run it a second time, then clear the editor (Cmd+A, Delete). Replay needs executed history.
- **Suggestion list shortcut:** Cmd+Option+G on macOS, Ctrl+Alt+G elsewhere. The welcome dialog and Preferences show the active binding.
- Learning stays local; nothing here sends data anywhere.

## Installation (gate 15)

### MA-01 · Fresh install and diagnostics · gate 15 (I-1)
- **Pre:** a fresh copy and workspace, as in the setup.
- **Steps:** install the ZIP; restart; open Preferences → SQL Ghost Text.
- **Expected:**
  - the welcome dialog shows the candidate version;
  - the preferences page opens;
  - Installation Details lists exactly one `dev.sqlghost.dbeaver` bundle, at the candidate version.
- **Fail if:** there is an install error, a second bundle, or a different version.
- **Result:**

### MA-02 · Update from Beta 6 keeps history · gate 15 (I-2)
- **Pre:** a copy with Beta 6 installed, where `SELECT * FROM Album a` was executed twice.
- **Steps:** install the candidate ZIP over Beta 6; restart; type `SELECT * FROM Al`.
- **Expected:**
  - the learned continuation `bum a` appears as Ghost Text;
  - preferences are unchanged;
  - one bundle only.
- **Fail if:** the history or preferences are lost, or two bundles are present.
- **Result:**

### MA-03 · Rollback and uninstall · gate 15 (I-3, I-4)
- **Steps:**
  1. Installation Details → uninstall the candidate; restart.
  2. Optionally reinstall Beta 6 and type `SELECT * FROM Al`.
- **Expected:**
  - DBeaver starts without the plugin;
  - after reinstalling Beta 6, the history from MA-02 still works;
  - no error dialogs.
- **Fail if:** DBeaver fails to start, the workspace is damaged, or the history is corrupted.
- **Result:**

### MA-04 · Themes and display · gate 15 (I-5)
- **Steps:**
  1. Repeat MA-10 in the light theme, then the dark theme (Preferences → User Interface → Appearance).
  2. If available, use a second monitor or a HiDPI display.
- **Expected:** Ghost Text, the list and the details are readable and placed at the caret.
- **Fail if:** text is unreadable, the popup is off-screen, or the popup is detached from the caret.
- **Result:**

## Keyboard ownership (#9, #2, #3, #14; gates 6 and 15)

For every row, exactly one UI reacts, and no sample query runs while navigating.

### MA-05 · Ghost Text keys · #9 (K-1..K-4)
- **Pre:** `SELECT a.Title, r.Name FROM Album a JOIN Artist r ON r.ArtistId = a.ArtistId` executed twice.
- **Steps:**
  1. Type `SELECT a.Title, r.Name FROM Album a JOIN Artist r ON `. Press Tab.
  2. Undo (Cmd+Z), then Redo (Shift+Cmd+Z).
  3. Clear the editor and type it again. Press Right Arrow repeatedly.
  4. Type it again and press Esc.
- **Expected:**
  - Tab inserts the whole remembered predicate;
  - Undo removes it in one step and Redo restores it;
  - Right Arrow inserts one SQL token per press (alias, `.`, column, `=`, each with correct spacing);
  - Esc hides the ghost and leaves the text unchanged.
- **Fail if:** text is partly inserted, the spacing is wrong, Undo takes several steps, or Esc changes the text.
- **Result:**

### MA-06 · Lists and Shift+Tab · #2 (K-5..K-9)
- **Steps:**
  1. Type `SELECT a.` → the automatic column list opens with the editor focused. Use Up/Down, then Enter.
  2. Again with Tab.
  3. Type `SELECT * FROM A` → a table list. With `Album` selected, press Shift+Tab.
  4. Type `SELECT a.` with the column `Title` selected, then press Shift+Tab.
  5. Preferences → SQL Ghost Text: disable examples. Repeat step 4.
  6. Press Cmd+Option+G at `SELECT a.`. In the list, press Shift+Tab, F5 and F2.
- **Expected:**
  - steps 1–2: the selection moves, and Enter or Tab inserts the selected item;
  - step 3: DBeaver's own Shift+Tab (outdent) runs;
  - step 4: details open and the examples load once;
  - step 5: DBeaver's Shift+Tab runs, and the hint shows no examples shortcut;
  - step 6: examples load once per press, and F2 toggles the details.
- **Fail if:** a key is swallowed with no effect, examples load repeatedly, or a hint names a key that does nothing.
- **Result:**

### MA-07 · Native popup precedence, fast typing, tab switch · #9 (K-10..K-12)
- **Steps:**
  1. Press Ctrl+Space (DBeaver's native completion), then Tab, Enter and Esc.
  2. Type `SELECT a.Title FROM Album a WHERE a.` quickly without pausing.
  3. With Ghost Text visible, press Ctrl/Cmd+PageDown to another editor tab, then switch back.
- **Expected:**
  - the native popup owns its keys, and Ghost Text inserts nothing;
  - no stale suggestion is inserted or flashes;
  - after switching back, no stale Ghost Text is shown.
- **Fail if:** two UIs react, or an old suggestion appears.
- **Result:**

### MA-08 · Shortcut with a non-Latin layout · #14
- **Pre:** macOS input source set to Russian.
- **Steps:**
  1. Type `SELECT * FROM Album a JOIN Artist r ON ` with the English layout.
  2. Switch to the Russian layout. Press Cmd+Option+G.
- **Expected:** the suggestion list opens, as it does with the English layout.
- **Fail if:** nothing happens.
- **Result:**

### MA-09 · Parameter Info overloads · #3, #15
- **Steps:**
  1. Type `SELECT substr(` in a SQLite editor.
  2. Switch between signatures with the documented keyboard shortcut shown in the popup.
  3. Click the ‹ › arrows with a physical mouse click.
- **Expected:**
  - the keyboard switches overloads while the caret stays in the editor;
  - a click switches the overload and the popup stays open (#15).
- **Fail if:** the popup closes on click, or the keyboard cannot switch.
- **Result:**

## Suggestion list and lazy metadata (#7 / PR #49, #33, #35)

### MA-10 · Labels without opening details · #7
- **Pre:** restart DBeaver (cold metadata).
- **Steps:**
  1. Type `SELECT t.` + `  FROM Track t` and put the caret after `t.`. Wait 2 s.
  2. Look at the first rows.
  3. Scroll down past row 20.
- **Expected:**
  - the list appears at once;
  - within about 1 s the first visible rows (up to 20) gain `name · type` labels, without pressing F2;
  - rows below 20 may stay plain until selected with details open;
  - the editor stays responsive while labels load.
- **Fail if:** the list is delayed, the UI freezes, labels belong to the wrong rows, or row order jumps.
- **Result:**

### MA-11 · F2 details and delayed Shift+Tab · #7
- **Steps:**
  1. In the MA-10 list, select `Milliseconds` and press F2.
  2. Press F2 again.
  3. Press Cmd+Option+G immediately after a restart and press Shift+Tab before the details appear.
- **Expected:**
  - F2 shows the type, nullability and key evidence for the selected column, then hides it;
  - with Shift+Tab, examples load once after the details arrive, and only for the selected column.
- **Fail if:** details belong to another column, examples load twice, or nothing loads.
- **Result:**

### MA-12 · Rapid selection and switching · #7
- **Steps:**
  1. With details open, hold Down Arrow through 10+ rows, then release.
  2. Close the list with Esc while details load.
  3. Switch editor tab, and switch the active connection, while the list is open.
- **Expected:**
  - after release, the details match the final selected row;
  - no details from an earlier row overwrite them;
  - no error dialog after Esc or a switch;
  - the editor keeps focus and the text is unchanged.
- **Fail if:** details are stale, an exception appears, or the text changes.
- **Result:**

### MA-13 · Automatic list for unqualified columns and tables · #33
- **Steps:**
  1. Type `SELECT * FROM A` then `l`.
  2. Clear the editor. Type ` FROM Album al`, move the caret to just after `SELECT`, type a space, then `Ti`, and press Enter.
- **Expected:**
  - step 1: `Album` and `Artist` are listed, then the list filters to `Album` in the same popup;
  - step 2: `Title` is offered, and the result is `SELECT Title FROM Album al`.
- **Fail if:** no list appears, or columns are invented.
- **Result:**

### MA-14 · Fragment search · #35
- **Steps:** type `SELECT  FROM Customer c` with the caret after `SELECT `. Press Cmd+Option+G and type `cust id` in the filter.
- **Expected:** `CustomerId` is found. Description search cannot be tested on SQLite (no remarks), so only fragments are checked.
- **Fail if:** `CustomerId` is missing.
- **Result:**

## History replay and analytical SQL (#50, #43, #34, #36)

### MA-15 · Forward aliases, commas and brackets · #50
- **Pre:** execute twice: `SELECT t.Name, t.Milliseconds FROM Track t ORDER BY t.Name`
- **Steps:** type `SELECT t.Name` and wait. Then press Tab.
- **Expected:**
  - Ghost Text starts with `, t.Milliseconds` with no space before the comma;
  - Tab produces exactly the executed statement.
- **Fail if:** there is no ghost, a space before the comma, or a doubled `)` or `,`.
- **Result:**

### MA-16 · Output alias at ORDER BY · #50, #34
- **Pre:** execute twice: `SELECT a.ArtistId, COUNT(*) AS tracks FROM Album a GROUP BY a.ArtistId ORDER BY tracks DESC`
- **Steps:**
  1. Type the statement up to and including `ORDER BY `.
  2. Clear it. Type it again with `AS n` instead of `AS tracks`, up to `ORDER BY `.
  3. Type `SELECT SUM(Total) AS revenue FROM Invoice i ORDER BY r`.
- **Expected:**
  - step 1: Ghost Text `tracks DESC`;
  - step 2: no `tracks`;
  - step 3: `revenue` is offered first.
- **Fail if:** `tracks` is offered after the rename, or an output alias appears in WHERE.
- **Result:**

### MA-17 · No template in a WITH main query · #43
- **Steps:** type `WITH ranked AS (SELECT 1 AS rn)`, press Enter, type `SELECT `.
- **Expected:**
  - no `* FROM ` Ghost Text;
  - a plain `SELECT ` in an empty editor still offers `* FROM `.
- **Fail if:** `* FROM ` appears after the CTE.
- **Result:**

### MA-18 · GROUP BY from the projection · #36
- **Steps:**
  1. Type `SELECT c.Country, c.City, COUNT(*) FROM Customer c GROUP BY `.
  2. Then type `c.Country, `.
- **Expected:**
  - step 1 offers `c.Country, c.City`;
  - step 2 offers only `c.City`.
- **Fail if:** the aggregate is offered, or an expression is duplicated.
- **Result:**

## JOIN, keys and filters (#18, #29, #32, #37, #30)

### MA-19 · FK predicate and evidence · #18, #29, #32, #37
- **Steps:**
  1. Empty history. Type `SELECT * FROM Album a JOIN Artist r ON `.
  2. Type `WITH x AS (SELECT 1) SELECT * FROM Album a JOIN Artist r ON `.
  3. Type `SELECT SUM(i.Total) FROM Invoice i JOIN InvoiceLine l ON ` and open the list (Cmd+Option+G).
- **Expected:**
  - step 1: Ghost Text `r.ArtistId = a.ArtistId` (or the same predicate in another order); the list explains the FK and the index evidence;
  - step 2: the same predicate is offered after the CTE;
  - step 3: the predicate's list label notes that one invoice row can match several invoice-line rows, and that the SUM over invoice columns counts each invoice row once per match.
- **Fail if:** the predicate is wrong, there is no offer in a CTE, or the multiplication note is missing.
- **Result:**

### MA-20 · Dates on SQLite abstain · #30
- **Steps:** type `SELECT * FROM Invoice i WHERE i.InvoiceDate = `.
- **Expected:** no temporal expression is offered. SQLite storage cannot be verified, which is by design. PostgreSQL offers remain covered by the automated tests.
- **Fail if:** `CURRENT_DATE` or a typed literal is offered on SQLite.
- **Result:**

### MA-21 · Letter case of loaded examples · #11
- **Steps:** type `SELECT c.` + ` FROM Customer c` with the caret after `c.`. Select `State` in the list and press Shift+Tab.
- **Expected:**
  - the examples load;
  - a summary such as `Examples: 4 uppercase` describes only the loaded values (NULLs are not counted; `Brazil`-style values count as mixed case);
  - the individual rows stay visible.
- **Fail if:** a second query runs for the summary, or the summary contradicts the rows.
- **Result:**

## Multiline Ghost Text (#44 / PR #46) — flag on

### MA-22 · Multiline continuation with indentation · #44
- **Pre:** the flag is on. Execute twice (keep the line breaks and the two-space indentation):
  ```sql
  SELECT a.Title
    FROM Album a
    WHERE a.ArtistId IS NOT NULL
  ```
- **Steps:**
  1. Type `SELECT a.Title`, press Enter, two spaces, `FROM `.
  2. Look at the ghost. Press Tab.
  3. Undo.
- **Expected:**
  - Ghost Text `Album a`, plus a second ghost line `  WHERE a.ArtistId IS NOT NULL` at the same two-space indentation (not four);
  - no overlap with existing text;
  - Tab inserts both lines with that indentation;
  - one Undo removes everything.
- **Fail if:** the indentation is doubled, lines overlap, or Undo takes several steps.
- **Result:**

### MA-23 · Multiline with SQL below, wrap, scroll, Right Arrow, close · #44
- **Steps:**
  1. Repeat MA-22 with another statement on the line below the caret.
  2. Repeat with word wrap on (Alt+Shift+Y / Text Editors → word wrap).
  3. Scroll while the ghost is visible.
  4. Press Right Arrow token by token across the line break.
  5. Close the editor while the ghost is visible, then reopen a SQL editor.
- **Expected:**
  - SQL below moves down for the preview and returns exactly when the ghost hides;
  - with wrap, a single-line fallback (no overlap);
  - scrolling leaves no artifacts;
  - Right Arrow accepts the newline and indentation as one step;
  - after closing, no errors, and no lingering spacing in the new editor.
- **Fail if:** text overlaps, the line spacing stays changed, or an exception appears.
- **Result:**

### MA-24 · Flag off stays single-line · #44
- **Pre:** remove the flag and restart.
- **Steps:** repeat MA-22 step 1.
- **Expected:** only the single-line ghost `Album a`. Line spacing in the editor never changes.
- **Fail if:** a second ghost line appears.
- **Result:**

## Snippets experiment (#28 / PR #47)

### MA-25 · Imported linked-editing templates · #28
- **Pre:** Preferences → Editors → SQL Editor → Templates → Import `qa/experiments/sql-snippets.xml` (from the repository; it is not part of the plugin).
- **Steps:**
  1. Type `SELECT ` then `sgcase`. Press Ctrl+Space and choose `sgcase`.
  2. Type a condition, Tab, a result, Tab, a fallback, Tab.
  3. Repeat, then press Shift+Tab in a field, and Esc.
  4. Undo.
  5. Repeat with `sgrow`.
- **Expected:**
  - `CASE WHEN … THEN … ELSE … END` with linked fields;
  - Tab and Shift+Tab move between fields;
  - Esc leaves linked mode and keeps the text;
  - Undo restores the editor before the template;
  - Ghost Text does not interfere inside the fields.
- **Fail if:** the fields do not link, Tab is taken by Ghost Text, or Undo is broken.
- **Note:** record the keystrokes used compared with typing by hand, for #28's comparison.
- **Result:**

## Not in this batch (with reason)

- **#27 / PR #48 (native vs Ghost latency):** needs instrumented, revision-correlated SWT timing, not a stopwatch. It stays blocked; no manual check would be meaningful.
- **#17:** not reproduced. If learned values go missing during MA-05..MA-21, report it with the steps used.
- **#21 live focus:** the headless editor tier cannot check focus when macOS refuses activation. MA-06/MA-07 cover the picker not taking editor focus.
- **#6, #8, #24, #38:** measurement or upstream items, not GUI acceptance.
