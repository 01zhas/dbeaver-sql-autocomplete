# SQL Ghost Text 4.0.2

Stable package 4.0.2.v202612170945. The Standard and Portable profiles passed the asset checks in packaging/release.py. SHA-256 digests follow.

```
7c7dec4c195a20fb19c603cfd8d66f886280c4837836744391a2f248f65a4c49  sql-ghost-text-4.0.2.zip
356a7a27562f3ff6f983b5c2c2ccdfa83143a6608947280a3f7aca65d3029fa6  sql-ghost-text-4.0.2-portable.zip
efc114c9cdf437f39e2760cd12867c7ff70ce78aaec9cf4c44a4e6604118aaee  dev.sqlghost.dbeaver_4.0.2.v202612170945.jar
```

The release was built with JDK 21 and the pinned DBeaver CE 26.2.4 libraries. Review of the original 9216f49 implementation identified a case-sensitive lookup gap. The release removes both short-prefix shortcuts, leaving the fallback list provisional. A regression test using payment and PAYROLL failed before this correction and passed afterward. LookupCacheTest and MetadataEngineTest passed on the corrected Portable ZIP. The earlier build passed STANDARD, including 494 JUnit and 52 Python tests, the SWT editor and picker. With SQLite in the Linux workbench, the second script reused the first script's table results. A restart restored three names before live revalidation. The next script showed the three matches without another metadata load. Further verification belongs to the release PR and release notes.

The Linux run does not cover Windows, macOS or external database servers. The known WIN-004 expression-column gap and workbench shutdown listener warnings remain. The full Docker network isolation matrix has not been verified for this build.
