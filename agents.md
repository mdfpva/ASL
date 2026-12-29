# ASL - Android Linux Environment

## Project context

ASL is a native Android app for choosing and running Linux distributions
(Debian, Ubuntu, and Alpine) directly on Android without root, using PRoot.

### Current status

- Latest published release: **v0.5.3** (versionCode 10, versionName `0.5.3`).
- Unreleased local commits after v0.5.3 add:
  - optional per-distro background terminal sessions and notifications;
  - independent terminal sessions per distro and notification-driven switching;
  - SSH server defaults for newly installed distros;
  - automatic package-index refresh on install;
  - the Alpine `apk-tools` PRoot compatibility shim;
  - the terminal usability pass: high-contrast terminal/theme colors, persisted
    per-distro terminal buffers until explicit **Clear**, a more visible key bar
    with working **Alt** and **Super** modifiers, and **Select all** in
    selection actions.
- The version is **not** bumped for a new release. Do not bump, publish, or push
  until the user confirms testing and explicitly asks for it.
- Investigating graphical Linux environment support is a separate, larger
  follow-up that first needs concrete failure details.

### Core requirements

1. Install and run multiple Linux root filesystems.
2. Integrate Android storage through bind mounts.
3. Provide a modern Jetpack Compose interface.
4. Provide an interactive, color-capable terminal.
5. Provide a privacy-first file manager that integrates installed Linux
   distributions with SAF-selected folders and optional Android shared-storage
   access, including safe copy/move and persistent user-selected PRoot binds.
6. Test changes and fix regressions carefully.
7. Keep all app-provided text (UI, configuration defaults, errors, comments)
   in English.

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
│   ├── file/        file MIME-type detection
│   ├── network/     TCP port forwarding
│   ├── proot/       PRoot command construction and execution
│   ├── rootfs/      download, extraction, validation, preparation,
│   │                file browsing, compression, and SHA-256
│   └── terminal/    PTY, terminal session, emulator, keys, selection,
│                    incremental UTF-8 decoding
├── data/repository/ FileDistroRepository, PhoneStorageRepository,
│                    ExplorerFileOperations, DistroFolderMountRepository
├── domain/
│   ├── model/       Distro, DistroCatalog, InstallState
│   └── repository/  DistroRepository
└── presentation/
    ├── distrostore/ Distro Store screen and state
    ├── filebrowser/ unified explorer, distro browsing, and file previews
    ├── terminal/    Terminal screen, input, metrics, view model,
    │                TerminalRuntime, TerminalRuntimeRegistry,
    │                TerminalBackgroundService
    └── theme/       Compose theme
