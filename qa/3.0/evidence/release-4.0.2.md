# SQL Ghost Text 4.0.2

Stable package 4.0.2.v202612170940. The Standard and Portable profiles passed the asset checks in packaging/release.py. SHA-256 digests follow.

```
c90e9b0c3b7002315d4ded73a5829f48ebaa53e3ac719dd90d41200a90e56b30  sql-ghost-text-4.0.2.zip
41284f3159bd97ecd44f0b8747414a3dbeb5af98540e9e25b105d460edfc605c  sql-ghost-text-4.0.2-portable.zip
4b65ba28faecf2c086bcdb674946b9e2935a49dfeb32252151362dd13870786c  dev.sqlghost.dbeaver_4.0.2.v202612170940.jar
```

The release was built with JDK 21 and the pinned DBeaver CE 26.2.4 libraries. All 346 non-manifest JAR entries match the tested 9216f49 build byte for byte. That build passed STANDARD, including 494 JUnit and 52 Python tests, the SWT editor and picker. With SQLite in the Linux workbench, the second script reused the first script's table results. A restart restored three names before live revalidation. The next script showed the three matches without another metadata load. Further verification belongs to the release PR and release notes.

The Linux run does not cover Windows, macOS or external database servers. The known WIN-004 expression-column gap and workbench shutdown listener warnings remain. The full Docker network isolation matrix has not been verified for this build.
