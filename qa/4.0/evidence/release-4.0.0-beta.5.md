**Experimental pre-release for testing.** Not stable, not independently reviewed, not on the update channels, and not merged into `main`. Back up your DBeaver workspace first. 3.3.0 remains the stable release.

## Download

| File | Use it for |
|---|---|
| [sql-ghost-text-4.0.0-beta.5-portable.zip](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v4.0.0-beta.5/sql-ghost-text-4.0.0-beta.5-portable.zip) | Offline installation (the file the installed tests ran) |
| [sql-ghost-text-4.0.0-beta.5.zip](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v4.0.0-beta.5/sql-ghost-text-4.0.0-beta.5.zip) | Standard: same plug-in, plus a reference to the beta update site for later releases there |
| [SHA256SUMS.txt](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/download/v4.0.0-beta.5/SHA256SUMS.txt) | `shasum -a 256 -c SHA256SUMS.txt` |

Requires DBeaver Community Edition 26.2.4 with its bundled Java 21.

## Install or upgrade (from beta.4 or 3.3.0)

1. **Help → Install New Software… → Add… → Archive…**, select the ZIP without extracting it.
2. For the portable ZIP, clear **Contact all update sites during install to find required software**.
3. Tick **SQL Ghost Text for DBeaver**, finish, trust the **Unsigned** row, restart.

## Roll back

Uninstall (**Help → Installation Information → Installed Software**), restart, then install [beta.4](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v4.0.0-beta.4) or [3.3.0](https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v3.3.0). Learned history stays in the workspace.

## Changed since beta.4

- A statement executed twice is also offered about another table, column or alias of the same shape, once `FROM` is typed (#158). After one execution nothing changes.
- PostgreSQL functions that SQL cannot call are no longer offered, so `string_agg` and `array_agg` are no longer listed behind their support functions (#184).
- Learned joins rank only in the catalog and SQL dialect where they were seen (#169).
- PostgreSQL lists `RECURSIVE` after `WITH re`; StarRocks completes `LATERAL` after `CROSS JOIN lat` (#182).

## Behaviour change

- Join history saved without a catalog is kept but no longer used for ranking joins.
- When the current database role cannot be told, nothing learned is shown or stored until `RESET ROLE` or reconnect (since beta.3).

## Known limitations

- A column typed in a transferred statement is taken to play the same part as in the learned one; this is an inference.
- Window functions are offered only once `OVER` is written (PostgreSQL). `filter` is still listed after a non-aggregate call (#183).
- Remaining StarRocks and PostgreSQL gaps: #181, #182. No Oracle dialect knowledge; no Oracle server was tested.
- Very large scripts without string literals are slow to type in with or without the plug-in (#164).
- SQL Server `REVERT` and role changes inside stored procedures are not seen (#170).
- The dialect prior comes from regression tests and examples, not from real users' queries.
- Table rows are filtered by name, type and description until details are opened. Some metadata statements are still sent twice (#178).
- Join scoping (#169), column type refresh after DDL (#176) and SQL Server brackets (#174) are covered by unit tests only.
- The 4.0 target of five times fewer missed suggestions is not met. No independent review (#128). Only Linux aarch64 was tested in an installed DBeaver.
- One installed check (the first probe after upgrading from 3.3.0) failed once in four runs and then passed six of six (#185).

## Test results

Commit `ec2048795cfef9f757fa1e7dc62c5684d7eb5c57`. Linux aarch64 DBeaver 26.2.4 in disposable containers; no other platform was tested installed.

| Check | Result |
|---|---|
| FAST, packaging unit tests (52) | passed |
| STANDARD | 493 passed, 0 failed; 0 incorrect offers of 255; recall 218/219 |
| Installed acceptance, PostgreSQL | 15 of 15 (includes VA-182) |
| Installed dialect checks VA-152D (StarRocks), VA-158 | passed |
| Role isolation (installed, separate metadata connection) | 10 of 10 |
| Synthetic workload replay, StarRocks | 69 of 72 useful |
| Flicker and recomputation checks, StarRocks | 84 of 84 |
| Upgrade from beta.4, rollback to beta.4 | passed |
| Upgrade from 3.3.0 | passed in 6 of 6 repeated runs; failed in the first run (#185); rollback to 3.3.0 passed |

Not run: mutation, soak, performance percentiles, Windows and macOS installed UI, SQL Server, Oracle, independent review (#128).

🤖 Generated with [Claude Code](https://claude.com/claude-code)
