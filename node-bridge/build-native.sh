#!/usr/bin/env bash
# Build the embedded-Node native libraries for the Rajesh Agent APK.
#
# Output (per ABI): ../app/src/main/jniLibs/<abi>/
#   libnode.so        prebuilt nodejs-mobile Node 18.20.4 (stripped copy)
#   libc++_shared.so  from the NDK (libnode.so depends on it)
#   libnodebridge.so  our JNI bridge (native/node_bridge.cpp)
#
# Usage:  ./build-native.sh                 # arm64-v8a only (recommended)
#         ABIS="arm64-v8a x86_64" ./build-native.sh
#         ABIS="arm64-v8a armeabi-v7a x86_64" ./build-native.sh
# Each extra ABI adds ~48-55 MB raw (~15 MB compressed) to the APK, so ship
# arm64-v8a only unless a real 32-bit/x86 device must be supported.
#
# Downloads (only if missing) go to ~/workspace/android-tools/:
#   nodejs-mobile-v18.20.4-android.zip  (official nodejs-mobile GitHub release)
#   android-ndk-r26d-linux.zip          (official Google NDK)
set -euo pipefail
cd "$(dirname "$0")"
TOOLS="${ANDROID_TOOLS:-$HOME/workspace/android-tools}"
ABIS="${ABIS:-arm64-v8a}"
API=26   # app minSdk
NODE_VER="v18.20.4"
NDK_VER="r26d"
mkdir -p "$TOOLS"

# ---- nodejs-mobile prebuilt libnode.so + headers ---------------------------
if [ ! -f "$TOOLS/nodejs-mobile/bin/arm64-v8a/libnode.so" ]; then
  echo "Downloading nodejs-mobile $NODE_VER ..."
  curl -sL -o "$TOOLS/nodejs-mobile-$NODE_VER-android.zip" \
    "https://github.com/nodejs-mobile/nodejs-mobile/releases/download/$NODE_VER/nodejs-mobile-$NODE_VER-android.zip"
  mkdir -p "$TOOLS/nodejs-mobile"
  unzip -q -o "$TOOLS/nodejs-mobile-$NODE_VER-android.zip" -d "$TOOLS/nodejs-mobile"
fi
# ---- Android NDK ------------------------------------------------------------
if [ -n "${NDK_DIR:-}" ]; then NDK="$NDK_DIR";
elif [ ! -x "$TOOLS/android-ndk-$NDK_VER/ndk-build" ]; then
  echo "Downloading Android NDK $NDK_VER (~640 MB) ..."
  curl -sL -o "$TOOLS/android-ndk-$NDK_VER-linux.zip" \
    "https://dl.google.com/android/repository/android-ndk-$NDK_VER-linux.zip"
  unzip -q -o "$TOOLS/android-ndk-$NDK_VER-linux.zip" -d "$TOOLS"
fi
NDK="${NDK:-$TOOLS/android-ndk-$NDK_VER}"
LLVM="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
SYSROOT_LIB="$LLVM/sysroot/usr/lib"

for abi in $ABIS; do
  case "$abi" in
    arm64-v8a)   target="aarch64-linux-android$API";    stl_dir="aarch64-linux-android" ;;
    armeabi-v7a) target="armv7a-linux-androideabi$API"; stl_dir="arm-linux-androideabi" ;;
    x86_64)      target="x86_64-linux-android$API";     stl_dir="x86_64-linux-android" ;;
    *) echo "Unknown ABI: $abi" >&2; exit 1 ;;
  esac
  out="../app/src/main/jniLibs/$abi"
  mkdir -p "$out"
  echo "== $abi ($target) -> $out"

  "$LLVM/bin/clang++" --target="$target" -std=c++17 -O2 -fPIC -shared \
    -I"$TOOLS/nodejs-mobile/include" -I"$TOOLS/nodejs-mobile/include/node" \
    native/node_bridge.cpp \
    -L"$TOOLS/nodejs-mobile/bin/$abi" -lnode -llog \
    -Wl,-soname,libnodebridge.so \
    -o "$out/libnodebridge.so"
  "$LLVM/bin/llvm-strip" --strip-all "$out/libnodebridge.so"

  cp "$TOOLS/nodejs-mobile/bin/$abi/libnode.so" "$out/libnode.so"
  "$LLVM/bin/llvm-strip" --strip-all "$out/libnode.so"   # 60 MB -> 48 MB (arm64)
  cp "$SYSROOT_LIB/$stl_dir/libc++_shared.so" "$out/libc++_shared.so"
  chmod 755 "$out"/*.so
  ls -lh "$out"
  file "$out"/*.so
done
echo "Done. jniLibs are in ../app/src/main/jniLibs/ (see README.md for APK packaging)."
