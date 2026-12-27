# ASL

ASL is an Android app built with Kotlin and Jetpack Compose that runs Linux
distributions (arm64-v8a) without root, using **PRoot** and a custom **PTY
terminal** implemented with a JNI shim in C.

> Full specification, technical decisions, and roadmap: [`agents.md`](agents.md).

## Features (v0.5.2)

- **Distro Store** with three Linux distributions (arm64-v8a):
  - **Alpine 3.25.1** (~4 MB, `.tar.gz`, BusyBox + `apk`)
  - **Ubuntu Base 26.04.1** (~35 MB, `.tar.gz`, `apt` + `bash`)
  - **Debian 13 (trixie)** (~35 MB, `.tar.xz`, rootfs from `proot-distro`)
- Downloads with progress, SHA256 verification, and `.tar.gz`/`.tar.xz`
  extraction in pure Kotlin (`commons-compress` + `xz` + `Os.symlink/chmod`),
  with protection against path traversal and intermediate symlinks, plus
  automatic removal of a single top-level directory (used by the Debian
  `proot-distro` rootfs). Tar hard links are recreated with `Os.link`; if
  Android rejects them (`EACCES` in app data, e.g. Ubuntu), they are copied
  while preserving their mode.
- glibc compatibility for Ubuntu/Debian: a small `liblinkfix.so` library
  (`app/src/main/cpp/linkfix.c`, loaded through `LD_PRELOAD` via
  `/etc/ld.so.preload` inside the rootfs) replaces `link()`/`linkat()` with a
  copy when the kernel rejects hard links. Without it, `dpkg`/`apt` cannot
  create `/var/lib/dpkg/status-old`. For copied `.lock` links, it also emulates
  the link-count check used by shadow-utils so account-management scripts can
  safely lock `/etc/passwd` and `/etc/group`. It is applied during installation
  and when opening the terminal (`ensurePrepared`), including for existing
  rootfs installations.
- Per-distro installation under `filesDir/distros/<id>`, with a version marker
  in `filesDir/meta/<id>.version`; per-distro state management (install, open
  terminal, and delete with confirmation).
- PRoot wrapper (`ProotCommandBuilder` / `ProotExecutor`): rootfs `-r`, bind
  mounts for `/dev`, `/proc`, and `/sys`, `-w /root`, `-0`; interactive
  `/bin/bash -l` on Ubuntu/Debian and `/bin/sh -l` (BusyBox ash) on Alpine.
- **Android storage**: the app's private external-files directory
  (`Android/data/com.mdfpva.asl/files`, via `getExternalFilesDir`) is mounted at
  `/mnt/android_storage` in every distro, with a `~/storage` shortcut. No
  special permissions are required; the directory is created if needed.
- PRoot bundled in the APK (`jniLibs/arm64-v8a`, `useLegacyPackaging = true`),
  with its loader passed through `PROOT_LOADER` and a clean `PATH`/environment.
- Interactive terminal: JNI PTY shim (`app/src/main/cpp/pty_shim.c`),
  `TerminalSession` on `Dispatchers.IO`, and `TerminalEmulator` (cursor grid,
  2,000-line scrollback, alternate screen `?1049h/l`, scroll regions, line and
  screen editing, SGR with 16/256/truecolor, bold, underline, italic, and
  reverse video).
- Direct PTY input (Android and physical keyboards): `TerminalInputView`
  captures input through a custom `InputConnection` without a visible text
  field, sends each key/composition delta without autocorrect, handles
  Backspace/Enter/arrows/Delete/Home/End, and provides a special-key bar (Esc,
  Ctrl, Tab, arrows, Ctrl+C, Keyboard). Supports interactive Vim/nano use.
- Adaptive terminal: rows and columns measured with `TextMeasurer`
  (`TerminalMetrics`), soft-wrap reflow on rotation/resize, pinch-to-zoom
  (0.6×–2.5×), manual scrollback, and rendering of visible lines only.
- Terminal text selection/copy/paste: long-press to select a word, draggable
  handles to adjust the selection (with edge auto-scroll), a contextual
  **Copy / Paste / Cancel** bar, and paste from the Android clipboard.
- Persistent history: `HISTFILE=/root/.bash_history` (bash uses
  `PROMPT_COMMAND=history -a`; BusyBox ash saves on exit with a graceful
  session shutdown).
