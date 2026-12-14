# 4.0.0-beta.3

Pre-release: https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v4.0.0-beta.3

```
5fa8912dc05e5bde91aed166b6aac0f71dcf494a35e37f04d1faaebc9f97451f  sql-ghost-text-4.0.0-beta.3.zip
606628d76a5b95414d5f81fee60a75744993d65c0b9fb384caad313d83356aeb  sql-ghost-text-4.0.0-beta.3-portable.zip
```

## Test results

Commit `4ee3fbfa5442654b4147eaa0f836530db5385712`. Linux aarch64 DBeaver 26.2.4 in disposable containers; no other platform was tested installed.

| Check | Result |
|---|---|
| FAST, packaging unit tests (52) | passed |
| STANDARD | 493 passed, 0 failed; 0 incorrect offers of 255; recall 218/219 |
| Installed acceptance, PostgreSQL (includes current names after rename, create and drop) | 14 of 14 |
| Learning after execution; role isolation | passed |
| Synthetic workload replay, StarRocks | 69 of 72 useful |
| Flicker and recomputation checks, StarRocks | 84 of 84 |
| Upgrade from beta.2 and from 3.3.0, and rollback to each | passed |

Not run: mutation, soak, performance percentiles, Windows and macOS installed UI, SQL Server, independent review (#128).
