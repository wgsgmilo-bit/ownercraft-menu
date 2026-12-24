#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

BUILD="$ROOT/build/bedrock"
rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$ROOT/dist"

echo "Compiling Bedrock bridge..."
find "$ROOT/shared/src/main/java" "$ROOT/bedrock-bridge/src/main/java" -name '*.java' | sort > "$BUILD/sources.txt"
"$JAVAC" --release 17 -encoding UTF-8 -d "$BUILD/classes" @"$BUILD/sources.txt"
"$JAR" --create --file "$ROOT/dist/OwnerCraftMenu-BedrockBridge.jar" \
  --main-class com.ownercraft.bridge.OwnerBedrockBridge \
  -C "$BUILD/classes" .
echo "Built $ROOT/dist/OwnerCraftMenu-BedrockBridge.jar"

echo "Packing Bedrock behavior pack..."
rm -f "$ROOT/dist/OwnerCraftMenu-Bedrock.mcpack"
(cd "$ROOT/bedrock/OwnerCraftMenu_BP" && zip -q -r -X "$ROOT/dist/OwnerCraftMenu-Bedrock.mcpack" manifest.json scripts)
echo "Built $ROOT/dist/OwnerCraftMenu-Bedrock.mcpack"

(cd "$ROOT/dist" && sha256sum OwnerCraftMenu-BedrockBridge.jar OwnerCraftMenu-Bedrock.mcpack)
