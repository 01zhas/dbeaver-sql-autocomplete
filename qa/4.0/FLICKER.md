# Flicker and recomputation while typing (#172): installed measurements

Isolated DBeaver 26.2.4 (Xvfb, real X11 keys), synthetic StarRocks fixture behind `qa/slowdb/metaproxy.py`, 2026-12-08.

- **beta.1**: published `sql-ghost-text-4.0.0-beta.1.zip` (SHA-256 `71ecdd3e0f1f5977…`; the `-portable.zip` holds the same two bundle files).
- **fix**: ZIP built locally from `feat/4.0-recommendation-engine` at `3f81d1c` (SHA-256 `c565980644791325…`; it still carries the beta1 version string).

## Session fix on `fix/4.0-172-completion-session` (d479a4e)

Full probe, ZIP SHA-256 `bf1c54b967b84fd3…`: **57 checks, 4 RED** (beta.1: 29 RED of 56). All four are "zero JDBC requests". The tables further down describe the earlier build `3f81d1c` and are kept as history.

| Scenario | Blank | Picker | Gen | JDBC |
|---|---|---|---|---|
| `SEL` + `EC` | 0/10 | 0/0/0 | 0 | 0 |
| long name, 16 | 0/45 | 0/0/0 | 0 | 13 (RED) |
| Backspace, 6 | 0/17 | 0/0/0 | 0 | 1 (RED) |
| type 5, Backspace 5 | 0/28 | 0/0/0 | 0 | 0 |
| rapid, 16 | 0/8 | 0/0/0 | 0 | 0 |
| alias column, 6 | 0/21 | 0/0/0 | 0 | 0 |
| internal fragment, 5 (list only) | n/a | 0/0/0 | 0 | 9 (RED) |
| metadata delayed, warm, 16 | 0/45 | 0/0/0 | 0 | 2 (RED) |
| metadata dropped, warm, 6 | 0/18 | 0/0/0 | 0 | 0 |
| multiline ghost, 3 | 0/12 | none | 0 | 0 |

The remaining JDBC requests are the dropdown's lazy row-label lookups (`SuggestionPicker.preload` -> `ColumnInspector.inspect`) for rows not looked up before: these scenarios run no analysis and no provider generation. Instrumentation of an earlier run showed 29 loads, 27 of them distinct and none cached beforehand (not repeated for `slow-jdbc-warm`, which is inferred from its zero counters). The count varies between runs. Removing them would drop type labels from the list.

Input to useful paint (same caveats as below): P50 20 ms, P95 37 ms, P99 42 ms, max 51 ms.

**The probe detects the regression.** Throwaway build with the old clearing restored (`CompletionSession.View view = null;` in `GhostTextAddIn.onModify`, not committed), groups `flicker multiline`: **29 RED of 50**, e.g. long name 32/68 blank frames, 16 suspends, 16 generations, 31 JDBC; Backspace 12/28 blank, 6 generations; rapid 28/34 blank; multiline 6/13 blank, 3 generations.

No probe check was changed. `qa/isolated/flicker.sh` was made executable.

## Run it against any ZIP

```bash
M=<main checkout>   # read-only inputs
DBEAVER_TGZ=$M/build/qa-tools/dbeaver-ce-26.2.4-linux-aarch64.tar.gz QA_LINUX_JDK=$M/build/qa-linux-jdk21 \
ISOLATED_MAVEN=$M/build/isolated-maven SQLITE_JAR=$HOME/.cache/sqlghost/sqlite-jdbc-3.49.1.0.jar \
qa/isolated/flicker.sh <p2.zip> 172 [flicker multiline keys late latency]
```

About 6 minutes for everything; exit status 1 when a check is RED. It needs the running `sqlghost-iso-starrocks` (only read).

## What is observed

- **Rendered**: every paint of the SQL editor (`StyledText.handlePaint`) and the ghost SQL Ghost draws in it (`GC.drawText`/`drawString` called from `dev.sqlghost`, not from the picker). A *blank frame* is an editor paint without a ghost. A fix that drew the ghost any other way would need these hooks changed.
- **JDBC**: every request that reaches the proxy during the scenario, including `SET CATALOG` and `KILL QUERY`.
- **Counters**: method-entry breakpoints. Re-point with `-Dsqlghost.hook.<name>=Class#method[,Class#method]` in `FLICKER_JAVA_OPTS`; a hook that finds no method prints `MISSING`.

