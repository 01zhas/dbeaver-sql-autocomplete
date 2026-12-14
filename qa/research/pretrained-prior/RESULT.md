# Dialect prior for PostgreSQL and StarRocks (workstream G, step 2; #152, #158)

**Kept:** a keyword/function n-gram prior as one signal of the shared ranker (`DialectPrior`, `SharedRanker.prior`). It
orders candidates that already exist. Candidate recall and Ghost Text do not change.

## Pack

- Input: only `permitted` sources and only the training side of `partition()`; the script checks each side's digest
  against `partition-manifest.json`. No sealed holdout was read.
- Counts of the next keyword or function after 0, 1 and 2 normalized tokens (names `i`, literals `?`). Vocabulary is two
  lists written in the script, so no corpus name can enter. At most 20 counts per file and pair; pairs below 5 dropped.
- PostgreSQL 60,496 bytes, StarRocks 50,785 bytes (uncompressed). Load once, at first use: 18 / 3 ms for the first
  (cold JVM) / second pack, 1-4 ms warm. Deterministic: rebuilding gave the same SHA-256.
- Score: `0.30 (LEARNED) * P(word | context)`, interpolated with 20 pseudo-observations per order. KEYWORD and FUNCTION
  candidates only; the #147 cap (a function stays below the queried columns) still applies.

## Data and method

Headless `EvalHarness`, cold (0 executions), synthetic warm metadata, no JDBC, no DBeaver dialect keyword list, no
server function catalog. Development and evaluation: 400 statements each per dialect (SELECT/WITH/DML, at most 300
characters), one session per statement, **schema guessed lexically**, so identifier figures are rough. Compare columns,
not absolute values.

## Arms (development)

| arm | PostgreSQL r@1 / MRR / recall / ghost right-wrong | StarRocks |
|---|---|---|
| none | .237 / .289 / .448 / 1992-623 | .232 / .271 / .433 / 2446-825 |
| `stat`: prior replaces the uniform prior of the statistical engine | .237 / .289 / .448 / 2023-623 | .232 / .271 / .433 / 2458-825 |
| `rank`: shared ranker signal (**kept**) | .272 / .325 / .448 / 1992-623 | .281 / .322 / .433 / 2446-825 |
| `gen,rank`: also proposes keywords with P >= .05 | .278 / .334 / .465 / 1992-623 | .284 / .329 / .448 / 2446-825 |

`stat` alone is not material. `gen` adds about .015 recall, was worse than `rank` on StarRocks BIRD (r@1 .387 against
.402) and puts words into the pool that no dialect rule has checked, so it was dropped. `experiment.patch` (against
`0ff6e3a`) reproduces the arms.

## Final configuration, without -> with

The evaluation side was run once, after the configuration was fixed.

| set | recall | r@1 | r@5 | MRR | ghost right / wrong |
|---|---|---|---|---|---|
| PostgreSQL development | .448 = | .237 -> .272 | .349 -> .398 | .289 -> .325 | 1992 / 623 = |
| StarRocks development | .433 = | .232 -> .281 | .305 -> .374 | .271 -> .322 | 2446 / 825 = |
| PostgreSQL evaluation | .363 = | .208 -> .238 | .269 -> .320 | .239 -> .273 | 1622 / 536 = |
| StarRocks evaluation | .417 = | .227 -> .266 | .292 -> .346 | .261 -> .302 | 2463 / 799 = |
| - keyword/function positions, PostgreSQL evaluation | .830 = | .524 -> .609 | .585 -> .726 | .567 -> .655 | 924 / 75 = |
| - keyword/function positions, StarRocks evaluation | .770 = | .480 -> .574 | .529 -> .645 | .514 -> .604 | 1705 / 213 = |
| `postgresql-dialect.sql` (66 probes) | .591 = | .470 -> .515 | .561 -> .591 | .499 -> .543 | 23 / 0 = |
| `starrocks-dialect.sql` (63 probes) | .286 = | .175 -> .206 | .270 -> .286 | .209 -> .235 | 8 / 2 = |

Independent check on analyst-style SQL (public BIRD development, SQLite text replayed under each dialect id): 0
executions r@1 .351 -> .393 (PostgreSQL), .402 (StarRocks); MRR .416 -> .455 / .463. After 1 execution (default dialect
id with each pack forced by the then experiment hook): .874 -> .874 / .873, MRR .892 =, so personal evidence is not
displaced.

Latency P50 / P95 changed by at most +0.01 / +0.04 ms. The host was shared: **not performance evidence**.

## Reproduce

```bash
python3 -I tests/eval/dialect_prior.py SOURCES_DIR ~/.cache/sqlghost/eval-corpora OUT development
# OUT/<dialect>.prior -> resources/dev/sqlghost/knowledge/prior-<dialect>.tsv
java -cp <test classes>:<build jar>:<DBeaver jars> dev.sqlghost.DialectPriorEval OUT development
```

## Limits

- Not verified installed or against a server. Production selects the pack when the DBeaver dialect id contains
  `postgres` or `starrocks`, as other rules do.
- Regression tests and documentation are not user frequency, and development/evaluation come from the same repositories
  as training. BIRD is the only unrelated check.
- No version awareness: one pack per dialect from one revision. Oracle not started. Structural patterns not tried.
- `experiment.patch` figures for BIRD `gen` and the 1-execution check came from the experiment build.
