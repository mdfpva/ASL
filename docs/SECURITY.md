# Security, signing, and scanner warnings

## Scope

ASL runs Linux distributions locally on Android using PRoot. It downloads root
filesystems, executes Linux user-space binaries inside app-private storage, and
can optionally expose shared Android storage and TCP ports.

Test APKs handed over during development are **debug builds produced from this
source tree**. They are not Play Store releases and are not submitted to
Google's app-scanning infrastructure. Android Play Protect and other security
scanners may warn about or block them. This document explains the concrete
reasons for those warnings and how to verify a build. It does **not** claim
that debug builds pass every security scan.

## Why debug test APKs trigger security warnings

### 1. Unknown distribution and signing identity

- The APK is sideloaded from outside the Play Store. Google Play Protect has no
  established developer or app reputation for a locally built debug APK.
- Debug builds are signed with a local debug keystore, not the project's
  persistent release key. In this workspace the debug certificate is:

  - Subject/issuer: `CN=FreeCode Debug, O=FreeCode, C=US`
  - Certificate SHA-256:
    `06:B8:AD:35:02:6F:21:ED:8C:C5:1A:59:DA:5D:34:0F:A2:15:EB:78:06:E2:A1:42:6B:37:8F:5A:B7:E2:17:E0`

  The local debug keystore is not a secret, is not registered as an official
  publisher identity, and can differ on another development machine. That is
  expected for debug builds, but scanners treat unknown self-signed identities
  with lower trust.

### 2. Debuggable build flag

- Debug APKs include `android:debuggable="true"`. This deliberately enables
  development capabilities such as attaching a debugger, `run-as`, and extra
  runtime diagnostics.
- A debuggable production-style app can expose more attack surface if a device
  is compromised or another app/developer tool gains access. Security scanners
  therefore penalise debuggable APKs even when the code is safe.
- Release builds are not debuggable and are signed with the GitHub Actions
  release key configured through repository secrets.

### 3. Sensitive Android permissions

The manifests declare the permissions below. Their presence increases the
scanner risk score and must be understood before installing:

| Permission | Flavor | Why ASL requests it | User control and scope |
| --- | --- | --- | --- |
| `INTERNET` | both | Downloads verified rootfs archives, permits package managers and user commands to use the network, and supports TCP port forwarding. | Normal permission; required for the app's core functions. |
| `MANAGE_EXTERNAL_STORAGE` | `standard` only | Optional opt-in for the file explorer and persistent PRoot bind mounts that need real shared-storage paths. SAF-selected folders and app-private storage work without it. | Granted explicitly by the user in Android Settings ("All files access"). It exposes shared internal/removable storage when Android allows it, not other apps' private data or protected system partitions. This is a restricted permission for store distribution; the `play` flavor omits it and hides the feature. |
| `REQUEST_INSTALL_PACKAGES` | `standard` only | Lets the file explorer hand an APK to Android's system package installer ("Open with"/install flow). | Android still asks the user to confirm each installation; ASL cannot install packages silently. The `play` flavor omits it and disables APK handoff. |
| `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_SPECIAL_USE` | both | Keeps a user-requested terminal session and its TCP port forwards alive while ASL is in the background. | Used only when the user enables **Background: On**; an ongoing notification is shown and **Stop session** ends it. The manifest declares the `specialUse` subtype; Google Play requires a matching declaration in Play Console. |
| `POST_NOTIFICATIONS` | both | Displays the foreground-service notification on Android 13+. | Runtime permission requested only when background mode is enabled. |

Store policies (especially Google Play) restrict or require declarations for
`MANAGE_EXTERNAL_STORAGE`, `REQUEST_INSTALL_PACKAGES`, and special-use
foreground services. The `play` flavor removes the two restricted storage/
package-install permissions, while `standard` remains the GitHub/F-Droid build
with the opt-in shared-storage and APK-handoff features. F-Droid or
self-distribution has different review rules, but permissions still make
scanners more cautious.

### 4. Native executables and download/execute behaviour

- The APK contains ARM64 ELF binaries: PRoot, its loader, talloc,
  android-shmem, the PTY JNI shim, and compatibility shims
  (`liblinkfix.aarch64.so`, `libapkprootfix.aarch64.so`). They are compiled at
  build time from the checked-in sources in `third_party/` and
  `app/src/main/cpp/`; no prebuilt ELF binaries are stored in the repository.
  The app also executes shell, package managers, and other Linux user-space
  programs after extracting a rootfs.
- At runtime ASL downloads Alpine, Ubuntu, or Debian rootfs archives from the
  official URLs listed in `DistroCatalog`, checks their SHA-256 before
  extraction, and runs them inside a PRoot fake root (`-0`).