```

Additional project paths:

- `app/src/main/cpp/`: `pty_shim.c`, `linkfix.c`, `apkprootfix.c`.
- `app/src/main/assets/`: prebuilt `liblinkfix.aarch64.so` and
  `libapkprootfix.aarch64.so` copied into the APK.
- `app/src/main/jniLibs/arm64-v8a/`: PRoot, loader, talloc, android-shmem, and
  `libpty_shim.so` extracted by Android for execution.
- `scripts/`: native-shim and local-release build scripts.
- `docs/PUBLISHING.md`: release signing, GitHub Actions, and F-Droid checklist.
- `docs/SECURITY.md`: permissions, debug signing, native payloads, and why
  debug test APKs can fail security/Play Protect scans.

### Layer responsibilities

- **Presentation:** Compose UI, navigation, and ViewModels.
- **Domain:** distro models and repository interfaces.
- **Data:** filesystem-backed distro repository and explorer operations.
- **Core:** PRoot, rootfs operations, networking, PTY, and terminal emulator.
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
- Alpine's minirootfs includes BusyBox; use `/bin/sh` by default, and
  `/bin/bash -l` for Debian/Ubuntu.
- `-0` enables PRoot's fake-root behavior inside the container.
- PRoot and its loader are bundled under `jniLibs/arm64-v8a`; see
  `third_party/proot/README.md`.
- The process environment includes `PROOT_TMP_DIR`, `PROOT_LOADER`,
  `HOME=/root`, `TERM=xterm-256color`, and a clean `PATH`.
- Bind-mount destinations must exist inside the rootfs.
- Android storage is mounted at `/mnt/android_storage`; `~/storage` is a
  shortcut to it. With shared-storage access, Android shared storage is the
  mount source; otherwise the app's private external-files directory is used.
- Persistent user-selected host-to-distro bind mounts are validated by
  `DistroFolderMountRepository`; new mounts require restarting the terminal.

### Compatibility shims

- **glibc hard links (Ubuntu/Debian):** Android may reject hard links with
  `EACCES` in app data. `liblinkfix.so` (`app/src/main/cpp/linkfix.c`, loaded
  through `LD_PRELOAD` via `/etc/ld.so.preload`) replaces `link()`/`linkat()`
  with a copy when Android rejects the link. For copied `.lock` links it
  emulates the link-count check used by shadow-utils so account-management
  scripts can lock `/etc/passwd` and `/etc/group`; preserve that protocol when
  changing the shim.
- **Alpine `apk-tools` 3.x:** apk uses `O_TMPFILE` +
  `linkat("/proc/self/fd/...")` for cache/database writes, which PRoot cannot
  translate when `/proc` is mounted, causing `Permission denied` and stale
  repository errors. The musl `LD_PRELOAD` shim
  `libapkprootfix.aarch64.so` (`app/src/main/cpp/apkprootfix.c`) disables those
  paths and `memfd_create` so apk chooses its regular-file fallback. A
  `/usr/local/sbin/apk` wrapper loads the real `/sbin/apk` with the shim.
- Both shims are installed idempotently by `prepareRootfs()` (and therefore by
  `ensurePrepared()` when a distro is opened), repairing older installations
  without reinstalling or touching user configuration.
- Rebuild native shims after editing their C sources:
  `scripts/build-pty-shim.sh`, `scripts/build-linkfix.sh` (requires guest glibc
  headers; see the script), and `scripts/build-apkprootfix.sh` (self-contained).

### Distro Store and rootfs

- Rootfs archives may use `.tar.gz` or `.tar.xz`.
- Verify SHA-256 before extraction.
- Validate archive paths and prevent writes through extracted symlinks.
- Preserve file modes and safe symlinks.
- Prepare DNS, required directories, and compatibility shims after extraction
  and when preparing older installed rootfs.
- **SSH defaults:** a fresh extraction writes English `sshd_config` defaults
  (`Port 8022`, `ListenAddress 0.0.0.0`, root key/password login, `UsePAM no`,
  `StrictModes no`, keepalive settings, and the internal SFTP subsystem). This
  is intentionally run only on fresh extraction, not in recurring
  `prepareRootfs()`, so user-edited configs are never overwritten. ASL creates
  the config only; it does not install or start `openssh-server` or set a root
  password.
- **Package-index refresh:** immediately after extraction, run
  `DEBIAN_FRONTEND=noninteractive apt-get update` for Debian/Ubuntu or
  `apk update` for Alpine. This refreshes indexes only (no full upgrade). On
  failure the distro remains installed and the store reports
  `ReadyWithWarning` with a manual retry command.

### Terminal sessions and background mode

- Each distro has an independent `TerminalRuntime` created through
  `TerminalRuntimeRegistry`; its runtime owns the PTY session, emulator state,
  and TCP port forwards for that distro.
- `TerminalViewModel` binds to `TerminalBackgroundService` and observes the
  runtime for its distro, keyed by `terminal:<distroId>`.
- **Background: Off** is the default. Leaving a terminal releases its runtime
  and stops the foreground-only session.
- **Background: On** starts the foreground service for that distro and keeps
  its shell and port forwards alive. The ongoing notification includes the
  distro, port-forward info (including local-network exposure), **Stop
  session**, and navigation back to the terminal.
- Tapping another distro's notification opens that distro's terminal by
  replacing the current terminal back-stack entry, without killing other
  background sessions.
- **Persisted terminal buffer:** `TerminalRuntime` loads and saves the main
  buffer (scrollback + screen, cells, colors, flags, soft-wrap markers, cursor)
  per distro through `TerminalHistoryStore` and `TerminalSnapshotCodec` in
  app-private `filesDir/terminal_history` (gzip, atomic replace, corrupt files
  ignored). Writes are debounced (250 ms) and flushed when the runtime stops;
  loads and writes share one ordered worker so a clear cannot be overtaken by
  an older save. Restoring keeps the main buffer even if the previous session
  ended on the alternate screen. **Clear** resets the emulator and removes the
  saved file; shell `clear` (`CSI 3J`) and `reset` (`ESC c`) also clear
  scrollback and the persisted buffer. Force stop/process death still loses the
  live PTY, but the last saved main buffer is restored the next time that
  distro's terminal starts. Alternate-screen contents (`vim`, `less`, `htop`)
  are not persisted.
- **Terminal presentation and input:** `TerminalPalette` owns the high-contrast
  default colors and 16/256/truecolor ANSI palette (all ANSI colors tested for
  WCAG contrast >= 4.5 on the always-dark default background); cell rendering
  falls back to a readable foreground when only one side of a cell is colored.
  `TerminalUiColors` and explicit Material 3 schemes in `Theme.kt` keep key-bar
  buttons, borders, active modifiers, selection, and app dialogs readable in
  both light and dark system themes. The key bar has sticky one-shot
  Ctrl/Alt/Super buttons (amber when armed); Alt/Super prefix printable text
  with ESC (legacy Meta) and use xterm modifier parameters on arrows/Home/End/tilde
  keys. `TerminalInputView` applies physical Ctrl/Alt/Super/Shift modifiers to
  hardware keys. Selection actions are **Copy / Select all / Paste / Cancel**.
- The Java `ProcessBuilder` does not provide a PTY. Interactive sessions use
  the JNI shim in `app/src/main/cpp/pty_shim.c`.
- Keep UTF-8 decoding incremental so characters split across reads are handled.
- Preserve terminal state, selection, scrollback, and reflow behavior.
- Test terminal key encoding and emulator behavior with unit tests.

### Port forwarding and file explorer

- Per-distro TCP rules map an Android listener port to a guest port in PRoot's
  shared network namespace. Rules bind either `127.0.0.1` (device only) or
  `0.0.0.0` (local network, explicitly labelled); half-closed responses are
  preserved. Active forwards live with the terminal runtime and stop with a
  background session.
- The unified explorer lists installed distro roots beside SAF-granted Android
  folders. It supports previews, create/rename/delete, recursive copy/cut/paste,
  open-with for viewing/editing via `FileProvider` (previews refresh on return),
  persistent bind mounts, and handing APKs to Android's package installer.

### Security and scanner warnings

- Debug test APKs are debuggable, signed with a local debug key, request
  sensitive permissions (`MANAGE_EXTERNAL_STORAGE`, `REQUEST_INSTALL_PACKAGES`,
  foreground-service and notification permissions), and download/execute Linux
  user space through PRoot. Play Protect and other scanners can flag them.
- This is expected for debug builds and is not evidence of malicious code, but
  it is not a guarantee of safety. See `docs/SECURITY.md` for the full
  explanation, verification commands, debug-vs-release differences, and safe
  Play Protect testing procedure. Keep that explanation explicit when
  documenting test APK delivery.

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

# Build the debug APK and copy it to Android Downloads
make apk

# Run unit tests and build/copy the debug APK
make verify

# Run the unit tests only
gradle :app:testDebugUnitTest --no-daemon --console=plain

# Rebuild the PTY shim after editing its C source
bash scripts/build-pty-shim.sh

# Rebuild glibc hard-link compatibility after editing linkfix.c
bash scripts/build-linkfix.sh

# Rebuild Alpine apk-tools PRoot compatibility after editing apkprootfix.c
bash scripts/build-apkprootfix.sh
```

