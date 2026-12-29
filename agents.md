# ASL - Android Linux Environment

## Project context

ASL is a native Android app for choosing and running Linux distributions
(Debian, Ubuntu, and Alpine) directly on Android without root, using PRoot.

### Core requirements

1. Install and run multiple Linux root filesystems.
2. Integrate Android storage through bind mounts.
3. Provide a modern Jetpack Compose interface.
4. Provide an interactive, color-capable terminal.
5. Provide a privacy-first file manager that integrates installed Linux
   distributions with SAF-selected folders and optional Android shared-storage
   access, including safe copy/move and persistent user-selected PRoot binds.
6. Test changes and fix regressions carefully.

## Technology

- **Language/UI:** Kotlin, Jetpack Compose (Material 3), Navigation Compose.
- **Architecture:** MVVM with StateFlow.
- **Linux user space:** PRoot for arm64-v8a.
- **Interactive processes:** JNI PTY shim; `ProcessBuilder` is for
  non-interactive commands only.
- **Terminal:** project-owned emulator with ANSI/SGR support and scrollback.
- **Storage:** app-private `filesDir` and private external app storage.
- **Shared phone storage:** SAF grants are user-selected and persisted. Offer
  `MANAGE_EXTERNAL_STORAGE` only as an explicit opt-in for shared storage and
  real-path PRoot bind mounts; it never exposes other apps' private data or
  Android system partitions. SAF URIs cannot be passed to PRoot as host paths.

## Architecture

```
com.mdfpva.asl/
├── core/
│   ├── proot/       PRoot command construction and execution
│   ├── rootfs/      Download, extraction, validation, and preparation
│   ├── network/     TCP port forwarding
│   └── terminal/    PTY, terminal session, emulator, keys, and selection
├── data/repository/ FileDistroRepository
│                    PhoneStorageRepository (SAF-granted folders)
├── domain/
│   ├── model/       Distro, DistroCatalog, InstallState
│   └── repository/  DistroRepository
└── presentation/
    ├── distrostore/ Distro Store screen and state
    ├── filebrowser/ unified explorer, distro browsing, and file previews
    ├── terminal/    Terminal screen, input, and metrics
    └── theme/       Compose theme
```

### Layer responsibilities

- **Presentation:** Compose UI, navigation, and ViewModels.
- **Domain:** distro models and repository interfaces.
- **Data:** filesystem-backed distro repository.
- **Core:** PRoot, rootfs operations, PTY, and terminal emulator.
- **File manager:** show installed distro roots beside explicitly granted
  Android folders; keep operations inside those granted roots and the app-owned
  distro rootfs. Use content URIs for Android documents and safe app-owned URIs
  when opening or sharing distro files with other apps.

Keep UI state separate from rendering. Prefer immutable state, small
responsibilities, dependency injection, and unit-testable logic.

## Coding guidelines

### Kotlin

- Use coroutines for I/O, downloads, extraction, and process operations.
- Prefer immutable data (`val`, data classes, and sealed state types).
- Do not swallow exceptions; return a `Result` or emit a meaningful error.
- Follow Kotlin naming conventions.
- All app-provided text (UI, configuration files, error messages, and
  comments) must be written in English.

### Compose

- Keep state in ViewModels and render it in composables.
- Use state hoisting for reusable UI.
- Prefer callbacks over passing ViewModels into composables.
- Add previews for visual components when practical.

### Processes and PRoot

- Never block the main thread with process operations.
- Use `Dispatchers.IO` for blocking process work.
- Add timeouts and cancellation to long-running work.
- Avoid logging sensitive data.

## Technical notes

### PRoot and bind mounts

The base command is similar to:

```bash
proot \
  -r /data/data/com.mdfpva.asl/files/distros/alpine \
  -b /dev \
  -b /proc \
  -b /sys \
  -w /root \
  -0 \
  /bin/sh
```

- Application ID and namespace: `com.mdfpva.asl`.
- Alpine's minirootfs includes BusyBox; use `/bin/sh` by default.
- `-0` enables PRoot's fake-root behavior inside the container.
- PRoot and its loader are bundled under `jniLibs/arm64-v8a`; see
  `third_party/proot/README.md`.
- The glibc `linkfix` fallback copies files because Android may reject hard
  links. Preserve shadow-utils' `*.lock` link-count protocol when changing it;
  `groupadd`/`useradd` otherwise fail even though the copy succeeded.
- Alpine's apk-tools 3.x uses `O_TMPFILE` + `linkat("/proc/self/fd/...")` for
  cache/database writes, which PRoot cannot translate when `/proc` is mounted.
  The musl `apkprootfix` LD_PRELOAD shim makes apk choose its regular-file
  fallback and disables `memfd_create`; `/usr/local/sbin/apk` wraps the real
  `/sbin/apk` and loads it. Both are installed by `prepareRootfs()` on Alpine
  rootfs only, so existing installs are repaired on next terminal start.
- The process environment includes `PROOT_TMP_DIR`, `PROOT_LOADER`,
  `HOME=/root`, `TERM=xterm-256color`, and a clean `PATH`.
