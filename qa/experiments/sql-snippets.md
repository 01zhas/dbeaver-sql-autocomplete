# Native-template spike for #28

DBeaver CE 26.2.4 bundles five SQL templates in the SQL editor JAR. Neither a
searched CASE nor a window expression is among them. This import fixture uses
DBeaver's existing SQL template store and JFace linked editing. It is opt-in by
manual import and lives outside the plugin artifact.

In a disposable workspace, use SQL Editor → Templates in Preferences, import
`sql-snippets.xml`, and explicitly complete `sgcase` or `sgrow` inside a SELECT
expression. Replace all selected placeholders with user-chosen expressions.
Remove the test workspace afterwards. The placeholders are editable labels.
The fixture does not resolve columns or enforce dialect and caret restrictions.

For the stock and imported-template trials, start from the same editor document
and require identical final valid SQL. Count completion invocation, navigation,
typed characters and Undo separately. Verify Tab, Shift+Tab, Escape and stock
SQL Assist inside a selected field. Test with no learning history. Record cold
and warm runs separately. The success criteria in #28 still require scoped
column selection and installed-editor measurements.

## Advanced analytical completion

### Inventory and evidence

`SqlSyntax` already handles statement and clause keywords, basic function
openings and dialect rules for NULL tests, CASE, CAST, EXISTS, BETWEEN,
window OVER and PostgreSQL DISTINCT FROM. `TemporalExpressions` owns
type-aware date/time completion. `DatabaseCapabilities` provides catalog
functions and signatures and a curated StarRocks knowledge pack. The 3.3.0
`SqlSnippets` pilot offers explicit CASE, ROW_NUMBER and RANK with JFace
linked editing. The importable lab templates remain documented above.

Stock DBeaver 26.2.4 ships `scount`, `swhere`, `scgb`, `sob` and `sf` in
`templates/default-templates.xml` in its SQL editor bundle. Its native
templates support editor variables. DataGrip supports live templates with
editable variables and context applicability. Redgate SQL Prompt offers
customizable and shareable snippets. The open-source SQLTools project
provides editor and connection context for completion. Its dev tree contains
no packaged path named `snippets`. Reuse the current linked editor and
verified semantic scope. Preserve the existing native shortcuts and editor
template path.

[DBeaver templates](https://dbeaver.com/docs/dbeaver/SQL-Templates/) ·
[DataGrip live templates](https://www.jetbrains.com/help/datagrip/using-live-templates.html) ·
[Redgate SQL Prompt](https://www.red-gate.com/products/sql-development/sql-prompt/) ·
[SQLTools](https://github.com/mtxr/vscode-sqltools)

[#28](https://github.com/01zhas/dbeaver-sql-autocomplete/issues/28) already
counts 121 TPC-DS/TPC-H queries. Two additional pinned sources were sampled.
Count each file or statement at most once per construct after removing
comments, single-quoted literals and Jinja substitutions. ClickBench is a
single-table stress suite and the dbt sample is a small modeled warehouse.
Counts describe these corpora only.

| Construct | TPC files / 121 | dbt models / 13 | ClickBench queries / 43 |
| --- | ---: | ---: | ---: |
| ORDER BY | 108 | 1 | 32 |
| GROUP BY | 98 | 3 | 29 |
| CTE | 33 | 13 | 0 |
| CASE WHEN | 32 | 2 | 1 |
| CAST | 33 | 1 | 0 |
| Window OVER | 15 | 1 | 0 |
| BETWEEN | 51 | 0 | 0 |
| JOIN | 10 LEFT JOIN only | 3 any JOIN | 0 |

[dbt Jaffle Shop models](https://github.com/dbt-labs/jaffle-shop/tree/5beb145b00f5465ec759cfcdd9745e858818cf95/models) ·
[ClickBench PostgreSQL workload](https://github.com/ClickHouse/ClickBench/blob/3f6d4ecff1d28e0dc4739e264f5333d548c59c27/postgresql/queries.sql)

### Implementation order

1. Grouped report and CTE. Frequent in these samples. Mirroring a grouping
   expression or CTE name saves a repeated edit. Use native linked positions.
2. Conditional SUM and CAST. Frequent building blocks and low implementation
   cost. Let the user choose the fallback and target type.
3. JOIN, running total and recursive CTE. Useful for more specialized queries.
   Keep their relations, conditions, sort expressions and recursive branches
   explicit. Gate newer syntax against the cached server version.
4. Extend the existing temporal, JSON and predicate paths after verifying
   dialect support. Keep stock equivalents and verify any gain with installed
   keyboard and timing evidence. Action savings above are hypotheses.

Gate using published
[PostgreSQL SELECT and windows](https://www.postgresql.org/docs/current/sql-select.html),
[MySQL CTEs](https://dev.mysql.com/doc/refman/8.0/en/with.html),
[MySQL windows](https://dev.mysql.com/doc/refman/8.0/en/window-functions-frames.html),
[SQLite WITH](https://sqlite.org/lang_with.html),
[SQLite windows](https://sqlite.org/windowfunctions.html) and
[StarRocks SELECT](https://docs.starrocks.io/docs/sql-reference/sql-statements/table_bucket_part_index/SELECT/).
Unknown version omits the version-gated additions. The new recursive CTE
template is omitted for StarRocks until an appropriate version is verified.
Documented support and headless contracts do not certify installed behavior.

The candidate adds linked EXTRACT fields for PostgreSQL and MySQL, and a
DATE expression with an editable modifier for SQLite. JSON templates use
the documented per-engine functions with editable input and path fields.
SQLite JSON remains outside the new catalog because a custom build can
omit JSON and the server version alone cannot prove support.

[PostgreSQL JSON functions](https://www.postgresql.org/docs/current/functions-json.html) ·
[MySQL JSON search functions](https://dev.mysql.com/doc/refman/8.0/en/json-search-functions.html) ·
[StarRocks GET_JSON_STRING](https://docs.starrocks.io/docs/sql-reference/sql-functions/json-functions/json-query-and-processing-functions/get_json_string/) ·
[SQLite date functions](https://sqlite.org/lang_datefunc.html)
