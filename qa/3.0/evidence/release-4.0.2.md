# SQL Ghost Text 4.0.2

Stable package 4.0.2.v202612180347. The Standard and Portable profiles passed the asset checks in packaging/release.py. SHA-256 digests follow.

```
5f9e27d57fe9f6ecea9082200f9c49db6a094ecfd928600abd99d474772ba8f4  sql-ghost-text-4.0.2.zip
b06bcbe54b9a93890ec6233cc67d1e7c3b16bde61359372ee2b10cf2cdfdba94  sql-ghost-text-4.0.2-portable.zip
c2e45207bde51adc958e43e327eeb01f85e32616e210c71ee3c4a13480a79a92  dev.sqlghost.dbeaver_4.0.2.v202612180347.jar
```

The release was built with JDK 21 and the pinned DBeaver CE 26.2.4 libraries. Review of the original 9216f49 implementation identified a case-sensitive lookup gap. The release removes both short-prefix shortcuts, leaving the fallback list provisional. A regression test using payment and PAYROLL failed before this correction and passed afterward. LookupCacheTest and MetadataEngineTest passed on the corrected Portable ZIP. The earlier build passed STANDARD, including 494 JUnit and 52 Python tests, the SWT editor and picker. With SQLite in the Linux workbench, the second script reused the first script's table results. A restart restored three names before live revalidation. The next script showed the three matches without another metadata load. Further verification belongs to the release PR and release notes.

The Linux run does not cover Windows, macOS or external database servers. The known WIN-004 expression-column gap and workbench shutdown listener warnings remain. The full Docker network isolation matrix has not been verified for this build.

PR #222 follow-up. The 2000 build isolates saved table names from verified rows during refresh, including partial and failed loads. Cached schema and function names require refresh before promotion. Routine cache traces now use opaque keys. Search ignores literal tokens during relation extraction and deletes only the selected stale item.

PR #223 follow-up. Decode quoted JDBC spellings before matching saved table names. Skip relation capture for ambiguous escape sequences. The 1950 local suite timed out in KnowledgeEngineTest during concurrent packaging. Use the final CI regression result for this release.

Saved-name rows now take the SQL dialect from the active editor. SearchRankTest covers MySQL backtick escaping and preservation of the raw JDBC identifier. No live MySQL server was used.

The 0340 revision adds native DBeaver template insertion, active datasource ranking, short field names, and regressions for quoted comment markers and bracketed columns. The SearchEverywhereTest probe scanned 200,000 names in 54 ms on this machine.

The 0340 Linux SQLite editor probe confirmed that double Shift and :scount insert the native template and offer actual table names. The 0345 follow-up limits double-quoted word extraction to PostgreSQL and Oracle DDL. Unknown dialects and SQLite skip ambiguous double-quoted values. Column names read directly from DBeaver remain searchable.

0347 handles array literals independently of SQL Server bracket identifiers. Search assertion coverage passed in the first targeted run, whose 200k timing check failed at 610 ms during concurrent installation and packaging. Retest on the frozen JAR without competing local builds.
