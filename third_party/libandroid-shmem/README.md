# libandroid-shmem

Version: **0.7** (used by PRoot for System V shared memory emulation on
Android).

- Source: https://github.com/termux/libandroid-shmem/archive/refs/tags/v0.7.tar.gz
- SHA-256: `1e5ff8459bc0a8c229dd8a94b27d119987e09ef3414331c2b5ebfff20b98e867`
- License: **BSD-3-Clause** (see `LICENSE`); copyright notices are in the
  source files.

Vendored files: `shmem.c`, `shm.h`, `exports.txt`, and `LICENSE`.

Patch applied to `shmem.c`: keyed shared-memory symlinks (`ashv_key_%d`) are
placed in `PROOT_TMP_DIR` (with `TMPDIR`, `_PATH_TMP`, and `/data/local/tmp/`
fallbacks) instead of unconditionally using Termux's `_PATH_TMP` macro. The
standard Android NDK `<paths.h>` does not define `_PATH_TMP`, and an Android
app cannot write to `/data/local/tmp/`.

`scripts/build-native-libs.sh` compiles `shmem.c` as `libandroid-shmem.so` for
`arm64-v8a`.
