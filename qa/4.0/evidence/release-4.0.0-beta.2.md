# 4.0.0-beta.2

Published 2026-12-08: https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v4.0.0-beta.2

```
beb30bb5cf7cdd584d499f807ef20549b38cb2cf434b73c3cd7c2694869d9630  sql-ghost-text-4.0.0-beta.2.zip
f540811eb24d9fa3c07deed9243de5b240c93095a369ad1852a0106e04ef5283  sql-ghost-text-4.0.0-beta.2-portable.zip
```

## Test results

Commit `fa38d0beeac0d24210deaf57fb26caf0f2501c66`. Linux aarch64 DBeaver 26.2.4 in disposable containers; no other platform was tested installed for this build.

| Check | Result |
|---|---|
| FAST, packaging unit tests (52) | passed |
| STANDARD | 493 passed, 0 failed; 0 incorrect offers of 255; recall 218/219 |
| Installed acceptance, PostgreSQL | 12 of 12 |
| Learning after execution; role isolation | passed |
| Synthetic workload replay, StarRocks | 69 of 72 useful |
| Flicker and recomputation checks | 72 of 75; the 3 failures are repeated queries sent by DBeaver's parser (#175). beta.1 failed 29 of 56 on the earlier set |
| Upgrade from beta.1 and from 3.3.0, and rollback to each | passed |

Not run: mutation, soak, performance percentiles, Windows and macOS installed UI, independent review (#128).
