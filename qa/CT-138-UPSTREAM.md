# Draft upstream report — closed SQL editors retained by toolbar renderer

DBeaver CE 26.2.4 (202611012052), Linux ARM64 with Xvfb/Openbox, Temurin 21.0.13. Fresh workspace and p2 profile without SQL Ghost Text or a database connection.

1. Open a local `Test1.sql` in the SQL editor.
2. Replace its contents with `SELECT 1`, save, and close the tab.
3. Reopen the file. Change the number, save and close the tab again. Repeat to 10 and then 100 total closes.
4. Run `jcmd <pid> GC.class_histogram` and `jcmd <pid> GC.heap_dump /path/to/closed.hprof` with no SQL tabs open.
5. In Eclipse MAT select a retained `org.jkiss.dbeaver.ui.editors.sql.SQLEditor` and inspect Path to GC Roots.

Expected: closed SQL editor instances can be collected. Actual: 1, 10 and 100 live editor instances at the corresponding checkpoints. MAT shows `ToolBarManagerRenderer → IdentityHashMap → SQLEditor$2 → SQLEditor`.

The same counts were observed with SQL Ghost Text installed. Its retained add-in shells measured 1,096 bytes each in the sampled MAT results. A JDI audit at 100 closes found no editor, text viewer, widget, popup, preview, pending prediction, metadata timer callback or registered preference listener on the closed add-ins. No SQL Ghost prediction worker survived the final close. CT-138 remains FAIL.

Evidence files `g-{1,10,100}.hist`, MAT query archives and `editor-root.zip` are in the Package G evidence directory under `lifecycle/clean`. Heap dumps are held locally for sanitization before attachment.
