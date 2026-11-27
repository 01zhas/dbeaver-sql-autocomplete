#!/usr/bin/env bash
set -euo pipefail
: "${DBEAVER_DIR:?Set DBEAVER_DIR to a DBeaver installation}"
: "${ECJ_JAR:?Set ECJ_JAR to Eclipse ECJ 3.41 or later}"
cd "$(dirname "$0")"
output=$(mktemp -d)
trap 'python3 -c "import shutil,sys; shutil.rmtree(sys.argv[1])" "$output"' EXIT
mkdir -p "$output/classes" "$output/plugin/META-INF" build
classpath=$(find "$DBEAVER_DIR/plugins" -maxdepth 1 -name '*.jar' -print | paste -sd:)
java -jar "$ECJ_JAR" -21 -nowarn -cp "$classpath" -d "$output/classes" $(find src -name '*.java')
cp META-INF/MANIFEST.MF "$output/plugin/META-INF/"
cp plugin.xml "$output/plugin/"
cp -r "$output/classes/dev" "$output/plugin/"
python3 -c 'from pathlib import Path; Path("build/sql-ghost-text-experimental.jar").unlink(missing_ok=True)'
(cd "$output/plugin" && zip -qr "$OLDPWD/build/sql-ghost-text-experimental.jar" .)
