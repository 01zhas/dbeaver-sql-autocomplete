#!/usr/bin/env bash
set -euo pipefail
output=$1
classpath=$2
cd "$(dirname "$0")/.."
mkdir -p build/qa-dependencies
deps=
console=
while read -r digest coordinate; do
  file="build/qa-dependencies/${coordinate##*/}"
  if [[ ! -f "$file" ]]; then
    curl --fail --location --silent --show-error --retry 5 "https://repo.maven.apache.org/maven2/$coordinate" -o "$file.part"
    mv "$file.part" "$file"
  fi
  printf '%s  %s\n' "$digest" "$file" | shasum -a 256 --check --status
  if [[ "$file" == *junit-platform-console-standalone* ]]; then console=$file; fi
  deps="$deps:$file"
done < qa/junit-dependencies.lock
sources=()
while IFS= read -r file; do sources+=("$file"); done < <(find tests/acceptance tests/property tests/generators tests/oracle -name '*.java' | sort)
javac --release 21 -cp "$classpath$deps" -d "$output" "${sources[@]}"
reports="$output/junit-reports"
mkdir -p "$reports"
java -cp "$output:$classpath$deps" org.junit.platform.console.ConsoleLauncher execute \
  --scan-class-path "$output" --reports-dir "$reports" --fail-if-no-tests \
  --include-classname '.*(AcceptanceTest|LearningPipelineTest|Properties)' "${@:3}"
