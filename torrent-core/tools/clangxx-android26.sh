#!/bin/sh
# aarch64-linux-android26 clang++: NDK when ANDROID_NDK set, else termux
if [ -n "${ANDROID_NDK:-}" ] && [ -x "$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang++" ]; then
  exec "$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang++" --target=aarch64-linux-android26 "$@"
fi
PREFIX="${TERMUX_PREFIX:-/data/data/com.termux/files/usr}"
RES=""
[ -d "$PREFIX/lib/clang/21" ] && RES="-resource-dir $PREFIX/lib/clang/21"
# RES word splitting is intentional
exec "$PREFIX/bin/clang++" --target=aarch64-linux-android26 --sysroot="$PREFIX" $RES -B"$PREFIX/lib" -I"$PREFIX/include/aarch64-linux-android" "$@"
