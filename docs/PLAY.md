# Google Play readiness

ASL is **not submitted to Google Play yet**. This document prepares the
technical build and the Play Console declarations. Do not upload or roll out a
release until the user confirms testing and explicitly asks for it.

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

The Play flavor shares `applicationId = "com.mdfpva.asl"` and the same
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
- Play builds therefore cannot be installed as updates over GitHub/F-Droid
  builds signed with the upload/F-Droid key, even though the package name is
  the same. Switching distribution channels requires uninstalling first, which
  removes app data and installed Linux distributions.
- Keep the upload keystore available in case the upload key must be reset; do
  not commit it or paste passwords into chat/issues.

## Privacy policy

Google Play requires a publicly reachable HTTPS URL for the privacy policy.
The policy text is in [`PRIVACY.md`](PRIVACY.md). Enable GitHub Pages for the
`/docs` directory on `main` (or host the rendered page on another static site)
and use its HTTPS URL in Play Console, for example:

```text
https://mdfpva.github.io/ASL/PRIVACY.html
```

Make sure the URL loads without login before entering it. Update the effective
date if the policy changes.

## Play Console setup checklist

1. **Create the app:** package `com.mdfpva.asl`, default language `en-US`,
   app name `ASL`, free app, category Tools/Utilities (choose the closest Play
   category), contact via the GitHub issue tracker
   `https://github.com/mdfpva/ASL/issues`.
2. **Enroll in Play App Signing:** register the release keystore as upload key
   and store fresh backups of the keystore and passwords.
3. **Upload an internal testing release:** upload
   `app-play-release.aab` from `:app:bundlePlayRelease` to the Internal testing
   track first, add yourself as tester, install from the Play link, and test
   distro install, terminal, background mode, SAF folder, files, ports, and
   uninstall/update with the same `versionCode` increment.
4. **Store listing:** use the fastlane texts in
   `fastlane/metadata/android/en-US/` (`title.txt`, `short_description.txt`,
   `full_description.txt`, `changelogs/<versionCode>.txt`). Add the required
   graphics under `fastlane/metadata/android/en-US/images/`:
   - `icon.png`: 512×512 32-bit PNG (a matching 512×512 icon is checked in);
   - `featureGraphic.png`: 1024×500 PNG/JPEG banner (still to be supplied);
   - `phoneScreenshots/1.png`, `2.png`, ...: at least 2 phone screenshots
     (PNG/JPEG, 16:9 or 9:16, 320–3840 px; still to be captured on device);
   - optionally 7-inch/10-inch tablet screenshots in
     `sevenInchScreenshots/` and `tenInchScreenshots/`.
5. **Privacy policy URL:** enter the hosted `PRIVACY.md` HTTPS URL.
6. **App content declarations:**
   - **Ads:** No, the app contains no ads.
   - **App access:** All functionality is available without special login.
     The app is a local terminal/Linux environment; Linux distro logins are
     user-created inside their own rootfs and are not required to browse the
     store or launch the app.
   - **Content rating:** Complete the questionnaire; this is a utility/developer
     tool with no user-generated public content, gambling, violence, or
     purchases. Answer accurately.
   - **Target audience:** General/13+ utility audience; not designed for
     children. Confirm in the questionnaire.
   - **Government apps / financial features / health:** No for all.
   - **Data safety:** declare **no data collected and no data shared** by the
     developer. ASL has no accounts, analytics, ads, crash reporting, or
     tracking; rootfs downloads and user-initiated network traffic are
     processed locally/with third-party servers and not sent to the developer.
     In the "data encrypted in transit" section note that ASL's own rootfs
     downloads use HTTPS; user-run Linux tools may choose their own protocols.
     Data deletion requests are not applicable because the developer holds no
     user data; local data is removed by clearing app storage/uninstalling.
   - **Foreground service permission declaration:** `specialUse` subtype
     declaration, matching the manifest property:
     > Keeps a user-requested Linux terminal session and its TCP port forwards
     > running while the app is in the background. The user explicitly enables
     > Background: On and can stop the session from the ongoing notification.
   - **Restricted permissions:** none in the Play flavor. Do not submit the
     `standard` APK/AAB to Play; it requests `MANAGE_EXTERNAL_STORAGE` and
     `REQUEST_INSTALL_PACKAGES`.
7. **Policy review note:** ASL downloads Linux root filesystems and executes
   Linux user-space programs inside PRoot (the app's core feature). Google Play
   policy review may scrutinize dynamic/downloaded executable behavior even
   though it runs only in app-private storage for user-requested Linux
   environments. Keep the store listing and privacy policy clear about this;
   F-Droid/GitHub Releases remain the primary distributions if Play requests
   changes or declines the app. Never claim Play approval is guaranteed.
8. **Release rollout:** after internal testing passes, promote the exact tested
   bundle to closed/open testing or production only when the user explicitly
   asks. Play requires a current target API level for new apps/updates; the
   project currently targets API 36, so recheck Play's requirement before each
   submission and update if needed.

## Current Play readiness status

- [x] `play` flavor without restricted permissions and with gated UI.
- [x] Native libraries built from checked-in source by the build.
- [x] Signed AAB build path and release-workflow artifact.
- [x] Privacy policy text.
- [x] Store text, short/full descriptions, and version 12 changelog.
- [x] 512×512 store icon.
- [ ] Host privacy policy at a public HTTPS URL.
- [ ] Capture phone screenshots and create the 1024×500 feature graphic.
- [ ] Create Play Console app, enroll Play App Signing, complete
      declarations/questionnaires.
- [ ] Internal testing and user approval before any store rollout.