- Bind-mount destinations must exist inside the rootfs.
- Android storage is mounted at `/mnt/android_storage`; `~/storage` is a
  shortcut to it.

### Distro Store and rootfs

- Rootfs archives may use `.tar.gz` or `.tar.xz`.
- Verify SHA256 before extraction.
- Validate archive paths and prevent writes through extracted symlinks.
- Preserve file modes and safe symlinks.
- Prepare DNS, required directories, and glibc hard-link compatibility after
  extraction and when preparing older installed rootfs.

### Terminal

- The Java `ProcessBuilder` does not provide a PTY. Interactive sessions use
  the JNI shim in `app/src/main/cpp/pty_shim.c`.
- Keep UTF-8 decoding incremental so characters split across reads are handled.
- Preserve terminal state, selection, scrollback, and reflow behavior.
- Test terminal key encoding and emulator behavior with unit tests.

### Build environment

- Application ID/namespace: `com.mdfpva.asl`.
- `minSdk 26`, `targetSdk 36`, `compileSdk 37` with minor version 2.
- JDK 17; Gradle 9.9.4.
- Android SDK packages: `platforms;android-37.2` and
  `build-tools;37.0.0`.
- In Termux/aarch64, use the native `aapt2` through
  `android.aapt2FromMavenOverride=$PREFIX/bin/aapt2`.
- Project Gradle settings limit memory usage for Android/Termux.

## Development workflow

### Feature work

1. Review the request and identify affected layers.
2. Inspect existing patterns before editing.
3. Make the smallest appropriate change.
4. Run relevant unit tests and build tasks.
5. Review the diff for regressions and unrelated changes.

### Bug fixes

1. Reproduce the issue or identify a deterministic regression test.
2. Inspect logs and isolate the failing layer.
3. Fix the root cause without weakening tests.
4. Run the relevant tests and verify the build.

### Useful commands

```bash
# Run unit tests and build the debug APK (reliable in Termux)
ANDROID_HOME="$HOME/android-sdk" gradle :app:testDebugUnitTest :app:assembleDebug \
  --no-daemon --console=plain

# Build the debug APK
make apk

# Run unit tests and build the debug APK
make verify

# Run the unit tests only
gradle :app:testDebugUnitTest --no-daemon --console=plain

# Build a debug APK
gradle :app:assembleDebug --no-daemon --console=plain

# Rebuild the PTY shim after editing its C source
bash scripts/build-pty-shim.sh

# Rebuild glibc hard-link compatibility after editing linkfix.c
bash scripts/build-linkfix.sh

# Rebuild Alpine apk-tools PRoot compatibility after editing apkprootfix.c
bash scripts/build-apkprootfix.sh
```

### Delivery workflow

- Update this file when behavior, build steps, or compatibility shims change.
- Run the unit tests and debug build before considering a fix complete.
- Commit each completed fix locally. Do not push unless the user asks.
- For user testing, copy the debug APK to Android Downloads
  (`/storage/emulated/0/Download` or `~/storage/downloads`) with a clear
  versioned filename and report its SHA-256.
- Do not bump the version or prepare a release until the user confirms testing
  and asks for a release.

## Limitations

- Do not use `chroot`, `/dev/kvm`, or `systemd`; they are not available in
  this unrooted PRoot environment.
- PRoot adds overhead, and large downloads, extraction, and builds can be slow.
- Access to shared Android storage is limited by Android's storage model.
- The app currently targets arm64-v8a.

## Quality checklist

- [ ] Code builds without new warnings or errors.
- [ ] UI remains usable at different screen sizes.
- [ ] Loading and error states are handled.
- [ ] Debug logs do not expose sensitive values.
- [ ] Relevant unit tests pass.
- [ ] Public APIs and important behavior are documented in English.

## Roadmap

1. **Core app (`v0.5.2`):** distro installation, PRoot, persistent terminal,
   Android storage integration, and Compose UI are implemented.
2. **Polish:** unified, privacy-first file manager (in progress; installed
   distro roots alongside user-granted Android folders) and local/LAN TCP port
   forwarding MVP.
3. **Advanced:** graphical Linux applications, distro marketplace, and
   container backup/restore.
4. **Publishing:** validate persistent signing secrets and publish a signed
   GitHub Release. F-Droid still requires complete native sources, a
   reproducible build, and a `fdroiddata` build recipe.

### File manager direction

- The explorer home should present installed distributions as folders alongside
  the Android folders the user has explicitly granted through SAF.
- Support navigation, safe previews, create/rename/delete, recursive
  copy/cut/paste across distro and Android folders, and open-with via granted
  content URIs. Never expose private rootfs paths directly to other apps.
- Persist user-selected Android shared-storage-to-distro PRoot bind mounts by
  distro. Validate both paths, reject root/system mount points and symlink
  traversal, and explain that new mounts require restarting the terminal.
- Keep the manager offline and ad-free; do not add analytics or broad storage
  permissions beyond the explicit all-files opt-in. Explain Android's access
  limits and that SAF-only grants cannot be live PRoot bind sources.

The original app code is licensed under `AGPL-3.0-or-later`. Bundled PRoot
remains separately licensed under `GPL-2.0`; preserve its license and notices.
