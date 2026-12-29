#!/usr/bin/env bash
# MedBack build: no Gradle, no Android Studio. aapt2 + javac + d8 + zipalign + apksigner.
set -euo pipefail

SDK="${SDK:-/workspace/sdk}"
BT="$SDK/android-14"                 # build-tools 34
AJAR="$SDK/android-12/android.jar"   # platform 32
JAVA_HOME="${JAVA_HOME:-/workspace/jdk-17.0.21.1+2}"
VERSION_CODE="${VERSION_CODE:-5}"
VERSION_NAME="${VERSION_NAME:-0.4.1}"
KS="${KS:-/workspace/keys/medback.jks}"
KS_PASS="${KS_PASS:-medback2026}"
KS_ALIAS="${KS_ALIAS:-medback}"
XZ="libs/xz-1.9.jar"

cd "$(dirname "$0")"
rm -rf build
mkdir -p build/gen build/obj build/dex build/stage/lib/arm64-v8a dist

echo "== aapt2 compile"
"$BT/aapt2" compile --dir app/res -o build/res.zip

echo "== aapt2 link"
"$BT/aapt2" link -o build/base.apk \
  -I "$AJAR" \
  --manifest app/AndroidManifest.xml \
  -R build/res.zip \
  -A app/assets \
  --java build/gen \
  --min-sdk-version 24 --target-sdk-version 28 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  --auto-add-overlay

echo "== javac"
find app/src build/gen -name '*.java' > build/sources.txt
"$JAVA_HOME/bin/javac" -source 8 -target 8 \
  -bootclasspath "$AJAR:$BT/core-lambda-stubs.jar" \
  -classpath "$XZ" -encoding UTF-8 \
  -d build/obj @build/sources.txt 2> build/javac.log || { echo "JAVAC FAILED"; cat build/javac.log; exit 1; }
grep -v "bootstrap class path" build/javac.log || true

echo "== d8"
find build/obj -name '*.class' > build/classes.txt
"$BT/d8" --lib "$AJAR" --min-api 24 --release --output build/dex @build/classes.txt "$XZ"
test -f build/dex/classes.dex || { echo "NO DEX"; exit 1; }

echo "== package"
cp build/base.apk build/unsigned.apk
cp prebuilt/arm64-v8a/*.so build/stage/lib/arm64-v8a/
(cd build/stage && zip -q -r ../unsigned.apk lib)
(cd build && zip -q -j unsigned.apk dex/classes.dex)
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

echo "== sign"
if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")"
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KS" -alias "$KS_ALIAS" \
    -storepass "$KS_PASS" -keypass "$KS_PASS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=MedBack, O=Tahriyne, C=MA"
fi
"$BT/apksigner" sign --ks "$KS" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "dist/MedBack-$VERSION_NAME.apk" build/aligned.apk

"$BT/apksigner" verify --print-certs "dist/MedBack-$VERSION_NAME.apk" | head -4
ls -la dist/
