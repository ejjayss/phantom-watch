#!/bin/bash
# build the torrent engine .so (aarch64-linux-android) into the app jniLibs.
# on device Termux clang is the linker; off device use an NDK clang wrapper
# with the same flags (see tools/clang-android26.sh).
set -eu
cd "$(dirname "$0")"
PROFILE="${1:-release}"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$PWD/tools/clang-android26.sh"
export CC_aarch64_linux_android="$PWD/tools/clang-android26.sh"
export CXX_aarch64_linux_android="$PWD/tools/clangxx-android26.sh"
unset RUSTFLAGS || true

echo "== cargo build $PROFILE lib aarch64-linux-android"
CARGO_BUILD_JOBS=3 cargo build --profile "$PROFILE" --lib --target aarch64-linux-android

SO="target/aarch64-linux-android/$PROFILE/libtorrent_spike.so"
DEST="../app/src/main/jniLibs/arm64-v8a/libtorrent_spike.so"
mkdir -p "$(dirname "$DEST")"
cp "$SO" "$DEST"
llvm-strip "$DEST"
patchelf --remove-rpath "$DEST" || true

echo "== readelf (must be only system libs, no RUNPATH)"
readelf -d "$DEST" | grep -E "NEEDED|RUNPATH|RPATH|SONAME" || true
nm -D "$DEST" | grep Java_dev || true
ls -lh "$DEST"
