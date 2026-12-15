#!/usr/bin/env bash
# CI: fetch/build every binary that is not committed to the public repo.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_TOOLS="${RUNNER_TEMP:-/tmp}/android-tools"; mkdir -p "$ANDROID_TOOLS"
# Native libs: libnode.so (nodejs-mobile) + libnodebridge.so (compiled) + libc++_shared
./node-bridge/build-native.sh
# WhatsApp bridge JS bundle
(cd node-bridge/js && npm install --legacy-peer-deps --ignore-scripts --omit=dev)
./node-bridge/prune-node-modules.sh
./node-bridge/pack-assets.sh
# TensorFlow Lite (background removal)
mkdir -p libs /tmp/tflite && cd /tmp/tflite
curl -sL -o tflite.aar https://repo1.maven.org/maven2/org/tensorflow/tensorflow-lite/2.14.0/tensorflow-lite-2.14.0.aar
curl -sL -o tflite-api.aar https://repo1.maven.org/maven2/org/tensorflow/tensorflow-lite-api/2.14.0/tensorflow-lite-api-2.14.0.aar
unzip -q -o tflite.aar && cp classes.jar "$OLDPWD/libs/tensorflow-lite.jar"
mkdir -p "$OLDPWD/app/src/main/jniLibs/arm64-v8a"
cp jni/arm64-v8a/libtensorflowlite_jni.so "$OLDPWD/app/src/main/jniLibs/arm64-v8a/"
unzip -q -o tflite-api.aar -d api && cp api/classes.jar "$OLDPWD/libs/tensorflow-lite-api.jar"
cd "$OLDPWD"
# Selfie segmentation model
curl -sL -o app/src/main/assets/selfie_segmenter.tflite \
  https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_segmenter/float16/latest/selfie_segmenter.tflite
ls -lh app/src/main/assets/ app/src/main/jniLibs/arm64-v8a/ libs/
