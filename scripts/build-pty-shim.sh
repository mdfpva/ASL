#!/usr/bin/env bash
# Build the PTY JNI shim for arm64-v8a using Termux clang.
# Usage: scripts/build-pty-shim.sh (run from the project root)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAVA_INCLUDE="${JAVA_HOME:-/data/data/com.termux/files/usr/lib/jvm/java-17-openjdk}/include"
OUT_DIR="$ROOT/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$OUT_DIR"

clang \
  --target=aarch64-linux-android26 \
  -shared -fPIC -O2 -Wall -Wextra -Werror \
  -I"$JAVA_INCLUDE" -I"$JAVA_INCLUDE/linux" \
  -o "$OUT_DIR/libpty_shim.so" \
  "$ROOT/app/src/main/cpp/pty_shim.c"

echo "OK: $OUT_DIR/libpty_shim.so"
file "$OUT_DIR/libpty_shim.so"
