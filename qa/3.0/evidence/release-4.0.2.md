# SQL Ghost Text 4.0.2

Stable package 4.0.2.v202612180340. The Standard and Portable profiles passed the asset checks in packaging/release.py. SHA-256 digests follow.

```
3020538010cbbf779d772247e42200ce85d294ae71871eb5aca9d2d83c52654e  sql-ghost-text-4.0.2.zip
7089540a4e874f53c4be73ec83908825ee63664d96ad6ac29e9aa5161c2b9f7b  sql-ghost-text-4.0.2-portable.zip
904db700a6cfbf872bcc606df540e50cc75cf33b3a6510b9c4b542bd028c04a3  dev.sqlghost.dbeaver_4.0.2.v202612180340.jar
```

The release was built with JDK 21 and the pinned DBeaver CE 26.2.4 libraries. Review of the original 9216f49 implementation identified a case-sensitive lookup gap. The release removes both short-prefix shortcuts, leaving the fallback list provisional. A regression test using payment and PAYROLL failed before this correction and passed afterward. LookupCacheTest and MetadataEngineTest passed on the corrected Portable ZIP. The earlier build passed STANDARD, including 494 JUnit and 52 Python tests, the SWT editor and picker. With SQLite in the Linux workbench, the second script reused the first script's table results. A restart restored three names before live revalidation. The next script showed the three matches without another metadata load. Further verification belongs to the release PR and release notes.

The Linux run does not cover Windows, macOS or external database servers. The known WIN-004 expression-column gap and workbench shutdown listener warnings remain. The full Docker network isolation matrix has not been verified for this build.

PR #222 follow-up. The 2000 build isolates saved table names from verified rows during refresh, including partial and failed loads. Cached schema and function names require refresh before promotion. Routine cache traces now use opaque keys. Search ignores literal tokens during relation extraction and deletes only the selected stale item.

PR #223 follow-up. Decode quoted JDBC spellings before matching saved table names. Skip relation capture for ambiguous escape sequences. The 1950 local suite timed out in KnowledgeEngineTest during concurrent packaging. Use the final CI regression result for this release.

Saved-name rows now take the SQL dialect from the active editor. SearchRankTest covers MySQL backtick escaping and preservation of the raw JDBC identifier. No live MySQL server was used.

The 0340 revision adds native DBeaver template insertion, active datasource ranking, short field names, and regressions for quoted comment markers and bracketed columns. The SearchEverywhereTest probe scanned 200,000 names in 54 ms on this machine.
