# Public corpora (#152)

Public development and evaluation data, visible to the implementer. Never a sealed holdout (see `qa/4.0/AUDITOR.md`).
No dataset row, question, SQL or schema name is committed. Downloaded 2026-12-08 with the owner's approval into
`~/.cache/sqlghost/eval-corpora/<name>/`.

| Corpus | Source (linked from the official page) | Bytes | SHA-256 | License stated by the source |
|---|---|---|---|---|
| Spider 1.0 | page https://yale-lily.github.io/spider, `spider_data.zip` https://drive.google.com/file/d/1403EGqzIDoHMdQF4c9Bkyl7dZLZ5Wt6J | 205800266 | `00636695dabed6b5f4b8328a16b13e069a2f16591d5efcce57660669c85b121b` | CC BY-SA 4.0 |
| SParC | page https://yale-lily.github.io/sparc, `sparc.zip` https://drive.google.com/uc?export=download&id=1Uu7NMHTR1tdQw1t7bAuM7OPU4LElVKfg | 99440484 | `016f56bf64848301b32265f7c40fe1051dc7c70135f28e31cd9c5f544dbd995b` | CC BY-SA 4.0 |
| BIRD dev | page https://bird-bench.github.io, https://bird-bench.oss-cn-beijing.aliyuncs.com/dev.zip | 346207293 | `cdd6d19faeb45a23970b98d3ef6c40a87987c95459c2cf12076897a60cf5a630` | CC BY-SA 4.0; the page also says the benchmark is developed "for research and healthy application only" |

Not downloaded: BIRD train (not needed for the baseline); Spider 2.0 (optional; the repository shows MIT without saying
it covers the data, gold SQL is only partly released, and schemas of most tasks need BigQuery or Snowflake accounts).
Google Drive showed its "can't scan for viruses" notice for the two files; no sign-in, terms or CAPTCHA.

Usage: none of the three states a non-commercial restriction. Share-alike and attribution apply to sharing adapted
material: the converted fixtures are adaptations, so they stay local. The aggregate numbers below contain no dataset
material; our reading is that share-alike does not restrict publishing them (not legal advice). Cite the Spider, SParC
and BIRD papers with any published figure.

## Adapter

```bash
python3 -I tests/eval/corpora.py ~/.cache/sqlghost/eval-corpora ~/.cache/sqlghost/eval-corpora/converted
./test.sh corpus <directory with the .sql files of one split and corpus> [log.tsv]   # same metrics as AUDITOR.md
```

- Reads SQL and schema JSON from the zips; the `.sqlite` databases are never opened. Metadata in the replay is synthetic,
  complete and warm.
- One session per database, statements in source file order; SParC turns keep their order inside an interaction, but
  turns removed by the split leave gaps. Spider and SParC order is not a real analyst's chronology.
- Stable decision points, not every character: token starts and two characters into words of four or more letters.
  Cost: two engine requests per point and execution state, about 5 minutes per corpus and split on the owner's Mac.
- Split by hash (seed 152): a database (ids with equal schemas joined) and a normalized query structure (names -> `i`,
  literals -> `?`) each get a side; a statement is kept only when both agree, which drops about half.
  Checked on the converted files: 0 shared database ids, 0 shared structures (299 development, 384 evaluation).
  SParC reuses Spider's databases and many queries, so the two rows are not independent.
- At most 8 statements per database (Spider, SParC), 40 (BIRD, which has 11 databases).
- Composite foreign keys and names containing a dot are left out. The dialect is DBeaver's basic dialect, not SQLite.

## Baseline

Harness commit `2e01f2d`, production sources of `d00c75d`, built jar
`c5d2239f3032caf7472c7e49bd72d900d756114acacdac3aff72dcb6034b879b`. The evaluation split was run once.
`0` and `1` are executions of the measured statement; 2, 5 and 10 follow. Latency excludes UI and JDBC (other agents
shared the host: not performance evidence). JDBC requests: NOT MEASURED.

