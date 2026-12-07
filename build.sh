#!/usr/bin/env bash
set -euo pipefail
plugins=${DBEAVER_PLUGIN_DIR:-${DBEAVER_DIR:+$DBEAVER_DIR/plugins}}
: "${plugins:?Set DBEAVER_PLUGIN_DIR to DBeaver/Eclipse library jars, or DBEAVER_DIR to an installation}"
cd "$(dirname "$0")"
bash packaging/fetch-dependencies.sh "$@"
libraries=()
while read -r checksum artifact; do
  artifact=${artifact%$'\r'}
  libraries+=("build/dependencies/${artifact##*/}")
done < packaging/dependencies.lock
sep=:
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) sep=";" ;; esac
printf -v library_classpath "$sep%s" "${libraries[@]}"
output=$(mktemp -d)
trap 'python3 -c "import shutil,sys; shutil.rmtree(sys.argv[1])" "$output"' EXIT
mkdir -p "$output/classes" "$output/plugin/META-INF" build
classpath="$plugins/*$library_classpath"
if [[ -n "${ECJ_JAR:-}" ]]; then
  classpath=$(find "$plugins" -maxdepth 1 -name '*.jar' -print | paste -s -d "$sep" -)$library_classpath
  java -jar "$ECJ_JAR" -21 -nowarn -cp "$classpath" -d "$output/classes" src/dev/sqlghost/*.java
else
  javac --release 21 -cp "$classpath" -d "$output/classes" src/dev/sqlghost/*.java
fi
cp META-INF/MANIFEST.MF "$output/plugin/META-INF/"
cp plugin.xml "$output/plugin/"
mkdir -p "$output/plugin/lib"
cp "${libraries[@]}" "$output/plugin/lib/"
cp -R packaging/licenses "$output/plugin/"
cp -r "$output/classes/dev" "$output/plugin/"
cp -R resources/. "$output/plugin/"

jar --create --file build/sql-ghost-text-experimental.jar --no-manifest -C "$output/plugin" .
