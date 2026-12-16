#!/usr/bin/env bash
# CI: fetch/build every binary that is not committed to the public repo.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_TOOLS="${RUNNER_TEMP:-/tmp}/android-tools"; mkdir -p "$ANDROID_TOOLS"
# Native libs: libnode.so (nodejs-mobile) + libnodebridge.so (compiled) + libc++_shared
# NOTE: invoke via bash, not ./script — files pushed through the GitHub connector
# lose their executable bit (mode 100644), so ./script fails in CI with
# "Permission denied" (exit 126).
bash ./node-bridge/build-native.sh
# WhatsApp bridge JS bundle
(cd node-bridge/js && npm install --legacy-peer-deps --ignore-scripts --omit=dev)
bash ./node-bridge/prune-node-modules.sh
bash ./node-bridge/pack-assets.sh
# TensorFlow Lite (background removal)
mkdir -p libs /tmp/tflite && cd /tmp/tflite
curl -sL -o tflite.aar https://repo1.maven.org/maven2/org/tensorflow/tensorflow-lite/2.14.0/tensorflow-lite-2.14.0.aar
curl -sL -o tflite-api.aar https://repo1.maven.org/maven2/org/tensorflow/tensorflow-lite-api/2.14.0/tensorflow-lite-api-2.14.0.aar
unzip -q -o tflite.aar && cp classes.jar "$OLDPWD/libs/tensorflow-lite.jar"
mkdir -p "$OLDPWD/app/src/main/jniLibs/arm64-v8a"
cp jni/arm64-v8a/libtensorflowlite_jni.so "$OLDPWD/app/src/main/jniLibs/arm64-v8a/"
unzip -q -o tflite-api.aar -d api && cp api/classes.jar "$OLDPWD/libs/tensorflow-lite-api.jar"
cd "$OLDPWD"
# U2NetP background-removal model (standard TFLite ops; MediaPipe selfie
# segmenter needs its Convolution2DTransposeBias custom op, absent in plain TFLite)
curl -sL -o app/src/main/assets/u2netp.tflite \
  https://huggingface.co/abhimanyu666/u2nettflite/resolve/main/u2netp.tflite
echo "558136589a47e97f53944ac3f65ba56f4efb5f6bae8e92b573e7c463d20fdb58  app/src/main/assets/u2netp.tflite" | sha256sum -c -
ls -lh app/src/main/assets/ app/src/main/jniLibs/arm64-v8a/ libs/
