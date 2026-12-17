# SQL Ghost Text 4.0.2

Stable package 4.0.2.v202612171950. The Standard and Portable profiles passed the asset checks in packaging/release.py. SHA-256 digests follow.

```
9d86ba5ef676af3cc71012c3870977cb32db2c079b24906ce712fa0b458fa63c  sql-ghost-text-4.0.2.zip
acbbeccf40b690ab09d98b09473a135a2c8fa78c0c78e7a607558435653dfd09  sql-ghost-text-4.0.2-portable.zip
3c20cdea2b44a985a31fe2afcd4b4943366035b49daa972def0bbb8b0f99334e  dev.sqlghost.dbeaver_4.0.2.v202612171950.jar
```

The release was built with JDK 21 and the pinned DBeaver CE 26.2.4 libraries. Review of the original 9216f49 implementation identified a case-sensitive lookup gap. The release removes both short-prefix shortcuts, leaving the fallback list provisional. A regression test using payment and PAYROLL failed before this correction and passed afterward. LookupCacheTest and MetadataEngineTest passed on the corrected Portable ZIP. The earlier build passed STANDARD, including 494 JUnit and 52 Python tests, the SWT editor and picker. With SQLite in the Linux workbench, the second script reused the first script's table results. A restart restored three names before live revalidation. The next script showed the three matches without another metadata load. Further verification belongs to the release PR and release notes.

The Linux run does not cover Windows, macOS or external database servers. The known WIN-004 expression-column gap and workbench shutdown listener warnings remain. The full Docker network isolation matrix has not been verified for this build.

PR #222 follow-up. The 1950 build isolates saved table names from verified rows during refresh, including partial and failed loads. Cached schema and function names require refresh before promotion. Routine cache traces now use opaque keys. Search ignores literal tokens during relation extraction and deletes only the selected stale item.
