# talloc

Version: **2.6.0** (used by PRoot).

- Source: https://www.samba.org/ftp/talloc/talloc-2.6.0.tar.gz
- SHA-256: `26e4cfaaf37ef924b453079fcc08ef5deb612caf6579b11fe29ebedd6f60d93d`
- License: **LGPL-3.0-or-later** (see `LICENSE`); copyright notices are in the
  source files.

Vendored files: `talloc.c`, `talloc.h`, `lib/replace/replace.h`, and `LICENSE`.
`config.h` is ASL's minimal Android/Bionic configuration (the upstream project
generates its own `config.h` with Samba's build system); it also supplies the
C23 `memset_explicit` helper missing from Android API 26. The vendored source
files are unmodified.

`scripts/build-native-libs.sh` compiles `talloc.c` as `libtalloc.so` for
`arm64-v8a`.
