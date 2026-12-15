#!/bin/sh
exec /data/data/com.termux/files/usr/bin/clang++ --target=aarch64-linux-android26 --sysroot=/data/data/com.termux/files/usr -resource-dir /data/data/com.termux/files/usr/lib/clang/21 -B/data/data/com.termux/files/usr/lib -I/data/data/com.termux/files/usr/include/aarch64-linux-android "$@"
