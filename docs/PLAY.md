# Google Play readiness

ASL is **not submitted to Google Play yet**. This document prepares the
technical build and the Play Console declarations. Do not upload or roll out a
release until the user confirms testing and explicitly asks for it.

## Signed release verification — 2026-12-31

[ASL v0.6.3](https://github.com/mdfpva/ASL/releases/tag/v0.6.3), code 14,
passed [CI](https://github.com/mdfpva/ASL/actions/runs/52904722448) at
`7568af18bd86bd68f19c59da3806a9e31c563842`. Both downloaded artifacts
matched `SHA256SUMS` and the existing ASL signing certificate:

- `ASL-v0.6.3.apk`: `7a39dec135a9db9189d504626a699d96fe2c17fb927cb79aa33895048b42ec2a`
- `ASL-v0.6.3-play.aab`: `1a17ac1a9cfd85585778c623001dc2f8bcf219fbf77d370b30cdc30a163b3dc4`

Both debug flavors passed 131 tests each. Play release lint reported 0 errors
and 34 warnings. The signed packages have identical ARM64 native payloads;
all eight ELF files have 16 KB LOAD alignment. The signed APK's PRoot
passed `scripts/test-htop.py` against Alpine, Ubuntu and Debian on Android.
This tests the extracted runtime, not Play-delivered splits or an in-place
app upgrade.

Bundletool 1.18.3 validated the bundle. The manifest targets API 36, has
backup disabled and native extraction enabled, and omits the two restricted
permissions present in standard. `jarsigner` verified the bundle with the
previous streaming-manifest warning. `JarFile` verified all 267 payload
entries against the expected signing certificate. Confirm Play acceptance
separately.

The standard APK and Play bundle share the terminal, PRoot statistics and
debconf fixes. The user confirmed developer account verification. Resolve
the executable delivery policy and complete the release checks before upload.

## Signed release verification — 2026-12-30

[ASL v0.6.2](https://github.com/mdfpva/ASL/releases/tag/v0.6.2), code 13,
passed [CI](https://github.com/mdfpva/ASL/actions/runs/52769038686).
The downloaded `ASL-v0.6.2-play.aab` SHA-256 was
`1044ca9315c30de6bcd5fd86489ed8a057cca8e8d0afaeb2071d9acceaf9e2b2`.
Both artifacts matched SHA256SUMS and the expected release certificate.
Bundletool validated the AAB. Its manifest targets API 36, disables backup,
extracts native libraries and omits the two restricted permissions. Only
arm64-v8a is packaged. All eight ELF files have 16 KB LOAD alignment.
`jarsigner` still warned about streaming verification; `JarFile` verified
all 267 payload entries. Confirm Play acceptance and device behavior separately.
The public privacy URL returned HTTP 200 with the December 30 policy and
corrected contact address.

## Development changes — 2026-12-30

The changes below apply to v0.6.2 (version code 13). The published v0.6.1 AAB
still has the issues recorded in the historical assessment.

The user tested `ASL-Debug-v0.6.1-play-session-fix.apk` on a Xiaomi 2201116SG
(4 KB pages) and confirmed Ubuntu history, ASL storage, Alt and Super with
`x` and arrows, Clear, and Stop session → Start session. Both debug builds
passed 120 tests per flavor. Play-delivered splits and 16 KB devices still
require testing.

Earlier validation before the session fixes: 117 tests per flavor passed. The two
APKs and Play debug AAB passed the package checker, and bundletool validated
the debug AAB. Release lint reported zero errors and 35 warnings, including
the expected ChromeOS x86_64 warning for the arm64-only build.

- Both flavors now filter ABIs to `arm64-v8a`. Check future packages with
  `python3 scripts/check-android-package.py <apk-or-aab>` and confirm Play
  device eligibility after upload.
- Distro Store → Privacy policy displays the bundled `docs/PRIVACY.md`
  offline. Android backup is disabled and Android 12+ extraction rules
  exclude the app's data from cloud backup and device transfer. Review
  the backup and DNS disclosures before publishing the same policy online.
- The feature graphic is ready for review. Capture actual Play-flavor screens
  on a test phone: the Distro Store and a terminal with no sensitive history.
- The terminal factory uses `applicationContext`; `onCleared` releases the
  runtime, clears the service reference and unbinds. Check these paths on a
  device when testing rotation and background sessions. The two asset shims
  are for guest glibc/musl, not Android JNI. Verify guest tools after updates.

## Step 2 — Policy clarification (response received; current design blocked)

The user shared the Play Support response on 2027-01-01. It says:

- A PRoot guest rootfs containing native ELF executables is external
  executable code. PRoot runs those binaries directly on the CPU, not inside
  the policy's exempt VM/interpreter with only indirect access to Android APIs.
  The current external-rootfs download flow therefore does not qualify.
- User-initiated `apt`/Alpine `apk` installation of native ELF code from
  external repositories is also restricted.
- Bundling executable components directly in the AAB means that initial code
  originates from Play. That does **not** make subsequent downloads from
  external Linux package repositories acceptable. Play Asset Delivery asset
  packs are not intended for executable code.
- This was policy guidance, not a pre-compliance approval. Formal review may
  take up to seven days and can request further changes.

**Do not upload the current Play build to internal or closed testing.** Those
tracks still distribute it through Play and are not a workaround for the
identified issue. Keep the standard GitHub/F-Droid flavor separate.

The product decision is now one of:

1. Keep ASL standard-only and stop preparing a Play release of the current
   PRoot/package-manager design.
2. Investigate a real full-system VM for Play. This is the only researched
   direction that plausibly retains a general Linux userspace, guest networking
   and package managers while keeping guest code behind a VM boundary. It is
   not yet confirmed by Play Support and must not be treated as compliant.

Do not make this architectural choice, upload a bundle, or submit for review
without the user's decision and explicit authorization. Keep private case
details out of Git.

### Play-compatible Linux architecture assessment — 2027-01-01

The user wants both editions: Standard should retain the most capable
rootless/PRoot experience without Google Play constraints; Play should retain
as much general Linux functionality as possible. Keep these as separate
product targets. Do not weaken Standard to solve a Play policy issue.

**Candidate A — current PRoot design: reject for Play.** The support response
directly says the guest ELF files execute on the device CPU rather than inside
an exempt VM/interpreter. Bundling the initial rootfs in an AAB would not
resolve external `apt`/`apk` package downloads. Merely renaming or wrapping
PRoot does not change this.

**Candidate B — preloaded AAB rootfs with package/network restrictions:
technically possible, but does not meet the user's product requirement.**
Removing package installs and network can avoid the specific external-code
path, but leaves a materially incomplete Linux product. Do not pursue it as
the primary solution.

**Candidate C — Android Virtualization Framework (AVF): not a general
availability baseline.** Android's AVF can run VMs on compatible devices, but
the official developer flow centers on Microdroid/pVM and requires platform
virtualization support and VM permissions. Device support is not universal;
ASL currently targets API 26, so AVF cannot be assumed across its install base.
Microdroid is not itself a drop-in general-purpose Ubuntu/Debian/Alpine guest.
AVF is worth a later device-specific prototype only if the product accepts a
restricted device matrix and the app can obtain the required platform access.

**Candidate D — full-system QEMU ARM64 using TCG: technically demonstrated,
but poor performance on the tested phone and not policy-cleared.** QEMU system
emulation boots a separate Linux kernel, unlike PRoot syscall translation. A
guest kernel, userspace, package manager, and downloaded packages ran inside
the guest in the local prototype. This is technically the strongest local-VM
candidate so far, but its performance and Play eligibility remain unresolved.

### Termux prototype result — 2027-01-01

The user ran a non-product prototype on Xiaomi model `2201116SG`, Android 13
(API 33), `arm64-v8a`, 4 KB pages:

- QEMU 11.1.4 from the configured Termux repository. TCG was available;
  `/dev/kvm` did not exist. QEMU listed `nitro`, but that accelerator is for
  AWS Nitro Enclaves, not general Linux guests on Android.
- Booted the official Alpine Virtual 3.25.1 AArch64 ISO under a full-system
  `virt` machine. SHA-256 verified as
  `cf1d3e11b10a910f56c09f5c72209f895ad568cc1bf05518958c3d1675bd4ebd`.
- Created a separate 4 GiB sparse QCOW2 disk in the Termux prototype directory,
  installed Alpine to the guest disk, and booted it without the ISO. The guest
  filesystem, Bash package and a marker file survived a clean reboot.
- QEMU user-mode networking provided DHCP, a default route and DNS. The guest
  fetched Alpine indexes over HTTPS and fetched/installed Bash 5.3.9-r2 from
  the official Alpine repository; Bash ran and reported `aarch64`.
- Performance warning: host Bash 5.3.20 completed 1,000,000 arithmetic-loop
  iterations in 7.57 s. Guest Bash 5.3.9 completed 10,000 in 3.84 s under
  QEMU/TCG. This is a rough single-sample comparison (different Bash patch
  releases); linear normalization suggests about 51x slower in the guest.
  The guest's 1,000,000-iteration trial was interrupted as too slow. Do not
  treat this as a comprehensive benchmark, but it is a strong adverse signal
  for interactive use on this device.
- AVF checks from Termux returned blank for
  `ro.boot.hypervisor.vm.supported` and
  `ro.boot.hypervisor.protected_vm.supported`; `pm list features` listed no
  virtualization feature. This phone does not expose AVF support to this test.
  Separately, AOSP documents AVF Java APIs as API 34+ `@SystemApi` requiring
  the restricted `MANAGE_VIRTUAL_MACHINE` permission, not available to ordinary
  third-party apps.
- One earlier forced QEMU termination left the guest filesystem dirty; Alpine
  repaired it automatically on boot. Subsequent runs used guest `poweroff`.
  No ASL installation or existing user distro was modified.

**Assessment:** do not pursue TCG on this device as a production-quality local
Linux runtime without a substantially faster, supported hardware-VM path. The
test does not establish performance on other devices or Play policy
eligibility. In particular, it does not prove that the QEMU guest/package
download model qualifies for the policy exception.

Expected limitations even if this works:

- TCG is software CPU emulation, not KVM acceleration. ARM64-on-ARM64 may
  still incur substantial translation overhead; expect slower builds,
  package operations and sustained workloads, plus higher battery use. Measure
  on low-, mid- and high-tier devices rather than promising native speed.
- A VM provides a guest Linux kernel, but not unrestricted access to the
  Android host kernel, host devices, kernel modules, raw block devices, or
  privileged Android APIs. “Everything Linux permits” can mean broad guest
  userspace functionality, not host/root capabilities Android does not expose.
- GUI, audio, USB, Bluetooth, camera, Android shared storage, suspend/resume,
  networking and background execution require explicit virtual-device/bridge
  support. Do not claim these work until prototyped. A headless shell and
  user-mode networking are the smallest credible first milestone.
- A bootable guest image and required emulator/native libraries must have a
  redistribution path consistent with Play policy. AAB delivery can establish
  initial code provenance, but must not be used to dodge the policy on later
  code downloads. Get policy guidance on guest package downloads specifically.
- QEMU, guest kernel, rootfs and every redistributed package have separate
  licensing/notices/source obligations. Complete a component-by-component
  license and provenance audit before bundling. Do not assume a distribution
  archive is automatically redistributable.
- Security work is substantial: treat the guest as hostile, restrict host
  interfaces, validate disk/image handling, cap resource use, and test VM
  lifecycle and update/recovery without risking user data.

**Recommended gated plan (no Play product implementation started):**

1. The user sent Play Support a follow-up describing full-system QEMU/crosvm,
   guest Linux, and external guest package downloads. Await the written answer;
   support guidance is not approval.
2. The local Termux prototype established guest boot, persistence, HTTPS,
   package installation and execution, but its first TCG performance sample
   was roughly 51x slower than the host for a Bash arithmetic loop. AVF was not
   exposed on the tested Android 13 phone. Do not continue long benchmark loops
   on this device.
3. Keep Standard's PRoot backend unchanged. Reassess a local Play VM only if
   policy guidance is favorable and an eligible, performant hardware-VM path
   is available to ordinary Play-installed apps across an explicitly chosen
   device matrix. Otherwise consider a distinct remote SSH/client product
   (Linux runs on a user-controlled server, not locally) or keep ASL
   Standard-only; these are product changes, not implementation details.
4. Only after explicit user approval and successful policy, performance,
   security, licensing and compatibility gates, implement a Play backend and
   request formal Play review. Support guidance is not approval; formal review
   remains authoritative.

Official references:

- [Device and Network Abuse](https://support.google.com/googleplay/android-developer/answer/16559646)
- [Android Virtualization Framework overview](https://source.android.com/docs/core/virtualization)
- [Write an AVF app](https://source.android.com/docs/core/virtualization/writeavfapp)
- [AVF Java API restrictions and availability](https://android.googlesource.com/platform/packages/modules/Virtualization/+/refs/heads/main/libs/framework-virtualization/README.md)
- [QEMU system emulation](https://www.qemu.org/docs/master/system/introduction.html)
- [QEMU networking](https://www.qemu.org/docs/master/system/devices/net.html)

### Original short draft (the submitted request was expanded)

**Subject:** Native Linux downloads via PRoot – Device and Network Abuse policy

> Hello Google Play Developer Support,
>
> I am seeking guidance before submitting ASL (com.mdfpva.asl), a rootless
> Linux terminal for Android. The app bundle includes PRoot and its loader.
> PRoot translates system calls; the CPU executes ARM64 Linux binaries
> directly. The Play build does not install Android apps or update ASL externally.
>
> 1. When a user selects Ubuntu, Debian or Alpine, ASL downloads a
> checksum-verified root filesystem from an external source. It contains
> native ELF executables and shared libraries. ASL then refreshes package
> indexes. Is this allowed under the Device and Network Abuse policy?
> 2. If the base filesystem must be delivered through Google Play, may
> users still download and run native Linux packages from external
> repositories using apt or Alpine's apk package manager?
>
> Please point me to the applicable requirements for both cases.
> Source: https://github.com/mdfpva/ASL

## Assessment of v0.6.1 — 2026-12-29: blocked for production

The user confirmed account creation. Account verification, app registration,
Play App Signing and testing status have not been independently verified.

Inspected the existing `ASL-v0.6.1-play.aab` (code 12, SHA-256
`471a9e27552c7ed9c4a30833cea1fb3de57e097d80a8d12e7aeefcccb423e146`).
`SHA256SUMS` matched and bundletool 1.18.3 validation passed. The merged
manifest has the expected package, minimum API 26, [target API 36](https://support.google.com/googleplay/android-developer/answer/11926878),
`extractNativeLibs=true`, the `specialUse` subtype and neither restricted
permission listed below. All 11 packaged ELF files have 16 KB LOAD alignment.
This does not test the loader or downloaded distributions on 16 KB devices.
Both debug builds succeeded and each flavor's test report had 117 passing tests.

`:app:lintPlayRelease` completed offline with **0 errors and 34 warnings**.
Review the two `UnsafeNativeCodeLocation` findings for the guest Linux shims
in assets and two `StaticFieldLeak` findings for the context and service in
`TerminalViewModel`. These are potential issues, not confirmed leaks.
`OldTargetApi` recommends the latest Android SDK; API 36 meets the current
Play submission minimum. Regenerate `app/build/reports/lint-results-playRelease.html`
for the full report on each candidate.

`jarsigner` verified the archive but warned about inconsistent entry signing
between `JarFile` and `JarInputStream`. The manifest is the last ZIP entry,
which prevents streaming verification from reading it first. No duplicate
names were present and `JarFile` verified all 268 payload entries. Confirm
acceptance in Play Console. The certificate SHA-256 is
`0f749f957903d978cb8723bb3e7d5804ad490a7632b682f0349d2f3355e7c73c`;
compare it with the intended upload certificate.

**Device compatibility:** only `arm64-v8a` contains the Linux runtime.
`armeabi-v7a`, `x86` and `x86_64` contain only `libandroidx.graphics.path.so`.
Restrict Play ABI packaging to `arm64-v8a` and verify the resulting splits
and Play device catalog before distribution.

## Local store capture

Run `gradle :app:assemblePlayPreview` for a non-debuggable Play APK with
the official launcher name, icon and release UI. The result is
`app/build/outputs/apk/play/preview/app-play-preview.apk`. It uses the
local debug certificate and `com.mdfpva.asl.debug` so it updates ASL Debug
and keeps its data. Both installed icons can say ASL; choose Open in the
installer. Do not upload this APK or a preview bundle to Google Play.

The local v0.6.2 capture APK was aligned and signed again after importing
the native libraries from the verified Play release AAB. All three DEX
files, eight native files and the policy matched the AAB byte for byte.
A fresh Termux build can produce different native files. Verify any new
capture APK against the corresponding release. Test Play delivery separately.

### Store media review (2026-12-31)

The six phone screenshots are 1224×2176 RGB PNGs (9:16). The Android
status and navigation bars were removed and side margins added without
stretching the app. Use the first four [shared screenshots](../fastlane/metadata/android/en-US/images/phoneScreenshots/)
in order (Distro Store, Fastfetch, htop, TCP forwarding), then
[ASL Files](play-assets/phoneScreenshots/5.png) for Play only, then the
[Python server](../fastlane/metadata/android/en-US/images/phoneScreenshots/5.png).
The standard file manager has additional storage controls. The server
capture shows HTTP 200 for `/` and `/favicon.ico` on port 8090, followed
by a manual stop with Ctrl+C. These captures show v0.6.3 terminal features;
verify them against the Play candidate before submission.

The local 87-second foreground-service recording shows Background Off/On,
an HTTP request to the Python server on loopback port 8080, notification
return, Stop session and restart. It demonstrates background execution;
no TCP forward was active in that recording. Review the Chrome profile
image for privacy before sharing. Keep the recording out of the public
repository and provide a reviewer-accessible link in Play Console.

### Optional Python server capture

With Python 3.7+ installed, copy [asl-server.py](../scripts/asl-server.py)
into **ASL storage** using **ASL Files**. Run the following in a terminal:

```sh
clear
python3 ~/storage/asl-server.py --port 8090
```

Enable **Background: On** and visit `http://127.0.0.1:8090/` in the browser.
Return to ASL and check the response status for `/`. Browsers may cache
icons; visit `http://127.0.0.1:8090/favicon.ico` to request it explicitly.
Both paths should return 200. No port forward is required for direct access.
Use Ctrl+C to stop the server. An occupied port requires a different port
on both sides or stopping the previous server first.

This example serves only the page and icon from memory. It does not change
Python's standard file server or any distro settings. For a file-based demo,
use `python3 -m http.server 8080 --bind 127.0.0.1 --directory "$HOME/demo"`
with both `index.html` and a valid `favicon.ico` in that directory.

## Play build flavor

The `play` flavor is the only variant suitable for Google Play:

| Item | `standard` (GitHub/F-Droid) | `play` (Google Play) |
| --- | --- | --- |
| `MANAGE_EXTERNAL_STORAGE` | declared; optional, disabled by default | **not declared** |
| `REQUEST_INSTALL_PACKAGES` | declared; APK handoff | **not declared** |
| Shared-storage all-files opt-in | available | hidden and disabled in code |
| APK handoff to package installer | available | disabled with a clear message |
| SAF-granted Android folders | available | available |
| App-private storage at `~/storage` | available | available |
| `INTERNET` | declared | declared |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | declared | declared |
| `POST_NOTIFICATIONS` | declared | declared |

Both release flavors share `applicationId = "com.mdfpva.asl"`. Debug builds
use `com.mdfpva.asl.debug` for separate installation. The Play flavor shares the same
`versionCode`/`versionName` with the standard flavor. Feature availability is
controlled by `app/src/play/res/values/features.xml` vs
`app/src/standard/res/values/features.xml`; the repositories and explorer
also check those flags so stale permissions cannot re-enable a restricted
feature in the Play build.

## Build a signed App Bundle

Use Android NDK `30.0.16248370` (CI installs it automatically) and JDK 17:

```sh
export ANDROID_HOME="$HOME/android-sdk"
export ANDROID_KEYSTORE_FILE="$PWD/.android/asl-release.p12"
read -rsp "Release keystore password: " ASL_RELEASE_PASSWORD
printf '\n'
export ANDROID_KEYSTORE_PASSWORD="$ASL_RELEASE_PASSWORD"
export ANDROID_KEY_PASSWORD="$ASL_RELEASE_PASSWORD"
export ANDROID_KEY_ALIAS="asl"
gradle :app:bundlePlayRelease --no-daemon --console=plain
unset ASL_RELEASE_PASSWORD ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_PASSWORD \
  ANDROID_KEYSTORE_FILE ANDROID_KEY_ALIAS
```

Output: `app/build/outputs/bundle/playRelease/app-play-release.aab`.
Verify it before upload:

```sh
jarsigner -verify -verbose -certs \
  app/build/outputs/bundle/playRelease/app-play-release.aab
```

The `v*` GitHub Actions release workflow also builds and verifies this signed
AAB and attaches `ASL-v<version>-play.aab` to the release assets. Each
iteration uploaded to Play must increase `versionCode`; keep the Play upload
key (the `.android/asl-release.p12` keystore and its secrets) backed up and
unchanged.

### Play App Signing and signing identities

Google Play requires Play App Signing for new apps. Register the existing
release upload key (`CN=mdfpva`) and enroll when creating the app. Google then
re-signs releases with the Play app-signing key:

- The Play-installed app is signed by Google's app-signing key, not the upload
  key directly.
- Decide on the app-signing identity before enrollment. A different signing
  identity can prevent updates over GitHub installations. Back up distributions
  before uninstalling; uninstalling deletes private app data.
- Keep the upload keystore available in case the upload key must be reset; do
  not commit it or paste passwords into chat/issues.

## Privacy policy

Google Play requires a publicly reachable HTTPS URL for the privacy policy.
GitHub Pages publishes [`PRIVACY.md`](PRIVACY.md) from `/docs` on `main`.
Use this URL in Play Console:

```text
https://mdfpva.github.io/ASL/PRIVACY.html
```

Check the URL without logging in and compare it with Distro Store → Privacy
policy. Update the effective date whenever the policy changes.

## Play Console setup checklist

Complete identity and contact verification first. For a new personal account,
follow the [device verification instructions](https://support.google.com/googleplay/android-developer/answer/14316361)
in the Play Console mobile app using a physical, non-rooted Android 10+ phone.

1. **Create the app:** package `com.mdfpva.asl`, default language `en-US`,
   app name `ASL`, free app, category Tools/Utilities (choose the closest Play
   category). Store settings showed App with no category or public contacts
   selected. Suggested support email: `mdfpva@outlook.com`; website:
   `https://github.com/mdfpva/ASL`. Phone is optional. Choose up to five
   relevant tags from the Console; the saved page only showed a partial list.
2. **Enroll in Play App Signing:** register the release keystore as upload key
   and store fresh backups of the keystore and passwords.
3. **Upload an internal testing release:** upload
   `app-play-release.aab` from `:app:bundlePlayRelease` to the Internal testing
   track first, add yourself as tester, install from the Play link, and test
   distro install, terminal, background mode, SAF folder, files, ports, and
   updates from a lower version code. Test uninstall separately on disposable data.
4. **Store listing:** use the fastlane texts in
   `fastlane/metadata/android/en-US/` (`title.txt`, `short_description.txt`,
   `full_description.txt`, `changelogs/<versionCode>.txt`). Add the required
   graphics under `fastlane/metadata/android/en-US/images/`:
   - `icon.png`: 512×512 32-bit PNG (a matching 512×512 icon is checked in);
   - `featureGraphic.png`: 1024×500 RGB PNG banner (checked in);
   - `phoneScreenshots/1.png`, `2.png`, ...: at least 2 phone screenshots
     (PNG/JPEG, 16:9 or 9:16, 320–3840 px; see the store media review above);
   - the en-US listing reached review with the icon, feature graphic and
     six phone screenshots. Both tablet fields were empty. On 2026-12-31
     Store listings showed the default listing ready to send for review.
     Follow the [AI asset declaration guidance](https://support.google.com/googleplay/android-developer/answer/17262077)
     for each visual. Confirm how the icon and feature graphic were created
     or edited and verify labels before submission. The overview omits them.
5. **Privacy policy URL:** enter the hosted `PRIVACY.md` HTTPS URL.
6. **App content declarations:**
   - **Ads:** No, the app contains no ads.
   - **App access:** All functionality is available without special login.
     The app is a local terminal/Linux environment; Linux distro logins are
     user-created inside their own rootfs and are not required to browse the
     store or launch the app.
   - **Content rating (2026-12-31):** The user reported submitting the IARC
     questionnaire after completing privacy, app access and ads. The Console
     summary shows All Other App Types and online content. It does not show
     every answer. Preview: PEGI 3 (Europe), Everyone (North America), all
     ages (Brazil and Germany), 3+ (Russia, South Korea and IARC Generic).
     No content descriptors were listed. The captured page still offered
     Save; verify completion on the dashboard before review.
   - **Target audience (draft, 2026-12-31):** Step 1 shows 13–15, 16–17
     and 18+ selected. The Console warns that some regions treat teens as
     children. Before submission, review the [Families Policy](https://support.google.com/googleplay/android-developer/answer/9893335)
     for accessible content, external repositories, SDKs, APIs and data
     flows. ASL has no ads. Assess whether the entire app meets applicable
     requirements or a neutral age screen with appropriate safeguards is
     needed. Check the [age group guidance](https://support.google.com/googleplay/android-developer/answer/9285070)
     independently of the IARC rating. App details and final summary pending.
   - **Government apps:** The user reported answering No.
   - **Financial features:** Select “My app doesn’t provide any financial
     features”. ASL provides no financial services.
   - **Advertising ID:** No. The v0.6.3 Play bundle manifest and three DEX
     files showed no AD_ID permission or AdvertisingIdClient references.
   - **Health:** No health features.
   - **Save status:** Verify financial features, advertising ID and health
     under App content. The dashboard does not show individual responses.
   - **Data safety status:** The captured form showed No for collection or
     sharing. Verify this answer and the saved status before submission.
   - **Data safety:** review the current questionnaire against actual data
     flows, including third-party mirrors, automatic package-index refresh,
     backups and user-directed traffic. Document any applicable exemptions.
     HTTPS for rootfs archives does not establish encryption for all traffic.
   - **Foreground service permission declaration:** `specialUse` subtype
     declaration, explaining the impact of interruption and including a
     [video](https://support.google.com/googleplay/android-developer/answer/13392821)
     showing activation, background use and notification stop:
     > Keeps a user-requested Linux terminal session and its TCP port forwards
     > running while the app is in the background. The user explicitly enables
     > Background: On and can stop the session from the ongoing notification.
   - **Storage and installer permissions:** do not submit the
     `standard` APK/AAB to Play; it requests `MANAGE_EXTERNAL_STORAGE` and
     `REQUEST_INSTALL_PACKAGES`.
7. **Policy blocker:** [Device and Network Abuse](https://support.google.com/googleplay/android-developer/answer/16559646)
   guidance received from Play Support confirms that the current PRoot flow
   (external rootfs ELF files and external apt/apk packages) is not eligible.
   Private storage and checksum verification do not establish an exception.
   Choose a Play architecture or retain standard-only distribution before
   considering submission.
8. **Release rollout:** after internal testing passes, promote the exact tested
   bundle to closed/open testing or production only when the user explicitly
   asks. For a [personal account created after November 13, 2023](https://support.google.com/googleplay/android-developer/answer/14151465),
   run a closed test with at least 12 testers continuously opted in for at
   least 14 days, then apply for production access. Internal testing alone
   does not qualify. Play requires a current target API level for new apps/updates; the
   project currently targets API 36, so recheck Play's requirement before each
   submission and update if needed.

## Current Play readiness status

### Data-safety code review — 2027-01-01

Review of the current source, manifest, and declared dependencies found:

- No account system, ads, analytics, crash-reporting, or tracking SDK/dependency.
- ASL's rootfs downloader sends a fixed `User-Agent: ASL/0.1 (Android)` and
  downloads from the catalog's HTTPS hosts when the user requests installation.
- Installing a distro automatically runs `apt-get update` or `apk update`;
  package mirrors receive those requests and the network necessarily exposes
  the device's IP address to the contacted services. The privacy policy
  describes package mirrors, DNS, third-party processing, and user-directed
  Linux/network traffic.
- User-launched Linux programs and configured TCP forwarding can contact other
  endpoints. Those are not app telemetry, but the destinations process traffic
  according to their own policies.
- Android backup is disabled and cloud backup/device-transfer exclusions are
  configured for app-private data.

This source review does **not** establish how external hosts retain or use
request metadata and does not decide the Play Data safety answer. The saved
Console form was reported as “No” for collection/sharing; reconcile that
answer and the exact definitions with Play support before saving/submitting
declarations. Do not change the Console or upload an AAB while the executable
code policy request is unresolved.

- [x] Play Console developer account created and verified (user confirmed).
- [x] The 2026-12-31 dashboard shows ASL (`com.mdfpva.asl`) with closed
      testing unlocked and no outstanding app setup checklist. Internal
      testing is optional. Closed release creation is available; preview,
      confirmation and submission for review are locked.
- [x] Alpha → Testers shows country selection complete (1/4, inactive).
      Verify [territories](https://support.google.com/googleplay/android-developer/answer/7550024)
      against testers' Play account countries; the tab omits the exact list.
- [x] The user confirmed creating ASL Android Beta Testers. The draft used
      public discovery and joining, member-only conversations and posting,
      and an owner-only roster. Verify settings before sharing publicly.
- [x] On 2027-01-01 the user reported saving the group and feedback contact
      in Alpha → Testers → Google Groups. The exported form predates the save.
- [x] The public [tester group](https://groups.google.com/g/asl-android-testers)
      page returned the expected title. The user confirmed publishing the
      welcome message on 2027-01-01.
- [x] LinkedIn recruitment announcement published on 2027-01-01 (user confirmed).
- [ ] Verify the saved group and feedback address. Aim for 20 volunteers.
      Group members must also opt in to the test. Keep participant details
      out of Git. Share the opt-in link after the test is published.
      Keep the AAB on hold pending the architecture decision and explicit
      authorization.
- [ ] Dashboard: zero testers opted in. After release, at least 12 testers
      must remain opted in for 14 consecutive days before applying for
      production access. Record feedback and resulting changes.
- [x] `play` flavor omits all-files access and APK installation permissions.
- [ ] Choose a Play architecture that addresses the support response, then
      recheck policy and confirm signed-bundle ABI splits. Current PRoot plus
      external rootfs/package downloads is blocked by the guidance received.
- [ ] Confirm signing acceptance and test on 4 KB and 16 KB devices.
- [x] ASL's native runtime and shims are built from checked-in source.
- [x] Signed AAB build path and release-workflow artifact.
- [x] Privacy policy text.
- [x] Store text, short/full descriptions, and version 14 changelog.
- [x] 512×512 store icon.
- [x] Package the updated privacy policy offline and configure backup exclusions.
- [ ] Verify the policy on device, publish the current revision online and complete Data safety.
- [x] Create the 1024×500 feature graphic.
- [x] Capture at least two phone screenshots.
- [ ] Confirm screenshots match the final build and provide a privacy-reviewed
      foreground-service video URL.
- [ ] Enroll Play App Signing and verify final declarations/questionnaires.
- [ ] Internal testing, applicable closed testing, production access and user approval.
