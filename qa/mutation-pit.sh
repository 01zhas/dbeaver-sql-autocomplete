#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

stage="$(mktemp -d)"
trap 'python3 -c "from pathlib import Path; import shutil,sys; shutil.rmtree(Path(sys.argv[1]))" "$stage"' EXIT
mkdir -p "$stage/src/"{main,test}"/java/dev/sqlghost"
cp tests/mutation/pit-pom.xml "$stage/pom.xml"
cp src/dev/sqlghost/{PredictionMath,RankingConfig}.java "$stage/src/main/java/dev/sqlghost/"
cp tests/dev/sqlghost/PredictionMathTest.java tests/mutation/PitPredictionTest.java "$stage/src/test/java/dev/sqlghost/"

mvn --batch-mode --no-transfer-progress --file "$stage/pom.xml" \
  "-Dpit.reports.directory=$PWD/test-results/pit" \
  test-compile org.pitest:pitest-maven:1.17.4:mutationCoverage
