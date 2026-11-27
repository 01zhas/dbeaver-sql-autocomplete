#!/usr/bin/env bash
set -euo pipefail
: "${DBEAVER_DIR:?Set DBEAVER_DIR}"
: "${ECJ_JAR:?Set ECJ_JAR}"
: "${SQLITE_JAR:?Set SQLITE_JAR}"
cd "$(dirname "$0")"
./build.sh
output=$(mktemp -d)
trap 'python3 -c "import shutil,sys; shutil.rmtree(sys.argv[1])" "$output"' EXIT
classpath=$(find "$DBEAVER_DIR/plugins" -maxdepth 1 -name '*.jar' -print | paste -sd:)
classpath="build/sql-ghost-text-experimental.jar:$classpath:$SQLITE_JAR"
if [[ -n "${POSTGRES_JAR:-}" ]]; then classpath="$classpath:$POSTGRES_JAR"; fi
if [[ -n "${MYSQL_URL:-}" ]]; then
  : "${MYSQL_JDBC_JAR:?Set MYSQL_JDBC_JAR when MYSQL_URL is set}"
  classpath="$classpath:$MYSQL_JDBC_JAR"
fi
if [[ -n "${STARROCKS_URL:-}" ]]; then
  : "${STARROCKS_JDBC_JAR:?Set STARROCKS_JDBC_JAR to the MySQL JDBC driver when STARROCKS_URL is set}"
  classpath="$classpath:$STARROCKS_JDBC_JAR"
fi
java -jar "$ECJ_JAR" -21 -nowarn -cp "$classpath" -d "$output" tests/dev/sqlghost/*.java
for test in ContextTest StorageTest RankingTest CompletionCacheTest HistoryCompletionTest AliasSuggestionsTest SyntaxDialectTest; do
  java -cp "$output:$classpath" "dev.sqlghost.$test"
done
if [[ -n "${POSTGRES_URL:-}" ]]; then
  java -cp "$output:$classpath" dev.sqlghost.ColumnInspectorTest "$POSTGRES_URL"
  java -cp "$output:$classpath" dev.sqlghost.JoinTest "$POSTGRES_URL"
else
  java -cp "$output:$classpath" dev.sqlghost.ColumnInspectorTest
  java -cp "$output:$classpath" dev.sqlghost.JoinTest
fi

if [[ -n "${STARROCKS_URL:-}" ]]; then
  java -cp "$output:$classpath" dev.sqlghost.StarRocksTest
else
  printf '%s\n' 'StarRocks integration skipped (set STARROCKS_URL and STARROCKS_JDBC_JAR)'
fi

if [[ -n "${MYSQL_URL:-}" ]]; then
  java -cp "$output:$classpath" dev.sqlghost.MySqlTest
else
  printf '%s\n' 'MySQL integration skipped (set MYSQL_URL and MYSQL_JDBC_JAR)'
fi

if [[ "${SQL_GHOST_PERF:-0}" == 1 ]]; then
  java -cp "$output:$classpath" dev.sqlghost.PerformanceTest
fi

