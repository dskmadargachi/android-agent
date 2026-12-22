#!/usr/bin/env bash
# Build Android Agent APK without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner
# Local: uses ~/workspace/android-tools if present. CI: uses ANDROID_HOME + JAVA_HOME.
# Signing: KEYSTORE_PATH / KEYSTORE_PASS / KEY_ALIAS / KEY_PASS env (GitHub Secrets in CI).
# Local fallback: ./therajesh-agent.keystore with KEYSTORE_PASS env. The keystore itself
# is NEVER committed to the public repo.
set -euo pipefail
cd "$(dirname "$0")"
VERSION_NAME="$(tr -d ' \n' < version.txt)"
VERSION_CODE="$(tr -d ' \n' < version-code.txt)"
TOOLS="${ANDROID_TOOLS:-$HOME/workspace/android-tools}"
if [ -d "$TOOLS/jdk" ]; then export JAVA_HOME="$TOOLS/jdk"; fi
export PATH="${JAVA_HOME:-}/bin:$PATH"
if [ -d "$TOOLS/sdk/build-tools/34.0.0" ]; then
  BT="$TOOLS/sdk/build-tools/34.0.0"; ANDROID_JAR="$TOOLS/sdk/platforms/android-34/android.jar"
else
  BT="${ANDROID_HOME:?ANDROID_HOME not set}/build-tools/34.0.0"
  ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
fi
# Unified shop icon A: PNGs ship as .b64 text, decode before aapt2
for f in app/src/main/res/mipmap-*/ic_launcher.png.b64 app/src/main/res/drawable-*/ic_launcher.png.b64 app/src/main/res/drawable-*/ic_launcher_foreground.png.b64; do
  [ -f "$f" ] && base64 -d "$f" > "${f%.b64}"
done
OUT=build
rm -rf "$OUT" && mkdir -p "$OUT/res" "$OUT/classes" "$OUT/gen"
"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java "$OUT/gen" --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" -A app/src/main/assets "$OUT/res.zip"
find app/src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -classpath "$ANDROID_JAR:libs/tensorflow-lite.jar:libs/tensorflow-lite-api.jar" \
  -d "$OUT/classes" @"$OUT/sources.txt"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT" \
  $(find "$OUT/classes" -name '*.class') libs/tensorflow-lite.jar libs/tensorflow-lite-api.jar
cd "$OUT" && zip -q unsigned.apk classes.dex && cd ..
mkdir -p "$OUT/lib/arm64-v8a" && cp app/src/main/jniLibs/arm64-v8a/*.so "$OUT/lib/arm64-v8a/"
cd "$OUT" && zip -q -r unsigned.apk lib && cd ..
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
KS="${KEYSTORE_PATH:-therajesh-agent.keystore}"
if [ ! -f "$KS" ]; then
  echo "Signing keystore not found: $KS" >&2
  echo "CI: add GitHub Secrets ANDROID_KEYSTORE_BASE64, KEYSTORE_PASS, KEY_ALIAS, KEY_PASS." >&2
  exit 1
fi
: "${KEYSTORE_PASS:?Set KEYSTORE_PASS (GitHub Secret in CI)}"
"$BT/apksigner" sign --ks "$KS" --ks-key-alias "${KEY_ALIAS:-therajeshagent}" \
  --ks-pass "pass:$KEYSTORE_PASS" --key-pass "pass:${KEY_PASS:-$KEYSTORE_PASS}" \
  --out therajesh-agent.apk "$OUT/aligned.apk"
"$BT/apksigner" verify therajesh-agent.apk
"$BT/aapt2" dump badging therajesh-agent.apk | head -3
ls -lh therajesh-agent.apk
