# Stateful replay baseline (VA-WL)

One editor, one StarRocks connection, one growing document, three rounds of a synthetic analytical workload
(`qa/acceptance/workload-starrocks.sql`, probe check `VA-WL`, scored by `score.py <log dir>`). Isolated DBeaver CE
26.2.4 in Docker on one local host; 72 completion opportunities. "Useful": the expected text is in the inline ghost or
the list without pressing a key.

| Build | Useful | Missed | Ghost shown | Max ms |
|---|---|---|---|---|
| 3.2.5 | 31/72 | 41 | 15 | 240 |
| 3.3.0 | 39/72 | 33 | 31 | 249 |
| 3.3.1 candidate (b0240ba) | 39/72 | 33 | 35 | 186 |

Target for 4.0: at most 7 missed (a fifth of 3.3.0).

Systematic misses in 3.3.0 (every round): internal fragments `rhub` / `cred_rhub`; table prefix retyped after
deletion; column after `r.pay`; column inside `lower(r.`; parameter information of `get_json_string(`; the quoted value
after `LIKE`. Cold only (first round): `curdate`, `INTERVAL`, `DAY`, `FROM`, `LIKE`.

Limits: one run per build (the others had probe defects and are discarded), local database only, no slow profile, no
native comparison, no document-growth or restart measurement. Latencies are from one sample per step: no percentiles.

Run-to-run spread: a later single run of the same 3.3.0 artifact scored 42/72 (10 rounds elsewhere: 154/240). Treat single-run
differences of a few opportunities as noise; the 39 above is one sample, not a constant.
