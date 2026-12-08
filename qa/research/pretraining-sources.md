# Dialect pretraining sources: licences and partition (workstream G, step 1)

Checked 2026-12-09. No statement of these sources is vendored or committed; keyword counts trained from the PostgreSQL and
StarRocks sources ship with their notices (`pretrained-prior/RESULT.md`). The verdicts are an engineering
reading of the stated licences, **not legal advice**; "derived statistics" means counts, n-grams and abstract patterns
shipped in the plug-in, with no identifiers, literals or statements.

- **permitted**: the licence allows use and redistribution of derivatives; its notices must ship with a pack.
- **unclear**: no grant, a conflicting grant, or an open question about derivatives. Never used for training.
- **forbidden**: a licence that prohibits it. No source below states such a prohibition.

## Sources

| Source (pinned revision) | Licence | Train and ship statistics | Valid SQL | Intentional errors, other caveats |
|---|---|---|---|---|
| [StarRocks/starrocks](https://github.com/StarRocks/starrocks) `13e62bc6eaa009e95c7f1a55ca4ca05c09caba62`, `test/sql` | [Apache-2.0](https://github.com/StarRocks/starrocks/blob/13e62bc6eaa009e95c7f1a55ca4ca05c09caba62/LICENSE.txt), NOTICE.txt | permitted | `*/R/*` statements whose recorded result is not `E:` | result starting `E:`; `shell:`/`function:` lines are not SQL |
| same revision, `docs/en` | same; no separate licence found under `docs/` | permitted | ```` ```sql ```` blocks | syntax templates (`<name>`, `[OPTIONAL]`) and printed result tables, removed by a heuristic. Benchmark pages left out |
| [StarRocks/BenchmarkTool](https://github.com/StarRocks/BenchmarkTool) `0f9ce82ea978318e2830767ad27028659c7434fa` | none in the repository | unclear (no grant); TPC-H/SSB derived | `sql/` | evaluation only |
| [docs.starrocks.io TPC-DS](https://docs.starrocks.io/docs/benchmarking/TPC_DS_Benchmark/) | no notice on the page; queries derive from TPC-DS under the [TPC EULA](https://tpc.org/TPC_Documents_Current_Versions/txt/eula.txt) | unclear (EULA does not name query templates; conditions on copies and modifications) | 99 queries | not downloaded, not partitioned |
| [postgres/postgres](https://github.com/postgres/postgres) `36b0c95ba965735cfbbf0fda06bce36c4be3dff4`, `src/test/regress` | [PostgreSQL Licence](https://github.com/postgres/postgres/blob/36b0c95ba965735cfbbf0fda06bce36c4be3dff4/COPYRIGHT) | permitted | `sql/*.sql` with no `ERROR:` after the echo in `expected/*.out` | statements followed by `ERROR:`; psql commands and COPY data |
| [gregrahn/join-order-benchmark](https://github.com/gregrahn/join-order-benchmark) `a39603662e023e449cb2121997a5034df9e02ebf` | none; third-party copy of the paper's queries | unclear (no grant) | `1a.sql`..`33c.sql` | evaluation only |
| [oracle/oracle-bird](https://github.com/oracle/oracle-bird) `886a5e8fc616de423033c564312ad3e05912c11b` | [CC BY 4.0](https://github.com/oracle/oracle-bird/blob/886a5e8fc616de423033c564312ad3e05912c11b/LICENSE) | unclear: translation of BIRD, which is [CC BY-SA 4.0](https://bird-bench.github.io) | `*_nl2sql.jsonl` (LFS); README says all executed on Oracle | none stated |
| [oracle/oracle-sparc](https://github.com/oracle/oracle-sparc) `722d662bc8f38ae97a1160eb537829d8631509ee` | [CC BY 4.0](https://github.com/oracle/oracle-sparc/blob/722d662bc8f38ae97a1160eb537829d8631509ee/LICENSE) | unclear: translation of SParC (CC BY-SA 4.0) | `*_pairs.jsonl` (LFS) | none stated; all 150 schemas already used here |
| [oracle-samples/oracle-db-examples](https://github.com/oracle-samples/oracle-db-examples) `39e65492e850178739db529d30ab8059ed5ec4e1` | [Apache-2.0](https://github.com/oracle-samples/oracle-db-examples/blob/39e65492e850178739db529d30ab8059ed5ec4e1/LICENSE.txt); many files carry UPL headers, some folders own licences | permitted; files reserving all rights without an open licence skipped | `*.sql` (not verified) | not marked; PL/SQL and SQL*Plus scripts, split heuristically |
| [oracle-samples/db-sample-schemas](https://github.com/oracle-samples/db-sample-schemas) `6660bad68c07bd143430ace58565b3f727e17263` | [MIT](https://github.com/oracle-samples/db-sample-schemas/blob/6660bad68c07bd143430ace58565b3f727e17263/LICENSE.txt) | permitted | `*.sql` (mostly DDL and INSERT) | none marked |
| [peterbaile/beaver](https://github.com/peterbaile/beaver-may-2025) (now `beaver-may-2025`, archived) `bccdeb664d27b89ac296133b46553b8113912454` | [MIT](https://github.com/peterbaile/beaver-may-2025/blob/bccdeb664d27b89ac296133b46553b8113912454/LICENSE) | permitted | gold SQL in `dev_dw.json`, `dev_nw.json` | none marked; the newer benchmark site was not reviewed |
| [tobymao/sqlglot](https://github.com/tobymao/sqlglot) `dcbcd067c8ff0e67add94e9e594ea2d63a043ba0`, `tests` | [MIT](https://github.com/tobymao/sqlglot/blob/dcbcd067c8ff0e67add94e9e594ea2d63a043ba0/LICENSE) | permitted, without `tpc*` and executor fixtures | literals in test modules (read with `ast`) and `.sql` fixtures | inside `assertRaises`; many dialects mixed, none validated by a server |
| [zhangxiang666/DS-NL2SQL](https://huggingface.co/datasets/zhangxiang666/DS-NL2SQL) `66c7008d899b9df319b9b2327dc4027f8dd6e7d9` | MIT in the card metadata | unclear: aggregates Spider, BIRD, SParC (CC BY-SA 4.0), CoSQL, OmniSQL, Archer | `gold_sql` per dialect; card says execution-verified | none stated; evaluation only |
| Spider, SParC, BIRD dev (hashes in `tests/eval/CORPORA.md`) | CC BY-SA 4.0 | unclear (whether statistics are adapted material); moot: **all already used, never training** | gold SQL | none |

## Partition

`tests/eval/partition.py` (test: `partition_test.py`, result: `partition-manifest.json`, counts and hashes only).

```bash
python3 -I tests/eval/partition.py SOURCES_DIR ~/.cache/sqlghost/eval-corpora tests/eval/partition-manifest.json
```

`SOURCES_DIR` holds `https://codeload.github.com/<repository>/tar.gz/<revision>` as `<name>.tgz` (names: starrocks,
benchmarktool, postgres, job, oracle-bird, oracle-sparc, oracle-db-examples, db-sample-schemas, beaver, sqlglot), the
four Oracle LFS files as `oracle-{bird,sparc}-{dev,train}.jsonl`, and `ds-nl2sql.json`. The manifest records each input's
SHA-256; GitHub does not promise byte-stable archives, the per-partition digests are the check that matters.

- Schema group: database id (datasets), test case, file or directory (repositories). Hash with seed 158: 8/1/1.
- Structure: `corpora.structure` (names `i`, literals `?`), as in the existing split.
- Training shares no structure with development, evaluation, any Spider/SParC/BIRD statement, `tests/eval/*.sql`,
  `tests/golden` or `qa/acceptance/*.sql` (including the two spent holdouts, hashed by the script). Development shares
  none with evaluation. Schemas of the existing corpora keep their old side. Only `permitted` sources can be training;
  an `unclear` source's training groups become evaluation. No sealed holdout is read.
- Totals: 26,009 training, 5,654 development, 23,752 evaluation statements (per source in the manifest).
- A training step must take its statements from `partition()`; reading the archives directly bypasses all of this.

## Limits to settle before training

- Splitting is lexical, not parsing: procedure bodies and SQL*Plus scripts yield fragments. SQLGlot was not evaluated.
- The structure function knows mainly SQLite keywords: other keywords count as names. That merges some distinct shapes,
  and translations of one query (`LIMIT` / `FETCH FIRST`) can differ; translated corpora are covered by schema id only.
- DS-NL2SQL schema ids may be renamed copies of used schemas: its evaluation side is not independent.
- sqlglot statements need a dialect tag before they feed any dialect pack.
- Oracle training data is thin and mostly scripts, DDL and PL/SQL rather than analyst queries.
- Regression tests and documentation do not reflect how often users write something.
