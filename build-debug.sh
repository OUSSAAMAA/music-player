#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
GRADLE_BIN="$HOME/.gradle/wrapper/dists/gradle-8.9-bin/90cnw93cvbtalezasaz0blq0a/gradle-8.9/bin/gradle"
export JAVA_HOME="/usr/lib/jvm/java-17-openjdk-amd64"
export ANDROID_HOME="$HOME/Android/Sdk"

echo "Building debug APK..."

JAVA_HOME=$JAVA_HOME ANDROID_HOME=$ANDROID_HOME "$GRADLE_BIN" \
  -p "$PROJECT_DIR" \
  :app:assembleDebug \
  --no-daemon

APK="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
echo ""
echo "APK: $APK ($(du -h "$APK" | cut -f1))"
