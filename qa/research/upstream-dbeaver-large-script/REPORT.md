# Upstream report draft: typing is slow in a large SQL script without string literals or comments

Status: prepared for the owner to review and paste into the dbeaver/dbeaver issue form. Nothing has been filed. Our issue: #164 (the cause is in DBeaver's editor, not in this plug-in). Measured 2026-12-09 on stock DBeaver CE 26.2.4 with no plug-in. The latest release is 26.3.0 (2026-11-30): re-run once on it before filing.

## Title

SQL editor: each keystroke costs ~0.6 s in a 30,000-line script that has no string literal or comment (FastPartitioner rescans the whole document)

## Description

In a large SQL script made only of ordinary statements (no quote, no comment, no quoted identifier), every keystroke re-runs the SQL partition scanner over the whole document on the UI thread. With a PostgreSQL connection active and 30,000 one-line statements, 30 typed characters keep the UI thread busy for about 20 s (about 0.65 s per key); text appears late and the window is unresponsive meanwhile. A single string literal, comment or quoted name just before the caret removes the problem for edits after it, so it is not about file size alone.

## Steps to reproduce

1. `python3 generate.py 30000 > large.sql` (attached; 30,000 lines `SELECT id FROM orders WHERE id = N;` plus an empty last line; no `'`, `"`, `--`, `/*`, `$`).
2. In DBeaver 26.2.4 open large.sql in the SQL editor with an active PostgreSQL connection (any server; table `orders` need not exist; nothing is executed).
3. Press Ctrl+End, then type `SELECT id FROM orders WHERE id` at normal speed.

Control (fast): `python3 generate.py 30000 --literal > large.sql` (last statement `SELECT 'x';`), same steps.

## Expected

Typing stays responsive, as in a 1,000-line script.

## Actual

UI-thread CPU seconds for the 30 typed characters (typing itself took 3.2 s; the UI thread needed 3 to 22 s more):

| PostgreSQL connection | run 1 | run 2 | run 3 |
|---|---|---|---|
| 10,000 lines, no literal | 6.6 | 6.8 | 7.5 |
| 10,000 lines, literal on last statement | 0.6 | 1.0 | 0.7 |
| 30,000 lines, no literal | 21.1 | 17.9 | 20.0 |
| 30,000 lines, literal on last statement | 0.7 | 0.8 | 0.8 |
| 30,000 lines, literal only on the first line (caret at end) | 19.6 | 20.8 | 21.5 |
| 30,000 lines, no literal, bundled JRE 25.0.5 | 17.2 | 18.3 | 18.5 |

For 30,000 lines without a literal the UI thread needed 25.3, 22.0 and 21.5 s from the first key until idle. Cost grows with line count (about 3x for 3x lines).

## Where the time goes

Every sampled UI-thread stack (jcmd Thread.print while typing, 30,000 lines, PostgreSQL) is in FastPartitioner.documentChanged2 scanning with SQLPartitionScanner:

```
TreeLineTracker.lineByOffset(TreeLineTracker.java:280)
TreeLineTracker.getLineNumberOfOffset(:1183)
AbstractDocument.getLineOfOffset(:892)
SynchronizableDocument.getLineOfOffset(:429)
RuleBasedScanner.getColumn(RuleBasedScanner.java:150)
org.jkiss.dbeaver.ext.postgresql.sql.PostgreEscapeStringRule.evaluate(PostgreEscapeStringRule.java:41)
PostgreEscapeStringRule.evaluate(:87)
org.jkiss.dbeaver.model.sql.SQLPartitionScanner$PredicateRuleAdapter.evaluate(SQLPartitionScanner.java:155)
RuleBasedScanner.nextToken(:174)
RuleBasedPartitionScanner.nextToken(:92)
FastPartitioner.documentChanged2(FastPartitioner.java:357)
AbstractDocument.updateDocumentStructures(:686) -> fireDocumentChanged(:787) -> replace(:1132)
... DefaultDocumentAdapter.replaceTextRange(:225) -> StyledText.modifyContent(:7188) -> sendKeyEvent(:8088)
```

