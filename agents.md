# ASL - Android Linux Environment

## Project context

ASL is a native Android app for choosing and running Linux distributions
(Debian, Ubuntu, and Alpine) directly on Android without root, using PRoot.

### Current status

- Latest release: **v0.6.3** (versionCode 14, versionName `0.6.3`).
- [GitHub release](https://github.com/mdfpva/ASL/releases/tag/v0.6.3)
  published on 2026-12-31 at `7568af18bd86bd68f19c59da3806a9e31c563842`.
  Both flavors passed 131 tests each. Signed artifacts, checksums and
  outstanding Play checks are recorded in `docs/PLAY.md`. The user approved
  the v0.6.4 technical audit on 2027-01-01. Both variants passed 147 JVM
  tests; debug builds and Play lint passed (0 errors, 36 warnings). Isolated
  archive lifecycle tests ran, and the user reported passing the manual
  4 KB-device checklist. The user confirmed Android file copy/paste, rename,
  cut/paste and deletion of test folders work. The v0.6.4 audit is complete;
  its remaining device gaps are runtime testing on 16 KB hardware and SAF
  symlink behavior. See `docs/AUDIT-0.6.4.md`.
  On 2027-01-01 the user chose to prioritize `standard` as the full local
  Linux product: keep PRoot and its package-manager workflow, and do not let
  Play constraints weaken or delay Standard. This does not authorize a version
  bump, push, signing or publication.
- Multiple named distro instances are implemented end to end in Standard:
  Distro Store create/install/rename/delete, independent rootfs and download
  paths, Explorer, terminal, notifications and mounts all use stable instance
  IDs. Legacy catalog-ID installs are registered in place. 157 Standard tests
  pass (one optional offline-archive test skipped); lint reports 0 errors and
  41 warnings. A debug APK is available for manual Android verification. See
  `docs/DISTRO-INSTANCES.md`. Do not bump a version or publish without approval.
- Both flavors include PRoot compatibility for restricted Android process
  statistics, Fit width, Reset zoom and a 15%–250% manual zoom range.
- Fresh shell startup reuses the saved idle prompt line. Keep
  viewport measurements made before the terminal service connects.
- Minimal Ubuntu and Debian login sessions select the interactive
  debconf Teletype frontend when Dialog programs are absent. Start a fresh
  session to pick up the change on an existing installation.
- Release v0.6.1 includes all native libraries/shims built from checked-in
  sources, the `standard`/`play` distribution flavors, and updated
  F-Droid/Play readiness docs and metadata. It keeps the v0.6.0 feature set.
- Release v0.6.0 included:
  - optional per-distro background terminal sessions and notifications;
  - independent terminal sessions per distro and notification-driven switching;
  - SSH server defaults for newly installed distros;
  - automatic package-index refresh on install;
  - the Alpine `apk-tools` PRoot compatibility shim;
  - the terminal usability pass: high-contrast terminal/theme colors, persisted
    per-distro terminal buffers until explicit **Clear**, a more visible key bar
    with working **Alt** and **Super** modifiers, and **Select all** in
    selection actions.
- F-Droid [MR !64888](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/64888)
  was closed as `too-young` on 2026-12-29. Reassess from 2027-06-26 if
  public development remains active.
- Google Play Console developer account verified (user confirmed, 2026-12-31).
  ASL app created. Specialist guidance received on 2027-01-01 says the current
  PRoot/rootfs/package-download design is not eligible as-is. The user chose
  to continue Standard development; Play architecture investigation is parked
  and must not block Standard. Do not upload the current Play build.
  Step 4: the 2026-12-31 dashboard shows `com.mdfpva.asl`, no remaining
  setup checklist and closed testing unlocked. Country selection complete,
  exact territories unconfirmed. On 2027-01-01 the user reported saving
  ASL Android Beta Testers and the feedback contact in Alpha. The last
  exported form predates the save; verify settings before rollout.
  The user confirmed posting the group welcome message and LinkedIn
  recruitment announcement on 2027-01-01. Aim for 20 volunteers. Track
  group membership separately from Play opt-ins; the test has not started.
  Keep participant addresses out of Git. The opt-in link is unavailable
  until the test is published.
  The en-US listing is ready to send for review. The dashboard does not
  expose individual answers. Verify saved declarations, especially Data
  safety (No in draft), Families requirements for the 13+ audience, AI
  asset labels, category and contacts before submission. See `docs/PLAY.md`.
  Account verification does not establish app approval. Keep the AAB on hold;
  no upload or testing-track distribution is authorized.
- Release v0.6.2: both flavors filter native libraries to
  `arm64-v8a`, disable Android backup and exclude private data from device
  transfer. Distro Store → Privacy policy reads a bundled copy of
  `docs/PRIVACY.md`. Keep that file accurate when data flows change.
  `scripts/check-android-package.py` checks APK/AAB contents in CI.
- On 2026-12-30 the user verified the Play debug fixes for Ubuntu history,
  ASL storage, Alt/Super, Clear and session restart on a 4 KB device.
  See `docs/PLAY.md` for the tested APK and remaining release checks.
- F-Droid and Google Play readiness:
  - all native libraries and shims are compiled from checked-in sources by
    `scripts/build-native-libs.sh`, wired into Gradle as `buildNativeLibs`;
  - the `standard` flavor keeps optional all-files access and APK handoff for
    GitHub Releases/F-Droid, while the `play` flavor omits the restricted
    `MANAGE_EXTERNAL_STORAGE` and `REQUEST_INSTALL_PACKAGES` permissions and
    disables the related UI;
  - privacy policy, Play checklist, fastlane metadata, and signed AAB build
    support are documented under `docs/` and the release workflow.
- For future changes, do not bump, publish, or push until the user confirms
  testing and explicitly asks for a release.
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
  This opt-in exists only in the `standard` flavor; the `play` flavor never
  requests it and keeps SAF folders plus app-private storage.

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
- `app/src/standard/`: manifest permissions and feature flags for the full
  GitHub/F-Droid build (`MANAGE_EXTERNAL_STORAGE`, `REQUEST_INSTALL_PACKAGES`).
- `app/src/play/`: feature flags for the Play flavor (restricted permissions
  omitted, shared-storage and APK-handoff features disabled).
- `third_party/`: checked-in sources and licenses for PRoot `src/`
  (GPL-2.0), talloc (LGPL-3.0-or-later), and libandroid-shmem (BSD-3-Clause).
- `app/build/generated/native/` (build output, not checked in): generated
  `jniLibs/arm64-v8a/` for PRoot, loader, talloc, android-shmem, and
  `libpty_shim.so`, plus `assets/` for `liblinkfix.aarch64.so` and
  `libapkprootfix.aarch64.so`.
- `scripts/`: `build-native-libs.sh` (all native artifacts), compatibility
  wrappers, and local-release build scripts.
- `docs/PUBLISHING.md`: release signing, GitHub Actions, F-Droid checklist,
  and fdroiddata recipe notes.
- `docs/PLAY.md`: Google Play flavor, AAB signing, declarations, and store
  submission checklist.
- `docs/PRIVACY.md`: Google Play privacy policy text.
- `docs/SECURITY.md`: permissions, debug signing, native payloads, flavor
  differences, and why debug test APKs can fail security/Play Protect scans.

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
- PRoot and its loader are compiled from `third_party/proot/src/` by
  `scripts/build-native-libs.sh` into `libproot.so`/`libproot_loader.so`; see
  `third_party/proot/README.md`. Gradle runs the script before packaging.
- The process environment includes `PROOT_TMP_DIR`, `PROOT_LOADER`,
  `HOME=/root`, `TERM=xterm-256color`, and a clean `PATH`.
- Bind-mount destinations must exist inside the rootfs.
- Instance Android storage is mounted at `/mnt/android_storage` and `/storage`;
  `~/storage` is its shortcut. Android's all-files permission is app-wide, but
  the PRoot bind is selected per stable instance ID. New named instances default
  to their own app-private directory; migrated catalog installs preserve their
  prior private path.
- `filesDir/shared` is always mounted at `/shared` and linked as `~/shared` in
  every distro. Keep it separate from per-instance `storage` and Android
  shared storage. ASL Files labels the common root **ASL Shared · all Linux
  installations** and must not add duplicate top-level rows for per-instance
  storage already reached through the distro entries. Existing files in the
  former common app-private storage are copied once under
  `shared/Legacy ASL storage`, preserving the old source and excluding the
  newer `instances/` subtree.
- Phone storage file operations must allow the common shared directory plus
  app-private and explicitly granted Android roots. Deletion must still reject
  each root itself. Copies from SAF are independent, not live sync.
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
- Rebuild native libraries/shims after editing C or third-party sources:
  `bash scripts/build-native-libs.sh` (Gradle also does this automatically).
  `build-pty-shim.sh`, `build-linkfix.sh`, and `build-apkprootfix.sh` are
  compatibility wrappers around the same script. `linkfix.c` is now
  self-contained aarch64 glibc-ABI code (no guest headers), and `apkprootfix.c`
  remains self-contained musl-compatible code.

### Distro Store and rootfs

- A catalog definition describes a distro family; an instance ID identifies
  one user-named rootfs. Use only instance IDs for filesystem paths, staging,
  locks, routes, mounts, terminal history, background sessions and notifications.
- Multiple instances of the same family must use independent archive, staging,
  rootfs and marker paths, including during simultaneous installs.
- Keep valid earlier installs usable across catalog changes. A version
  marker records the downloaded image. Never delete existing distro data
  on install, retry, cancellation or failed validation. Offer file recovery
  and confirmed deletion for incomplete installations.
- Serialize install, prepare and uninstall per instance. Extract into a fresh
  instance-specific `downloads/<id>.installing` directory, validate and prepare there, then
  move it into place. Only discard staging data. Tree deletion must not
  follow symlinks. Do not treat failed listings as empty folders on cut.
- Preserve existing DNS, hosts and custom preload entries on reopen.
  Replace changed compatibility files through same-directory atomic moves.
- Set `ASL_TEST_ARCHIVES` to the directory containing all three pinned
  archives to include isolated offline installation tests. Force a test
  rerun when changing this environment variable.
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
- **Interactive package configuration:** `ProotCommandBuilder.interactiveEnvironment`
  checks the guest on each new PTY. When `Debconf/FrontEnd/Teletype.pm`
  exists and neither `dialog` nor `whiptail` is on the guest PATH, export
  `DEBIAN_FRONTEND=teletype`. This avoids the missing Dialog and Perl
  Term::ReadLine fallback warnings while retaining questions. Do not silence
  stderr, set `DEBCONF_NOWARNINGS`, force noninteractive installs, or rewrite
  user configuration. Leave Alpine and noninteractive command environments
  unchanged. Check `apt install fastfetch -y`, `apt install python3 -y` and
  `dpkg --audit` on disposable Ubuntu and Debian roots with a controlling PTY.

### Terminal sessions and background mode

- **Fit width** on the second key row targets at least 120 columns using
  measured monospace widths, rounded padding and the current viewport.
  **Reset zoom** returns to 100%. Pinching switches to manual zoom
  (15%–250%). Keep the PTY and emulator resizes ordered, including on the
  alternate screen. Limit the visible grid to 320 columns and 180 rows to
  bound memory and stay within the persisted buffer budget.
- **htop regression:** on an ARM64 Android host after building, run
  `python scripts/test-htop.py ROOTFS ...` with `htop` installed in each
  test rootfs. It checks `/proc` updates and resizes a live PTY from 46 to
  120 columns, checking the rightmost **Quit** label. Verified with Alpine
  3.25.1, Ubuntu 26.04.1 and Debian 13. Separately test pinch, Fit width,
  rotation, keyboard visibility and Reset zoom in the Android UI.
  `third_party/proot/src/path/proc_stats.c` only replaces denied stat,
  uptime and loadavg files. CPU busy times are estimates; idle counters
  and other processes may be hidden by Android. Keep this logic shared
  across distros without modifying installed rootfs files.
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
- Stopping the visible session replaces inactive input controls with
  **Start session**. Reattach to a fresh runtime for the same distro only
  on request. PTY shutdown uses interrupt then EOF; never type an `exit`
  command into a user's shell history.
- **Persisted terminal buffer:** `TerminalRuntime` loads and saves the main
  buffer (scrollback + screen, cells, colors, flags, soft-wrap markers, cursor)
  per distro through `TerminalHistoryStore` and `TerminalSnapshotCodec` in
  app-private `filesDir/terminal_history` (gzip, atomic replace, corrupt files
  ignored). Writes are debounced (250 ms) and flushed when the runtime stops;
  loads and writes share one ordered worker so a clear cannot be overtaken by
  an older save. Restoring keeps the main buffer even if the previous session
  ended on the alternate screen. **Clear** resets the emulator and removes the
  saved file. The toolbar retains a recognized active prompt line locally,
  including pending input, without sending keystrokes to the PTY.
  Shell `clear` (`CSI 3J`) and `reset` (`ESC c`) also clear
  scrollback and the persisted buffer. Force stop/process death still loses the
  live PTY, but the last saved main buffer is restored the next time that
  distro's terminal starts. Alternate-screen contents (`vim`, `less`, `htop`)
  are not persisted.
- **Prompt restoration:** `TerminalEmulator.restoreForNewShell` handles a
  new PTY only. Replace the trailing recognized idle login prompt and
  contiguous identical stale copies, including soft wraps into scrollback.
  Keep earlier output and pending commands as inert text. Never send input
  to redraw a prompt, filter normal shell output, or run this cleanup when
  reattaching to a live background session. A keyboard resize may trigger
  Bash or ash to redraw the current line. Keep the cursor on that line by
  discarding unused rows below it before moving it into scrollback.
  `TerminalPromptTest` replays login and resize sequences captured with
  Ubuntu, Debian and Alpine. On device, reopen a foreground-only terminal
  repeatedly, toggle the keyboard with empty and partially typed input,
  and verify that the prompt stays single and history remains accessible.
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

- Debug test APKs are debuggable, signed with a local debug key,
  execute downloaded Linux user space through PRoot, and request
  foreground-service and notification permissions. `standard` debug builds
  also request `MANAGE_EXTERNAL_STORAGE` and `REQUEST_INSTALL_PACKAGES`; `play`
  builds omit those two restricted permissions and hide/disable their features.
  Play Protect and other scanners can flag debug APKs.
- This is expected for debug builds and is not evidence of malicious code, but
  it is not a guarantee of safety. See `docs/SECURITY.md` for the full
  explanation, verification commands, debug-vs-release differences, flavor
  comparison, and safe Play Protect testing procedure. Keep that explanation
  explicit when documenting test APK delivery.

### Build environment

- Release application ID and namespace: `com.mdfpva.asl`. Both debug flavors
  use `com.mdfpva.asl.debug` (ASL Debug) with separate data. Never present
  debug builds as updates to a release installation.
- `playPreview` inherits release settings and uses the official ASL name
  and icon for media capture. Its test key and `.debug` ID replace the
  corresponding debug installation. Only `playRelease` is for Play uploads.
- Store media: five shared 9:16 phone screenshots are under
  `fastlane/metadata/android/en-US/images/phoneScreenshots/`. For Play,
  insert `docs/play-assets/phoneScreenshots/5.png` before the shared
  server screenshot (sixth in Play, fifth in standard). The Play file manager
  omits standard's optional all-files controls. Verify current screenshots
  against the target release; they include post-v0.6.2 improvements. Keep
  raw device captures and review recordings out of Git. See `docs/PLAY.md`.
- **HTTP demo (both flavors):** `scripts/asl-server.py` is an optional,
  standalone Python 3.7+ example for all distros. Run it explicitly from
  ASL storage. It binds only to `127.0.0.1`, serves an in-memory HTML page
  and a real ICO file, and returns 404 for unknown paths. Run
  `python3 scripts/test-asl-server.py` to check responses. For the stock
  `python3 -m http.server`, put `favicon.ico` alongside `index.html` in the
  directory actually served. An empty `touch` placeholder is not an icon.
  Check the request path and port before diagnosing a 404. Never filter
  errors, intercept guest HTTP traffic or populate user web roots at startup.
- `minSdk 26`, `targetSdk 36`, `compileSdk 37` with minor version 2.
- JDK 17; Gradle 9.9.4.
- PRoot host tools: GNU Make, GNU awk and binutils (`readelf`).
- Android SDK packages: `platforms;android-37.2` and
  `build-tools;37.0.0`.
- Android NDK `30.0.16248370` is used in CI/F-Droid; the native build script
  falls back to Termux clang targeting `aarch64-linux-android26` when no NDK
  is installed locally.
- Distribution flavors: `standard` (GitHub/F-Droid) and `play` (Google Play).
- In Termux/aarch64, use the native `aapt2` through
  `android.aapt2FromMavenOverride=$PREFIX/bin/aapt2`.
- Project Gradle settings limit memory usage for Android/Termux.
- Audit scope, preservation safeguards, test procedures and outstanding
  verification for v0.6.4: `docs/AUDIT-0.6.4.md`.

## Development workflow

### Keep standard and Play in sync

- Maintain `standard` (GitHub/F-Droid) alongside `play` for every relevant
  improvement. Put shared terminal, distro, package manager, PRoot, storage
  and UI fixes in common sources. Review both variants even when an issue
  was discovered in `playPreview`. Keep permission, APK handoff and
  distribution-specific UI differences intentional.
- Test both flavors and verify the standard APK alongside the Play package.
  Pass packages from the same build together to `scripts/check-android-package.py`
  to compare the bundled native runtime and shims. Use separate invocations
  for unrelated builds. Check the restricted permissions separately.
- Commit completed changes locally with their tests and documentation.
  Update this file when behavior or release procedures change. Never push,
  bump, sign for publication or publish without explicit authorization.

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
# Run unit tests and build both debug flavors (reliable in Termux)
ANDROID_HOME="$HOME/android-sdk" gradle \
  :app:testStandardDebugUnitTest :app:testPlayDebugUnitTest \
  :app:assembleStandardDebug :app:assemblePlayDebug \
  --no-daemon --console=plain

# Build the standard debug APK and copy it to Android Downloads
make apk

# Run standard unit tests and build/copy the debug APK
make verify

# Run the standard unit tests only
gradle :app:testStandardDebugUnitTest --no-daemon --console=plain

# Rebuild all native libraries and compatibility shims from source
bash scripts/build-native-libs.sh

# Build signed release standard APK and Play AAB when signing env vars are set
gradle :app:assembleStandardRelease :app:bundlePlayRelease \
  --no-daemon --console=plain
```

`Makefile` reads `versionName` from `app/build.gradle.kts` for the versioned
debug APK filename in Android Downloads and builds the `standard` flavor.

### Google Play release checks (parked)

The user has chosen to prioritize Standard. Do not spend implementation effort
on these checks unless the user reopens the Play track. Record any new policy
guidance in `docs/PLAY.md`; a signed bundle alone does not establish eligibility.

- [x] Submit the executable-code policy inquiry to Play support (user confirmed).
- [x] Specialist guidance received: the current Play design is blocked because
  PRoot directly executes external rootfs ELF files and apt/apk can download
  more external ELF code. AAB-bundled executables originate from Play, but
  external package downloads remain restricted. Asset packs are not intended
  for executable code. Do not upload the current build to any Play track.
- [x] Preserve Standard's full PRoot feature direction; the user confirmed this
  product decision on 2027-01-01. The QEMU TCG prototype
  booted an Alpine guest, used HTTPS and installed/executed an external guest
  package persistently, but the first Bash benchmark was roughly 51x slower
  than host (single rough sample). No `/dev/kvm` or AVF feature was exposed on
  the tested Android 13 Xiaomi. Do not pursue local TCG as production-ready on
  this device. A Play VM remains an unapproved, separate investigation and
  must not weaken or delay Standard. A remote SSH client would be a different
  product. See `docs/PLAY.md`.
- [ ] Confirm `arm64-v8a` filtering in the final signed AAB and Play device
  catalog: every supported ABI must contain PRoot, its loader and JNI libraries.
- [ ] Verify the offline privacy dialog on device and publish the same revision
  at a public HTTPS URL. Reconcile Android backup, terminal history, automatic package-index
  refresh and third-party network requests with the policy and Data safety.
- Current code review found no analytics, ads, crash-reporting or tracking
  dependency; the downloader and automatic package-index requests still expose
  network metadata to external hosts. See the 2027-01-01 notes in `docs/PLAY.md`.
- [ ] Run both flavors' tests and debug builds plus `:app:lintPlayRelease`.
  After explicit release authorization, verify the exact signed `playRelease`
  AAB with `bundletool validate`, `dump manifest`, `dump config`, `jarsigner`
  and `keytool`. Check the current target API, version code, upload certificate,
  permissions, extracted native libraries and 16 KB ELF alignment.
- [x] Developer account verification confirmed by the user.
- [x] ASL dashboard confirmed package name and closed track setup access.
- [ ] Keep at least 12 testers opted in for 14 continuous days before
  applying for production access. Internal testing is optional.
- [ ] Confirm account type, signing identity,
  contact email, listing assets, app content forms and `specialUse` service
  declaration with a demonstration video. Check the Console for testing rules.
- [ ] With authorization, test Play-delivered splits on arm64 devices with
  4 KB and 16 KB pages. Check all distros, PTY, background stop/resume,
  forwarding, SAF, restricted feature gates and upgrades without data loss.
  Review pre-launch reports and confirm production access before rollout.

### Delivery workflow

- Update this file and `README.md` when behavior, build steps, or compatibility
  shims change.
- Run the unit tests and debug build before considering a fix complete.
- Commit each completed fix locally. Do not push unless the user asks.
- For user testing, copy the debug APK to Android Downloads
  (`/storage/emulated/0/Download` or `~/storage/downloads`) with a clear
  versioned filename and report its SHA-256.
- For the v0.6.4 audit, use the device checklist below. Do not ask the user to
  uninstall ASL or delete an existing distro to test persistence.
- User reported the manual Android checklist passed; Termux returned
  `getconf PAGE_SIZE = 4096` (4 KB). This records a successful report on a
  4 KB environment only; it does not verify runtime behavior on 16 KB devices.
  The user reported and then confirmed fixing Android-file rename. Rename no
  longer gates on the target file's `canWrite()` result; filesystem/SAF
  rename operations decide permission. SAF calls
  `DocumentsContract.renameDocument` directly because AndroidX's
  `SingleDocumentFile.renameTo()` is unsupported and throws. A unit test covers
  a read-only file in a writable parent plus destination collision.
  Both current debug APKs passed `zipalign -c -P 16 4`; their ARM64 ELF LOAD
  segments, including the bundled compatibility shims, have 16 KB alignment.
  The user has no 16 KB device, so runtime testing on 16 KB hardware is
  unavailable. Device model, Android version and the distro-by-distro results
  were not provided. Final diff review found no blocking issue. Release
  APK/AAB checks remain open.
- Explain debug-APK security/Play Protect warnings using `docs/SECURITY.md`;
  never present a debug build as a production release or claim it will pass
  every scan.
- Do not bump the version, publish a release, or prepare release artifacts until
  the user confirms testing and asks for a release.

### Current named-instance test (2027-01-02)

- Install `/sdcard/Download/ASL-test/asl-multi-instance-test-debug.apk`.
  This debug build uses a separate application ID; it installs alongside a
  release build and does not share its data. Do not uninstall the release app
  to test debug.
- Follow `docs/DISTRO-INSTANCES.md` → **Manual test checklist**. Report the
  phone model/Android version, installation results and any failure screenshots.
- Legacy migration is covered by repository tests. Verify migration on device
  later with a same-signature Standard upgrade; a debug install cannot read the
  release app's private rootfs.

### Historical v0.6.4 manual Android test checklist

Definitions and where commands go:

- **ASL Terminal** means the terminal screen inside ASL, after opening one
  particular Linux distribution. Linux commands (`cat`, `apk`, `apt-get`) go
  there, not in Termux.
- **Termux prompt** means the ordinary Termux shell, outside ASL and outside
  any ASL Linux terminal. The `adb shell ...` command goes there, if `adb` is
  connected and available. Shizuku grants shell access to compatible tools;
  it does not necessarily install the `adb` command itself.
- **Restart** means force-stop ASL and open it again. It does not mean
  uninstalling ASL. **SAF** is Android's folder chooser: ASL's “Add phone
  folder” button opens it so the user can grant access to one chosen folder.
- **16 KB pages** describe the phone's memory-page size, not storage space.
  `getconf PAGE_SIZE` normally prints `4096` (4 KB) or `16384` (16 KB). Do not
  ask the user to change this setting.

Do these steps in order:

1. **Install the APK without uninstalling ASL.** In Android's Downloads app,
   tap `asl-v0.6.3-debug.apk` and accept Install/Update if offered. This is the
   Standard debug APK; its displayed version remains 0.6.3 because no version
   bump was authorized. If Android refuses the update or reports a signature
   conflict, stop and record the exact message. Do not uninstall ASL or clear
   its data to get past the error.
2. **Check the installed distros.** Open ASL → **ASL Files** and write down
   which of Alpine, Ubuntu and Debian are listed. Do not delete or reinstall
   any listed distro. If one is absent and the user wants all three tested,
   install only that missing distro once from **Distro Store**. Installation
   can download a large archive and needs internet.
3. **Run the Linux/persistence commands once per installed distro.** For each
   distro, tap its **Terminal** row in ASL Files. At that distro's ASL Terminal
   prompt, run these lines:

   ```sh
   cat /etc/os-release
   id
   printf 'ASL audit persistence check\n' > /root/asl-audit-persistence.txt
   cat /root/asl-audit-persistence.txt
   ```

   The first command must identify the distro. The last must print exactly
   `ASL audit persistence check`. Keep a note of each result.
4. **Test package installation in each distro separately, at that same ASL
   Terminal prompt.** These commands need internet. Run the Alpine command
   only in Alpine:

   ```sh
   apk update && apk add --no-cache nano
   ```

   Run the Debian/Ubuntu command in each of Debian and Ubuntu:

   ```sh
   apt-get update && apt-get install -y nano
   ```

   Do not run `apt upgrade`, `apk upgrade`, or any full-system upgrade. It is
   okay to leave `nano` installed. If a command fails, copy its exact error;
   do not try other repair or removal commands.
5. **Test persistence across an ASL restart.** On Android, open Settings →
   Apps → ASL → **Force stop**, then launch ASL again. Return to each same
   distro's ASL Terminal and run:

   ```sh
   cat /root/asl-audit-persistence.txt
   ```

   Each must still print `ASL audit persistence check`. Do not uninstall ASL
   or the distros: this test is a restart, not a reinstall.
6. **Test SAF folder access in ASL.** Open ASL → **ASL Files** → **Add phone
   folder**. Android's folder chooser appears. Select a test folder under
   Documents (make `ASL-audit` there if Android offers “New folder”), then
   grant access. Back in ASL, open that selected folder, press **New folder**
   and create `asl-test`. Go back and reopen the selected folder; confirm
   `asl-test` is still listed. Do not delete or rename personal files. This
   checks Android's selected-folder permission, not PRoot mounts.
7. **Test cut/paste and delete only test folders.** In that selected test
   folder, create empty folders `asl-audit-src` and `asl-audit-dest`. On the
   source row choose **More → Cut**, open the destination, then tap the
   **Paste/Move … here** button shown at the top. Go back and confirm the
   source is gone from its old location and now exists inside the destination.
   At the parent folder, choose **More → Delete** for the test destination and
   confirm; it and its nested test source should disappear. Stop and report
   any error instead of retrying against other files.
8. **Check the phone's page size if possible.** Leave ASL. At the normal
   Termux prompt (not an ASL distro terminal), run:

   ```sh
   adb shell getconf PAGE_SIZE
   ```

   If `adb` is unavailable in Termux, run `getconf PAGE_SIZE` in the
   ADB/Shizuku-provided shell instead. Report `16384` for a 16 KB device or
   `4096` for a 4 KB device. If neither command works, report the exact
   message; do not install/uninstall apps or change Android settings for this
   check.
9. **Report results.** Send the phone model and Android version; whether APK
   installation succeeded; which distros were tested; the outputs/errors from
   steps 3–8; and screenshots of failures. Leave ASL and all existing distro
   data installed. The temporary Linux text file and `asl-test` folder can be
   left in place or removed later if desired.

## Limitations

- Do not use `chroot`, `/dev/kvm`, or `systemd`; they are not available in
  this unrooted PRoot environment.
- PRoot adds overhead, and large downloads, extraction, and builds can be slow.
- Access to shared Android storage is limited by Android's storage model.
- The app currently targets arm64-v8a.
- The `play` flavor has no shared-storage all-files access, persistent real-path
  binds, or APK handoff; SAF folders and app-private storage remain available.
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

Standard is the active product priority. Multiple named distro instances are
implemented end to end; get manual Android feedback using the checklist in
`docs/DISTRO-INSTANCES.md`. After verification, the next feature is safe
per-instance backup and restore. Play work is parked. Milestones remain subject
to testing and explicit release approval:

- **v0.6.4:** audit security, data integrity, performance, stability and
  Android compatibility. Address confirmed regressions before adding features.
- **v0.7.0:** multiple named distro instances, migration and lifecycle support.
- **v0.8.0:** per-instance backup and restore, then storage usage reporting.
- **v0.9.0 / v0.10.0:** terminal customization, then multiple sessions per distro.
- **v0.11.0:** local rootfs imports with archive validation.
- **v0.12.0 / v0.13.0:** tablets and external displays, then Android TV and desktop mode.
- **v1.0.0:** stable milestone after the core workflows have matured.
  Graphical Linux support remains a separate investigation without a target version.

### Previous milestones and longer-term directions

1. **Core app (`v0.5.2`):** distro installation, PRoot, persistent terminal,
   Android storage integration, and Compose UI are implemented.
2. **Release `v0.5.3`:** unified privacy-first file explorer (installed distro
   roots beside user-granted Android folders, external editing, APK handoff,
   persistent binds) and TCP port forwarding MVP are implemented.
3. **Release `v0.6.0`:** background terminal sessions and port forwards,
   per-distro sessions and notification switching, SSH defaults for new
   installs, automatic package-index refresh, the Alpine `apk` PRoot fix, and
   the terminal usability pass (high-contrast colors, persisted terminal
   content until an explicit **Clear**, a more visible key bar with working
   **Alt** and **Super** modifiers, and **Select all**) are implemented.
4. **Graphics investigation:** diagnose a concrete failed graphical-environment
   attempt before designing a supported approach; keep it separate from the
   terminal usability pass.
5. **Cheap server direction:** make an inexpensive Android phone or tablet easy
   to operate as a headless Linux server: guided SSH onboarding and key setup,
   reliable background sessions for `sshd` and user services, clear local-network
   exposure and firewall guidance, persistent storage/bind defaults, battery and
   foreground-service expectations, and simple status/start/stop controls.
   Keep it rootless and PRoot-based, and document Android background limits.
6. **TV/desktop direction:** research and design large-screen use on Android TV,
   tablets in desktop mode, and external displays: D-pad/remote focus
   navigation, keyboard/mouse support, scalable terminal layout and multi-window
   behavior, and a desktop-style launcher. Graphical Linux support remains a
   separate feasibility track.
7. **Advanced:** graphical Linux applications, distro marketplace, and
   container backup/restore.
8. **Publishing:** validate persistent signing secrets and publish a signed
   GitHub Release when requested. F-Droid readiness now includes complete
   native sources, source-built libraries and license notices. For resubmission,
   update the recipe in `docs/PUBLISHING.md` to the latest tested release and
   verify full APK reproducibility in F-Droid CI. Google Play
   readiness includes the `play` flavor, signed AAB build path, privacy policy,
   and submission checklist in `docs/PLAY.md`; store submission still requires
   user confirmation and Play Console/store assets.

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

The original app code is licensed under `AGPL-3.0-or-later`. Bundled PRoot is
separately licensed under `GPL-2.0`, talloc under `LGPL-3.0-or-later`, and
libandroid-shmem under `BSD-3-Clause`; preserve their source, licenses, and
notices.
