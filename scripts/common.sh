#!/usr/bin/env bash
# Shared helpers. Callers set their own shell options.

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  JAVA="$JAVA_HOME/bin/java"
  JAVAC="$JAVA_HOME/bin/javac"
  JAR="$JAVA_HOME/bin/jar"
  KEYTOOL="$JAVA_HOME/bin/keytool"
else
  JAVA=java
  JAVAC=javac
  JAR=jar
  KEYTOOL=keytool
fi

find_android_home() {
  local candidate
  for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk" "/tmp/android-sdk"; do
    if [ -n "$candidate" ] && [ -d "$candidate/platforms/android-35" ] && [ -d "$candidate/build-tools/35.0.0" ]; then
      printf '%s' "$candidate"
      return 0
    fi
  done
  return 1
}
