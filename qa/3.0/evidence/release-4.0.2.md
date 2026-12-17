# SQL Ghost Text 4.0.2

Stable package 4.0.2.v202612171954. The Standard and Portable profiles passed the asset checks in packaging/release.py. SHA-256 digests follow.

```
417d3fadf67a32927bf08141662576eb1f41773c3963d556084309d7f830931f  sql-ghost-text-4.0.2.zip
2932bd11ae9e54be826d6ce19951f1724a44d6e0f97882e7f7b8eaefbbb816e3  sql-ghost-text-4.0.2-portable.zip
7c05b092df2316c5ce7cf0182f375f912071cafe234a009324b4b90618a029c5  dev.sqlghost.dbeaver_4.0.2.v202612171954.jar
```

The release was built with JDK 21 and the pinned DBeaver CE 26.2.4 libraries. Review of the original 9216f49 implementation identified a case-sensitive lookup gap. The release removes both short-prefix shortcuts, leaving the fallback list provisional. A regression test using payment and PAYROLL failed before this correction and passed afterward. LookupCacheTest and MetadataEngineTest passed on the corrected Portable ZIP. The earlier build passed STANDARD, including 494 JUnit and 52 Python tests, the SWT editor and picker. With SQLite in the Linux workbench, the second script reused the first script's table results. A restart restored three names before live revalidation. The next script showed the three matches without another metadata load. Further verification belongs to the release PR and release notes.

The Linux run does not cover Windows, macOS or external database servers. The known WIN-004 expression-column gap and workbench shutdown listener warnings remain. The full Docker network isolation matrix has not been verified for this build.

PR #222 follow-up. The 1954 build isolates saved table names from verified rows during refresh, including partial and failed loads. Cached schema and function names require refresh before promotion. Routine cache traces now use opaque keys. Search ignores literal tokens during relation extraction and deletes only the selected stale item.

PR #223 follow-up. Decode quoted JDBC spellings before matching saved table names. Skip relation capture for ambiguous escape sequences. The 1950 local suite timed out in KnowledgeEngineTest during concurrent packaging. Use the final CI regression result for this release.
