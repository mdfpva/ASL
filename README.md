# ASL

ASL is an Android app built with Kotlin and Jetpack Compose that runs Linux
distributions (arm64-v8a) without root, using **PRoot** and a custom **PTY
terminal** implemented with a JNI shim in C.

> Technical specification, decisions, and roadmap: [`agents.md`](agents.md)
>
> APK signing, permissions, and security-scanner warnings:
> [`docs/SECURITY.md`](docs/SECURITY.md)
>
> Release, F-Droid and Google Play process: [`docs/PUBLISHING.md`](docs/PUBLISHING.md),
> [`docs/PLAY.md`](docs/PLAY.md)
>
> Privacy policy: [`docs/PRIVACY.md`](docs/PRIVACY.md)

## Sponsor

If you find ASL useful, you can support its development through GitHub Sponsors:

[![Sponsor mdfpva](https://img.shields.io/badge/Sponsor%20mdfpva-ea4aaa?style=for-the-badge&logo=github&logoColor=white)](https://github.com/sponsors/mdfpva)

## Status

- Release: **v0.6.4** (versionCode 15, versionName `0.6.4`).
- **Fit width** targets 120 columns. Pinch to zoom from 15% to 250%.
  Restarting the terminal reuses recognized idle prompt lines. Both flavors
  support `htop` on Android devices that restrict `/proc/stat` and keep
  package configuration interactive on minimal Debian and Ubuntu systems.
- Restart stopped terminal sessions, keep the prompt after Clear, and exchange
  files between instances through **ASL Shared** or Android folders.
- **v0.6.4:** add an always-available folder shared by Linux installations,
  safely copy legacy ASL storage into it, and simplify the storage list in
  ASL Files.
- Highlights since v0.6.0: all bundled native libraries and compatibility
  shims are compiled from checked-in sources at build time (no prebuilt ELF
  files), and the build is split into `standard` (GitHub/F-Droid) and `play`
  (Google Play restricted-permission-free) flavors.
- Earlier v0.6.0 highlights: per-installation background terminal sessions and
  notifications, SSH defaults for new distros, automatic package-index refresh
  on install, the Alpine `apk` compatibility fix, high-contrast terminal/theme
  colors, persistent per-installation terminal buffers until **Clear**, a more
  visible key bar with **Alt**/**Super** modifiers, and **Select all**.
- Distribution readiness: the `standard` flavor is for GitHub Releases/F-Droid
  and the `play` flavor omits Google Play restricted permissions. F-Droid
  [closed the first submission](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/64888)
  because ASL needs more than six months of public maintenance. Google Play
  submission is pending.
- See the roadmap in [`agents.md`](agents.md) for the next development
  priorities, including the cheap-server and TV/desktop directions.

## Features

- **Distro Store** with three Linux distributions (arm64-v8a), each installable
  as multiple independent, user-named instances:
  - **Alpine 3.25.1** (~4 MB, `.tar.gz`, BusyBox + `apk`)
  - **Ubuntu Base 26.04.1** (~35 MB, `.tar.gz`, `apt` + `bash`)
  - **Debian 13 (trixie)** (~35 MB, `.tar.xz`, rootfs from `proot-distro`)
- Downloads with progress, SHA-256 verification, and `.tar.gz`/`.tar.xz`
  extraction in pure Kotlin (`commons-compress` + `xz` + `Os.symlink/chmod`),
  with protection against path traversal and intermediate symlinks, plus
  automatic removal of a single top-level directory (used by the Debian
  `proot-distro` rootfs). Tar hard links are recreated with `Os.link`; if
  Android rejects them (`EACCES` in app data, e.g. Ubuntu), they are copied
  while preserving their mode.
- **Package-manager compatibility inside PRoot**:
  - glibc (Ubuntu/Debian): `liblinkfix.so` (`app/src/main/cpp/linkfix.c`,
    loaded through `LD_PRELOAD` via `/etc/ld.so.preload`) replaces
    `link()`/`linkat()` with a copy when Android rejects hard links. Without
    it, `dpkg`/`apt` cannot create `/var/lib/dpkg/status-old`. For copied
    `.lock` links it emulates the link-count check used by shadow-utils so
    account-management scripts can lock `/etc/passwd` and `/etc/group`.
  - Alpine: `libapkprootfix.aarch64.so` (`app/src/main/cpp/apkprootfix.c`) is a
    musl `LD_PRELOAD` shim loaded by the `/usr/local/sbin/apk` wrapper. It
    disables `apk-tools` 3.x's `O_TMPFILE`/`linkat("/proc/self/fd/...")` and
    `memfd_create` paths, which PRoot cannot translate with `/proc` mounted,
    so `apk update/add/fix/upgrade` use the regular-file fallback instead of
    failing with `Permission denied`.
  - Both compatibility fixes are applied during installation and by
    `ensurePrepared()`/`prepareRootfs()` when opening a distro, so existing
    installations are repaired without reinstalling.
- **First-install setup**:
  - New distro rootfs files get ASL's English `sshd_config` defaults
    (`Port 8022`, `ListenAddress 0.0.0.0`, root key/password login, `UsePAM no`,
    `StrictModes no`, SFTP subsystem). Existing or user-edited configs are not
    overwritten on normal startup. This creates the config only; it does not
    install or start `openssh-server` and does not set a root password.
  - After extraction, the app runs `DEBIAN_FRONTEND=noninteractive apt-get
    update` for Debian/Ubuntu or `apk update` for Alpine. If refresh fails, the
    distro remains installed and the store reports `ReadyWithWarning` with the
    command to retry manually.
  - In minimal Ubuntu and Debian terminals, ASL selects debconf's interactive
    Teletype frontend when available and both `dialog` and `whiptail` are
    missing. Package questions remain visible. Use `unset DEBIAN_FRONTEND`
    to return to the distro's configured choice in the current shell.
- **Per-instance storage and state** under `filesDir/distros/<instance-id>` with
  a version marker and persisted name in `filesDir/meta/`. Add multiple Alpines,
  Debians, or Ubuntus; install, open terminal, browse files, rename, and delete
  each independently. Catalog changes keep existing installations accessible.
  Existing installs are migrated in place without moving rootfs data. The
  displayed catalog version describes the available download.
  If ASL finds incomplete distro files, use **Browse files** to copy anything
  important to another location before using **Delete**. Deletion is permanent.
  See the [v0.6.4 audit](docs/AUDIT-0.6.4.md) for the scope of these changes.
- **PRoot wrapper** (`ProotCommandBuilder` / `ProotExecutor`): rootfs `-r`,
  bind mounts for `/dev`, `/proc`, `/sys`, `-w /root`, `-0`; interactive
  `/bin/bash -l` on Ubuntu/Debian and `/bin/sh -l` (BusyBox ash) on Alpine.
- **Process monitoring**: if Android blocks `/proc/stat`, `/proc/uptime` or
  `/proc/loadavg`, ASL supplies live values for tools such as `htop` in every
  distro. Only processes visible to ASL are listed. CPU bars estimate activity
  from per-core idle counters and may stay at zero if Android hides those
  counters. See [PRoot compatibility notes](third_party/proot/README.md).
- **Android storage**: each named Linux installation gets its own app-private
  fallback directory mounted at `/mnt/android_storage`, `/storage`, and the
  `~/storage` shortcut. Migrated legacy catalog installations retain their
  historical app-private storage directory. Existing files from that legacy
  directory are copied once to `ASL Shared/Legacy ASL storage`, without
  removing the originals. In Standard, Android's special
  all-files grant is app-wide (Android does not grant it to individual Linux
  guests), but the shared-storage bind is opt-in per installation in Distro
  Store and disabled by default. Restart that installation's terminal after
  changing the bind. Persistent selected-folder PRoot binds are also
  instance-specific.
- **ASL Shared**: one app-private folder is always mounted into every Linux
  installation at `/shared` and `~/shared`, independent of Android storage
  permissions. It is separate from each installation's `/storage` and
  `~/storage`, and is visible in ASL Files as **ASL Shared · all Linux
  installations**. Existing files in the former shared ASL storage are copied
  into `Legacy ASL storage` on first browse; the source is retained so old
  distro storage mounts keep working.
- **Interactive terminal**: JNI PTY shim (`app/src/main/cpp/pty_shim.c`),
  `TerminalSession` on `Dispatchers.IO`, and `TerminalEmulator` (cursor grid,
  2,000-line scrollback, alternate screen `?1049h/l`, scroll regions, line and
  screen editing, SGR with 16/256/truecolor, bold, underline, italic, and
  reverse video).
- **Terminal input and rendering**: direct PTY input without a visible text
  field; two-row special-key bar (Esc, Ctrl, Alt, Super, Tab, arrows / Ctrl+C,
  Keyboard, Fit width, Clear, Ports, Background) with explicit high-contrast colors and an
  amber active state; sticky one-shot Ctrl/Alt/Super modifiers applied to the
  next typed text or key-bar action (Alt/Super prefix printable text with the
  legacy ESC Meta prefix, and special keys use xterm modifier parameters);
  physical keyboard Ctrl/Alt/Super/Shift support; high-contrast default and
  16/256/truecolor ANSI palette on the always-dark terminal with automatic
  fallback for low-contrast single-sided colors; adaptive rows/columns with
  soft-wrap reflow, pinch-to-zoom (0.15×–2.5×), **Fit width** to target
  120 columns for wide programs such as `htop`, **Reset zoom** to return
  to the default size, manual scrollback, long-press
  word selection with draggable handles, and **Copy / Select all / Paste /
  Cancel** actions. **Clear** empties the screen, scrollback, and persisted
  buffer.
- **Sessions and background mode**:
  - Each installation has an independent `TerminalRuntime` (process, emulator state,
    port forwards) in `TerminalRuntimeRegistry`.
  - **Background: Off** is the default: leaving an installation's terminal stops its
    foreground-only session.
  - **Background: On** starts a foreground service that keeps that installation's
    shell and port forwards alive and shows a per-installation ongoing notification
    with **Stop session**. Android 13+ asks for notification permission.
  - Tapping an installation notification switches the visible terminal to that instance
    without killing other background sessions; the navigation replaces the
    current terminal back-stack entry.
  - Background mode reduces the chance of Android killing the session, but a
    force stop or process kill still loses the live PTY. Each installation's main
    terminal buffer (scrollback + screen) is persisted to app-private storage
    while running and restored on the next terminal start, so content stays
    until the explicit **Clear** button or shell `clear`/`reset` clears the
    scrollback. The alternate screen (for example `vim`, `less`, or `htop`) is
    not persisted.
- **TCP port forwarding**: per-installation rules from an Android-side TCP port to a
  Linux-side port in PRoot's shared network namespace. Rules bind either
  `127.0.0.1` (device only) or `0.0.0.0` (local network, explicitly labelled);
  active forwards stay with a background session and stop with it. Half-closed
  responses are preserved.
- **Unified file explorer**:
  - Installed distro roots appear as folders beside explicitly granted Android
    folders on the explorer home.
  - Browse distro and SAF folder contents; preview text/images safely; create
    folders; rename, delete, recursive copy/cut/paste; open files with external
    apps/editors through a `FileProvider` and refresh the preview on return.
  - Optional all-files access enables shared-storage browsing. The Distro Store
    then lets users expose shared storage to each Linux installation separately.
    Real-path persistent PRoot folder binds are also instance-specific and
    require restarting that terminal. SAF-only folders cannot be live PRoot
    bind sources.
  - APKs can be handed to Android's system package installer from the explorer.
- Compose UI in English with explicit high-contrast Material 3 dark/light
  schemes: Distro Store states `NotInstalled`, `Downloading`, `Verifying`,
  `Extracting`, `RefreshingPackageIndexes`, `Ready`, `ReadyWithWarning`, and
  `Error`; terminal screen with colored rendering, cursor, port-forward dialog,
  and background toggle.
- **Distribution flavors**:
  - `standard` (GitHub Releases and F-Droid): includes optional all-files
    access and APK handoff to Android's package installer.
  - `play` (Google Play): does not request `MANAGE_EXTERNAL_STORAGE` or
    `REQUEST_INSTALL_PACKAGES`; SAF-granted folders and app-private storage
    remain available, while shared-storage access and APK handoff UI are
    hidden or disabled.
- **Privacy**: read the [privacy policy](https://mdfpva.github.io/ASL/PRIVACY.html) offline
  under Distro Store → Privacy policy. Android backup is disabled and ASL
  requests exclusion from device transfers. Export important files before
  uninstalling or switching phones.
- **File exchange:** use **ASL Shared · all Linux installations** for files
  shared between Linux instances. In each terminal, `/storage` and `~/storage`
  are that installation's private app storage or Android shared storage if
  enabled for that instance. ASL Files lists each Linux root once rather than
  duplicating it with a separate per-instance storage row; Android roots and
  selected SAF folders are listed separately.
  Copies are independent; live mounts and APK installation are unavailable
  in the Play flavor.
- **Terminal:** use **Start session** after stopping a visible session.
  **Clear** removes scrollback while keeping the active line for common
  shell prompts. It does not submit input or erase the shell's history file.
- **Native code from source**: PRoot, its loader, talloc, libandroid-shmem,
  `libpty_shim.so`, `liblinkfix.aarch64.so`, and `libapkprootfix.aarch64.so`
  are built by `scripts/build-native-libs.sh`, which Gradle runs before
  packaging. The script uses Android NDK `30.0.16248370` when available and
  falls back to Termux clang targeting `aarch64-linux-android26`.
  Both flavors restrict packaging to `arm64-v8a`. Run
  `python3 scripts/check-android-package.py <apk-or-aab>` to check the native
  payload and compare the embedded policy with `docs/PRIVACY.md`.

## Project structure

```
app/src/main/java/com/mdfpva/asl/
  core/file/         file MIME-type detection
  core/network/      TCP port forwarding
  core/proot/        ProotCommandBuilder, ProotExecutor
  core/rootfs/       RootfsDownloader, RootfsExtractor, RootfsCompression,
                     RootfsPaths, RootfsFileBrowser, Sha256
  core/terminal/     PtyNative (JNI), TerminalSession, TerminalEmulator,
                     TerminalKeys, TerminalSelection, TerminalPalette,
                     TerminalHistoryStore, TerminalSnapshotCodec,
                     Utf8StreamDecoder
  data/repository/   FileDistroRepository, PhoneStorageRepository,
                     ExplorerFileOperations, DistroFolderMountRepository
  domain/model/      Distro, DistroCatalog (Alpine, Ubuntu, Debian),
                     InstallState
  domain/repository/ DistroRepository
  presentation/      AslApp (NavHost), distrostore/, filebrowser/,
                     terminal/ (screen, input, metrics, runtime, background
                     service, runtime registry), theme/
  AppContainer.kt    Manual dependency injection + AslApplication
app/src/main/cpp/    pty_shim.c, linkfix.c (glibc hard-link compatibility),
                     apkprootfix.c (Alpine apk-tools/PRoot compatibility)
app/src/standard/    full-build manifest permissions and feature flags
app/src/play/        Play flavor feature flags (restricted permissions omitted)
scripts/             build-native-libs.sh (all native artifacts),
                     wrapper scripts, build-local-release-apk.sh
third_party/         PRoot (GPL-2.0, src/), talloc (LGPL-3.0-or-later),
                     libandroid-shmem (BSD-3-Clause); provenance and licenses
docs/                PUBLISHING.md, PLAY.md, PRIVACY.md, SECURITY.md
```

Native libraries and assets are generated into `app/build/generated/native/`
at build time; no prebuilt binaries are checked in.

## Build

Requirements: JDK 17, Gradle 9.9.4, Android SDK in `~/android-sdk`
(`platforms;android-37.2`, `build-tools;37.0.0`), and either Android NDK
`30.0.16248370` (CI/F-Droid) or Termux clang for the local aarch64 fallback.
The PRoot build also needs GNU Make, GNU awk and `readelf` from binutils.
`$JAVA_HOME` must point to the JDK.

```bash
# Unit tests for both flavors + debug APKs (recommended on Termux, low-memory safe)
ANDROID_HOME="$HOME/android-sdk" gradle \
  :app:testStandardDebugUnitTest :app:testPlayDebugUnitTest \
  :app:assembleStandardDebug :app:assemblePlayDebug \
  --no-daemon --console=plain

# Build/copy the versioned standard debug APK to Downloads
# (Makefile reads versionName from app/build.gradle.kts; a Gradle 9.9.4
# wrapper is included as ./gradlew for convenience and F-Droid)
make apk

# Unit tests + build/copy of the standard debug APK
make verify

# Open the versioned APK in the Android installer (Termux)
make open

# Manual install helper
cp app/build/outputs/apk/standard/debug/app-standard-debug.apk \
  /storage/emulated/0/Download/asl-debug.apk
termux-open /storage/emulated/0/Download/asl-debug.apk

# Build all native artifacts directly (normally Gradle does this automatically)
bash scripts/build-native-libs.sh

# Compatibility wrappers for the old per-shim scripts
bash scripts/build-pty-shim.sh
bash scripts/build-linkfix.sh
bash scripts/build-apkprootfix.sh
```

`gradle.properties` is tuned for low-memory devices (`-Xmx1536m`, 768 MB
metaspace, no persistent daemon, two workers). Debug test APKs are signed with
the local debug key and are debuggable; see [`docs/SECURITY.md`](docs/SECURITY.md)
before installing or sharing them. ASL Debug (`com.mdfpva.asl.debug`)
installs alongside ASL and has its own distributions and settings.

For Play screenshots, `gradle :app:assemblePlayPreview` builds a
non-debuggable APK with the release UI and the name **ASL**. It updates
the local ASL Debug installation and shares its data. See
[`docs/PLAY.md`](docs/PLAY.md) before installing.

## Security and scanner warnings

Development test APKs intentionally use a local debug signing key and
`android:debuggable="true"`, and execute downloaded Linux user space via PRoot.
The `standard` build also requests optional restricted permissions
(`MANAGE_EXTERNAL_STORAGE`, `REQUEST_INSTALL_PACKAGES`); the `play` flavor
omits them and disables the related UI. Both flavors request foreground-service
and notification permissions. Play Protect and other scanners can therefore
report a debug test APK as harmful/unknown. That is **not** evidence of malware,
but it is also not a guarantee of safety. The full explanation, verification
commands, debug vs release differences, flavor comparison, and safe Play
Protect testing procedure are in [`docs/SECURITY.md`](docs/SECURITY.md).

Release builds are not debuggable and are signed with the persistent project
release key; see [`docs/PUBLISHING.md`](docs/PUBLISHING.md).

## Publishing

- GitHub Releases: see [`docs/PUBLISHING.md`](docs/PUBLISHING.md). `v*` tags
  run both flavors' tests, publish a signed `standard` release APK and a signed
  `play` AAB with a `SHA256SUMS` file; a persistent key must be configured in
  GitHub Actions secrets.
- F-Droid: `standard` flavor; metadata is in `fastlane/metadata/android/en-US/`.
  Original code is AGPL-3.0-or-later (see `LICENSE`); bundled native sources and
  licenses are in `third_party/`. The build is generated from source and a
  sample `fdroiddata` recipe is documented in [`docs/PUBLISHING.md`](docs/PUBLISHING.md).
- Google Play: `play` flavor; build/signing steps, declarations, and store
  checklist are in [`docs/PLAY.md`](docs/PLAY.md). Privacy policy text is in
  [`docs/PRIVACY.md`](docs/PRIVACY.md). Store submission is not automated.

## Tests

- JVM unit tests: `gradle :app:testStandardDebugUnitTest
  :app:testPlayDebugUnitTest` — 147 test methods per flavor across 23 files,
  covering `FileMimeType`,
  `TcpPortForwarder`, `ProotCommandBuilder`,
  `RootfsCompression`, `RootfsExtractor`, `RootfsFileBrowser`, `RootfsPaths`,
  `TerminalEmulator`, `TerminalKeys`, `TerminalSelection`, `TerminalPalette`,
  `TerminalHistoryStore`, `TerminalSnapshotCodec`, `TerminalUiColors`,
  `Utf8StreamDecoder`, `TerminalMetrics`, `TerminalRuntimeRegistry`,
  `TerminalNavigationAction`, `ProotExecutor`, `FileDistroRepository`, and
  `DistroCatalog`.
  Set `ASL_TEST_ARCHIVES` to a directory containing the three catalog archives
  to include offline installation, reopening and removal on temporary copies.
- Instrumented device tests (requires `adb`):
  `app/src/androidTest/.../MvpDeviceTest.kt` — real Alpine installation,
  non-interactive PRoot command, and PTY terminal.

## Credits and licenses

- PRoot (Termux fork, `third_party/proot/`) — GPL-2.0; built from source; see
  `third_party/proot/COPYING` and `third_party/proot/README.md`.
- talloc (`third_party/talloc/`) — LGPL-3.0-or-later; built from source; see
  `third_party/talloc/LICENSE` and `third_party/talloc/README.md`.
- libandroid-shmem (`third_party/libandroid-shmem/`) — BSD-3-Clause; built from
  source; see `third_party/libandroid-shmem/LICENSE`.
- Alpine Linux minirootfs — Alpine Linux Development Team.
- Ubuntu Base rootfs — Canonical Ltd. (`cdimage.ubuntu.com`).
- Debian rootfs — `termux/proot-distro` project (GPL-2.0).
- ASL application code and native shims — AGPL-3.0-or-later.
