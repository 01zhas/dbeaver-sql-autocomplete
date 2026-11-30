# Headless prediction diagnostics

Set `DBEAVER_DIR` to the directory containing the host `plugins` directory and put JDK 21 on `PATH`. All JMH dependencies are pinned, cached under `build/qa-benchmark/` and used only for these tests.

```sh
./qa/benchmark.sh performance
./qa/benchmark.sh performance -p observations=1000 -p catalogSize=1000 -f 1 -wi 1 -i 1 -w 1s -r 1s
./qa/benchmark.sh memory
SQL_GHOST_SOAK_SECONDS=1800 ./qa/benchmark.sh soak
SQL_GHOST_SOAK_SECONDS=7200 ./qa/benchmark.sh soak
./qa/benchmark.sh soak
```

JMH measures warmed exact replay and metadata-only prediction separately. Short SQL is measured directly. The long case includes scanning a synthetic 100 KB document for its final statement. Both cases require a useful continuation on at least 80% of invocations as a diagnostic validity check. The JMH JSON includes sample histograms, P50/P95/P99 and the GC allocation profiler. Use at least 1,000 measured samples per row before interpreting its P99 for a gate. Passing the headless workload does not establish keypress or popup latency in DBeaver.

The memory probe fills the real history journal, verifies its bounds and reopens it before measuring production ranking. It records allocated bytes via the Java Management API, observed post-GC JVM heap, active threads and GC pauses via JFR. The three profiles cover 1,000/10,000/100,000 incoming observations and catalog objects. Request batches of 1/5/20 simulate different loads. Actual editor lifecycle, retained plugin heap, worker queue bounds and SWT blocking I/O require installed-host evidence. JFR recording is capped at 32 MiB per profile and represents the available recording window.

Memory runs each profile for 30 seconds by default. Soak runs LARGE for eight hours by default. The example overrides select CI and nightly durations. A quick local memory test can use `SQL_GHOST_SOAK_SECONDS=1 ./qa/benchmark.sh memory`. Diagnostic JSON and recordings under `test-results/` can be redirected with `SQL_GHOST_BENCH_DIR`.
