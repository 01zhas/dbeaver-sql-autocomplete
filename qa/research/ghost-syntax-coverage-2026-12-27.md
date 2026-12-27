# Ghost syntax coverage and parser choice (2026-12-27)

## Question
Olzhas: teach Ghost most of the SQL syntax, "like an LSP". Ghost must stay below one second per typed word and must not rank worse.

## Options compared
| Option | Coverage | Licence | Size / speed | Verdict |
|---|---|---|---|---|
| StarRocks FE parser (ANTLR 4.9.2, measured in the 3.3.22 release) | whole dialect | Apache-2.0 | 2.5 MB of generated classes, 577 class files; DBeaver ships ANTLR runtime 4.13.2, a different serialized-ATN version, so the generated classes cannot run on it; the `.g4` source is not in the release and was not reachable from this session | no |
| DBeaver's own semantic completion (`org.jkiss.dbeaver.model.sql.semantics.completion`, 46 classes, measured) | standard SQL, no StarRocks DDL/dialect words | Apache-2.0 | already installed | already used for names; no dialect grammar to reuse |
| Open SQL language servers (sqls, postgres-language-server, sql-language-server; from their documentation, not measured here) | PostgreSQL or generic MySQL; none knows StarRocks | MIT | separate Go/Rust/Node process or native binary | no: external process, no StarRocks, breaks the no-extra-runtime rule |
| Own compact next-word grammar (`SqlSyntax.following`, `dialectTemplate`, `SqlSnippets`) | grows by table rows | project licence | zero new dependencies; probe below runs 64 ms for the slowest position | chosen: close gaps in this table by frequency |

