#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

if ! ANDROID_HOME="$(find_android_home)"; then
  echo "Android SDK 35 not found. Set ANDROID_HOME and install:" >&2
  echo "  sdkmanager \"platforms;android-35\" \"build-tools;35.0.0\"" >&2
  exit 1
fi
export ANDROID_HOME

BUILD_TOOLS="$ANDROID_HOME/build-tools/35.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
BUILD="$ROOT/build/android"

rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$ROOT/dist"

echo "Compiling Android resources..."
"$BUILD_TOOLS/aapt2" compile --dir "$ROOT/android/res" -o "$BUILD/res.zip"
"$BUILD_TOOLS/aapt2" link \
  -o "$BUILD/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/android/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  "$BUILD/res.zip"

echo "Compiling Java sources..."
find "$ROOT/shared/src/main/java" "$ROOT/client/src/main/java" "$ROOT/android/src/main/java" "$BUILD/gen" \
  -name '*.java' | sort > "$BUILD/sources.txt"
"$JAVAC" --release 8 -encoding UTF-8 -classpath "$ANDROID_JAR" -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "Building classes.dex..."
find "$BUILD/classes" -name '*.class' | sort > "$BUILD/classlist.txt"
"$BUILD_TOOLS/d8" --release --min-api 26 --lib "$ANDROID_JAR" --output "$BUILD/dex" @"$BUILD/classlist.txt"

cp "$BUILD/base.apk" "$BUILD/unaligned.apk"
(cd "$BUILD/dex" && zip -q -u "$BUILD/unaligned.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk"

KEYSTORE="$ROOT/build/ownercraft.keystore"
if [ ! -f "$KEYSTORE" ]; then
  echo "Creating a self-signed build key..."
  "$KEYTOOL" -genkeypair -noprompt \
    -keystore "$KEYSTORE" \
    -storepass ownercraft -keypass ownercraft \
    -alias ownercraft -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=OwnerCraft Menu,O=OwnerCraft,C=US" >/dev/null 2>&1
fi

"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias ownercraft \
  --ks-pass pass:ownercraft \
  --key-pass pass:ownercraft \
  --min-sdk-version 26 \
  --v4-signing-enabled false \
  --out "$ROOT/dist/OwnerCraftMenu.apk" \
  "$BUILD/aligned.apk"
rm -f "$ROOT/dist/OwnerCraftMenu.apk.idsig"

"$BUILD_TOOLS/apksigner" verify "$ROOT/dist/OwnerCraftMenu.apk"
"$BUILD_TOOLS/aapt2" dump badging "$ROOT/dist/OwnerCraftMenu.apk" | grep -E "^(package|sdkVersion|targetSdkVersion|application-label|launchable-activity|uses-permission)" || true

echo "Built $ROOT/dist/OwnerCraftMenu.apk"
(cd "$ROOT/dist" && sha256sum OwnerCraftMenu.apk)
