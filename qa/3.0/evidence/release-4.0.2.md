# SQL Ghost Text 4.0.2

Stable package 4.0.2.v202612180352. The Standard and Portable profiles passed the asset checks in packaging/release.py. SHA-256 digests follow.

```
aa54f9feda7fc1937c08e26983dfc51ffacf5cfa3d10ece0edeba9e41a90d5e3  sql-ghost-text-4.0.2.zip
55cd79dd221620ff197f3a9c200f73eb62945ebef3b3174166d15eb6cb6e80aa  sql-ghost-text-4.0.2-portable.zip
87cc0ec94e4e8467b639a410041fd459fb311d661aa43ca8f62074e451f85555  dev.sqlghost.dbeaver_4.0.2.v202612180352.jar
```

The release was built with JDK 21 and the pinned DBeaver CE 26.2.4 libraries. Review of the original 9216f49 implementation identified a case-sensitive lookup gap. The release removes both short-prefix shortcuts, leaving the fallback list provisional. A regression test using payment and PAYROLL failed before this correction and passed afterward. LookupCacheTest and MetadataEngineTest passed on the corrected Portable ZIP. The earlier build passed STANDARD, including 494 JUnit and 52 Python tests, the SWT editor and picker. With SQLite in the Linux workbench, the second script reused the first script's table results. A restart restored three names before live revalidation. The next script showed the three matches without another metadata load. Further verification belongs to the release PR and release notes.

The Linux run does not cover Windows, macOS or external database servers. The known WIN-004 expression-column gap and workbench shutdown listener warnings remain. The full Docker network isolation matrix has not been verified for this build.

PR #222 follow-up. The 2000 build isolates saved table names from verified rows during refresh, including partial and failed loads. Cached schema and function names require refresh before promotion. Routine cache traces now use opaque keys. Search ignores literal tokens during relation extraction and deletes only the selected stale item.

PR #223 follow-up. Decode quoted JDBC spellings before matching saved table names. Skip relation capture for ambiguous escape sequences. The 1950 local suite timed out in KnowledgeEngineTest during concurrent packaging. Use the final CI regression result for this release.

Saved-name rows now take the SQL dialect from the active editor. SearchRankTest covers MySQL backtick escaping and preservation of the raw JDBC identifier. No live MySQL server was used.

The 0340 revision adds native DBeaver template insertion, active datasource ranking, short field names, and regressions for quoted comment markers and bracketed columns. The SearchEverywhereTest probe scanned 200,000 names in 54 ms on this machine.

The 0340 Linux SQLite editor probe confirmed that double Shift and :scount insert the native template and offer actual table names. The 0345 follow-up limits double-quoted word extraction to PostgreSQL and Oracle DDL. Unknown dialects and SQLite skip ambiguous double-quoted values. Column names read directly from DBeaver remain searchable.

0347 handles array literals independently of SQL Server bracket identifiers. Search assertion coverage passed in the first targeted run, whose 200k timing check failed at 610 ms during concurrent installation and packaging. Retest on the frozen JAR without competing local builds.

The isolated 0347 rerun passed at 36 ms. Native template insertion with linked table choices worked on SQLite. 0352 fixes nested ARRAY delimiters in INSERT parsing and passes metadata column names directly to the identifier extractor. Further manual acceptance deferred by owner.