## Coverage probe (StarRocks 3.3.22, keyword list at an empty word, `tests/eval/syntax-coverage-starrocks.tsv`)
Run: `PROBE="starrocks 3.3.22 tests/eval/syntax-coverage-starrocks.tsv out.md" ./test.sh fast SyntaxCoverageProbe`.
Before this change 34 of 66 positions were covered, after it 43 (UNION/INTERSECT/EXCEPT, IN ( / ALL (, CTE name and main query, window frames, window name).
The probe checks only the grammar keyword provider; learned history, functions and names come on top.

Covered 43 of 66 positions; slowest probe 64 ms.

| Group | Position | Expected | Offered (first 8) | Verdict |
|---|---|---|---|---|
| SELECT | `select * from t ▮` | where/group by/order by/limit/join/left join | join, limit, where, group by, order by, left join | yes |
| SELECT | `select * from t where a = 1 ▮` | group by/order by/limit | as, in, or, all, and, asc, end, not | yes |
| SELECT | `select a from t group by a ▮` | having/order by/limit | as, in, or, all, and, asc, end, not | yes |
| SELECT | `select a from t group by a having count(*) > 1 ▮` | order by/limit | as, in, or, all, and, asc, end, not | yes |
| SELECT | `select a from t order by a ▮` | limit | as, in, or, all, and, asc, end, not | yes |
| SELECT | `select a from t limit 10 ▮` | offset | join, limit, where, group by, order by, left join | **missing** |
| SELECT | `select distinct ▮` |  | as, in, or, all, and, asc, end, not | info |
| SELECT | `select a from t qualify ▮` |  | as, in, or, all, and, asc, end, not | info |
| SELECT | `select * from t where a between 1 ▮` | and | as, in, or, all, and, asc, end, not | yes |
| SELECT | `select * from t where a is ▮` | not/null | as, in, or, all, and, asc, end, not | yes |
| SELECT | `select * from t where a not ▮` | in/like/between | as, in, or, all, and, asc, end, not | yes |
| SELECT | `select * from t where a like ▮` |  | as, in, or, all, and, asc, end, not | info |
| SELECT | `select case when a then b ▮` | else/end/when | as, in, or, all, and, asc, end, not | yes |
| SELECT | `select case when a = 1 then 2 else 3 ▮` | end | as, in, or, all, and, asc, end, not | yes |
| SELECT | `select a, ▮` |  | as, in, or, all, and, asc, end, not | info |
| SELECT | `select a as ▮` |  | as, in, or, all, and, asc, end, not | info |
| JOIN | `select * from t a join u b ▮` | on/using | join, limit, where, group by, order by, left join | **missing** |
| JOIN | `select * from t a left ▮` | join/outer/semi/anti | join | yes |
| JOIN | `select * from t a left outer ▮` | join | join | yes |
| JOIN | `select * from t a left semi ▮` | join | join, limit, where, group by, order by, left join | yes |
| JOIN | `select * from t a cross ▮` | join | join | yes |
| JOIN | `select * from t a inner ▮` | join | join | yes |
| JOIN | `select * from t a full ▮` | join/outer | join | yes |
| JOIN | `select * from t a join u b on a.id = b.id ▮` | where/join/left join/group by/order by/limit | as, in, or, all, and, asc, end, not | yes |
| SET | `select a from t union ▮` | all/select/distinct | all, select, distinct | yes |
| SET | `select a from t union all ▮` | select | select | yes |
| SET | `select a from t intersect ▮` | select/all | select | yes |
| SET | `select a from t except ▮` | select | select | yes |
| SUBQUERY | `select * from (▮` | select | select, alter table, begin, commit, create table, create view, delete from, drop table | yes |
| SUBQUERY | `select * from t where a in (▮` | select | as, in, or, all, and, asc, end, not | yes |
| SUBQUERY | `select * from t where exists (▮` | select | select, alter table, begin, commit, create table, create view, delete from, drop table | yes |
| SUBQUERY | `select * from t where a > all (▮` | select | as, in, or, all, and, asc, end, not | yes |
| CTE | `with c as (▮` | select | select, alter table, begin, commit, create table, create view, delete from, drop table | yes |
| CTE | `with c as (select 1) ▮` | select/, | select | yes |
| CTE | `with ▮` | recursive | on, set, from, join, limit, union, where, having | **missing** |
| CTE | `with c ▮` | as | as | yes |
| WINDOW | `select rank() over (▮` | partition by/order by | as, in, or, all, and, asc, end, not | yes |
| WINDOW | `select rank() over (partition by a ▮` | order by | as, in, or, all, and, asc, end, not | yes |
| WINDOW | `select rank() over (order by a ▮` | rows/range/asc/desc | as, in, or, all, and, asc, end, not | yes |
| WINDOW | `select sum(a) over (order by b rows ▮` | between/unbounded/current | as, in, or, all, and, asc, end, not | yes |
| WINDOW | `select sum(a) over (order by b rows between ▮` | unbounded/current | as, in, or, all, and, asc, end, not | yes |
| WINDOW | `select sum(a) over (order by b rows between unbounded ▮` | preceding | as, in, or, all, and, asc, end, not | yes |
| WINDOW | `select sum(a) over w from t window w ▮` | as | as | yes |
| GROUPING | `select a from t group by ▮` | rollup/cube/grouping sets | as, in, or, all, and, asc, end, not | **missing** |
| GROUPING | `select a from t group by grouping ▮` | sets | as, in, or, all, and, asc, end, not | **missing** |
| DML | `insert into t ▮` | values/select/with | on, set, from, join, limit, union, where, having | yes |
| DML | `insert into t values (▮` |  | as, in, or, all, and, asc, end, not | info |
| DML | `insert into t (a) ▮` | values/select | on, set, from, join, limit, union, where, having | yes |
| DML | `insert overwrite t ▮` | select/values/partition | on, set, from, join, limit, union, where, having | yes |
| DML | `update t ▮` | set | on, set, from, join, limit, union, where, having | yes |
| DML | `update t set a = 1 ▮` | where/from | as, in, or, all, and, asc, end, not | **missing** |
| DML | `delete from t ▮` | where/using | join, limit, where, group by, order by, left join | yes |
| DML | `merge into t ▮` | using | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `create ▮` | table/view/materialized view/database/external table/index | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `create table t (a int ▮` | not null/null/comment/default/auto_increment/key/primary key | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `create table t (a int) ▮` | engine/duplicate key/aggregate key/unique key/primary key/distributed by/partition by/order by/properties/comment | on, set, from, join, limit, union, where, having | yes |
| DDL | `create table t (a int) duplicate ▮` | key | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `create table t (a int) duplicate key(a) ▮` | distributed by/partition by/comment/properties | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `create table t (a int) duplicate key(a) distributed ▮` | by | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `create table t (a int) duplicate key(a) distributed by hash(a) ▮` | buckets/properties | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `create table if ▮` | not exists | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `create view v ▮` | as/( | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `create materialized view mv ▮` | as/refresh/distributed by/partition by/comment/properties | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `create database d ▮` | properties/comment | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `alter table t ▮` | add/drop/modify/rename/comment/partition/order by/swap | on, set, from, join, limit, union, where, having | yes |
| DDL | `alter table t add ▮` | column/partition/rollup/index | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `drop ▮` | table/view/materialized view/database | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `drop table ▮` | if exists | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `drop table if ▮` | exists | on, set, from, join, limit, union, where, having | **missing** |
| DDL | `truncate ▮` | table | on, set, from, join, limit, union, where, having | **missing** |
| OTHER | `explain ▮` | select/analyze/verbose/costs | select, alter table, begin, commit, create table, create view, delete from, drop table | yes |
| OTHER | `show ▮` | tables/databases/columns/create table/partitions/functions/processlist | on, set, from, join, limit, union, where, having | **missing** |
| OTHER | `describe ▮` |  | on, set, from, join, limit, union, where, having | info |
| OTHER | `use ▮` |  | on, set, from, join, limit, union, where, having | info |
| OTHER | `set ▮` |  | as, in, or, all, and, asc, end, not | info |
