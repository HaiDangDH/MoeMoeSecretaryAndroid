#!/usr/bin/env bash
# Build APK phát hành. Cần: JDK 17+, Android SDK (ANDROID_HOME), keystore.properties (tuỳ chọn, xem README).
set -euo pipefail
cd "$(dirname "$0")"
if [ ! -x ./gradlew ]; then
  echo "Chưa có ./gradlew. Chạy một lần: gradle wrapper --gradle-version 8.10.2" >&2
  exit 1
fi
./gradlew :core:test :data:testDebugUnitTest :overlay:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease
mkdir -p dist
cp app/build/outputs/apk/release/*.apk dist/
echo "Xong. APK nằm trong thư mục dist/"
