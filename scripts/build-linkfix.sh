#!/usr/bin/env bash
# Build the hard-link compatibility library (LD_PRELOAD) for glibc distros
# (Ubuntu/Debian) from app/src/main/cpp/linkfix.c.
#
# Requires the guest glibc headers (libc6-dev + linux-libc-dev). By default,
# uses the headers extracted to ~/.cache/asl/debian-test/opt/devroot.
# You can create the same directory from any Debian/Ubuntu rootfs:
#   apt-get download libc6-dev linux-libc-dev
#   mkdir -p /opt/devroot
#   for f in libc6-dev*.deb linux-libc-dev*.deb; do dpkg-deb -x "$f" /opt/devroot; done
#
# Usage: GLIBC_DEV_ROOT=/path/to/devroot bash scripts/build-linkfix.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEV_ROOT="${GLIBC_DEV_ROOT:-$HOME/.cache/asl/debian-test/opt/devroot}"
OUT="$ROOT/app/src/main/assets/liblinkfix.aarch64.so"
mkdir -p "$(dirname "$OUT")"

clang \
  --target=aarch64-linux-gnu \
  -shared -fPIC -O2 -nostdlib \
  -isystem "$DEV_ROOT/usr/include" \
  -isystem "$DEV_ROOT/usr/include/aarch64-linux-gnu" \
  -fuse-ld=lld -Wl,-soname,liblinkfix.so \
  -o "$OUT" "$ROOT/app/src/main/cpp/linkfix.c"

echo "OK: $OUT"
file "$OUT"
readelf -h "$OUT" | grep -E 'Machine|Class'
readelf -d "$OUT" | grep -E 'NEEDED|SONAME' || true