Other dumps have PatternRule.doEvaluate(PatternRule.java:250) <- PatternRule.evaluate(:265, :366) <- PredicateRuleAdapter.evaluate(:155) on top. JFR (947 UI-thread samples, one 30,000-line run), top frame: TreeLineTracker.lineByOffset 152, BufferedRuleBasedScanner.read 132, PredicateRuleAdapter.evaluate 88, TreeLineTracker.offsetByLine 84, FastPartitioner.documentChanged2 78, PatternRule.doEvaluate 76, TreeLineTracker.getLineOffset 64, BufferedRuleBasedScanner.unread 61.

Reading of the cause (inferred from timings and stacks, not from studying the partitioner source): FastPartitioner repartitions from the start of the partition before the edit until the new partitions line up with the old. With no quote or comment the whole document is one default partition, so each keystroke rescans from top to end, and SQLPartitionScanner evaluates all its predicate rules per token. PostgreEscapeStringRule also calls scanner.getColumn() (a document line lookup) whenever a token starts with e or E (SELECT, WHERE, ...). This would explain why a literal right before the caret removes the cost and one far above does not.

## Environment

- DBeaver CE 26.2.4 linux aarch64 tar.gz in a disposable Docker container (Debian 13, GTK 3.24.49, Xvfb 1600x1000, openbox), Docker Desktop on an Apple silicon Mac, 11 CPUs; host busy (load 8 to 14), so absolute times are inflated, ratios are not.
- Java: Temurin 21.0.13.1 via -vm, and the bundled JRE 25.0.5 for the last row. -Xmx1024m (default ini).
- PostgreSQL 16 in a second container; default preferences; no plug-ins beyond the product.
- Keys: xdotool type --delay 200, 30 characters. UI CPU = cpu= of the "main" thread in jcmd Thread.print, polled every second until the delta stays below 0.1 s for 4 polls.
- Windows and macOS not tested.

## Related issues (searched read-only; none is this problem)

- #42995 (open): freeze on very long lines, SQLBatchDelimiterRule.hasOnlyWhitespaceBefore O(column) per token; same area (a rule calling scanner.getColumn per token on the UI thread), different cause and input.
- #29996 (closed): freezes with large scripts since 24.0.3, fixed by turning the Smart blank-line delimiter off; different cause.
- #42914 (open): slow execution of a 30,000-line script (execution, not typing).
- #9073, #7777, #147 (closed): general slow typing reports without analysis. #15820 (closed): slow Hippie completion in a script over 350 KB.

## Attachments

generate.py

## Notes for the owner (not for the issue)

No connection (editor shows `<none>`, generic dialect), UI CPU seconds for 30 keys, 3 runs:

| Script | run 1 | run 2 | run 3 |
|---|---|---|---|
| 1,000 lines, no literal | 0.55 | 0.76 | 0.63 |
| 1,000 lines, literal last | 0.51 | 0.67 | 0.79 |
| 10,000, no literal | 1.58 | 2.26 | 2.06 |
| 10,000, literal last | 0.49 | 0.84 | 0.77 |
| 30,000, no literal | 5.08 | 3.76 | 3.53 |
| 30,000, literal last | 1.53 | 1.13 | 0.79 |
| 30,000, no literal, caret on first line | 3.40 | 3.59 | 2.61 |

So it exists without a connection but is about 4 to 5 times smaller; the PostgreSQL rule set makes it much worse, so the report asks for a PostgreSQL connection. Earlier StarRocks measurements (153 keys, 540 / 3,961 / 10,440 UI-thread samples at 1k / 10k / 30k lines, no literals; `qa/4.0/MEASUREMENTS.md`) agree in kind. The plug-in's own UI-thread share is flat (23 to 36 samples from 1k to 30k lines), so the delay comes from the stack above.

Caveats: single container on a shared host (load 7 to 15 during runs); UI-thread CPU is the stable figure (about 15 percent spread over 3 runs). `jfr print` shows only the top 5 frames, so JFR counts are top-frame counts and full stacks come from three thread dumps (2, 4 and 6 s into one typing run). PostgreEscapeStringRule.java:41 could not be matched to the current master source; the cause reading is a hypothesis, and no DBeaver source was patched. Raw artifacts are only in the session scratchpad, not in the repository.

Method: container started with `qa/isolated/isolated.sh up 164up none`; the script was swapped through a prefill file plus `isolated.sh restart`; the PostgreSQL connection was bound with the repository's IsolatedAcceptanceProbe; the shared PostgreSQL container was only read. The owner's DBeaver, desktop and data were not touched.
