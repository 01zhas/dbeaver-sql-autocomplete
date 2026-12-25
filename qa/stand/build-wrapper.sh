#!/usr/bin/env bash
# The StarRocks JDBC driver is not on Maven Central (#104). This builds a stand-in: the MySQL driver plus a class
# com.starrocks.cj.jdbc.Driver that reports catalog default_catalog and one schema per database, like the real one does.
set -euo pipefail
RIG=${RIG:-/tmp/sqlghost-stand}
out=$RIG/drv/drivers/maven/maven-central/com.starrocks; mkdir -p "$out" "$RIG/wrap"
jar=$out/starrocks-connector-j-1.1.2.jar
curl -fsSL -o "$jar" https://repo1.maven.org/maven2/com/mysql/mysql-connector-j/8.2.0/mysql-connector-j-8.2.0.jar
mkdir -p "$RIG/wrap/src/com/starrocks/cj/jdbc" "$RIG/wrap/out"
cp "$(dirname "$0")/wrapper/Driver.java" "$RIG/wrap/src/com/starrocks/cj/jdbc/"
javac -cp "$jar" -d "$RIG/wrap/out" "$RIG/wrap/src/com/starrocks/cj/jdbc/Driver.java"
(cd "$RIG/wrap/out" && jar uf "$jar" com/starrocks/cj/jdbc/Driver.class)
echo "built $jar"
