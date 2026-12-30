# PRoot (built from source) — provenance and license

ASL bundles **Termux**'s PRoot fork (Android/Bionic patches from the
`termux/proot` project), version **5.1.107.105**. PRoot is distributed under
**GPL-2.0** (see `COPYING` in this directory).

## Source

| Item | Value |
|---|---|
| Source | https://github.com/termux/proot/archive/v5.1.107.105.zip |
| Source SHA256 | `d41ccba799f2998b19f13b89cf1bcc756cdd1f264f8d74f41fbf6bcf77990971` |
| Upstream Termux recipe (reference) | `third_party/proot/build.sh` |
| Vendored source | `third_party/proot/src/` (local changes listed below) |

The original PRoot is by STMicroelectronics (`proot-me/proot`); the Termux fork
adds the fixes needed to run on Android without root (seccomp, fake root, and a
loader to work around Android 10+ W^X restrictions).

## How ASL builds it

`scripts/build-native-libs.sh` compiles PRoot from `third_party/proot/src/`
with the Android NDK (or Termux clang targeting `aarch64-linux-android26`) as a
PIE executable and names the output `libproot.so` so Android extracts it to
`nativeLibraryDir` (a read-only, executable directory required on Android
10+). The same build produces `libproot_loader.so` from `src/loader/loader`
(passed through `PROOT_LOADER`).

Build differences from upstream's Termux package recipe:

- `PROOT_WITH_LIBANDROID_SHMEM=true` and `ARG_MAX=131072`, matching the termux
  recipe.
- `VERSION="5.1.107.105"` is supplied directly; `GIT=false` avoids embedding a
  version derived from the enclosing ASL Git tag.
- `PROOT_UNBUNDLE_LOADER=/nonexistent` builds the loader separately (ASL
  provides it through `PROOT_LOADER`).
- Linked with RUNPATH `$ORIGIN` and `DT_NEEDED` names `libtalloc.so` and
  `libandroid-shmem.so`, matching the names extracted from `jniLibs`. Official
  NDK builds have only `$ORIGIN`; the local Termux clang fallback also prepends
  Termux's default toolchain RUNPATH, which is harmless because `$ORIGIN` is
  searched as well.
- `src/extension/ashmem_memfd/ashmem_memfd.c` includes
  `<string.h>` explicitly for `strcmp`/`memset`, which the official Android NDK
  headers do not pull in transitively.
- `src/path/proc_stats.c` adds session-local bindings when Android denies
  access to `/proc/stat`, `/proc/uptime` or `/proc/loadavg`. PRoot refreshes
  each snapshot on open. The boot time and uptime use kernel clocks, and
  `sysinfo` supplies the three load averages. No runnable count or last PID
  is supplied. CPU activity is estimated from awake time and `cpuidle`
  residency; the user field combines all busy time. Where idle counters are
  inaccessible, elapsed time advances as idle and CPU bars can show zero.
  Android still limits which processes are visible. On Android ARM64, run
  `python scripts/test-htop.py ROOTFS ...` after building the native runtime
  with `htop` installed in each test rootfs.

Dependencies (`third_party/talloc/` and `third_party/libandroid-shmem/`) are
built from source in the same script.
