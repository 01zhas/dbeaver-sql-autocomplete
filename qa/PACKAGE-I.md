# Package I — internal release candidate

Package H source baseline `873239f5931abe602b6b180df7f1b6d9e7479ed7`. Package G comparison revision `6971bd46f23f0c13d4f8094cd077f71e8025aa53`.

## 016A · Performance diagnosis

The existing JMH 1.37 workload ran on one Apple M3 Pro ARM64 with Microsoft OpenJDK 21.0.7, `-Xms256m -Xmx1024m`, one thread and two one-second warmups. Each workload and mode used three independent forks per build in paired G/H, H/G, G/H order. SWT was stopped or paused. The 100 KB document used a 25-second sampling window. The rows pool each build's sample histograms for percentiles and sample-weighted means. Throughput and B/op are fork medians. Useful responses are the benchmark's original iteration counters.

| Workload and version | P50 / P95 / P99, ms | Mean, ms | ops/s | B/op | Samples | Useful responses |
|---|---:|---:|---:|---:|---:|---:|
| Exact replay G | 0.027808 / 0.031040 / 0.033408 | 0.028497 | 35,104 | 52,073 | 264,231 | 528,458/528,458 |
| Exact replay H | 0.027808 / 0.030944 / 0.033344 | 0.028626 | 35,667 | 52,393 | 263,589 | 527,289/527,290 |
| Function completion G | 0.006536 / 0.007744 / 0.009040 | 0.006933 | 148,942 | 18,952 | 277,207 | 2,216,481/2,216,481 |
| Function completion H | 0.006536 / 0.007832 / 0.009200 | 0.007089 | 147,817 | 18,969 | 275,951 | 2,205,987/2,205,987 |
| 100 KB document G | 4.415488 / 4.497408 / 4.636672 | 4.432419 | 224.25 | 224,201 | 16,910 | 16,910/16,910 |
| 100 KB document H | 4.440064 / 4.521984 / 4.710400 | 4.459843 | 225.98 | 224,631 | 16,806 | 16,805/16,806 |

Exact replay throughput changed +1.6%. Function throughput changed −0.8% and varied in direction between pairs. The 100 KB coverage difference was −0.006 percentage points, with one empty response across 16,806 timed H requests. The measurements did not reproduce the size of Package H's throughput and coverage differences. The source and bytecode comparison found identical PredictionEngine, HistoryIndex, DatabaseCapabilities, IdentifierIndex, MetadataSuggestions, CompletionCache and RankingConfig classes. SqlCompletionContext gained a popup column alias field populated from an already-resolved binding. JMH calls the providers directly and does not exercise SWT popup acceptance. The cause of the original timing differences is unproven.

The independent replay probe used the existing Album/Title fixture. Both versions returned `Title =` without a deadline restriction. A JDI breakpoint stopped the replay thread after the first fragment had passed validation and let the deadline expire. On resume, both returned `Title`, the last validated prefix. This reproduces the deadline mechanism seen in Package H without changing the benchmark's full-continuation assertion or its useful-response counter.

JFR sampled `SqlCompletionContext.activeStatement` in 230/230 and 224/227 plugin CPU samples for the long document on G and H. Its maximum GC pauses were 5.976 and 5.955 ms. Exact replay samples were concentrated in tokenization and scope resolution. Function completion sampled tokenization on both builds. The profiles show the same hot paths and do not establish a new production bottleneck.
