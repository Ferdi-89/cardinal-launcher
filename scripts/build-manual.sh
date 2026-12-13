#!/usr/bin/env bash
# Build APK debug tanpa Gradle (fallback bila Gradle tidak bisa unduh plugin).
# Butuh: JDK 17, Android SDK (platform 34 + build-tools 34.0.0), kotlinc 1.9.24.
# Env opsional: ANDROID_HOME (default ~/android-sdk), KOTLINC (default kotlinc di PATH)
set -euo pipefail
cd "$(dirname "$0")/.."

ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
BT="$ANDROID_HOME/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
KOTLINC="${KOTLINC:-kotlinc}"
OUT="app/build/outputs/apk/debug"
WORK="app/build/manual"
mkdir -p "$OUT" "$WORK"

"$BT/aapt2" compile --dir app/src/main/res -o "$WORK/res.zip"
# aapt2 manual butuh atribut package (Gradle/AGP menyuntikkannya dari namespace)
sed 's|<manifest |<manifest package="id.monarch.launcherapi" android:versionCode="1" android:versionName="1.0" |' \
  app/src/main/AndroidManifest.xml > "$WORK/AndroidManifest.xml"
"$BT/aapt2" link -o "$WORK/base.apk" -I "$ANDROID_JAR" \
  --manifest "$WORK/AndroidManifest.xml" \
  --min-sdk-version 26 --target-sdk-version 34 \
  "$WORK/res.zip"

"$KOTLINC" -cp "$ANDROID_JAR" -jvm-target 17 \
  -d "$WORK/classes.jar" \
  app/src/main/java/id/monarch/launcherapi/*.kt

STDLIB="$(dirname "$(command -v "$KOTLINC")")/../lib/kotlin-stdlib.jar"
mkdir -p "$WORK/dex"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$WORK/dex" \
  "$WORK/classes.jar" "$STDLIB"

cp "$WORK/base.apk" "$WORK/unsigned.apk"
(cd "$WORK/dex" && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"

if [ ! -f "$WORK/debug.keystore" ]; then
  keytool -genkeypair -keystore "$WORK/debug.keystore" -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$WORK/debug.keystore" --ks-pass pass:android \
  --out "$OUT/app-debug.apk" "$WORK/aligned.apk"
echo "APK: $OUT/app-debug.apk"
