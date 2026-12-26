# PRoot (bundled binary) — provenance and license

The binaries in `prebuilt/arm64-v8a/` are **Termux**'s PRoot (a fork with
Android/Bionic patches from the `termux/proot` project), version **5.1.107.105**.
PRoot is distributed under **GPL-2.0** (see `COPYING` in this directory).

## Source

| Item | Value |
|---|---|
| Source | https://github.com/termux/proot/archive/v5.1.107.105.zip |
| Source SHA256 | `d41ccba799f2998b19f13b89cf1bcc756cdd1f264f8d74f41fbf6bcf77990971` |
| Build recipe | `termux-packages/packages/proot/build.sh` (stored in this directory) |
| Package used | https://packages.termux.dev/apt/termux-main/pool/main/p/proot/proot_5.1.107.105_aarch64.deb |
| Original toolchain | Android NDK r30, Bionic (`/system/bin/linker64`) |

The original PRoot is by STMicroelectronics (`proot-me/proot`); the Termux fork
adds the fixes needed to run on Android without root (seccomp, fake root, and a
loader to work around Android 10+ W^X restrictions).

## Changes made to bundle it in the APK

No source-code changes were made. Only the ELF binaries were modified with
`patchelf 0.19.3`:

1. `proot` → `libproot.so`
   - `DT_RUNPATH` changed from `/data/data/com.termux/files/usr/lib` to `$ORIGIN`
   - `DT_NEEDED` changed from `libtalloc.so.2` to `libtalloc.so`
2. `libtalloc.so.2` → `libtalloc.so`
   - `DT_SONAME` changed to `libtalloc.so`
3. `libandroid-shmem.so` was kept (its soname was already `libandroid-shmem.so`)
4. `libexec/proot/loader` → `libproot_loader.so` (static aarch64 ELF;
   passed to PRoot through the `PROOT_LOADER` environment variable)
5. `libexec/proot/loader32` is not included (the MVP supports arm64-v8a only)

Reason for the `lib*.so` names: Android only extracts files with this naming
pattern from `jniLibs` to `nativeLibraryDir` (a read-only, executable directory
required for execution on Android 10+).

Hashes for the bundled binaries are listed in `prebuilt/SHA256SUMS`.