- Heuristic scanners can interpret "download native payload and execute it" as
  dropper/container/emulator-like behaviour. In ASL this is the intended
  Linux-container feature, confined to app-private storage; ASL does not use
  Android root, `chroot`, `/dev/kvm`, or `systemd`.
- The rootfs itself is not bundled in the APK; package contents come from each
  distribution's own repositories. Network activity is therefore expected and
  required.

### 5. Incomplete scanner reputation

A new local debug APK may be flagged as unknown or "harmful" until reputation
exists. This can be a false positive, but it is not proof of safety by itself.
Verify the source, commit, file hash, signer, and permissions before installing.

## Debug test builds vs release builds

| Property | Debug test APK | Release APK / AAB |
| --- | --- | --- |
| Build type | `debug` (`standard` flavor for `make apk`) | `release` (`standard` APK for GitHub/F-Droid, `play` AAB for Google Play) |
| `android:debuggable` | `true` | `false` |
| Signer | Local debug key (currently `CN=FreeCode Debug`) | Persistent project release/upload key from GitHub Actions secrets; Play App Signing re-signs Play installs with Google's key |
| Checksum | Reported with each test handoff | Published as `SHA256SUMS` with the GitHub Release/artifact |
| Distribution | Manual side-load for testing | GitHub Release / F-Droid / Google Play |
| Expected scanner behaviour | High chance of Play Protect warning/block | Lower risk than debug, but sideloaded builds remain unknown until established; `standard` still requests restricted permissions, `play` does not |

Important:

- Current debug builds install alongside releases as ASL Debug
  (`com.mdfpva.asl.debug`) with separate private data. Older debug builds used
  the release package name with a different signature. Never uninstall a
  working installation to try a debug APK: uninstalling deletes its private
  distributions. Use a matching release signature for in-place updates.
- A release build removes the debuggable flag and uses a stable signing
  identity, but **no build is guaranteed to pass every scanner**. Store
  publication additionally requires policy compliance; the `play` flavor avoids
  the `MANAGE_EXTERNAL_STORAGE` and `REQUEST_INSTALL_PACKAGES` restricted
  permissions and disables those features at runtime.
- The proposed F-Droid recipe requests verification of the developer-signed
  GitHub APK. If verification succeeds, both channels can use the same signing
  certificate. F-Droid or Google Play may otherwise use a different key.
  Check signing compatibility before switching channels. Uninstalling deletes
  private app data, including installed distributions; back up first.

## Verify a test APK before installing

Only install an APK received through a trusted channel. Then check:

```bash
# 1. Compare the SHA-256 with the value reported for that test build.
sha256sum ASL-debug-test-<date>-<revision>.apk

# 2. Inspect the signing certificate (Android SDK build-tools).
#    On a desktop, run apksigner directly; Termux can run the wrapper with bash.
"$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --verbose --print-certs \
  ASL-debug-test-<date>-<revision>.apk
# Termux equivalent:
bash "$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --verbose --print-certs \
  ASL-debug-test-<date>-<revision>.apk

# 3. Inspect manifest permissions/debuggable state (optional).
#    Desktop:
"$ANDROID_HOME/build-tools/37.0.0/aapt2" dump badging \
  ASL-debug-test-<date>-<revision>.apk | grep -E 'package:|debuggable|uses-permission'
# Termux: use the native aapt2 package instead of the x86_64 SDK binary:
aapt2 dump badging ASL-debug-test-<date>-<revision>.apk | \
  grep -E 'package:|debuggable|uses-permission'

# 4. Inspect bundled native libraries and assets.
unzip -l ASL-debug-test-<date>-<revision>.apk | \
  grep -E 'assets/|lib/arm64-v8a/'
```

The expected debug signer for builds produced from this workspace is shown
above; a different local debug key on another machine is normal only if that
machine built the APK from trusted source.

The strongest verification is to build the APK yourself from the reviewed
commit, run the unit tests, and compare the commit and reported SHA-256.

## Handling a Play Protect warning during testing

1. Confirm the file came from the expected conversation/release and that its
   SHA-256 matches.
2. If Play Protect offers **More details → Install anyway**, use that path for
   a verified test build.
3. If installation is blocked entirely, temporarily disable **Play Store →
   profile → Play Protect → settings → Scan apps with Play Protect**, install
   the APK, and **re-enable scanning immediately afterwards**.
4. Prefer `adb install -r <apk>` when ADB is available.
5. Test on a non-critical device/profile with backups. Play Protect may remove
   a debug build and app data can be lost when an app is uninstalled or
   removed.
6. Never leave Play Protect disabled and never bypass warnings for an APK
   whose source and checksum you cannot verify.

If a release build is flagged, report the exact warning text, APK filename and
SHA-256, signer certificate, Android version/device, and whether the warning
appeared on install, launch, or scan. Do not share private keystore files or
passwords.