`Makefile` reads `versionName` from `app/build.gradle.kts` for the versioned
debug APK filename in Android Downloads.

### Delivery workflow

- Update this file and `README.md` when behavior, build steps, or compatibility
  shims change.
- Run the unit tests and debug build before considering a fix complete.
- Commit each completed fix locally. Do not push unless the user asks.
- For user testing, copy the debug APK to Android Downloads
  (`/storage/emulated/0/Download` or `~/storage/downloads`) with a clear
  versioned filename and report its SHA-256.
- Explain debug-APK security/Play Protect warnings using `docs/SECURITY.md`;
  never present a debug build as a production release or claim it will pass
  every scan.
- Do not bump the version, publish a release, or prepare release artifacts until
  the user confirms testing and asks for a release.

## Limitations

- Do not use `chroot`, `/dev/kvm`, or `systemd`; they are not available in
  this unrooted PRoot environment.
- PRoot adds overhead, and large downloads, extraction, and builds can be slow.
- Access to shared Android storage is limited by Android's storage model.
- The app currently targets arm64-v8a.
- Graphical Linux environments are not supported yet and need diagnosis before
  implementation.
- The terminal persists only the main buffer, not the live PTY or alternate
  screen. On printable text, Super uses the legacy ESC Meta prefix because
  terminal protocols cannot distinguish Super from Meta for plain characters.
  **Select all** copies the full main buffer (scrollback + screen); while an
  alternate screen is active, only that screen is selected and copied.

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
2. **Release `v0.5.3`:** unified privacy-first file explorer (installed distro
   roots beside user-granted Android folders, external editing, APK handoff,
   persistent binds) and TCP port forwarding MVP are implemented.
3. **Post-`v0.5.3` reliability work (unreleased):** optional background
   terminal with port forwards, per-distro sessions and notification switching,
   SSH defaults for new installs, automatic package-index refresh, and the
   Alpine `apk` PRoot fix.
4. **Terminal usability pass (unreleased):** high-contrast colors, persisted
   terminal content until an explicit **Clear**, a more visible key bar with
   working **Alt** and **Super** modifiers, and **Select all** are implemented
   locally.
5. **Graphics investigation:** diagnose a concrete failed graphical-environment
   attempt before designing a supported approach; keep it separate from the
   terminal usability pass.
6. **Advanced:** graphical Linux applications, distro marketplace, and
   container backup/restore.
7. **Publishing:** validate persistent signing secrets and publish a signed
   GitHub Release when requested. F-Droid still requires complete native
   sources, a reproducible build, and a `fdroiddata` build recipe.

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
