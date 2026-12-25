#!/usr/bin/env bash
# Compila a libraria de compatibilidade de hard links (LD_PRELOAD) para
# distros glibc (Ubuntu/Debian) a partir de app/src/main/cpp/linkfix.c.
#
# Precisa dos headers da glibc do guest (libc6-dev + linux-libc-dev). Por
# omissão usa os extraídos em ~/.cache/wslandroid/debian-test/opt/devroot;
# podes gerar o mesmo a partir de qualquer rootfs Debian/Ubuntu:
#   apt-get download libc6-dev linux-libc-dev
#   mkdir -p /opt/devroot
#   for f in libc6-dev*.deb linux-libc-dev*.deb; do dpkg-deb -x "$f" /opt/devroot; done
#
# Uso: GLIBC_DEV_ROOT=/caminho/para/devroot bash scripts/build-linkfix.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEV_ROOT="${GLIBC_DEV_ROOT:-$HOME/.cache/wslandroid/debian-test/opt/devroot}"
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