| name | method |
|---|---|
| generation | `RecommendationOrchestrator#collect` (all providers) |
| ranking | `SharedRanker#rank` (full and incremental) |
| analysis | `SqlCompletionContext#analyzeStatement` |
| semantic | `SemanticAliases#inspect` |
| refresh | `GhostTextAddIn#refreshResolved` |
| pickerNew/Open/Close/Suspend/Rebuild/Details | `SuggestionPicker#<init>/open/close/suspend/refresh/showDetails` |
| previewShow/Clear/Swap | writes of the field `GhostTextAddIn.preview` |

Where the build has them, the `CompletionSession` static counters are printed per scenario too (never part of a verdict).

## Results (beta.1 → fix)

Keys 350 ms apart (`rapid`: 40 ms). Blank = blank frames / editor paints. Picker = open/close/suspend. Gen = full provider generations.

| Scenario (keys) | Blank | Picker | Gen | JDBC |
|---|---|---|---|---|
| `SEL` + `EC` | 3/11 → **0/10** | 0/0/0 → 0/0/0 | 2 → **0** | 0 → 0 |
| long name, 16 typed | 30/69 → **0/53** | 0/0/16 → **0/0/0** | 16 → 16 | 31 → 31 |
| Backspace, 6 (new run) | 12/27 → 12/28 | 6/6/0 → 6/6/0 | 6 → 6 | 0 → 0 |
| type 5, Backspace 5 | 20/44 → 10/39 | 5/5/5 → 5/5/0 | 10 → 10 | 0 → 0 |
| rapid, 16 | 29/34 → **0/7** | 0/0/16 → **0/0/0** | 13 → 1 | 0 → 0 |
| alias column, 6 | 13/25 → **0/19** | 0/0/6 → **0/0/0** | 6 → 6 | 0 → 0 |
| internal fragment, 5 (list only) | n/a | 0/0/5 → **0/0/0** | 5 → 5 | 6 → 5 |
| multiline ghost, 3 | 5/12 (775 ms gap) → **0/13** | none | 3 → 3 | 0 → 0 |
| metadata delayed 1.5 s, warm, 16 | 31/69 → **0/53** | 0/0/16 → **0/0/0** | 16 → 16 | 0 → 0 |
| metadata connection dropped, warm, 6 | 14/27 → **0/21** | 0/0/6 → **0/0/0** | 6 → 6 | 0 → 0 |

Totals of all checks: beta.1 29 RED of 56, fix 15 RED of 56.

- **Backspace is not fixed.** In both Backspace scenarios the fix still blanks the ghost and closes and reopens the picker on each Backspace, as beta.1 does. `INCREMENTAL` rises only for the typed characters, so the session is not used on contraction.
- **Full regeneration and JDBC remain** on forward typing: nothing is rendered differently, but `collect` still runs for each key (`REUSED=0` outside the `SEL` case). Whether a given pool was *complete*, the condition under which #172 requires zero regeneration, is not observable here, so those RED rows need a decision by the implementer rather than being proof of a defect.
- JDBC on the long name varies between runs (9 to 31 in the same build): it depends on which prefixes are already cached. The delayed and dropped scenarios repeat warmed prefixes, so they show rendering with a warm cache, not recovery from slow loading.
- Mismatch (`zz`) clears the ghost and closes the list on both, which is expected; it is reported, not checked.
- GREEN on both: Tab inserts exactly the painted ghost and one Undo restores the typed text; Right accepts a leading part; Escape inserts nothing; Enter and Down+Enter insert the selected row; metadata delayed 4 s did not reach a newer statement.
- Recall (target in the ghost or list after a key, forward and Backspace scenarios) is 100% on both. Backtick-quoted names get nothing on both builds (#173).

## Input to useful paint

Key sent to the first editor paint whose ghost completes the target; paint hooks only, 120 keys, includes starting `xdotool`.

| Build | P50 | P95 | P99 | max |
|---|---|---|---|---|
| beta.1 | 25 ms | 56 ms (32 in another run) | 65 ms (56) | 77 ms |
| fix | 22 ms | 41 ms | 54 ms | 66 ms |

**Not performance evidence**: other containers ran on the host (#164 profiling), the debugger is attached, and 120 samples cannot carry a P99. This measures the first correct paint only; the blank frames before it are in the table above.

## Not covered

Quoted identifiers with double quotes (StarRocks uses backticks), ghost consumption by Right across several words followed by typing, connection/role/schema change during a session, ignored-feedback recording (#172 item 11), a really disconnected editor session (only metadata requests were dropped).
