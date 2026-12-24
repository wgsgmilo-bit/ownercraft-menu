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
  "$ROOT/bedrock-bridge/src/main/java/com/ownercraft/bridge/BedrockBridge.java" \
  "$ROOT/tests/src/com/ownercraft/tests/OwnerCraftTests.java"

"$JAVA" -cp "$BUILD/classes" com.ownercraft.tests.OwnerCraftTests

if ! command -v node >/dev/null 2>&1; then
  echo "Node.js is required for the Bedrock pack tests." >&2
  exit 1
fi

echo "Validating Bedrock pack and config files..."
node --check "$ROOT/bedrock/OwnerCraftMenu_BP/scripts/main.js"
node -e '
const fs = require("fs");
for (const file of process.argv.slice(1)) {
  JSON.parse(fs.readFileSync(file, "utf8"));
  console.log("PASS  valid JSON: " + file.split("/").slice(-2).join("/"));
}
' "$ROOT/bedrock/OwnerCraftMenu_BP/manifest.json" \
  "$ROOT/bedrock/config/permissions.json" \
  "$ROOT/bedrock/config/variables.json" \
  "$ROOT/bedrock/config/secrets.json.example"

node "$ROOT/tests/bedrock/pack_test.mjs"
