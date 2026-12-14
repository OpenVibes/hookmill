#!/usr/bin/env bash
# Build the Hookmill Android app.
#   ./build.sh test      JVM unit tests
#   ./build.sh debug     debug APK (test hooks on)  -> dist/Hookmill-<ver>-debug.apk
#   ./build.sh release   tests + signed release APK -> dist/Hookmill-<ver>.apk
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-$HOME/.local/opt/jdk-21}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export GRADLE_USER_HOME="$PWD/.gradle-home"       # caches live in the project folder
export ANDROID_SDK_ROOT="$ANDROID_HOME"          # AGP reads the SDK from the environment: no local.properties with a home path
GRADLE="${GRADLE:-$HOME/.local/opt/gradle-8.11.1/bin/gradle}"
[ -x "$GRADLE" ] || GRADLE=./gradlew
VERSION=$(sed -n 's/.*versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
mkdir -p dist
case "${1:-}" in
  test)    "$GRADLE" --no-daemon -q :app:testDebugUnitTest && echo "unit tests passed" ;;
  debug)   "$GRADLE" --no-daemon -q :app:assembleDebug
           cp app/build/outputs/apk/debug/app-debug.apk "dist/Hookmill-$VERSION-debug.apk"
           echo "dist/Hookmill-$VERSION-debug.apk" ;;
  release) [ -f keystore/keystore.properties ] || { echo "missing keystore/keystore.properties"; exit 1; }
           "$GRADLE" --no-daemon -q :app:testDebugUnitTest :app:assembleRelease
           cp app/build/outputs/apk/release/app-release.apk "dist/Hookmill-$VERSION.apk"
           "$ANDROID_HOME/build-tools/35.0.0/apksigner" verify "dist/Hookmill-$VERSION.apk"
           echo "dist/Hookmill-$VERSION.apk" ;;
  *) echo "usage: $0 test|debug|release"; exit 2 ;;
esac
