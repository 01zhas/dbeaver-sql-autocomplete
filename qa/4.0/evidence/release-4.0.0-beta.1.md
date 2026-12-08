# 4.0.0-beta.1

Published 2026-12-08: https://github.com/01zhas/dbeaver-sql-autocomplete/releases/tag/v4.0.0-beta.1

```
71ecdd3e0f1f5977e984eff40a51e39a41d9beb6cd401dc1f8e5bdcc49be20f0  sql-ghost-text-4.0.0-beta.1.zip
5fb09415f1273a578cbabe055d3e8257455adb04e874b432fb33dbe5f3aebc42  sql-ghost-text-4.0.0-beta.1-portable.zip
```

## Test results

Commit `72ae38d03ae0cb03af0d2fa238e3fb687653c289`, plug-in `4.0.0.v202612080557-beta1`. Linux aarch64 DBeaver 26.2.4 in disposable containers; no other platform was tested installed.

| Check | Result |
|---|---|
| FAST, packaging unit tests (52) | passed |
| STANDARD | 493 passed, 0 failed; 0 incorrect offers of 255; recall 218/219 |
| Installed acceptance, PostgreSQL (VA-01..05, 120, 139, 140, 143, 142, 142H, 142D) | 12 of 12 |
| Installed learning after execution, StarRocks (VA-158) | passed (3.3.0 passes it too, so it is not evidence of improvement) |
| Installed synthetic workload replay, StarRocks | 69 of 72 useful |
| Install, in-place upgrade from 3.3.0, replace and roll back to 3.3.0 | passed; learned files survived |

Not run: mutation, soak, performance percentiles, Windows, macOS installed UI, independent review (#128). GitHub Actions results are not available (#19).
