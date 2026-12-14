# 4.0.0-beta.4

Pre-release: https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v4.0.0-beta.4

```
6d758ebd0b9136eb652155b1097cde9dbfc46cf0c85be3fbbcb85bdc01843ec3  sql-ghost-text-4.0.0-beta.4.zip
02e85a1a7e82b0cecafcd07cc56bb802e4be86f0f0e3f514b726b1f99a8a4faf  sql-ghost-text-4.0.0-beta.4-portable.zip
```

## Test results

Commit `6ff67832ea31710f14b008df2cf3691a698a2411`. Linux aarch64 DBeaver 26.2.4 in disposable containers; no other platform was tested installed.

| Check | Result |
|---|---|
| FAST, packaging unit tests | passed |
| STANDARD | 493 passed, 0 failed; 0 incorrect offers of 255; recall 218/219 |
| Installed acceptance, PostgreSQL | 14 of 14 |
| Installed dialect checks, PostgreSQL and StarRocks | each fails on one known gap (`RECURSIVE` after `with re`, `LATERAL` after `CROSS JOIN lat`) |
| Learning after execution; role isolation | passed |
| Synthetic workload replay, StarRocks | 69 of 72 useful |
| Flicker and recomputation checks, StarRocks | 84 of 84 |
| Upgrade from beta.3 and from 3.3.0, and rollback to each | passed |

Not run: mutation, soak, performance percentiles, Windows and macOS installed UI, SQL Server, Oracle, independent review (#128).
