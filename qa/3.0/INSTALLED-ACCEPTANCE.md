# Installed acceptance scenarios (owner, 3.0 RC)

> **Superseded for the owner session by [MANUAL-ACCEPTANCE.md](MANUAL-ACCEPTANCE.md)**, which runs every row below as one workflow: I-1..I-5 → MA-01..MA-04; K-1..K-12 → MA-05..MA-07b; F-1/F-2 → MA-19; F-3/F-4 → MA-30; F-5 → MA-31; F-6 → MA-32; F-7 → MA-33; F-9 → MA-34; F-10 → MA-09/MA-21. F-8 uses the owner's private script and stays optional. I-6 (Windows/Linux) stays open.

Manual checks in installed DBeaver against the exact RC artifact. The agent does not run them in the owner's DBeaver. Use a synthetic database (for example a fresh SQLite file with the Chinook-like tables `Album`, `Artist`, `Track`, `Customer`, `Invoice`). Record per row: platform, DBeaver version, RC version, PASS/FAIL and a note. Record a FAIL with the exact SQL, caret and keys pressed.

## Installation matrix (gate 15)

| # | Scenario | Expected |
|---|---|---|
| I-1 | Fresh install of the RC P2 ZIP into a clean DBeaver profile | Plugin active; Installation diagnostics shows the RC version and bundle checksum |
| I-2 | Upgrade from frozen 2.0.0-beta.1 with existing history | Learned history, aliases and preferences kept; no duplicate bundles |
| I-3 | Rollback to 2.0.0-beta.1 | 2.0 starts; 3.0 journal rows are ignored, not corrupted |
| I-4 | Uninstall | DBeaver starts without the plugin; local history files are left for the user to delete |
| I-5 | Light and dark theme, HiDPI, two monitors | Ghost Text, dropdown and details readable and positioned at the caret |
| I-6 | macOS, Windows, Linux (one each, when available) | I-1 and the keyboard matrix pass |

## Keyboard ownership (issue #9; gates 6 and 15)

For each row, check that exactly one UI reacts, the SQL text and caret are as expected, Undo restores the previous text in one step, and no sample query runs while navigating.

| # | State | Keys | Expected |
|---|---|---|---|
| K-1 | Ghost Text visible | Tab | Whole suggestion inserted |
| K-2 | Ghost Text visible | Right Arrow | One SQL token inserted (alias, `"quoted id"`, operator, whitespace each tested) |
| K-3 | Ghost Text visible | Esc | Ghost dismissed; text unchanged |
| K-4 | After K-1 or K-2 | Ctrl/Cmd+Z, then redo | Undo removes the insertion; redo restores it |
| K-5 | Automatic column list open, editor focused | Up/Down, Enter, Tab | Selection moves; Enter/Tab inserts the selected item |
| K-6 | Automatic list, keyword or table selected | Shift+Tab | DBeaver's own Shift+Tab (outdent) runs (issue #2) |
| K-7 | Automatic list, column selected, examples enabled | Shift+Tab | Details open and examples load once (issue #2) |
| K-8 | Automatic list, examples disabled in preferences | Shift+Tab | DBeaver's own Shift+Tab runs; hint shows no examples shortcut |
| K-9 | Manual list (Ctrl/Cmd+Space), focus in list | Shift+Tab, F5, F2 | Examples load once per press for a column; F2 toggles details |
| K-10 | Native DBeaver completion popup open | Tab, Enter, Esc | Native popup owns the keys; Ghost Text does not insert |
| K-11 | Type quickly while a suggestion refreshes | any typing | No stale suggestion inserted; no flicker of an old suggestion |
| K-12 | Switch editor tab with Ghost visible | Ctrl/Cmd+PageDown | Ghost disappears; returning shows no stale suggestion |

## Feature checks

| # | Scenario | Expected |
|---|---|---|
| F-1 | `SELECT COUNT(*) FROM Album a JOIN Artist r ON ` then explicit completion (issue #4) | FK predicate `a.ArtistId = r.ArtistId` offered, as with `SELECT *` |
| F-2 | Same as F-1 with `/* report */ a.AlbumId` and `"a".AlbumId` projections | Same predicate; no duplication after a completed predicate |
| F-3 | Preferences → History → Clear learned values…, Cancel (issue #10) | Nothing changes |
| F-4 | Same, Confirm | Success message after the write; earlier value suggestions gone, also after restart; aliases and statement suggestions kept; new values learned again |
| F-5 | Execute `SELECT t.AlbumId, COUNT(*) FROM Track t GROUP BY t.AlbumId` twice, then type `SELECT t.AlbumId, COUNT(*) FROM Track t` (issue #5) | Ghost offers ` GROUP BY t.AlbumId` |
| F-6 | Execute `SELECT * FROM Album al WHERE al.Title = 'x' AND al.ArtistId = 1` twice, then type the same up to `'y'` | Ghost offers ` AND al.ArtistId =` with a leading space |
| F-7 | `SELECT a.Ti` + newline + `FROM Artist a UNION ALL SELECT a.Title FROM Album a` | No `Title` suggestion for the Artist alias |
| F-8 | Owner short script (two blocks, blank line, no semicolon) | Predictions in the second block as good as in an empty editor |
| F-9 | Right-context P0: caret before an existing ` WHERE …` | No duplicated clause |
| F-10 | Five-row sample preview and standalone Parameter Info | Unchanged from the accepted dev20261203c UX |
