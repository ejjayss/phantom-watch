#!/bin/bash
# build torrent engine .so (aarch64-linux-android) into app jniLibs
# on device termux clang is linker, off device set ANDROID_NDK (or
# CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER / CC_* vars) to NDK clang
# TERMUX_PREFIX, CARGO_BUILD_JOBS, LLVM_STRIP, READELF, NM, PATCHELF override tools
set -eu
cd "$(dirname "$0")"
PROFILE="${1:-release}"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="${CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER:-$PWD/tools/clang-android26.sh}"
export CC_aarch64_linux_android="${CC_aarch64_linux_android:-$PWD/tools/clang-android26.sh}"
export CXX_aarch64_linux_android="${CXX_aarch64_linux_android:-$PWD/tools/clangxx-android26.sh}"
unset RUSTFLAGS || true

echo "== cargo build $PROFILE lib aarch64-linux-android"
CARGO_BUILD_JOBS="${CARGO_BUILD_JOBS:-3}" cargo build --profile "$PROFILE" --lib --target aarch64-linux-android

SO="target/aarch64-linux-android/$PROFILE/libtorrent_spike.so"
DEST="../app/src/main/jniLibs/arm64-v8a/libtorrent_spike.so"
mkdir -p "$(dirname "$DEST")"
cp "$SO" "$DEST"
"${LLVM_STRIP:-llvm-strip}" "$DEST"
"${PATCHELF:-patchelf}" --remove-rpath "$DEST" || true

echo "== readelf (must be only system libs, no RUNPATH)"
"${READELF:-readelf}" -d "$DEST" | grep -E "NEEDED|RUNPATH|RPATH|SONAME" || true
"${NM:-nm}" -D "$DEST" | grep Java_dev || true
ls -lh "$DEST"
