#!/bin/sh
# builds libffmpeg_audio.so from pinned FFmpeg source (ac3, eac3, dts, truehd decoders only)
# plus app/src/main/cpp/ffmpeg_audio.c. same clang wrapper as torrent-core, so it works
# in termux and with ANDROID_NDK. output is arm64 only
set -eu
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/.tmp/ffbuild"
FF="$SRC/ffmpeg-8.0"
VER="8.0"
DEST="$ROOT/app/src/main/jniLibs/arm64-v8a/libffmpeg_audio.so"
CC="$ROOT/torrent-core/tools/clang-android26.sh"
JOBS="${JOBS:-4}"

mkdir -p "$SRC"
if [ ! -d "$FF" ]; then
  echo "== fetch ffmpeg $VER"
  curl -sSL -o "$SRC/ffmpeg.tar.xz" "https://ffmpeg.org/releases/ffmpeg-$VER.tar.xz"
  tar xf "$SRC/ffmpeg.tar.xz" -C "$SRC"
fi

echo "== configure"
mkdir -p "$SRC/build"
cd "$SRC/build"
if [ ! -f config.h ]; then
  "$FF/configure" --prefix="$SRC/out" --target-os=android --arch=aarch64 --cpu=armv8-a \
    --enable-cross-compile --cc="$CC" --cxx="$CC" --ld="$CC" --ar=llvm-ar --ranlib=llvm-ranlib \
    --nm=llvm-nm --strip=llvm-strip --disable-autodetect --disable-everything --disable-programs \
    --disable-doc --disable-avdevice --disable-avformat --disable-avfilter --disable-network \
    --disable-iconv --enable-swresample --enable-decoder=ac3 --enable-decoder=eac3 \
    --enable-decoder=dca --enable-decoder=mlp --enable-decoder=truehd \
    --enable-parser=ac3 --enable-parser=dca --enable-parser=mlp \
    --extra-cflags="-O2 -fPIC -I$FF/libavcodec" --enable-pic --disable-asm > "$SRC/configure.log" 2>&1
fi

echo "== make"
make -j"$JOBS" > "$SRC/make.log" 2>&1

echo "== link libffmpeg_audio.so"
cd "$ROOT"
"$CC" -shared -O2 -fPIC -o "$DEST" \
  -I"$FF" \
  app/src/main/cpp/ffmpeg_audio.c \
  -Wl,--whole-archive "$SRC/build/libavcodec/libavcodec.a" "$SRC/build/libswresample/libswresample.a" -Wl,--no-whole-archive \
  "$SRC/build/libavutil/libavutil.a" \
  -lm -ldl -Wl,--gc-sections -Wl,--exclude-libs,ALL
"${LLVM_STRIP:-llvm-strip}" --strip-unneeded "$DEST"
"${PATCHELF:-patchelf}" --remove-rpath "$DEST" || true
"${READELF:-llvm-readelf}" -d "$DEST" | grep -E "NEEDED|RUNPATH|RPATH" || true
"${NM:-llvm-nm}" -D --defined-only "$DEST" | grep Java_dev || true
ls -lh "$DEST"
