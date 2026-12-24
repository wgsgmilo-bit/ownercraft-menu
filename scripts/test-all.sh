#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

BUILD="$ROOT/build/tests"
rm -rf "$BUILD"
mkdir -p "$BUILD/classes"

"$JAVAC" --release 17 -encoding UTF-8 -d "$BUILD/classes" \
  "$ROOT/shared/src/main/java/com/ownercraft/shared/MiniJson.java" \
  "$ROOT/client/src/main/java/com/ownercraft/client/OwnerClient.java" \
  "$ROOT/plugin/src/main/java/com/ownercraft/plugin/HackExecutor.java" \
  "$ROOT/plugin/src/main/java/com/ownercraft/plugin/OwnerHttpServer.java" \
  "$ROOT/tests/src/com/ownercraft/tests/OwnerCraftTests.java"

"$JAVA" -cp "$BUILD/classes" com.ownercraft.tests.OwnerCraftTests
