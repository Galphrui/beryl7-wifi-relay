#!/bin/bash
# Build the 统一管理台 Android APK without Gradle (aapt2 + javac + d8 + zipalign + apksigner).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}"
BT_VERSION="${BUILD_TOOLS_VERSION:-36.0.0}"
BT="$SDK/build-tools/$BT_VERSION"
PLATFORM="${PLATFORM_VERSION:-android-34}"
ANDROID_JAR="$SDK/platforms/$PLATFORM/android.jar"
if [ -z "${JAVA_HOME:-}" ]; then
  if [ -x "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/javac" ]; then
    JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
  else
    JAVA_HOME="$(/usr/libexec/java_home)"
  fi
fi
JAVAC="$JAVA_HOME/bin/javac"
JAR="$JAVA_HOME/bin/jar"
KEYTOOL="$JAVA_HOME/bin/keytool"
export PATH="$JAVA_HOME/bin:$PATH"

KS_PASS="${KS_PASS:-mmtportal2026}"
KS="$ROOT/keystore/mmt-release.jks"
VERSION_CODE="${VERSION_CODE:-10}"
VERSION_NAME="${VERSION_NAME:-2.8}"
DEBUG_MODE="${DEBUG_MODE:-0}"

BUILD="$ROOT/build"
rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$ROOT/dist" "$ROOT/keystore"

echo "==> aapt2 compile"
"$BT/aapt2" compile --dir "$ROOT/app/res" -o "$BUILD/res.zip"

echo "==> aapt2 link"
LINK_EXTRA=()
if [ "$DEBUG_MODE" = "1" ]; then
  LINK_EXTRA+=(--debug-mode)
fi
"$BT/aapt2" link \
  -o "$BUILD/app-unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/app/AndroidManifest.xml" \
  -R "$BUILD/res.zip" \
  --java "$BUILD/gen" \
  --min-sdk-version 24 \
  --target-sdk-version 34 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  --auto-add-overlay \
  ${LINK_EXTRA[@]+"${LINK_EXTRA[@]}"}

echo "==> javac"
find "$ROOT/app/java" "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
"$JAVAC" -source 8 -target 8 -encoding UTF-8 -Xlint:-options \
  -bootclasspath "$ANDROID_JAR" -classpath "$ANDROID_JAR" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "==> d8"
"$JAR" cf "$BUILD/classes.jar" -C "$BUILD/classes" .
"$BT/d8" --lib "$ANDROID_JAR" --min-api 24 --output "$BUILD/dex" "$BUILD/classes.jar"
(cd "$BUILD/dex" && /usr/bin/zip -q -u "$BUILD/app-unsigned.apk" classes.dex)

echo "==> zipalign"
"$BT/zipalign" -f 4 "$BUILD/app-unsigned.apk" "$BUILD/app-aligned.apk"

if [ ! -f "$KS" ]; then
  echo "==> generate keystore"
  "$KEYTOOL" -genkeypair -keystore "$KS" -alias mmt -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=RalphRong, OU=MMT, O=Personal, L=Home, C=CN" >/dev/null 2>&1
fi

if [ "$DEBUG_MODE" = "1" ]; then
  OUT="$ROOT/dist/MMT-Portal-v${VERSION_NAME}-debug.apk"
else
  OUT="$ROOT/dist/MMT-Portal-v${VERSION_NAME}.apk"
fi

echo "==> apksigner sign"
"$BT/apksigner" sign \
  --ks "$KS" --ks-key-alias mmt \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --min-sdk-version 21 \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$OUT" "$BUILD/app-aligned.apk"

echo "==> verify"
"$BT/apksigner" verify --verbose "$OUT" | head -8
"$BT/aapt2" dump badging "$OUT" | grep -E "^package:|^application-label:|^launchable-activity:|^sdkVersion:|^targetSdkVersion:" | head -8
ls -lh "$OUT"
