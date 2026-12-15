#!/usr/bin/env bash
# Build AppLock APK without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
# Env:
#   ANDROID_HOME (default: /home/z/my-project/opt/android-sdk)
#   JAVA_HOME    (default: first jdk-17* in /home/z/my-project/opt)
#   KS_PASS      (default: applock2026)
set -euo pipefail

PROJ="$(cd "$(dirname "$0")" && pwd)"
OUT="$PROJ/build"
ANDROID_HOME="${ANDROID_HOME:-/home/z/my-project/opt/android-sdk}"
JAVA_HOME="${JAVA_HOME:-$(ls -d /home/z/my-project/opt/jdk-17* 2>/dev/null | head -1)}"
BT="$ANDROID_HOME/build-tools/34.0.0"
PLATFORM="$ANDROID_HOME/platforms/android-34/android.jar"
KS_PASS="${KS_PASS:-applock2026}"
KS="$PROJ/keystore/applock.keystore"
VC=6
VN=1.1.4

export PATH="$JAVA_HOME/bin:$PATH"
export JAVA_HOME

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "[1/6] aapt2 compile"
"$BT/aapt2" compile --dir "$PROJ/res" -o "$OUT/res.zip"

echo "[2/6] aapt2 link"
"$BT/aapt2" link -o "$OUT/base.apk" \
  -I "$PLATFORM" \
  --manifest "$PROJ/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VC" --version-name "$VN" \
  "$OUT/res.zip"

echo "[3/6] javac"
find "$PROJ/src" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
# android.jar on the classpath (not as bootclasspath): javac needs the JDK's
# LambdaMetafactory for lambdas; d8 desugars the invokedynamic calls afterwards.
if ! javac -source 1.8 -target 1.8 -encoding UTF-8 -nowarn \
    -classpath "$PLATFORM" \
    -d "$OUT/classes" \
    @"$OUT/sources.txt" > "$OUT/javac.log" 2>&1; then
  grep -E "error" "$OUT/javac.log" | head -20
  exit 1
fi

echo "[4/6] d8"
"$BT/d8" --release --min-api 26 --lib "$PLATFORM" \
  --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "[5/6] package + zipalign"
(cd "$OUT/dex" && zip -q -j "$OUT/base.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/base.apk" "$OUT/aligned.apk"

echo "[6/6] apksigner"
"$BT/apksigner" sign --ks "$KS" --ks-key-alias applock \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$PROJ/AppLock-$VN.apk" "$OUT/aligned.apk"

"$BT/apksigner" verify --print-certs "$PROJ/AppLock-$VN.apk" | head -3
echo "BUILD OK -> $PROJ/AppLock-$VN.apk"