| split corpus | databases / statements | exec | candRecall | r@1 / r@5 / MRR given generated | r@1 / r@5 / MRR | inline right / wrong | keys saved % | latency P50 / P95 / P99 ms |
|---|---|---|---|---|---|---|---|---|
| development Spider | 77 / 605 | 0 | .700 | .754 / .905 / .821 | .528 / .633 / .575 | .436 / .144 | 41.2 | .68 / 2.52 / 3.55 |
| | | 1 | .926 | .908 / .976 / .938 | .840 / .903 / .869 | .776 / .077 | 72.2 | |
| | | 2 / 5 / 10 | .926 | | r@1 .871 / .872 / .872 | .787/.065, .800/.064, .800/.064 | 72.8 / 72.8 / 72.9 | |
| development SParC | 75 / 593 | 0 | .646 | .710 / .903 / .795 | .459 / .584 / .514 | .372 / .170 | 34.3 | .53 / 2.12 / 3.20 |
| | | 1 | .927 | .902 / .978 / .936 | .837 / .907 / .868 | .770 / .086 | 70.1 | |
| | | 2 / 5 / 10 | .927 | | r@1 .871 / .872 / .874 | .784/.070, .802/.069, .804/.066 | 70.9 / 70.9 / 71.1 | |
| development BIRD | 5 / 191 | 0 | .627 | .719 / .891 / .797 | .451 / .559 / .500 | .376 / .169 | 36.3 | 1.05 / 3.43 / 5.82 |
| | | 1 | .929 | .924 / .980 / .949 | .859 / .911 / .882 | .809 / .047 | 79.7 | |
| | | 2 / 5 / 10 | .929, .929, .930 | | r@1 .891 / .894 / .904 | .821/.035, .851/.032, .853/.031 | 80.0 / 80.1 / 80.3 | |
| evaluation Spider | 89 / 689 | 0 | .721 | .768 / .914 / .833 | .554 / .659 / .600 | .464 / .140 | 43.2 | .74 / 2.43 / 3.89 |
| | | 1 | .932 | .922 / .975 / .947 | .859 / .909 / .883 | .790 / .072 | 74.1 | |
| | | 2 / 5 / 10 | .932 | | r@1 .883 / .883 / .884 | .802/.059, .817/.058, .818/.058 | 74.9 / 74.9 / 75.0 | |
| evaluation SParC | 85 / 669 | 0 | .673 | .716 / .907 / .799 | .482 / .610 / .537 | .393 / .177 | 37.4 | .68 / 2.00 / 2.72 |
| | | 1 | .932 | .917 / .979 / .946 | .855 / .913 / .882 | .788 / .083 | 74.3 | |
| | | 2 / 5 / 10 | .932 | | r@1 .885 / .886 / .888 | .811/.058, .832/.056, .834/.054 | 75.8 / 75.8 / 76.1 | |
| evaluation BIRD | 6 / 240 | 0 | .613 | .680 / .857 / .762 | .417 / .525 / .467 | .352 / .159 | 33.5 | 1.06 / 3.24 / 4.74 |
| | | 1 | .940 | .908 / .966 / .934 | .853 / .908 / .878 | .813 / .045 | 77.1 | |
| | | 2 / 5 / 10 | .940 | | r@1 .892 / .894 / .901 | .825/.033, .855/.031, .857/.030 | 77.6 / 77.7 / 77.9 | |

Reading limits: statements are typed left to right, so a select list is typed before its FROM and its recall is low by
construction (0.44 on development Spider at 0 executions). "Executions" repeats the exact statement: it measures replay,
not transfer to new queries. Executed-state numbers include every earlier statement run 10 times.

## Where cold-start candidates are missing (2026-12-08, development BIRD, 0 executions)

2,778 missed decision points, aggregate counts only. Largest groups: a column after `alias.` in a select list typed
before its `FROM` (472, no relation is known yet); punctuation and operators after an operand (about 760); `AS` between
a table and its alias (281, a style of these corpora); literal values after `=` (175). The sample showed no large,
dialect-independent group of missing names or clause keywords, so no provider was changed for it. The metric is
unchanged: these positions stay in the denominator.
