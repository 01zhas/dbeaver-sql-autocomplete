# 4.0.0-beta.6 release evidence

Published 2026-12-10: https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v4.0.0-beta.6 (commit 839c6db426e50fd605e03889ba7908ef3233196d). Portable ZIP sha256 b7d1ee0b0f15699baa2409b55611f583f37e31214fdf84b3d6f112fca10c71d6. Downloaded assets verified against SHA256SUMS.txt. 3.3.0 remains the stable release.

## Known limitations

- A key pressed while a list that takes focus is still appearing can be lost (#190).
- Reopening the list with Backspace can sometimes stall the editor for about 0.3 s (#191).
- A multiline suggestion is sometimes shown as its first line only (#192).
- At 30,000 lines and more no multiline suggestion appears; very large scripts without string literals are slow in DBeaver itself (#164).
- One check right after upgrading from 3.3.0 failed once and has not been reproduced (#185).
- Oracle knowledge was not tested against an Oracle server; SQL Server behaviour is covered by unit tests only.
- Remaining StarRocks and PostgreSQL gaps: #181, #182. `filter` is still listed after a non-aggregate call (#183).
- The 4.0 target of five times fewer missed suggestions is not met. No independent review (#128). Only Linux aarch64 was tested in an installed DBeaver.

## Test results

Commit `839c6db426e50fd605e03889ba7908ef3233196d`. Linux aarch64 DBeaver 26.2.4 in disposable containers; no other platform was tested installed.

| Check | Result |
|---|---|
| FAST, packaging unit tests | passed |
| STANDARD | 493 passed, 0 failed; 0 incorrect offers of 255 |
| Installed acceptance, PostgreSQL | 2 of 3 fresh instances passed all checks; in the third DBeaver opened its Driver settings window and the editor was never connected, so all its checks failed |
| Upgrade and rollback, beta.5 and 3.3.0 | passed |
| Synthetic workload replay, StarRocks | 69 of 72 useful in 3 of 3 runs (same as beta.5) |
| Flicker and recomputation checks, StarRocks (84) | 6 runs: 3 clean, 3 with 1 to 3 failed checks (two at host load above 8); the previous build, run alternately, failed 1 check in 1 of 3 runs (#188) |

On the build before the last fix (one change to when the automatic list counts as finished): 12 of 12 fresh installed instances, the Delete Line matrix (65 combinations) and host indent check, role isolation, StarRocks dialect and learning checks passed.

Not run: mutation, soak, performance percentiles, Windows and macOS installed UI, SQL Server, Oracle, independent review (#128).

