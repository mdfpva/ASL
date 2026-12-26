# ASL - Android Linux Environment

## Project context

ASL is a native Android app for choosing and running Linux distributions
(Debian, Ubuntu, and Alpine) directly on Android without root, using PRoot.

### Core requirements

1. Install and run multiple Linux root filesystems.
2. Integrate Android storage through bind mounts.
3. Provide a modern Jetpack Compose interface.
4. Provide an interactive, color-capable terminal.
5. Test changes and fix regressions carefully.

## Technology

- **Language/UI:** Kotlin, Jetpack Compose (Material 3), Navigation Compose.
- **Architecture:** MVVM with StateFlow.
- **Linux user space:** PRoot for arm64-v8a.
- **Interactive processes:** JNI PTY shim; `ProcessBuilder` is for
  non-interactive commands only.
- **Terminal:** project-owned emulator with ANSI/SGR support and scrollback.
- **Storage:** app-private `filesDir` and private external app storage.

## Architecture

```
com.mdfpva.asl/
├── core/
│   ├── proot/       PRoot command construction and execution
│   ├── rootfs/      Download, extraction, validation, and preparation
│   └── terminal/    PTY, terminal session, emulator, keys, and selection
├── data/repository/ FileDistroRepository
├── domain/
│   ├── model/       Distro, DistroCatalog, InstallState
│   └── repository/  DistroRepository
└── presentation/
    ├── distrostore/ Distro Store screen and state
    ├── terminal/    Terminal screen, input, and metrics
    └── theme/       Compose theme
```

### Layer responsibilities

- **Presentation:** Compose UI, navigation, and ViewModels.
- **Domain:** distro models and repository interfaces.
- **Data:** filesystem-backed distro repository.
- **Core:** PRoot, rootfs operations, PTY, and terminal emulator.

Keep UI state separate from rendering. Prefer immutable state, small
responsibilities, dependency injection, and unit-testable logic.

## Coding guidelines

### Kotlin

- Use coroutines for I/O, downloads, extraction, and process operations.
- Prefer immutable data (`val`, data classes, and sealed state types).
- Do not swallow exceptions; return a `Result` or emit a meaningful error.
- Follow Kotlin naming conventions.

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
```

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
2. **Polish:** visual file manager and port forwarding.
3. **Advanced:** graphical Linux applications, distro marketplace, and
   container backup/restore.
4. **Publishing:** validate persistent signing secrets and publish a signed
   GitHub Release. F-Droid still requires complete native sources, a
   reproducible build, and a `fdroiddata` build recipe.

The original app code is licensed under `AGPL-3.0-or-later`. Bundled PRoot
remains separately licensed under `GPL-2.0`; preserve its license and notices.
