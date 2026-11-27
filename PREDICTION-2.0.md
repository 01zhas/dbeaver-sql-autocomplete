# SQL Ghost Text 2.0 preview

## Reproduce

Use Java 21 and set `DBEAVER_DIR` and `SQLITE_JAR`. For the small quality comparison, extract the plugin JAR from the original 1.6.3 p2 archive.

```sh
SQL_GHOST_BASELINE_JAR=/path/to/dev.sqlghost.dbeaver_1.6.3.jar SQL_GHOST_QUALITY=1 SQL_GHOST_PERF=1 SQL_GHOST_SCALE=1 ./test.sh
```

The current working tree was also measured before the adaptive changes. The local artifacts `build/adaptive-before.jar` and `build/adaptive-before.txt` preserve that baseline. The replay uses five chronological training queries and ten held-out typing cases. Held-out cases never update either model. Latency uses 1,000 repetitions after warm-up, while quality counts each held-out case once.

| Metric | 1.6.3 | Working tree before adaptive changes | Adaptive preview |
|---|---:|---:|---:|
| Top-1 accuracy among offered suggestions | 6/6 | 5/5 | 6/6 |
| Coverage | 6/10 | 5/10 | 6/10 |
| Invalid suggestion rate on labelled cases | 0/6 | 0/5 | 0/6 |
| Keystrokes saved, counting one accept key | 24/30 | 21/30 | 24/30 |
| Headless p95 | 0.062 ms | 0.493 ms | 0.259 ms |
| Headless p99 | 0.077 ms | 0.560 ms | 0.282 ms |

The scale fixture uses 1,000, 5,000 and 10,000 synthetic observations, and catalogs of 1,000, 10,000 and 100,000 verified names. It holds out 200 next-input cases per pair. The observed warm p95 range was 0.040–0.236 ms, and warm p99 was 0.046–0.271 ms. The first cold sample was 27.884 ms. With 1,000 catalog objects, exact replay offered 200 suggestions and matched 20 held-out continuations. With the larger catalogs it offered none for this ambiguous-prefix fixture. The scale report's MRR measures the visible suggestion only. Its flicker check compares one repeated snapshot per pair. Heap readings include the JVM and the synthetic data. The fixture does not establish production accuracy, editor latency, or ablation results.

SQLite JDBC 3.54.1.0, PostgreSQL 16 with JDBC 42.7.5, and MySQL 8.2 with Connector/J 8.4.0 passed the metadata and JOIN suites. Fresh p2 installation and replacement of 1.6.2 passed on a separate DBeaver CE 26.2.5 macOS copy. The replacement used one p2 director transaction to remove the previous feature and bundle and install the preview feature. The installed JAR matched the final archive byte for byte. p2 can reuse cached artifacts for the same bundle version. SWT interaction and the full StarRocks path remain unverified.

## Dependencies

| Component | Pinned version | License | Integration |
|---|---|---|---|
| [Apache Commons Collections](https://github.com/apache/commons-collections) | 4.5.0 | Apache 2.0 | Direct PatriciaTrie and prefixMap for statements, templates and identifiers |
| [fastutil](https://github.com/vigna/fastutil) | 8.5.16 | Apache 2.0 | Primitive vocabulary and successor rows in the history index |
| [JGraphT](https://github.com/jgrapht/jgrapht) | 1.5.2 | EPL 2.0 option | Graph, SimpleWeightedGraph and Graphs with two-hop adjacency traversal |

Artifact coordinates and SHA-256 digests are in `packaging/dependencies.lock`. Library classes used by the plugin have class-file majors 52, 52 and 55 respectively and were exercised under JDK 21. The three artifacts are private entries in Bundle-ClassPath. The installed DBeaver host had no matching bundle for those three direct dependencies. Download happens during the build. The p2 bundle embeds the declared artifacts and applicable license notices.

[SLP-Core at 9c428ce22bde897f9682075f509d21eb41426e6a](https://github.com/SLP-team/SLP-Core/tree/9c428ce22bde897f9682075f509d21eb41426e6a) is MIT. Its Counter interface measures integral counts, and JMModel carries a fixed lambda. NGramModelAdapter follows the count-based context/backoff design through fastutil successor tables and uses the exact support-dependent interpolation from the SQL specification. No upstream source files or POM are bundled.

## Release gates still open

- DBeaver's cached semantic model now contributes known sources, columns and syntax inspection when the item text, bounds and revision agree. An implicit adjacent SELECT requires native AST confirmation in the automatic path. The standalone Java probe fails in LSMDialectRegistry without an initialized Eclipse extension registry. Native SWT validation, complete canonical catalog/schema/type identity and AST normalization across all dialects are still open.
- The history journal is versioned and inherits atomic, owner-only POSIX writes from HistoryFile. Restored observations skip session memory, and eviction republishes the affected statistical connection index. Legacy line fragments remain readable for compatible keyword counts. Untimestamped legacy full-statement migration, rollback of changed observations within a single edit/execute cycle, independent snapshot publication for every index, and graph eviction are unfinished. Eviction currently rebuilds the affected connection on the history worker.
- JGraphT binds cached ownership, declared FKs and observed links between verified objects. Confirmed dependency metadata still needs a provider. The ranker preserves known discarded mass in OTHER and skips statistical prediction when a JDBC result is incomplete. Exact replay still requires a verified match for each proposed identifier.
- The required quality improvement, full ablation series, editor-level p50/p95/p99, cold and warm measurements per dialect, and StarRocks verification remain open. Preview is not a 2.0 release.
