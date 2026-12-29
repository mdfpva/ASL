# libandroid-shmem

Version: **0.7** (used by PRoot for System V shared memory emulation on
Android).

- Source: https://github.com/termux/libandroid-shmem/archive/refs/tags/v0.7.tar.gz
- SHA-256: `1e5ff8459bc0a8c229dd8a94b27d119987e09ef3414331c2b5ebfff20b98e867`
- License: **BSD-3-Clause** (see `LICENSE`); copyright notices are in the
  source files.

Vendored files: `shmem.c`, `shm.h`, `exports.txt`, and `LICENSE` (unmodified
from the upstream tag).

`scripts/build-native-libs.sh` compiles `shmem.c` as `libandroid-shmem.so` for
`arm64-v8a`.
