#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

BUILD="$ROOT/build/plugin"
DEPS="$ROOT/build/deps/classpath"
MAVEN_VERSION="3.9.9"

if command -v mvn >/dev/null 2>&1; then
  MVN="$(command -v mvn)"
else
  MVN_HOME="$ROOT/build/tools/apache-maven-$MAVEN_VERSION"
  if [ ! -x "$MVN_HOME/bin/mvn" ]; then
    echo "Downloading Apache Maven $MAVEN_VERSION..."
    mkdir -p "$ROOT/build/tools"
    curl -fsSL --retry 3 --max-time 120 \
      "https://archive.apache.org/dist/maven/maven-3/$MAVEN_VERSION/binaries/apache-maven-$MAVEN_VERSION-bin.tar.gz" \
      | tar -xz -C "$ROOT/build/tools"
  fi
  MVN="$MVN_HOME/bin/mvn"
fi

rm -rf "$BUILD" "$DEPS"
mkdir -p "$BUILD/classes" "$DEPS" "$ROOT/dist"

echo "Resolving Paper API 1.20.4..."
"$MVN" -B -ntp -q -f "$ROOT/plugin/pom.xml" dependency:copy-dependencies \
  -DincludeScope=test -DoutputDirectory="$DEPS"

echo "Compiling plugin..."
find "$ROOT/shared/src/main/java" "$ROOT/plugin/src/main/java" -name '*.java' | sort > "$BUILD/sources.txt"
"$JAVAC" --release 17 -encoding UTF-8 -classpath "$DEPS/*" -d "$BUILD/classes" @"$BUILD/sources.txt"
cp -R "$ROOT/plugin/src/main/resources/." "$BUILD/classes/"
"$JAR" --create --file "$ROOT/dist/OwnerCraftMenu-Plugin.jar" -C "$BUILD/classes" .

echo "Built $ROOT/dist/OwnerCraftMenu-Plugin.jar"
