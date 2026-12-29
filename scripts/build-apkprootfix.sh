#!/usr/bin/env bash
# Build the Alpine apk-tools 3.x PRoot compatibility shim (musl, aarch64).
# The shim is self-contained and requires no guest sysroot/headers.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/src/main/assets/libapkprootfix.aarch64.so"
mkdir -p "$(dirname "$OUT")"

clang \
  --target=aarch64-linux-musl \
  -shared -fPIC -O2 -nostdlib \
  -fuse-ld=lld -Wl,-soname,libapkprootfix.so \
  -o "$OUT" "$ROOT/app/src/main/cpp/apkprootfix.c"

echo "OK: $OUT"
file "$OUT"
readelf -d "$OUT" | grep -E 'NEEDED|SONAME' || true
readelf -h "$OUT" | grep -E 'Machine|Class'