- Compose UI in English: Distro Store states `NotInstalled`, `Downloading`,
  `Verifying`, `Extracting`, `Ready`, and `Error`; terminal screen with colored
  rendering, cursor, and pinch-to-zoom.

## Project structure

```
app/src/main/java/com/mdfpva/asl/
  core/proot/        ProotCommandBuilder, ProotExecutor
  core/rootfs/       RootfsDownloader, RootfsExtractor, RootfsCompression,
                     RootfsPaths, Sha256
  core/terminal/     PtyNative (JNI), TerminalSession, TerminalEmulator,
                     TerminalKeys, TerminalSelection, Utf8StreamDecoder
  data/repository/   FileDistroRepository
  domain/model/      Distro, DistroCatalog (Alpine, Ubuntu, Debian),
                     InstallState
  domain/repository/ DistroRepository
  presentation/      AslApp (NavHost), distrostore/, terminal/,
                     TerminalInputView, TerminalMetrics, theme/
  AppContainer.kt    Manual dependency injection + AslApplication
app/src/main/cpp/    pty_shim.c, linkfix.c (glibc hard-link compatibility)
app/src/main/assets/ liblinkfix.aarch64.so (built by build-linkfix.sh)
app/src/main/jniLibs/arm64-v8a/  libproot*.so, libtalloc.so,
                                 libandroid-shmem.so, libpty_shim.so
scripts/             build-pty-shim.sh, build-linkfix.sh
third_party/proot/   PRoot provenance, patches, license (GPL-2.0), and binaries
```

## Build

Requirements: JDK 17, Gradle 9.9.4, Android SDK in `~/android-sdk`
(`platforms;android-36`, `platforms;android-37.2`, `build-tools;37.0.0`),
Termux clang to rebuild the PTY shim, and `$JAVA_HOME` pointing to the JDK.

```bash
# Build and copy the APK to /sdcard/Download (recommended)
make apk

# Unit tests + build/copy the APK
make verify

# Open the installer for the versioned APK (Termux)
make open

# Manual alternative:
export ANDROID_HOME="$HOME/android-sdk"
gradle :app:testDebugUnitTest :app:assembleDebug --console=plain

# PTY shim (only needed after editing pty_shim.c)
bash scripts/build-pty-shim.sh

# glibc hard-link compatibility (only needed after editing linkfix.c; requires
# guest glibc headers — see the header in scripts/build-linkfix.sh)
bash scripts/build-linkfix.sh

# Install without adb
cp app/build/outputs/apk/debug/app-debug.apk /sdcard/Download/asl-debug.apk
termux-open /sdcard/Download/asl-debug.apk
```

`gradle.properties` is tuned for low-memory devices (`-Xmx1536m`, 768 MB
metaspace, no persistent daemon, two workers).

## Publishing

- GitHub Releases: see [`docs/PUBLISHING.md`](docs/PUBLISHING.md). `v*` tags
  run tests and publish a signed APK with checksums; a persistent key must be
  configured in GitHub Actions secrets.
- F-Droid: initial metadata is in `fastlane/metadata/android/en-US/`. Original
  code is licensed under AGPL-3.0-or-later (see `LICENSE`). Before submission,
  the prebuilt native binaries must be replaced/audited and a reproducible
  source build prepared.

## Tests

- JVM unit tests: `gradle :app:testDebugUnitTest` — 72 tests covering
  `RootfsPaths`, `RootfsCompression`, `RootfsExtractor`, `TerminalEmulator`,
  `TerminalKeys`, `TerminalSelection`, `TerminalMetrics`, `Utf8StreamDecoder`,
  `ProotCommandBuilder`, `FileDistroRepository`, and `DistroCatalog`.
- Instrumented device tests (requires adb):
  `app/src/androidTest/.../MvpDeviceTest.kt` — real Alpine installation,
  non-interactive PRoot command, and PTY terminal.

## Credits and licenses

- PRoot/Termux binaries (`third_party/proot/`) — GPL-2.0; see
  `third_party/proot/COPYING` and `third_party/proot/README.md`.
- Alpine Linux minirootfs — Alpine Linux Development Team.
- Ubuntu Base rootfs — Canonical Ltd. (`cdimage.ubuntu.com`).
- Debian rootfs — `termux/proot-distro` project (GPL-2.0).
