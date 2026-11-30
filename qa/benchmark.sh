#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${DBEAVER_DIR:?Set DBEAVER_DIR to a DBeaver installation}"
output=${SQL_GHOST_BENCH_DIR:-test-results}
mkdir -p "$output"
mode=${1:?Use performance, memory or soak}
shift
classes=$(mktemp -d)
trap 'python3 -c "import shutil,sys; shutil.rmtree(sys.argv[1])" "$classes"' EXIT
./build.sh
classpath="build/sql-ghost-text-experimental.jar:$DBEAVER_DIR/plugins/*:build/dependencies/*"
case "$mode" in
  performance)
    mkdir -p build/qa-benchmark
    while read -r checksum artifact; do
      destination="build/qa-benchmark/${artifact##*/}"
      if [[ ! -f "$destination" ]]; then
        curl -fsSL --connect-timeout 10 --max-time 90 "https://repo.maven.apache.org/maven2/$artifact" -o "$destination.part"
        printf '%s  %s\n' "$checksum" "$destination.part" | shasum -a 256 -c >/dev/null
        mv "$destination.part" "$destination"
      fi
      printf '%s  %s\n' "$checksum" "$destination" | shasum -a 256 -c >/dev/null
    done < qa/benchmark-dependencies.lock
    classpath="$classpath:build/qa-benchmark/*"
    processors="build/qa-benchmark/jmh-generator-annprocess-1.37.jar:build/qa-benchmark/jmh-core-1.37.jar"
    javac --release 21 -cp "$classpath" -processorpath "$processors" -d "$classes" tests/performance/*.java
    runtime="$classpath"
    if [[ -n "${SQL_GHOST_BENCH_BUNDLE:-}" ]]; then
      runtime="$SQL_GHOST_BENCH_BUNDLE:${classpath#*:}"
    fi
    java -cp "$classes:$runtime" org.openjdk.jmh.Main '^dev\.sqlghost\.PredictionBenchmark\.' \
      -foe true -prof gc -rf json -rff "$output/headless-jmh.json" "$@"
    ;;
  memory|soak)
    default_seconds=30
    if [[ "$mode" == soak ]]; then default_seconds=28800; fi
    seconds=${SQL_GHOST_SOAK_SECONDS:-$default_seconds}
    javac --release 21 -cp "$classpath" -d "$classes" tests/performance/PredictionWorkload.java tests/memory/*.java
    if [[ "$#" -eq 0 && "$mode" == soak ]]; then set -- LARGE; fi
    if [[ "$#" -eq 0 ]]; then set -- SMALL MEDIUM LARGE; fi
    for profile in "$@"; do
      java -Xms256m -Xmx1024m -cp "$classes:$classpath" dev.sqlghost.PredictionMemoryProbe "$profile" "$seconds" "$output"
    done
    ;;
  *)
    printf '%s\n' "Unknown benchmark mode: $mode" >&2
    exit 2
    ;;
esac
