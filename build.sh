#!/usr/bin/env bash
# Esegue test, lint e APK. Se JAVA_HOME non indica un JDK, cerca il 21 di Temurin.
set -euo pipefail
cd "$(dirname "$0")"
if [ ! -x "${JAVA_HOME:-}/bin/java" ]; then
  for jdk in "/c/Program Files/Eclipse Adoptium/jdk-21"*; do export JAVA_HOME="$jdk"; done
fi
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease "$@"
cp app/build/outputs/apk/release/app-release.apk ClashPlanner.apk
