#!/usr/bin/env bash
# Esegue test, lint e APK. Se JAVA_HOME non indica un JDK, cerca il 21 di Temurin.
set -euo pipefail
cd "$(dirname "$0")"
if [ ! -x "${JAVA_HOME:-}/bin/java" ]; then
  for jdk in "/c/Program Files/Eclipse Adoptium/jdk-21"*; do export JAVA_HOME="$jdk"; done
fi
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease "$@"

# Firma fuori da Gradle, che non sa usare lineage: è la prova, firmata dalla vecchia chiave, che fa accettare la nuova a chi ha già l'app.
KEYS="${CLASHPLANNER_KEYS:-$HOME/.android/clashplanner}"
UNSIGNED=app/build/outputs/apk/release/app-release-unsigned.apk
if [ ! -f "$KEYS/release.keystore" ]; then echo "Chiave di firma assente in $KEYS: APK non firmato in $UNSIGNED"; exit 0; fi
if command -v cygpath > /dev/null; then KEYS=$(cygpath -m "$KEYS"); JAVA_HOME=$(cygpath -w "$JAVA_HOME"); export JAVA_HOME; fi
SDK=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties | sed 's/\\\(.\)/\1/g' | tr '\\' '/')}
SIGNER=$(ls "$SDK"/build-tools/36.0.0/apksigner*  | head -1)
# Solo schema v3: da Android 13, il minimo richiesto, i precedenti non servono e pretenderebbero la vecchia chiave.
"$SIGNER" sign --ks "$KEYS/release.keystore" --ks-pass "file:$KEYS/password.txt" --lineage "$KEYS/lineage" --rotation-min-sdk-version 28 \
  --v1-signing-enabled false --v2-signing-enabled false --v4-signing-enabled false --out ClashPlanner.apk "$UNSIGNED"
