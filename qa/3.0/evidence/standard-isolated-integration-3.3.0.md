# Isolated STANDARD, integration/3.3.0 (preserved result)

`qa/isolated/standard.sh <ref>`: Linux image (Xvfb, GTK), `--network none`, git present, `QA_REQUIRE_GIT=1`.

| Head | Exit | JUnit | Golden | Recall | Editor tier |
|---|---|---|---|---|---|
| `f9a81e0` | 0 | 492 / 0 failed | 0/254 incorrect | 218/219 | passed (Linux GTK, first time) |
| `bf7ceae` | 0 | 492 / 0 failed | 0/254 incorrect | 218/219 | passed; 3 git-dependent unit tests executed, none skipped |

Not covered here (blocked, reported as such): PostgreSQL identity checks (no `POSTGRES_URL`), StarRocks and MySQL integration. The run is not a verification of the final head; it is repeated on the frozen release candidate.
