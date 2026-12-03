# Active queue

1. Complete and verify the catalog/schema history-isolation **WIP** at code commit `01ae8e78898244fb8ed1163d0810f248062b28e8`: scoped lookups, ingestion, simulated contexts, exact/template replay, migration of null/empty legacy scopes, connection/dialect isolation, bounds and tests. Run FAST then STANDARD; see [HANDOFF.md](HANDOFF.md).
2. Investigate the owner's still-open short SQL-script regression through actual editor events and the 50-vs-10 conflicting-history abstention. Reuse the open replay; measure across credible competing intents, cold/warm metadata, history and deadlines without calling it an independent or representative holdout.
3. Improve prediction coverage, useful continuation length and ranking using common mechanisms, without compromising semantic validation or treating unavailable intent as an error.
4. Finish scoped personalization, alias learning, normalized replay, ingestion/acceptance feedback and learning curves; preserve literals/privacy and enable scoped reset.
5. Finish compact popup lifecycle, Quick Documentation and standalone Parameter Info; verify native autocomplete, Tab/Enter/Escape/Right, focus, theme, HiDPI and stale results in installed DBeaver at RC.
6. Cover complex SQL on PostgreSQL, MySQL, SQLite and StarRocks; use real JDBC when available and mark blocked environments.
7. Complete comparable quality/performance, memory, property, mutation, stateful and soak evidence; retain unresolved upstream CT-138 and 2.0 stable gates.
8. Build a uniquely identifiable RC, preserve rollback, safely install and verify P2/checksum/OSGi/JDBC/native editor, complete platform matrix, documentation and independent-audit handoff. Do not merge or publish.

Detailed acceptance criteria: [MASTER-PLAN.md](MASTER-PLAN.md). History and evidence: [PROGRESS.md](PROGRESS.md).
